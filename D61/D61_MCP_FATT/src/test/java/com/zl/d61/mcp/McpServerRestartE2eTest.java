package com.zl.d61.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FT-03：服务重启／无响应／错误输出（真子进程）——D61 新增件（非迁入）。
 *
 * <p>三个注入键由 {@link McpTestServerMain} 提供（D278 登记，默认值不改动 D60 行为）：
 * {@code d61.test.die-after-ms}／{@code d61.test.hang-ms}／{@code d61.test.bad-frames}。</p>
 *
 * <p><b>本代实测形态（先跑后写，取证件
 * {@code docs\temp_docs\D61\D61RestartProbe.java} →
 * {@code d61-restart-probe-transcript.txt}；{@code D61HangProbe.java} →
 * {@code d61-hang-probe-transcript.txt}）</b>：</p>
 * <ol>
 *   <li>自杀键生效：子进程 {@code exitCode=7}，父侧 {@code waitFor} 于 1994 ms 内取到；</li>
 *   <li>起服前静默：协议信道 3 s 内零帧；SDK 侧 initialize 于 4182 ms 抛
 *       {@code RuntimeException("Client failed to initialize by explicit API call")}，
 *       且失败后 {@code closeGracefully()} 仍可 133 ms 内收干净（含仍在 sleep 的子进程）；</li>
 *   <li>服务端向信道吐垃圾行：裸管道可见垃圾原文，且服务端<b>自身</b>不受影响（后续合法请求仍应答）；
 *       但 {@code partial}（撕帧）会把下一合法帧<b>粘连</b>成
 *       {@code {"jsonrpc":"2.0","id":{"jsonrpc":"2.0","id":4343,...}} 形态；</li>
 *   <li>SDK 客户端遇到出站垃圾：后续请求<b>超时抛错</b>（{@code ReactiveException} 包
 *       {@code TimeoutException}，实测 6 s 到点），既不 NPE 也不静默空返回——
 *       这正是 A-101 健康探针存在的理由：进程活着，会话已假死。</li>
 * </ol>
 *
 * <p>另记实测边界（S184）：{@code newSession(...)} 后<b>未 initialize</b> 直接
 * {@code closeGracefully()} 会抛裸 {@link NullPointerException}——本代所有收口臂都先握手再关，
 * 该形态只在 rs02 的失败路径上被安全覆盖（失败后已 initialize 过，抛错在 initialize 本身）。</p>
 */
class McpServerRestartE2eTest {

    private static final String INIT_FRAME = "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\","
            + "\"params\":{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{},"
            + "\"clientInfo\":{\"name\":\"" + McpLocalSpec.CLIENT_NAME + "\",\"version\":\"1.0.0\"}}}";

    private static final String INITIALIZED_FRAME =
            "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}";

    @Test
    @DisplayName("rs1 服务中途崩退：die-after 键使子进程以 exit 7 退出且父侧有界观测")
    void serverCrashMidSessionIsObservableByExitCode() throws Exception {
        // 9000ms：握手需覆盖子进程冷启带宽（实测 2.1~4.2s，S150/D223 同族）。首轮取 1500ms
        // 时自杀早于握手（探针转录 exitCode=7／waitedMs=1994 已证键生效），4000ms 仍贴边，
        // 故本代取 9000ms：先确保握手完成，再断"到点自退＋退出码 7＋stderr 留诊断"。
        RawChild child = RawChild.spawn("rs1", "-Dd61.test.die-after-ms=9000");
        try {
            child.handshake();
            long begin = System.currentTimeMillis();
            boolean exited = child.process.waitFor(25, TimeUnit.SECONDS);
            long waited = System.currentTimeMillis() - begin;
            int code = exited ? child.process.exitValue() : -1;
            String diag = child.diagText();
            System.err.println("RS1-DUMP exited=" + exited + " exitCode=" + code
                    + " waitedMs=" + waited + " diagHasDeath=" + diag.contains("self-death"));
            assertTrue(exited, "自杀键到点后子进程须自行退出");
            assertEquals(7, code, "本代故障注入退出码固定为 7（与拒启 2／生产 exit 族隔离）");
            assertTrue(waited < 25_000L, "退出须在观测窗内被取到: " + waited);
            assertTrue(diag.contains("self-death"), "stderr 须留自杀诊断行（可对账）");
            assertTrue(diag.contains("badFrames=") || diag.contains("ready pid="),
                    "ready 行须含键回显，便于转录对账");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("rs1");
        }
    }

    @Test
    @DisplayName("rs2 服务无响应：hang 键下握手到点抛错，失败后会话仍可收干净（不留滞留）")
    void hangingServerFailsInitializeWithinWindowAndStillCloses() {
        CopyOnWriteArrayList<String> err = new CopyOnWriteArrayList<>();
        long begin = System.nanoTime();
        McpLocalClient.Session s = McpLocalClient.newSession(
                List.of("-Dd61.test.bind=user", "-Dd61.test.hang-ms=9000"),
                err::add, Duration.ofSeconds(6), Duration.ofMillis(3000), null,
                McpTestServerMain.class.getName());
        try {
            RuntimeException e = assertThrows(RuntimeException.class, () -> s.client().initialize());
            long elapsedMs = (System.nanoTime() - begin) / 1_000_000L;
            System.err.println("RS2-DUMP elapsedMs=" + elapsedMs + " exception="
                    + e.getClass().getName() + " message=" + oneLine(e.getMessage()));
            assertFalse(e instanceof NullPointerException, "禁裸 NPE（C5 共性）");
            assertTrue(e.getMessage() != null && !e.getMessage().isBlank(),
                    "错误消息不得为空: " + e.getMessage());
            // 实测带：含 spawn 抖动（冷启 2.1~4.2s）＋ 3000ms 握手窗，故下界取窗值、上界取放宽上界。
            assertTrue(elapsedMs >= 3000, "过早即败＝没真等满握手窗: " + elapsedMs);
            assertTrue(elapsedMs < 20_000, "越窗后不得陪跑远端 hang: " + elapsedMs);
        } finally {
            long closeBegin = System.nanoTime();
            s.client().closeGracefully();
            s.transport().awaitForExit();
            System.err.println("RS2-DUMP closeMs=" + (System.nanoTime() - closeBegin) / 1_000_000L);
            McpClientAssemblyFixture.reapStrayD61Children("rs2");
        }
    }

    @Test
    @DisplayName("rs3 出站错误输出：垃圾行原样可见，服务端自身继续应答合法帧")
    void outboundGarbageIsVisibleAndServerKeepsServing() throws Exception {
        RawChild child = RawChild.spawn("rs3", "-Dd61.test.bad-frames=plain");
        try {
            child.handshake();
            String garbage = child.pollUntil(9000, PLAIN_TEXT);
            assertEquals(PLAIN_TEXT, garbage, "垃圾行须原样出现在协议信道（不外泄成别处）");
            child.write(listFrame(4242));
            String answer = child.pollUntil(6000, "\"id\":4242");
            assertTrue(answer.contains(McpLocalSpec.TOOL_NAME),
                    "服务端吐垃圾后仍须应答合法帧（实测）: " + brief(answer));
            assertTrue(child.process.isAlive(), "服务进程不得因自身输出错误而退出");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("rs3");
        }
    }

    @Test
    @DisplayName("rs4 撕帧污染：无换行的部分帧把下一合法应答粘连成非法行（信道纪律的代价面）")
    void tornFrameGluesFollowingResponse() throws Exception {
        RawChild child = RawChild.spawn("rs4", "-Dd61.test.bad-frames=partial");
        try {
            child.handshake();
            Thread.sleep(1200);
            child.write(listFrame(4343));
            String line = child.pollUntil(8000, "4343");
            System.err.println("RS4-DUMP glued=" + brief(line));
            assertTrue(line.startsWith("{\"jsonrpc\":\"2.0\",\"id\":{"),
                    "实测：撕帧前缀与后续应答粘连于同一行: " + brief(line));
            assertTrue(line.contains("4343"), "粘连行仍含后续合法 id（内容未被丢弃，只是错位）");
            assertTrue(child.process.isAlive(), "服务进程仍不得退出");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("rs4");
        }
    }

    @Test
    @DisplayName("rs5 SDK 侧：出站垃圾使后续请求超时抛错（非 NPE、非静默），探针须能辨假死")
    void sdkClientFailsOnOutboundGarbageWithoutSilenceOrCrash() {
        CopyOnWriteArrayList<String> err = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s = McpLocalClient.newSession(
                List.of("-Dd61.test.bind=user", "-Dd61.test.bad-frames=plain"),
                err::add, Duration.ofSeconds(6), Duration.ofSeconds(15), null,
                McpTestServerMain.class.getName());
        try {
            s.client().initialize();
            String healthBefore = McpConnectionHealthProbe.snapshot(s.client(), childPidOf(s));
            sleepQuietly(1400);
            long begin = System.nanoTime();
            RuntimeException e = assertThrows(RuntimeException.class, () -> s.client().callTool(
                    new McpSchema.CallToolRequest(McpLocalSpec.TOOL_NAME, Map.of("scope", "app"))));
            long elapsedMs = (System.nanoTime() - begin) / 1_000_000L;
            System.err.println("RS5-DUMP healthBefore=" + oneLine(healthBefore)
                    + " elapsedMs=" + elapsedMs + " exception=" + e.getClass().getName()
                    + " message=" + oneLine(e.getMessage()));
            assertFalse(e instanceof NullPointerException, "禁裸 NPE（C5 共性）");
            assertTrue(elapsedMs >= 5000 && elapsedMs < 12_000,
                    "实测到点应接近 requestTimeout(6000ms)，不得即败亦不得陪跑: " + elapsedMs);
            assertTrue(healthBefore.contains(" state=INITIALIZED"),
                    "假死前探针须报就绪态（证明垃圾不改变即时状态）: " + healthBefore);
        } finally {
            try {
                s.client().closeGracefully();
            } catch (RuntimeException ignored) {
                // 出站信道被污染时关闭亦可能抛错，收口由 awaitForExit＋WMI 回收兜底
            }
            s.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD61Children("rs5");
        }
    }

    @Test
    @DisplayName("rs6 重启后协商：终止旧子进程后新建会话须重新握手成功并落 restart 协商件（§10.1）")
    void negotiationEvidenceAfterRestart() throws Exception {
        McpLocalClient.Session first = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=true", "-Dd61.test.bind=user"), line -> {
                }, Duration.ofSeconds(12), Duration.ofSeconds(15), null,
                McpTestServerMain.class.getName());
        long pid1;
        try {
            first.client().initialize();
            pid1 = childPidOf(first);
        } finally {
            try {
                first.client().closeGracefully();
            } catch (RuntimeException ignored) {
                // 终止竞态下关闭可能抛错，收口由 awaitForExit 与 WMI 回收兜底
            }
            first.transport().awaitForExit();
        }
        assertTrue(pid1 > 0, "第一轮应取到子进程 pid，实测: " + pid1);
        // S177：只能经 ProcessHandle 终止（getProcessBuilder 为 protected）；
        // 实测（d61-kill-semantics-transcript.txt）destroy 不触发 JVM 钩子，正是"硬死"形态。
        ProcessHandle.of(pid1).ifPresent(ProcessHandle::destroy);
        long goneDeadline = System.currentTimeMillis() + 6000L;
        boolean gone = false;
        while (System.currentTimeMillis() < goneDeadline && !gone) {
            gone = ProcessHandle.of(pid1).isEmpty() || !ProcessHandle.of(pid1).get().isAlive();
            if (!gone) {
                sleepQuietly(100L);
            }
        }
        System.err.println("RS6-DUMP pid1=" + pid1 + " goneAfterDestroy=" + gone);
        assertTrue(gone, "旧子进程应已退出（重启前置条件）: pid=" + pid1);

        long begin = System.currentTimeMillis();
        McpLocalClient.Session second = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=true", "-Dd61.test.bind=user"), line -> {
                }, Duration.ofSeconds(12), Duration.ofSeconds(15), null,
                McpTestServerMain.class.getName());
        try {
            McpSchema.InitializeResult r = second.client().initialize();
            long elapsedMs = System.currentTimeMillis() - begin;
            long pid2 = childPidOf(second);
            D61RebuildEvidence.record("restart", "rs6", second.client(), pid2, elapsedMs);
            McpSchema.CallToolResult call = second.client().callTool(
                    new McpSchema.CallToolRequest(McpLocalSpec.DIALOG_BRIDGE_TOOL_NAME,
                            Map.of("deviceSerial", "DEV-A1")));
            String text = ((McpSchema.TextContent) call.content().get(0)).text();
            System.err.println("RS6-DUMP pid2=" + pid2 + " elapsedMs=" + elapsedMs
                    + " protocol=" + r.protocolVersion() + " hasDeviceSerial="
                    + text.contains("\"deviceSerial\"") + " hasError=" + text.contains("\"error\""));
            assertNotEquals(pid1, pid2, "重启后必须是新进程");
            assertEquals("2024-11-05", r.protocolVersion(), "重启后协商协议版本须与在册一致");
            assertEquals(McpLocalSpec.SERVER_NAME, r.serverInfo().name(), "serverInfo 须为装配名");
            assertTrue(text.contains("\"deviceSerial\"") && !text.contains("\"error\""),
                    "重启后新会话的合法调用应可放行: " + oneLine(text));
            assertTrue(Files.exists(D61RebuildEvidence.PATH), "restart 协商件应已落盘");
            String json = Files.readString(D61RebuildEvidence.PATH, java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(json.contains("\"kind\" : \"restart\""), "协商件须含 restart 条目");
            assertTrue(json.contains("\"restartAfter\""), "协商件须含 restartAfter 键（§10.1）");
        } finally {
            try {
                second.client().closeGracefully();
            } catch (RuntimeException ignored) {
                // 同上
            }
            second.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD61Children("rs6");
        }
    }

    private static final String PLAIN_TEXT = "this-is-not-a-json-frame";

    /** 探针用的服务 pid：走工具返回 JSON 的 runtime.pid（无该字段时记 -1，不外推）。 */
    private static long childPidOf(McpLocalClient.Session s) {
        try {
            McpSchema.CallToolResult r = s.client().callTool(
                    new McpSchema.CallToolRequest(McpLocalSpec.TOOL_NAME, Map.of("scope", "app")));
            String text = ((McpSchema.TextContent) r.content().get(0)).text();
            var m = java.util.regex.Pattern.compile("\"pid\"\\s*:\\s*(\\d+)").matcher(text);
            return m.find() ? Long.parseLong(m.group(1)) : -1L;
        } catch (RuntimeException probeFailure) {
            return -1L;
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static String listFrame(int id) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/list\",\"params\":{}}";
    }

    private static String oneLine(String s) {
        return s == null ? "null" : s.replace('\n', ' ').replace('\r', ' ');
    }

    private static String brief(String s) {
        String one = oneLine(s);
        return one.length() <= 200 ? one : one.substring(0, 200) + "...[CUT]";
    }

    /** 裸管道子进程：只用生产同款 argv（{@link McpLocalClient#serverParameters}），自握 stdin/stdout。 */
    private static final class RawChild implements AutoCloseable {
        private final Process process;

        private final BlockingQueue<String> frames = new ArrayBlockingQueue<>(128);

        private final OutputStream stdin;

        private final File diag;

        private RawChild(String tag, String extraKey) throws IOException {
            ServerParamsHolder params = new ServerParamsHolder(extraKey).resolve();
            List<String> cmd = new ArrayList<>();
            cmd.add(params.command);
            cmd.addAll(params.args);
            diag = new File(java.nio.file.Path.of(System.getProperty("user.dir"), "..", "..",
                    "docs", "temp_docs", "D61", "rs-child-stderr-" + tag + ".txt")
                    .normalize().toString());
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectError(diag);
            process = pb.start();
            stdin = process.getOutputStream();
            Thread reader = new Thread(() -> {
                try (InputStreamReader isr = new InputStreamReader(
                        process.getInputStream(), StandardCharsets.UTF_8);
                     var br = new java.io.BufferedReader(isr)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        frames.offer(line.length() > 500 ? line.substring(0, 500) + "...[TRUNC]" : line);
                    }
                    frames.offer("<<EOF>>");
                } catch (IOException closed) {
                    frames.offer("<<READER-CLOSED>>");
                }
            }, "d61-rs-child-reader-" + tag);
            reader.setDaemon(true);
            reader.start();
        }

        private static RawChild spawn(String tag, String extraKey) throws IOException {
            return new RawChild(tag, extraKey);
        }

        private void handshake() throws IOException {
            write(INIT_FRAME);
            pollUntil(25000, "\"result\"");
            write(INITIALIZED_FRAME);
        }

        private void write(String line) throws IOException {
            stdin.write(line.getBytes(StandardCharsets.UTF_8));
            stdin.write('\n');
            stdin.flush();
        }

        private String poll(long ms) {
            try {
                String v = frames.poll(ms, TimeUnit.MILLISECONDS);
                return v == null ? "<NONE>" : v;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return "<INT>";
            }
        }

        private String pollUntil(long budgetMs, String needle) {
            long deadline = System.currentTimeMillis() + budgetMs;
            while (System.currentTimeMillis() < deadline) {
                String v = poll(Math.max(200, deadline - System.currentTimeMillis()));
                if (v.contains(needle)) {
                    return v;
                }
            }
            throw new AssertionError("协议信道在 " + budgetMs + "ms 内未出现 [" + needle + "]");
        }

        private String diagText() throws IOException {
            return Files.readString(diag.toPath(), StandardCharsets.UTF_8);
        }

        private void reap() {
            try {
                stdin.close();
            } catch (IOException ignored) {
                // 关闭失败不掩盖判据，强杀兜底
            }
            try {
                if (!process.waitFor(8, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(8, TimeUnit.SECONDS);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }

        @Override
        public void close() {
            reap();
        }
    }

    /** 生产同款 argv 组装（把注入键作为 extraSystemProperties 透传，零自造 spawn 逻辑）。 */
    private static final class ServerParamsHolder {
        private final String extraKey;

        private String command;

        private List<String> args;

        ServerParamsHolder(String extraKey) {
            this.extraKey = extraKey;
        }

        ServerParamsHolder resolve() {
            var params = McpLocalClient.serverParameters(
                    McpLocalClient.currentJavaExecutable(), McpLocalClient.currentClasspath(),
                    List.of("-Dd61.mcp.enabled=true", "-Dd61.test.bind=user", extraKey),
                    McpTestServerMain.class.getName());
            this.command = params.getCommand();
            this.args = params.getArgs();
            return this;
        }
    }
}
