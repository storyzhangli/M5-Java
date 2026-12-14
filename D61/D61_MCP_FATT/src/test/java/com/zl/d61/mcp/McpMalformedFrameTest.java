package com.zl.d61.mcp;

import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FT-04：MCP 非法协议消息（脏帧）行为测试——D61 新增件（非迁入）。
 *
 * <p><b>本代实测结论（先跑后写，A-100 门槛）</b>。取证件与转录：
 * {@code docs\temp_docs\D61\D61FrameProbe.java}（{@code d61-frame-probe-transcript.txt}）、
 * {@code D61FrameProbe2.java}（{@code d61-frame-probe2-transcript.txt}，L1 逐值隔离）、
 * {@code D61L2Probe.java}（{@code d61-l2-probe-transcript-v2.txt}，L2 真子进程定序修正版）。
 * 实测形态分两族，与"SDK 会忽略脏帧继续服务"的直觉<b>相反</b>：</p>
 *
 * <ol>
 *   <li><b>非 JSON 族</b>（{@code plain}／{@code empty}／{@code badid}／{@code huge}）：
 *       服务端 {@code StdioServerTransportProvider} 在解析处抛
 *       {@code JsonParseException}／{@code IllegalArgumentException: MCP requests MUST have an ID
 *       that is either a string or integer}，异常只落 <b>stderr</b>，入站读环随即终止——
 *       其后一切合法帧<b>永不再被应答</b>（fail-closed by link death）；</li>
 *   <li><b>宽松受理族</b>（{@code nojsonrpc}，即缺 {@code jsonrpc} 成员但结构合法的帧）：
 *       SDK 不校验该成员，帧被<b>正常受理并应答</b>，链路存活。</li>
 * </ol>
 *
 * <p><b>三条跨族共性</b>（本类逐条上尺）：脏帧绝不产生任何 JSON-RPC {@code "error"} 应答帧
 * （对端拿不到原因，也拿不到回显）；脏帧绝不使服务进程退出（L2 实测
 * {@code childAliveRightAfter=true}，故客户端必须显式 {@code closeGracefully()}＋
 * D231 回收）；脏帧绝不损坏进程内服务面（{@code server.listTools()} 仍返回 1 件），
 * 即"输入污染"不外溢成"越权／工具面漂移"。</p>
 *
 * <p><b>尺度分层</b>：L1＝同进程内存管道（{@code McpLocalServer.start(props, in, out)}，
 * 快、无 spawn）；L2＝真子进程裸管道（{@code ProcessBuilder}＋生产同款 argv，
 * 覆盖进程边界）。信道纪律：本类零 {@code System.out}，诊断一律 stderr（KP88）。</p>
 */
class McpMalformedFrameTest {

    /** 与探针完全同字面的脏帧集（A-100 五值；断言逐值取实测族）。 */
    private static final String PLAIN = "this-is-not-a-json-frame";

    private static final String NOJSONRPC = "{\"id\":9,\"method\":\"tools/list\"}";

    private static final String BADID = "{\"jsonrpc\":\"2.0\",\"id\":{\"obj\":1},\"method\":\"tools/list\"}";

    private static final String HUGE = "X".repeat(1024 * 1024);

    /** 追帧固定 id：判"链路是否仍应答合法帧"的尺子。 */
    private static final int FOLLOWUP_ID = 999;

    @ParameterizedTest(name = "mf1 脏帧值={0}（L1 内存管道·实测族逐值断言）")
    @ValueSource(strings = {"plain", "empty", "nojsonrpc", "badid", "huge"})
    @DisplayName("mf1 L1 五值逐值：非 JSON 族静默断链，nojsonrpc 族宽松受理")
    void l1FiveDirtyValuesBehaveAsMeasured(String value) throws IOException {
        FramePipe pipe = FramePipe.open();
        try {
            pipe.handshake();
            pipe.write(DirtyFrames.of(value));
            pipe.write(listFrame(FOLLOWUP_ID));
            List<String> frames = pipe.drain(2500);
            String joined = String.join("\n", frames);
            System.err.println("MF1-DUMP value=" + value + " frames=" + frames.size()
                    + " sample=" + brief(joined));
            if ("nojsonrpc".equals(value)) {
                // 实测：缺 jsonrpc 成员的合法结构被受理——脏帧自身 id=9 应答，且追帧亦应答。
                assertTrue(joined.contains("\"id\":9"), "nojsonrpc 实测为宽松受理，应见 id=9 应答");
                assertTrue(joined.contains("\"id\":" + FOLLOWUP_ID),
                        "nojsonrpc 不得终止链路（实测追帧有应答）");
            } else {
                // 实测：非 JSON 族 → 读环终止，追帧永不应答，且不回吐 error 帧。
                assertFalse(joined.contains("\"id\":" + FOLLOWUP_ID),
                        "非 JSON 脏帧后合法帧不得再被应答（实测为静默断链）: " + brief(joined));
                assertFalse(joined.contains("\"error\""),
                        "脏帧一律不得产生 JSON-RPC error 应答（实测静默）: " + brief(joined));
            }
            // 跨族共性：进程内服务面不受输入污染影响。
            assertEquals(1, pipe.serverTools().size(), "脏帧后服务面工具数须恒为 1（不外溢）");
        } finally {
            pipe.close();
        }
    }

    @Test
    @DisplayName("mf2 反向阳性：结构合法帧逐条应答（同链路对照 mf1 的静默）")
    void reverseValidFramesAreAllAnswered() throws IOException {
        FramePipe pipe = FramePipe.open();
        try {
            pipe.handshake();
            pipe.write(listFrame(FOLLOWUP_ID));
            List<String> frames = pipe.drain(3000);
            String joined = String.join("\n", frames);
            System.err.println("MF2-DUMP frames=" + frames.size() + " sample=" + brief(joined));
            assertTrue(joined.contains("\"id\":" + FOLLOWUP_ID), "合法 tools/list 必须被应答");
            assertTrue(joined.contains(McpLocalSpec.TOOL_NAME), "应答须含在册工具名");
            assertFalse(joined.contains("\"error\""), "合法帧不得触发 error 应答");
        } finally {
            pipe.close();
        }
    }

    @Test
    @DisplayName("mf3 反向：未知工具名回 -32602 error 帧且链路存活（与脏帧静默形成本质区分）")
    void reverseUnknownToolCallYieldsSpecErrorFrame() throws IOException {
        FramePipe pipe = FramePipe.open();
        try {
            pipe.handshake();
            pipe.write("{\"jsonrpc\":\"2.0\",\"id\":300,\"method\":\"tools/call\",\"params\":"
                    + "{\"name\":\"no_such_tool_d61\",\"arguments\":{}}}");
            List<String> frames = pipe.drain(3000);
            String joined = String.join("\n", frames);
            System.err.println("MF3-DUMP errorFrame=" + brief(joined));
            assertTrue(joined.contains("\"id\":300"), "未知工具须对该 id 应答");
            assertTrue(joined.contains("\"error\""), "未知工具须回 error 帧（实测）");
            assertTrue(joined.contains("\"code\":-32602"), "实测错误码为 -32602（Invalid params 族）");
            assertTrue(joined.contains(McpLocalSpec.SDK_UNKNOWN_TOOL_MESSAGE),
                    "error.message 须等于 SDK 固定文案，不外泄栈或配置");
            assertTrue(joined.contains("no_such_tool_d61"), "data 段回显请求名（仅此一处，属可接受面）");
            pipe.write(listFrame(FOLLOWUP_ID));
            assertTrue(String.join("\n", pipe.drain(2500)).contains("\"id\":" + FOLLOWUP_ID),
                    "未知工具调用不得终止链路（实测追帧有应答）");
        } finally {
            pipe.close();
        }
    }

    @Test
    @DisplayName("mf4 反向：未知通知无应答且无害（实测 notify 不产帧、链路存活）")
    void reverseUnknownNotificationIsSilentAndHarmless() throws IOException {
        FramePipe pipe = FramePipe.open();
        try {
            pipe.handshake();
            pipe.write("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/d61-noop-probe\"}");
            List<String> immediate = pipe.drain(1200);
            assertTrue(immediate.stream().noneMatch(f -> f.contains("\"id\":")),
                    "通知帧不得换来带 id 的应答（实测无帧）: " + brief(String.join("|", immediate)));
            pipe.write(listFrame(FOLLOWUP_ID));
            assertTrue(String.join("\n", pipe.drain(2500)).contains("\"id\":" + FOLLOWUP_ID),
                    "未知通知后合法帧仍须被应答");
        } finally {
            pipe.close();
        }
    }

    @Test
    @DisplayName("mf5 L2 真子进程：非 JSON 帧静默断链、进程不退、stdout 无 error 帧")
    void l2RealChildNonJsonFrameFailsClosed() throws Exception {
        ChildStdio child = ChildStdio.spawn("mf5-plain");
        try {
            child.handshake();
            child.write(PLAIN);
            child.write(listFrame(FOLLOWUP_ID));
            List<String> frames = child.drain(6000);
            String joined = String.join("\n", frames);
            System.err.println("MF5-DUMP frames=" + frames.size() + " alive=" + child.isAlive()
                    + " stdoutHasError=" + joined.contains("\"error\""));
            assertFalse(joined.contains("\"id\":" + FOLLOWUP_ID),
                    "L2 实测：非 JSON 帧后合法帧不再被应答");
            assertFalse(joined.contains("\"error\""), "L2 实测：脏帧不得回吐 error 帧");
            assertTrue(child.isAlive(), "L2 实测：脏帧不使服务进程退出（须由客户端显式回收）");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("mf5");
        }
    }

    @Test
    @DisplayName("mf6 L2 真子进程：nojsonrpc 帧被宽松受理且链路存活（A-100 L2 定案臂）")
    void l2RealChildAcceptsFrameWithoutJsonrpcMember() throws Exception {
        ChildStdio child = ChildStdio.spawn("mf6-nojsonrpc");
        try {
            child.handshake();
            child.write(NOJSONRPC);
            List<String> first = child.drain(6000);
            child.write(listFrame(FOLLOWUP_ID));
            List<String> second = child.drain(2000);
            String joined = String.join("\n", first) + "\n" + String.join("\n", second);
            System.err.println("MF6-DUMP lenient=" + joined.contains("\"id\":9")
                    + " followup=" + joined.contains("\"id\":" + FOLLOWUP_ID));
            assertTrue(joined.contains("\"id\":9"), "L2 实测：缺 jsonrpc 成员仍被受理并应答 id=9");
            assertTrue(joined.contains("\"id\":" + FOLLOWUP_ID),
                    "L2 实测：该脏帧不终止链路（与 L1 同族行为一致）");
            assertFalse(joined.contains("\"error\""), "受理面不得同时出现 error 帧");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("mf6");
        }
    }

    @Test
    @DisplayName("mf7 L2 真子进程：握手前脏帧使 initialize 永不应答（init 超时窗为必需防线）")
    void l2DirtyFrameBeforeHandshakeBlocksInitialize() throws Exception {
        ChildStdio child = ChildStdio.spawn("mf7-preinit");
        try {
            child.write(PLAIN);
            child.write(initFrame(FOLLOWUP_ID));
            List<String> frames = child.drain(6000);
            System.err.println("MF7-DUMP framesBeforeInit=" + frames.size()
                    + " alive=" + child.isAlive());
            assertTrue(frames.isEmpty(),
                    "L2 实测：握手前脏帧使 initialize 无应答（故 initializationTimeoutMs 不可为 0）: "
                            + brief(String.join("|", frames)));
            assertTrue(child.isAlive(), "服务进程仍不得因脏帧退出");
        } finally {
            child.reap();
            McpClientAssemblyFixture.reapStrayD61Children("mf7");
        }
    }

    @Test
    @DisplayName("mf8 不外溢尺：脏帧内容绝不回显进 stdout，且工具面白零漂移")
    void dirtyPayloadNeverLeaksIntoOutboundFrames() throws IOException {
        FramePipe pipe = FramePipe.open();
        try {
            pipe.handshake();
            // 实测（probe1/probe2）：非 JSON 脏帧会终止服务端入站读环，此后写入自身即可能抛
            // IOException:Read end dead——那正是"链路已死"的形态，不是用例缺陷，故本臂容错记录。
            String writeTrace = pipe.tolerantWrite(PLAIN) + "/" + pipe.tolerantWrite(HUGE)
                    + "/" + pipe.tolerantWrite(listFrame(FOLLOWUP_ID));
            List<String> frames = pipe.drain(2000);
            String joined = String.join("\n", frames);
            System.err.println("MF8-DUMP writes=" + writeTrace + " outboundFrames=" + frames.size());
            assertFalse(joined.contains(PLAIN), "脏输入字面不得出现在任何出站帧中");
            assertFalse(joined.contains("XXXX"), "超长脏帧内容不得被回显");
            assertFalse(joined.contains("\"error\""), "脏帧一律不得回吐 error 帧");
            List<String> names = pipe.serverToolNames();
            assertEquals(List.of(McpLocalSpec.TOOL_NAME), names,
                    "脏帧后进程内工具面须与基线逐字相同（无新增、无丢失）");
        } finally {
            pipe.close();
        }
    }

    @Test
    @DisplayName("mf9 G-21 尺：脏帧字面常量只允许存在于 test 树，主码零命中")
    void dirtyFrameLiteralsStayOutOfMainCode() throws IOException {
        java.io.File mainRoot = new java.io.File(System.getProperty("user.dir"), "src/main/java");
        List<String> needles = List.of("nojsonrpc", PLAIN, "\"jsonrpc\":\"2.0\"");
        List<java.io.File> files = GuardSourceScanner.javaFilesUnder(mainRoot);
        List<String> hits = new ArrayList<>();
        for (java.io.File f : files) {
            String raw = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            for (String needle : needles) {
                if (raw.contains(needle)) {
                    hits.add(f.getName() + " :: " + needle);
                }
            }
        }
        System.err.println("MF9-DUMP mainFiles=" + files.size() + " needles=" + needles.size()
                + " hits=" + hits.size());
        assertTrue(hits.isEmpty(), "G-21：脏帧字面量不得进主码: " + hits);
    }

    /** 脏帧字面集中定义处（探针与本类共用同一字面，保证"实测=断言"同源）。 */    private static final class DirtyFrames {
        private static String of(String value) {
            return switch (value) {
                case "plain" -> PLAIN;
                case "empty" -> "";
                case "nojsonrpc" -> NOJSONRPC;
                case "badid" -> BADID;
                case "huge" -> HUGE;
                default -> throw new IllegalArgumentException("未在册的脏帧值: " + value);
            };
        }
    }

    private static String initFrame(int id) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"initialize\",\"params\":{"
                + "\"protocolVersion\":\"2024-11-05\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"" + McpLocalSpec.CLIENT_NAME + "\",\"version\":\"1.0.0\"}}}";
    }

    private static String listFrame(int id) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/list\",\"params\":{}}";
    }

    private static String brief(String s) {
        if (s == null) {
            return "null";
        }
        String one = s.replace('\n', ' ').replace('\r', ' ');
        return one.length() <= 220 ? one : one.substring(0, 220) + "...[CUT]";
    }

    /** L1 装配：内存管道上的真实服务端实例（与生产同一 {@code start} 入口，仅信道不同）。 */
    private static final class FramePipe implements AutoCloseable {
        private final BlockingQueue<String> frames = new ArrayBlockingQueue<>(256);
        private final PipedOutputStream toServer = new PipedOutputStream();
        private final McpLocalServer server;

        private static FramePipe open() throws IOException {
            return new FramePipe();
        }

        private FramePipe() throws IOException {
            PipedInputStream serverIn = new PipedInputStream(toServer, 65536);
            PipedOutputStream serverOut = new PipedOutputStream();
            PipedInputStream fromServer = new PipedInputStream(serverOut, 65536);
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(fromServer, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        frames.offer(line.length() > 400 ? line.substring(0, 400) + "...[TRUNC]" : line);
                    }
                    frames.offer("<<EOF>>");
                } catch (IOException closed) {
                    frames.offer("<<READER-CLOSED>>");
                }
            }, "d61-mf-frame-reader");
            reader.setDaemon(true);
            reader.start();
            McpLocalProperties props = new McpLocalProperties();
            props.setEnabled(true);
            server = McpLocalServer.start(props, serverIn, serverOut);
        }

        private void handshake() throws IOException {
            write(initFrame(0));
            drain(4000);
            write("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        }

        private void write(String line) throws IOException {
            toServer.write(line.getBytes(StandardCharsets.UTF_8));
            toServer.write('\n');
            toServer.flush();
        }

        /** 容错写：脏帧后链路可能已死，写入抛错本身即判据的一部分，故只记不抛。 */
        private String tolerantWrite(String line) {
            try {
                write(line);
                return "ok";
            } catch (IOException | RuntimeException e) {
                return e.getClass().getSimpleName();
            }
        }

        private List<String> drain(long ms) {
            List<String> out = new ArrayList<>();
            long deadline = System.nanoTime() + ms * 1_000_000L;
            while (System.nanoTime() < deadline) {
                try {
                    String v = frames.poll(Math.max(1L,
                            (deadline - System.nanoTime()) / 1_000_000L), TimeUnit.MILLISECONDS);
                    if (v == null) {
                        break;
                    }
                    out.add(v);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return out;
        }

        private List<McpSchema.Tool> serverTools() {
            return server.listTools();
        }

        private List<String> serverToolNames() {
            return server.listTools().stream().map(McpSchema.Tool::name).toList();
        }

        @Override
        public void close() {
            server.close();
        }
    }

    /** L2 装配：生产同款 argv 直起子进程，自握 stdin/stdout（不经 SDK，故可裸写帧）。 */
    private static final class ChildStdio {
        private final Process process;

        private final BlockingQueue<String> frames = new ArrayBlockingQueue<>(256);

        private final OutputStream stdin;

        private ChildStdio(String tag) throws IOException {
            ServerParameters params = McpLocalClient.serverParameters(
                    McpLocalClient.currentJavaExecutable(), McpLocalClient.currentClasspath(),
                    List.of("-Dd61.test.bind=user"), McpTestServerMain.class.getName());
            List<String> cmd = new ArrayList<>();
            cmd.add(params.getCommand());
            cmd.addAll(params.getArgs());
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectError(ChildStdio.diagFile(tag));
            process = pb.start();
            stdin = process.getOutputStream();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        frames.offer(line.length() > 400 ? line.substring(0, 400) + "...[TRUNC]" : line);
                    }
                    frames.offer("<<EOF>>");
                } catch (IOException closed) {
                    frames.offer("<<READER-CLOSED>>");
                }
            }, "d61-mf-child-reader-" + tag);
            reader.setDaemon(true);
            reader.start();
        }

        /** 诊断落盘位置（temp 目录由 user.dir 定位，与证据树同源）。 */
        private static java.io.File diagFile(String tag) {
            return java.nio.file.Path.of(System.getProperty("user.dir"), "..", "..",
                    "docs", "temp_docs", "D61", "mf-child-stderr-" + tag + ".txt")
                    .normalize().toFile();
        }

        private static ChildStdio spawn(String tag) throws IOException {
            return new ChildStdio(tag);
        }

        private void handshake() throws IOException {
            write(initFrame(0));
            drain(25000);
            write("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        }

        private void write(String line) throws IOException {
            stdin.write(line.getBytes(StandardCharsets.UTF_8));
            stdin.write('\n');
            stdin.flush();
        }

        private List<String> drain(long ms) {
            List<String> out = new ArrayList<>();
            long deadline = System.nanoTime() + ms * 1_000_000L;
            while (System.nanoTime() < deadline) {
                try {
                    String v = frames.poll(Math.max(1L,
                            (deadline - System.nanoTime()) / 1_000_000L), TimeUnit.MILLISECONDS);
                    if (v == null) {
                        break;
                    }
                    out.add(v);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return out;
        }

        private boolean isAlive() {
            return process.isAlive();
        }

        /** 收口：先关 stdin（生产语义），不自行退出则强杀——绝不留滞留子进程（S123/D231）。 */
        private void reap() {
            try {
                stdin.close();
            } catch (IOException ignored) {
                // 关闭失败不影响判据，交由强杀收口
            }
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
    }
}
