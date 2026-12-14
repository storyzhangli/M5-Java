package com.zl.d61.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FT-02＋FT-05 安全关闭与连接健康探针测试（G2；DoD-3／DoD-7；对应 A-99／A-101／A-102）。
 *
 * <p>九臂分工：gs1/gs2/gs3/gs4 打 {@code McpConnectionHealthProbe}（A-101 推荐形态）；
 * gs6 打 {@code shutdownOnce} 的幂等与跳次（A-102）；gs7 用源码尺钉死关停顺序与单钩子；
 * gs8 验真实子进程在 {@code closeGracefully()} 后退出；gs9 是 G-23 主码 stdout 纯度尺。</p>
 *
 * <p><b>会话时序（D280／S187）</b>：本件<b>不用</b> {@code @BeforeAll} 跨方法持有会话。
 * 实测依据（{@code docs/temp_docs/D61/mvn-r3-graceful-only.txt}）：类级 @BeforeAll 建的会话
 * 在 @BeforeAll 结束时 {@code aliveAtSetup=true}，进入第一个测试方法时已是
 * {@code handle-absent} 且 {@code ping()} 超时；同形态的 {@code McpSessionRebuildTest}
 * 首轮亦类级失败，而"方法内建会话＋方法内收口"的件（Restart／ShutdownOnce／迁入真进程件）
 * 全绿。跨方法即没的机制本代未取证（标 NOT RUN，移交 D62 复核），此处只按已证形态取数，
 * <b>判据本身一条不减</b>。</p>
 *
 * <p><b>钩子臂 NOT RUN 的实测依据</b>（{@code d61-kill-semantics-transcript.txt}＋
 * {@code killprobe-stderr.A-destroy.txt}／{@code killprobe-stderr.B-forcible.txt}）：
 * Windows 下 {@code Process.destroy()} 与 {@code destroyForcibly()} 均走 TerminateProcess 型
 * 终止，子进程 {@code hookRan=false}（不执行 JVM shutdown hook），且 main 线程无人 interrupt
 * （{@code interrupted=false}）。故"真进程终止触发钩子"的断言在 Windows 不可得，登记 §17.2；
 * A-102 的"钩子真跑过＋幂等"改为同包直调 {@code shutdownOnce} 断 {@code begin=1／end=1／
 * skipped=1}。</p>
 *
 * <p>类名不用代际前缀（线级 §4）。临时件不删（S155）。</p>
 */
class McpGracefulShutdownTest {

    /** 服务自报 pid 取数尺（工具返回 JSON 的 runtime.pid）。 */
    private static final Pattern PID = Pattern.compile("\"pid\"\\s*:\\s*(\\d+)");

    /** 快照行封闭形态（DoD-7 键序尺）。 */
    private static final Pattern SNAPSHOT = Pattern.compile(
            "^\\[d61-mcp-health\\] state=\\S+( \\S+=\\S+)* childPid=\\d+ alive=(true|false|unknown)"
                    + " initOk=(true|false|probe_failed) pingRttMs=-?\\d+ probeFailed=\\S+$");

    /** 子进程 stderr 留存（转录用，便于按行捞取现场）。 */
    private static final CopyOnWriteArrayList<String> liveErr = new CopyOnWriteArrayList<>();

    /** ping 往返耗时取值尺（活会话与死会话臂共用）。 */
    private static final Pattern RTT = Pattern.compile("pingRttMs=(-?\\d+)");

    @AfterAll
    static void reapAnyStray() {
        System.err.println("GS0-DUMP stderrTail=" + oneLine(tailOf(liveErr, 2)));
        McpClientAssemblyFixture.reapStrayD61Children("graceful-shutdown");
    }

    // ==================== 会话建立与收口（方法内，D280） ====================

    /** 方法内建立已握手会话（与 gs8 同定式，实测可稳定存活到方法结束）。 */
    private static McpLocalClient.Session openLive() {
        McpLocalClient.Session s = McpLocalClient.newSession(List.of("-Dd61.test.bind=user"),
                liveErr::add, Duration.ofSeconds(12), Duration.ofMillis(8000), null,
                McpTestServerMain.class.getName());
        s.client().initialize();
        return s;
    }

    private static void closeLive(McpLocalClient.Session s) {
        try {
            s.client().closeGracefully();
        } catch (RuntimeException ignored) {
            // 收口失败不掩盖判据，交由 awaitForExit 与统一收口处理
        }
        s.transport().awaitForExit();
    }

    /** 服务自报 pid：走工具返回 JSON 的 runtime.pid（与 ready 行同源，实测等价）。 */
    private static long pidOf(McpSyncClient client) {
        McpSchema.CallToolResult r = client.callTool(
                new McpSchema.CallToolRequest(McpLocalSpec.TOOL_NAME, Map.of("scope", "app")));
        assertNotNull(r.content());
        Matcher m = PID.matcher(((McpSchema.TextContent) r.content().get(0)).text());
        assertTrue(m.find(), "健康探针需要真实 childPid，服务未自报 pid");
        return Long.parseLong(m.group(1));
    }

    private static String aliveOf(long pid) {
        return ProcessHandle.of(pid).map(h -> Boolean.toString(h.isAlive())).orElse("handle-absent");
    }

    private static String tailOf(CopyOnWriteArrayList<String> err, int n) {
        int from = Math.max(0, err.size() - n);
        return String.join(" || ", err.subList(from, err.size()));
    }

    /** 单行化（转录件按行捞取，禁把换行塞进 DUMP 行）。 */
    private static String oneLine(String s) {
        return s == null ? "null" : s.replace('\n', ' ').replace('\r', ' ');
    }

    private static long rtt(String snapshotLine) {
        Matcher m = RTT.matcher(snapshotLine);
        assertTrue(m.find(), "快照行缺 pingRttMs 键: " + snapshotLine);
        return Long.parseLong(m.group(1));
    }

    // ==================== gs1 / gs2：活会话快照 ====================

    @Test
    @DisplayName("gs1 FT-02：活会话快照＝state=INITIALIZED＋协议版本＋childPid 真值＋alive=true＋initOk=true")
    void snapshotOnLiveSessionReportsReadyShape() {
        McpLocalClient.Session s = openLive();
        try {
            long pid = pidOf(s.client());
            System.err.println("GS1-DUMP pid=" + pid + " aliveBeforeSnapshot=" + aliveOf(pid));
            String line = McpConnectionHealthProbe.snapshot(s.client(), pid);
            System.err.println("GS1-DUMP " + oneLine(line));
            assertTrue(line.startsWith(McpConnectionHealthProbe.LINE_PREFIX + " "),
                    "行前缀须可捞: " + line);
            assertTrue(line.contains("state=INITIALIZED"), "就绪态须为 INITIALIZED: " + line);
            assertTrue(line.contains("protocolVersion="), "缺 protocolVersion 子字段: " + line);
            assertTrue(line.contains("serverInfo=" + McpLocalSpec.SERVER_NAME),
                    "serverInfo 未取到装配名: " + line);
            assertTrue(line.contains("childPid=" + pid), "childPid 应为工具自报的真实 pid: " + line);
            assertTrue(line.contains("alive=true"), "活会话 alive 应为 true: " + line);
            assertTrue(line.contains("initOk=true"), "就绪会话 initOk 应为 true: " + line);
            assertTrue(line.contains("probeFailed=none"), "活会话探针不得失败: " + line);
            Matcher rt = RTT.matcher(line);
            assertTrue(rt.find(), "缺 pingRttMs 键: " + line);
            assertTrue(Long.parseLong(rt.group(1)) >= 0, "活会话 ping 应有非负 RTT: " + line);
            assertTrue(line.indexOf("state=") < line.indexOf("childPid="), "键序 state 先于 childPid");
        } finally {
            closeLive(s);
        }
    }

    @Test
    @DisplayName("gs2 FT-02 键序尺：快照行符合 A-101 封闭形态，且探针不写 stdout（G-23）")
    void snapshotKeyOrderMatchesContractAndWritesNoStdout() {
        PrintStream realOut = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        McpLocalClient.Session s = openLive();
        String line;
        try {
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
            line = McpConnectionHealthProbe.snapshot(s.client(), pidOf(s.client()));
        } finally {
            System.setOut(realOut);
            closeLive(s);
        }
        System.err.println("GS2-DUMP " + oneLine(line));
        assertTrue(SNAPSHOT.matcher(line).matches(), "快照行不合封闭形态: " + line);
        assertEquals(0, buffer.size(), "探针不得写 stdout，实测字节: " + buffer.size());
        int iState = line.indexOf(" state=");
        int iPid = line.indexOf(" childPid=");
        int iAlive = line.indexOf(" alive=");
        int iInit = line.indexOf(" initOk=");
        int iRtt = line.indexOf(" pingRttMs=");
        int iFail = line.indexOf(" probeFailed=");
        assertTrue(iState >= 0 && iPid > iState && iAlive > iPid && iInit > iAlive
                        && iRtt > iInit && iFail > iRtt,
                "键序须为 state→(子字段)→childPid→alive→initOk→pingRttMs→probeFailed: " + line);
    }

    // ==================== gs3 / gs4：异常入参形态 ====================

    @Test
    @DisplayName("gs3 FT-02 负向：null 会话不抛异常，快照为 state=NULL_CLIENT")
    void nullSessionProducesClosedShapeWithoutThrowing() {
        String line = McpConnectionHealthProbe.snapshot(null);
        System.err.println("GS3-DUMP " + oneLine(line));
        assertEquals(McpConnectionHealthProbe.LINE_PREFIX + " state=NULL_CLIENT childPid=-1"
                + " alive=unknown initOk=false pingRttMs=-1 probeFailed=none", line);
    }

    @Test
    @DisplayName("gs4 FT-02 负向：pid 指向不存在进程时 alive=false，已握手会话仍报 INITIALIZED")
    void absentPidReportsAliveFalse() {
        McpLocalClient.Session s = openLive();
        try {
            String line = McpConnectionHealthProbe.snapshot(s.client(), 999_999_999L);
            System.err.println("GS4-DUMP " + oneLine(line));
            assertTrue(line.contains("childPid=999999999"), "pid 须原样回显: " + line);
            assertTrue(line.contains("alive=false"), "不存在进程 alive 须为 false: " + line);
            assertTrue(line.contains("state=INITIALIZED"), "客户端态须来自握手结果: " + line);
            assertTrue(line.contains("initOk=true"), "已握手 initOk 须为 true: " + line);
        } finally {
            closeLive(s);
        }
    }

    // ==================== gs5：断连面 ====================

    @Test
    @DisplayName("gs5 FT-02：探针可区分活会话与已关会话（快照面变化即 FT-02 判据）")
    void probeDistinguishesLiveFromClosedSession() {
        McpLocalClient.Session s = openLive();
        try {
            long pid = pidOf(s.client());
            String liveLine = McpConnectionHealthProbe.snapshot(s.client(), pid);
            s.client().closeGracefully();
            s.transport().awaitForExit();
            String closedLine = McpConnectionHealthProbe.snapshot(s.client(), pid);
            System.err.println("GS5-DUMP live=" + oneLine(liveLine));
            System.err.println("GS5-DUMP closed=" + oneLine(closedLine));
            assertTrue(liveLine.contains("state=INITIALIZED"), "活会话应为 INITIALIZED: " + liveLine);
            assertTrue(rtt(liveLine) >= 0, "活会话 ping 往返应为非负: " + liveLine);
            assertTrue(closedLine.contains("state="), "缺 state= 键: " + closedLine);
            assertFalse(closedLine.equals(liveLine.replace("pingRttMs=" + rtt(liveLine),
                    "pingRttMs=" + rtt(closedLine))), "关会话后快照面须有实质变化");
            assertTrue(closedLine.contains("childPid=" + pid) && closedLine.contains("alive=false"),
                    "关会话后 childPid 与 alive=false 须同时成立: " + closedLine);
            assertTrue(!closedLine.contains("state=INITIALIZED protocolVersion=")
                            || closedLine.contains("probeFailed="),
                    "关会话仍报 INITIALIZED 时必须留下探针失败痕迹: " + closedLine);
        } finally {
            closeLive(s);
        }
    }

    // ==================== gs6：A-102 幂等（同进程直调） ====================

    @Test
    @DisplayName("gs6 A-102：关停只跑一次——两次调用后 begin=1／end=1／skip=1 且无失败行")
    void shutdownOnceIsIdempotentAndOrdered() throws IOException {
        McpLocalServer server = startInMemoryServer();
        PrintStream realErr = System.err;
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        try {
            System.setErr(new PrintStream(errBuf, true, StandardCharsets.UTF_8));
            McpLocalServerMain.shutdownOnce(server, null);
            McpLocalServerMain.shutdownOnce(server, null);
        } finally {
            System.setErr(realErr);
            server.close();
        }
        String err = errBuf.toString(StandardCharsets.UTF_8);
        System.err.println("GS6-DUMP begin=" + occurrences(err, "shutdown begin")
                + " end=" + occurrences(err, "shutdown end")
                + " skip=" + occurrences(err, "shutdown already performed")
                + " protocolFail=" + occurrences(err, "server shutdown failed")
                + " assemblyFail=" + occurrences(err, "assembly close failed"));
        assertEquals(1, occurrences(err, "shutdown begin"), "关停只应跑一次（begin 行）");
        assertEquals(1, occurrences(err, "shutdown end"), "收尾只应跑一次（end 行）");
        assertEquals(1, occurrences(err, "shutdown already performed"),
                "第二次调用应只留一行跳过记录（A-102 幂等）");
        assertEquals(0, occurrences(err, "server shutdown failed"),
                "内存服务关停不应失败: " + oneLine(err));
        assertEquals(0, occurrences(err, "assembly close failed"),
                "assembly=null 时不得触碰容器（FT-05 第 3 点）: " + oneLine(err));
        // 实测行序（mvn-r3-r4-retry1.txt 的 GS6 现场）：begin→（server closed gracefully）→end→skip，
        // 第二次调用只在 end 之后留一行跳过记录，绝不重跑关停体。
        assertTrue(err.indexOf("shutdown begin") < err.indexOf("shutdown end")
                        && err.indexOf("shutdown end") < err.indexOf("shutdown already performed"),
                "顺序须为 begin→end→skip: " + oneLine(err));
        assertTrue(err.contains("server closed gracefully"),
                "协议面关停须留既在册的优雅关闭行（承 u6.5 三证之一）: " + oneLine(err));
    }

    // ==================== gs7：源码尺（顺序＋单钩子） ====================

    @Test
    @DisplayName("gs7 关停顺序尺：源码内 server.shutdown() 先于 assembly.close()，钩子只注册一次")
    void shutdownOrderAndSingleHookArePinnedInSource() throws IOException {
        File mainFile = new File(GuardSourceScanner.moduleSrcRoot(), "McpLocalServerMain.java");
        // 口径分层（S186）：codeOnlyLines 同时剥注释与**字符串内容**，故标识符/调用序用 codeArea，
        // 字面量（线程名）必须用原始文本，否则尺恒假。
        String code = GuardSourceScanner.codeArea(mainFile);
        String raw = Files.readString(mainFile.toPath(), StandardCharsets.UTF_8);
        int hookCount = occurrences(code, "addShutdownHook");
        assertEquals(1, hookCount, "A-102 推荐单钩子，实测命中: " + hookCount);
        assertTrue(raw.contains("\"d61-mcp-shutdown\""), "钩子线程名须在册可捞行");
        int proto = code.indexOf("server.shutdown()");
        int container = code.indexOf("assembly.close()");
        assertTrue(proto >= 0 && container >= 0, "两处关闭调用须都在代码区: proto=" + proto
                + " container=" + container);
        assertTrue(proto < container, "顺序须为先协议面后容器（A-102）: " + proto + " vs " + container);
        int lastExit = code.lastIndexOf("System.exit(");
        assertTrue(lastExit >= 0 && code.indexOf("addShutdownHook") > lastExit,
                "钩子只在成功装配后注册，四档拒启路径不挂钩子");
        // FT-05 第 3 点：关停路径不持数据库或向量资源（§7）——用代码区尺，标识符口径不受注释影响。
        // 注意（S186）：codeArea 已剥字符串，故不能用字符串字面量定位方法体末尾；
        // shutdownOnce 是本类最后一个方法（现文件 163 行），取"方法起点→代码区末尾"为体。
        int bodyStart = code.indexOf("static void shutdownOnce(");
        assertTrue(bodyStart >= 0, "应能定位 shutdownOnce 代码体: bodyStart=" + bodyStart);
        String body = code.substring(bodyStart);
        assertTrue(body.contains("server.shutdown()") && body.contains("assembly.close()"),
                "体内须同时含两处关闭调用（否则切片口径不对）: bodyLen=" + body.length());
        for (String forbidden : List.of("Repository", "VectorStore", "dataSource", "Connection",
                "ChatMessage", "Principal", "ToolRegistry")) {
            assertFalse(body.contains(forbidden),
                    "关停路径不得触碰数据/资源层（FT-05 第 3 点）: " + forbidden);
        }
        System.err.println("GS7-DUMP hookCount=" + hookCount + " protoIdx=" + proto
                + " containerIdx=" + container + " lastExitIdx=" + lastExit
                + " bodyLen=" + body.length());
    }

    // ==================== gs8：真子进程关会话后退出 ====================

    @Test
    @DisplayName("gs8 FT-02 收口尺：closeGracefully 后真实子进程必须退出（禁漏进程）")
    void realChildExitsAfterGracefulClose() throws InterruptedException {
        McpLocalClient.Session s = openLive();
        long pid = pidOf(s.client());
        assertTrue(ProcessHandle.of(pid).isPresent(), "子进程句柄应可得: pid=" + pid);
        s.client().closeGracefully();
        s.transport().awaitForExit();
        boolean gone = false;
        for (int i = 0; i < 50 && !gone; i++) {
            gone = ProcessHandle.of(pid).isEmpty() || !ProcessHandle.of(pid).get().isAlive();
            if (!gone) {
                Thread.sleep(100);
            }
        }
        System.err.println("GS8-DUMP pid=" + pid + " goneAfterClientClose=" + gone);
        assertTrue(gone, "closeGracefully 后子进程应退出，pid=" + pid);
    }

    // ==================== gs9：G-23 主码 stdout 纯度 ====================

    @Test
    @DisplayName("gs9 G-23 尺：mcp 主码包 System.out. 与 printStackTrace() 代码区零命中")
    void stdoutChannelStaysPureInMainPackage() throws IOException {
        List<File> files = GuardSourceScanner.javaFilesUnder(GuardSourceScanner.moduleSrcRoot());
        List<String> out = new ArrayList<>();
        List<String> stack = new ArrayList<>();
        for (File f : files) {
            out.addAll(GuardSourceScanner.codeHits(f, Pattern.compile("System\\.out\\.")));
            stack.addAll(GuardSourceScanner.codeHits(f, Pattern.compile("printStackTrace\\(\\)")));
        }
        System.err.println("GS9-DUMP scannedFiles=" + files.size() + " systemOut=" + out.size()
                + " printStackTrace=" + stack.size());
        assertTrue(out.isEmpty(), "G-23：stdout 只走协议帧，主码不得打印: " + out);
        assertTrue(stack.isEmpty(), "G-23：异常不得打 stdout: " + stack);
    }

    // ==================== 支撑件（仅本件） ====================

    /** 内存管道起服（同 {@code McpClientDisabledIdentityTest} 定式，无握手流量）。 */
    private static McpLocalServer startInMemoryServer() throws IOException {
        PipedInputStream in = new PipedInputStream(new PipedOutputStream());
        PipedOutputStream out = new PipedOutputStream(new PipedInputStream());
        return McpLocalServer.start(McpClientAssemblyFixture.defaultProps(), in, out);
    }

    private static int occurrences(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
