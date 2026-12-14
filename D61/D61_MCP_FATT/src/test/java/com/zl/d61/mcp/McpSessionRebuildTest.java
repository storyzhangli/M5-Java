package com.zl.d61.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FT-02 断连后重建（G2；DoD-3；§8.2 第 1 条"重建只新建会话与传输，不新建 Spring 容器"；
 * §7 FT-02；§11.4 调用时序）。
 *
 * <p>七臂分工：rb1 能否重建成功；rb2 旧 stderr 不混入新会话；rb3 重建次数可判（以
 * {@link D61RebuildEvidence} 落盘事件数为口径，同时满足 §10.1 协商件要求）；rb4 无残留
 * （前代 D163 用 {@code ProcessHandle.allProcesses()} 计全部 java 进程被环境抖动污染，
 * 本件改按"本臂会话自报 pid 逐个复查"）；rb5 新会话是真新子进程（pid 必须不同）；
 * rb6/rb7 重建后既有守卫仍生效——rb6 权限面（越权 DENIED 4030 保持）、rb7 信任边界
 * （arguments 内伪造身份仍被拒且零回显）。</p>
 *
 * <p><b>会话时序（D280／S187，同 {@code McpGracefulShutdownTest}）</b>：首轮本件用
 * {@code @BeforeAll} 跨方法持有基线会话，三个周期全部以
 * {@code RuntimeException: Client failed to initialize by explicit API call} 收场
 * （{@code mvn-r3-r4-new-tests.txt}）。归因不是周期太短——同批 {@code requestTimeout} 已由
 * 3 000 ms 提到 12 000 ms（S185）仍复现，且对照件 {@code McpGracefulShutdownTest} 取到
 * {@code @BeforeAll} 末 {@code aliveAtSetup=true}→首个测试方法 {@code handle-absent} 的现场行
 * （{@code mvn-r3-graceful-only.txt}）——而是"跨方法持有真子进程会话"在 surefire 下不稳定。
 * 本代把基线会话改为<b>臂内建立、臂内收口</b>，判据一条不减；跨方法即没的机制未取证，
 * 标 NOT RUN 移交 D62（S187）。</p>
 *
 * <p>类名不用代际前缀（线级 §4）。临时件不删（S155）。</p>
 */
class McpSessionRebuildTest {

    /** 与既有真进程件同档超时：冷启带（D176／D223）不得用贴边值。 */
    private static final class ArmScale {

        /** 单请求超时（12 000 ms，D223 定式；首轮取 3 000 ms 落入冷启带即 S185）。 */
        static final long REQUEST_MS = 12_000L;

        /** 握手等待上限。 */
        static final int INIT_MS = 15_000;

        private ArmScale() {
        }
    }

    /** 服务自报 pid 取数尺（工具返回 JSON 的 runtime.pid＝子进程 pid，D61PingProbe 实测等价）。 */
    private static final Pattern PID = Pattern.compile("\"pid\"\\s*:\\s*(\\d+)");

    /** 协商证据落盘路径（§10.1 必落件，rb3／rb4 计数尺口径）。 */
    private static final Path EVIDENCE = D61RebuildEvidence.PATH;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 子进程键位：bind=user 且必须同时开 device-tool，否则 {@code McpTestServerMain} 只注册探针工具，
     * {@code get_device_status} 会以 SDK 未知工具形态抛错（r3 retry1 实测：4 例
     * "Mcp Unknown tool: invalid_tool_name"，见 mvn-r3-r4-retry1.txt）。
     */
    private static final List<String> BIND_USER =
            List.of("-Dd61.mcp.device-tool.enabled=true", "-Dd61.test.bind=user");

    @AfterAll
    static void reapAnyStray() {
        McpClientAssemblyFixture.reapStrayD61Children("session-rebuild");
    }

    // ==================== 臂内会话原语（D280：臂内建立、臂内收口） ====================

    /** 建立并握手一条真子进程会话，同时落一条协商事件（kind=rebuild）。 */
    private static McpLocalClient.Session open(String arm, CopyOnWriteArrayList<String> err,
            List<String> props) throws IOException {
        long begin = System.currentTimeMillis();
        McpLocalClient.Session s = McpLocalClient.newSession(props, err::add,
                Duration.ofMillis(ArmScale.REQUEST_MS), Duration.ofMillis(ArmScale.INIT_MS),
                null, McpTestServerMain.class.getName());
        McpSchema.InitializeResult r = s.client().initialize();
        assertNotNull(r, arm + " initialize 应返回非 null 握手结果");
        long elapsedMs = System.currentTimeMillis() - begin;
        D61RebuildEvidence.record("rebuild", arm, s.client(), probePid(s), elapsedMs);
        return s;
    }

    private static void close(McpLocalClient.Session s) {
        try {
            s.client().closeGracefully();
        } catch (RuntimeException ignored) {
            // 收口异常不掩盖判据（断连臂本就可能撞上）
        }
        s.transport().awaitForExit();
    }

    /** 探针工具（{@code McpLocalSpec.TOOL_NAME}）往返一次，取服务自报 pid。 */
    private static long probePid(McpLocalClient.Session s) {
        McpSchema.CallToolResult r = s.client().callTool(
                new McpSchema.CallToolRequest(McpLocalSpec.TOOL_NAME, Map.of("scope", "app")));
        assertNotNull(r.content(), "探针工具无返回内容");
        Matcher m = PID.matcher(((McpSchema.TextContent) r.content().get(0)).text());
        assertTrue(m.find(), "服务未自报 pid，协商事件无从登记");
        return Long.parseLong(m.group(1));
    }

    /** 业务工具（{@code get_device_status}）往返，返回载荷文本。 */
    private static String deviceText(McpLocalClient.Session s, Map<String, Object> args) {
        McpSchema.CallToolResult r = s.client().callTool(
                new McpSchema.CallToolRequest(McpLocalSpec.DIALOG_BRIDGE_TOOL_NAME, args));
        assertNotNull(r.content(), "业务工具无返回内容");
        return ((McpSchema.TextContent) r.content().get(0)).text();
    }

    /** 臂内已落盘的协商事件数（"重建次数可判"的口径）。 */
    private static int markerCount() throws IOException {
        return D61RebuildEvidence.sessionCount();
    }

    // ==================== rb1 / rb2：能否重建 + 不混流 ====================

    @Test
    @DisplayName("rb1 FT-02：旧会话断开后新会话可建立并可完成业务工具往返")
    void rebuildAfterDisconnectYieldsUsableSession() throws IOException {
        CopyOnWriteArrayList<String> err1 = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s1 = open("rb1-first", err1, BIND_USER);
        long pid1 = probePid(s1);
        close(s1);
        McpClientAssemblyFixture.reapStrayD61Children("rb1-between");

        CopyOnWriteArrayList<String> err2 = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s2 = open("rb1-second", err2, BIND_USER);
        try {
            long pid2 = probePid(s2);
            String text = deviceText(s2, Map.of("deviceSerial", "DEV-A1"));
            System.err.println("RB1-DUMP pid1=" + pid1 + " pid2=" + pid2
                    + " hasDeviceSerial=" + text.contains("\"deviceSerial\"")
                    + " hasError=" + text.contains("\"error\"")
                    + " newErrLines=" + err2.size());
            assertTrue(text.contains("\"deviceSerial\""),
                    "重建后新会话的合法调用应返回设备字段: " + oneLine(text));
            assertFalse(text.contains("\"error\""),
                    "重建后合法调用不应带 error 键: " + oneLine(text));
            assertTrue(err2.size() >= 2, "新会话应有自己的 stderr 行（ready 等）: " + err2.size());
        } finally {
            close(s2);
        }
    }

    @Test
    @DisplayName("rb2 FT-02：新会话的 stderr 缓冲区不被旧会话残留行污染")
    void newSessionStdErrStartsFresh() throws IOException {
        CopyOnWriteArrayList<String> err1 = new CopyOnWriteArrayList<>();
        err1.add("OLD-SESSION-MARKER-d61");
        McpLocalClient.Session s1 = open("rb2-first", err1, BIND_USER);
        close(s1);

        CopyOnWriteArrayList<String> err2 = new CopyOnWriteArrayList<>();
        McpLocalClient.Session s2 = open("rb2-second", err2, BIND_USER);
        try {
            System.err.println("RB2-DUMP oldLines=" + err1.size() + " newLines=" + err2.size());
            assertFalse(err2.stream().anyMatch(l -> l.contains("OLD-SESSION-MARKER-d61")),
                    "旧会话标记行不得出现在新会话缓冲区");
            assertTrue(err2.stream().anyMatch(l -> l.contains("ready")),
                    "新会话应有自己的 ready 行: " + err2);
        } finally {
            close(s2);
        }
    }

    // ==================== rb3 / rb4：次数可判 + 无残留 ====================

    @Test
    @DisplayName("rb3 FT-02 计数尺：臂内两次会话＝两条协商事件，字段齐且协议版本在册")
    void rebuildCountIsDeterminablePerArm() throws IOException {
        int before = markerCount();
        McpLocalClient.Session s1 = open("rb3-first", new CopyOnWriteArrayList<>(),
                BIND_USER);
        long pid1 = probePid(s1);
        close(s1);
        McpLocalClient.Session s2 = open("rb3-second", new CopyOnWriteArrayList<>(),
                BIND_USER);
        long pid2 = probePid(s2);
        close(s2);
        int after = markerCount();
        System.err.println("RB3-DUMP countBefore=" + before + " countAfter=" + after
                + " delta=" + (after - before) + " pid1=" + pid1 + " pid2=" + pid2
                + " evidence=" + EVIDENCE);
        assertEquals(2, after - before, "臂内两次会话应各落一条事件，实测增量: " + (after - before));
        assertNotEquals(pid1, pid2, "两轮应为不同子进程");
        JsonNode root = MAPPER.readTree(Files.readString(EVIDENCE, StandardCharsets.UTF_8));
        JsonNode sessions = root.get("sessions");
        assertNotNull(sessions, "协商件缺 sessions 数组");
        JsonNode last = sessions.get(sessions.size() - 1);
        assertEquals("2024-11-05", last.get("protocolVersion").asText(), "缺实测协议版本");
        assertEquals(McpLocalSpec.SERVER_NAME, last.get("serverInfo").get("name").asText(),
                "缺 serverInfo 名");
        assertTrue(last.get("initializeElapsedMs").asLong() > 0, "缺握手耗时（须为实测正值）");
        assertTrue(last.get("childPid").asLong() > 0, "缺子进程 pid");
    }

    @Test
    @DisplayName("rb4 FT-02 残留尺：连续四轮重建后本臂各 pid 全部退出（不用全局进程计数，D163）")
    void repeatedRebuildLeavesNoStrayChild() throws InterruptedException, IOException {
        List<Long> pids = new ArrayList<>();
        int markerBefore = markerCount();
        for (int i = 0; i < 4; i++) {
            McpLocalClient.Session s = open("rb4-" + i, new CopyOnWriteArrayList<>(),
                    BIND_USER);
            pids.add(probePid(s));
            close(s);
        }
        int markerAfter = markerCount();
        for (long pid : pids) {
            long deadline = System.currentTimeMillis() + 4000L;
            boolean gone = false;
            while (System.currentTimeMillis() < deadline && !gone) {
                gone = ProcessHandle.of(pid).isEmpty() || !ProcessHandle.of(pid).get().isAlive();
                if (!gone) {
                    Thread.sleep(100L);
                }
            }
            assertTrue(gone, "重建轮次后子进程应已退出: pid=" + pid);
        }
        System.err.println("RB4-DUMP pids=" + pids + " markerDelta=" + (markerAfter - markerBefore));
        assertEquals(4, markerAfter - markerBefore, "四轮重建应落四条协商事件");
        assertEquals(4L, pids.stream().distinct().count(), "四轮应为四个不同子进程");
    }

    @Test
    @DisplayName("rb5 FT-02 新进程尺：重建后子进程 pid 必须与前一会话不同")
    void rebuildSpawnsDistinctChildProcess() throws IOException {
        McpLocalClient.Session s1 = open("rb5-first", new CopyOnWriteArrayList<>(),
                BIND_USER);
        long pid1 = probePid(s1);
        close(s1);
        McpLocalClient.Session s2 = open("rb5-second", new CopyOnWriteArrayList<>(),
                BIND_USER);
        try {
            long pid2 = probePid(s2);
            System.err.println("RB5-DUMP pid1=" + pid1 + " pid2=" + pid2);
            assertNotEquals(pid1, pid2, "重建必须是真新子进程（pid 相同＝复用旧进程，不算重建）");
            assertTrue(pid1 > 0 && pid2 > 0, "两代会话都应报出有效 pid");
        } finally {
            close(s2);
        }
    }

    // ==================== rb6 / rb7：重建后守卫仍在（FT-02 第 4 点） ====================

    @Test
    @DisplayName("rb6 FT-02 守卫尺：重建后越权仍 DENIED 4030——不因换会话放行")
    void permissionGuardHoldsAfterRebuild() throws IOException {
        CopyOnWriteArrayList<String> err = new CopyOnWriteArrayList<>();
        McpLocalClient.Session base = open("rb6-base", err, BIND_USER);
        String before = deviceText(base,
                Map.of("deviceSerial", McpClientAssemblyFixture.OUT_OF_SCOPE_SERIAL));
        close(base);
        McpClientAssemblyFixture.reapStrayD61Children("rb6-between");
        assertTrue(before.contains("\"error\"") && before.contains("4030"),
                "基线越权即应被拒（D168 定式）: " + oneLine(before));

        McpLocalClient.Session fresh = open("rb6-fresh", err, BIND_USER);
        try {
            String after = deviceText(fresh,
                    Map.of("deviceSerial", McpClientAssemblyFixture.OUT_OF_SCOPE_SERIAL));
            JsonNode node = MAPPER.readTree(after);
            System.err.println("RB6-DUMP afterOutcome=" + node.path("error").asText("NONE")
                    + " afterCode=" + node.path("code").asText("NONE"));
            assertTrue(after.contains("\"error\""), "重建后会话不得绕过权限守卫: " + oneLine(after));
            assertTrue(after.contains("4030"), "重建后越权仍应是 deny-code 4030（C16 禁新码）: "
                    + oneLine(after));
        } finally {
            close(fresh);
        }
    }

    @Test
    @DisplayName("rb7 FT-02 信任边界尺：重建后 arguments 内伪造身份仍被拒且零回显")
    void forgedIdentityStillRejectedAfterRebuild() throws IOException {
        final String forged = "forged-d61-rb7";
        Map<String, Object> args = Map.of(
                "deviceSerial", "DEV-A1",
                "principal", Map.of("userId", forged));
        CopyOnWriteArrayList<String> err = new CopyOnWriteArrayList<>();
        McpLocalClient.Session base = open("rb7-base", err, BIND_USER);
        String before = deviceText(base, args);
        close(base);
        McpClientAssemblyFixture.reapStrayD61Children("rb7-between");
        assertTrue(before.contains("\"error\""), "基线伪造身份即应被拒（封闭 schema）: "
                + oneLine(before));

        McpLocalClient.Session fresh = open("rb7-fresh", err, BIND_USER);
        try {
            String after = deviceText(fresh, args);
            System.err.println("RB7-DUMP afterHasError=" + after.contains("\"error\"")
                    + " afterHasForgedValue=" + after.contains(forged));
            assertTrue(after.contains("\"error\""), "重建后封闭 schema 尺不得放宽: " + oneLine(after));
            assertFalse(after.contains(forged), "伪造身份值不得回显（零回显尺，承 p6）: " + oneLine(after));
        } finally {
            close(fresh);
        }
    }

    // ==================== 支撑 ====================

    private static String oneLine(String s) {
        return s == null ? "null" : s.replace('\n', ' ').replace('\r', ' ');
    }
}
