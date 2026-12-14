/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R01] 测试类 #3/11（§9.1，真子进程批）：需求①端到端——spawn→initialize→tools→call→close。
package com.zl.d61.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D60「Spring AI MCP Client 集成」（2026-12）。
 * 判据来源：任务书 §9.1-#3、DoD-2/3/4、C1/C2 开启态、D58 NOT RUN 承接（真子进程开启态）。
 *
 * <p><b>两 OS 进程硬证（DoD-2）</b>：r6/r7 用子进程 stderr 的 {@code pid=} 行与
 * {@link ProcessHandle} 交叉对账——P1 pid ≠ P2 pid、P2 随 close 退出。direct 调用
 * （同 JVM new server 直调）不会产生独立 pid，天然被本类证伪。</p>
 *
 * <p>子进程主类为测试态 {@link McpTestServerMain}（生产三参入口 device-tool 开启态按其
 * 铁律拒启——装配外移 D183；开启态端到端属 D58 遗留 NOT RUN，本代转正为 PASS 目标）。
 * 帧/握手语义与生产入口完全同链（同一 props/guard/start）。</p>
 */
class McpClientRoundTripTest {

    private static final List<String> CHILD_STDERR = new CopyOnWriteArrayList<>();
    private static McpLocalClient.Session session;
    private static long childPid = -1;

    @BeforeAll
    static void openChild() {
        session = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=true", "-Dd61.test.bind=user"),
                CHILD_STDERR::add,
                Duration.ofSeconds(12), Duration.ofSeconds(12), null,
                McpTestServerMain.class.getName());
        McpSchema.InitializeResult init = session.client().initialize();
        assertNotNull(init);
        childPid = extractChildPid();
    }

    @AfterAll
    static void closeChild() {
        if (session != null) {
            session.client().closeGracefully();
            session.transport().awaitForExit();
        }
    }

    /** 子进程 pid 取证：McpLocalServer 启动诊断行 "… pid=<n>"（stderr 信道，KP88/D206 定式）。 */
    private static long extractChildPid() {
        Pattern p = Pattern.compile("pid=(\\d+)");
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            for (String line : CHILD_STDERR) {
                Matcher m = p.matcher(line);
                if (m.find()) {
                    return Long.parseLong(m.group(1));
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return -1;
    }

    @Test
    @DisplayName("r3.1 握手协商值恒 2024-11-05（D151；禁『协商到最新』表述）")
    void protocolVersion() {
        assertEquals("2024-11-05",
                session.client().getCurrentInitializationResult().protocolVersion());
    }

    @Test
    @DisplayName("r3.2 serverInfo=d61-local-server:1.0.0（C2 INITIALIZED 冻结判据）")
    void serverInfoFrozen() {
        McpSchema.Implementation info = session.client().getServerInfo();
        assertEquals(McpLocalSpec.SERVER_NAME, info.name());
        assertEquals(McpLocalSpec.SERVER_VERSION, info.version());
    }

    /** C1 开启态白名单恰 2 支——集合尺（D203 禁断序）。 */
    @Test
    @DisplayName("r3.3 tools/list 恰 {one_line_runtime_status, get_device_status}（开启态 C1）")
    void toolSetWhitelist() {
        Set<String> names = session.client().listTools().tools().stream()
                .map(McpSchema.Tool::name).collect(Collectors.toSet());
        assertEquals(Set.of(McpLocalSpec.TOOL_NAME, McpLocalSpec.DIALOG_BRIDGE_TOOL_NAME), names);
    }

    /** 需求①端到端正向主干：真子进程内真治理链（bind=user 内存身份）→ SUCCESS。 */
    @Test
    @DisplayName("r3.4 tools/call get_device_status（P2 真链）→ SUCCESS 且载荷含 DEV-A1")
    void deviceCallEndToEnd() {
        McpSchema.CallToolResult r = session.client().callTool(
                new McpSchema.CallToolRequest(McpLocalSpec.DIALOG_BRIDGE_TOOL_NAME,
                        Map.of("deviceSerial", "DEV-A1")));
        assertFalse(Boolean.TRUE.equals(r.isError()));
        String text = ((McpSchema.TextContent) r.content().get(0)).text();
        assertTrue(text.contains("DEV-A1"), "真投影载荷: " + text);
        // D225 口径：成功载荷=serialize 设备字段族（无 resultCount 字段）；EMPTY 才含
        // "matched":false 双特征串。判据=特征串缺席（Bridge L172 子串尺的正向对账）。
        assertTrue(text.contains("\"deviceSerial\""), "成功字段族在场: " + text);
        assertFalse(text.contains("\"matched\":false"), "成功帧不得带 EMPTY 双特征串: " + text);
    }

    @Test
    @DisplayName("r3.5 describe 快照：INITIALIZED + protocol + serverInfo（G-5 可断行）")
    void describeSnapshot() {
        String snap = McpClientDiagnostics.describe(session.client());
        assertTrue(snap.startsWith("state=INITIALIZED"), snap);
        assertTrue(snap.contains("protocolVersion=2024-11-05"), snap);
        assertTrue(snap.contains("serverInfo=d61-local-server:1.0.0"), snap);
    }

    /** DoD-2 硬证一：P1/P2 是两个不同 OS 进程。 */
    @Test
    @DisplayName("r3.6 两 OS 进程：子 pid 存在、≠ 本 JVM pid（direct 调用即 FAIL 的反证尺）")
    void twoOsProcesses() {
        assertTrue(childPid > 0, "stderr 必须含 pid= 行（取证通道断言）: " + CHILD_STDERR);
        assertNotEquals(ProcessHandle.current().pid(), childPid);
        assertTrue(ProcessHandle.of(childPid).isPresent(), "P2 存活期句柄必须在场");
    }

    /** DoD-2 硬证二：spawned==exited 的单臂闭环（独立会话自关，不碰共享 session——方法序无关）。 */
    @Test
    @DisplayName("r3.7 closeGracefully true → awaitForExit 收口 → 子 pid 消失")
    void closeIsProcessLevelReal() {
        McpLocalClient.Session s5 = McpLocalClient.newSession(
                List.of("-Dd61.test.bind=user"), CHILD_STDERR::add,
                Duration.ofSeconds(12), Duration.ofSeconds(12), null,
                McpTestServerMain.class.getName());
        s5.client().initialize();
        long pid = extractChildPidLatest();
        assertTrue(pid > 0 && pid != ProcessHandle.current().pid());
        assertTrue(s5.client().closeGracefully(), "C4：客户端优雅关闭必须返回 true");
        s5.transport().awaitForExit();
        boolean gone = true;
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            gone = ProcessHandle.of(pid).isEmpty();
            if (gone) {
                break;
            }
            Thread.onSpinWait();
        }
        assertTrue(gone, "P2 必须真退出（spawned==exited 对账基础）");
    }

    /** 取 CHILD_STDERR 中最后一个 pid（新会话的进程行追加在尾部）。 */
    private static long extractChildPidLatest() {
        Pattern p = Pattern.compile("pid=(\\d+)");
        long last = -1;
        for (String line : CHILD_STDERR) {
            Matcher m = p.matcher(line);
            while (m.find()) {
                last = Long.parseLong(m.group(1));
            }
        }
        return last;
    }

    @Test
    @DisplayName("r3.8 只读基础工具经真管道仍可用（one_line_runtime_status）")
    void baseToolThroughRealPipe() {
        // r3.7 已关闭本会话；此用例对<b>新</b>会话跑（证明多轮 spawn 可控）。
        McpLocalClient.Session s2 = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=false"), CHILD_STDERR::add,
                Duration.ofSeconds(12), Duration.ofSeconds(12), null,
                McpTestServerMain.class.getName());
        try {
            s2.client().initialize();
            McpSchema.CallToolResult r = s2.client().callTool(
                    new McpSchema.CallToolRequest(McpLocalSpec.TOOL_NAME, Map.of("scope", "app")));
            assertNotNull(r.content());
            // 关闭态 tools 恰 1（C1 默认态经真子进程复验）。
            assertEquals(1, s2.client().listTools().tools().size());
        } finally {
            s2.client().closeGracefully();
            s2.transport().awaitForExit();
        }
    }

    /** D202 真线复证：未知工具在 SDK 注册表先挡——固定串、非 -32601、不随请求名变。 */
    @Test
    @DisplayName("r3.9 create_ticket_draft：McpError 固定串（H84 写类零进入的协议面实锤）")
    void writeToolNameBlocked() {
        McpLocalClient.Session s3 = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=true"), CHILD_STDERR::add,
                Duration.ofSeconds(12), Duration.ofSeconds(12), null,
                McpTestServerMain.class.getName());
        try {
            s3.client().initialize();
            io.modelcontextprotocol.spec.McpError err = assertThrows(
                    io.modelcontextprotocol.spec.McpError.class,
                    () -> s3.client().callTool(new McpSchema.CallToolRequest("create_ticket_draft",
                            Map.of("title", "x", "description", "y"))));
            assertEquals(McpLocalSpec.SDK_UNKNOWN_TOOL_MESSAGE,
                    err.getJsonRpcError().message(), "固定串不随请求名变（D150/D161）");
            assertEquals(-32602, err.getJsonRpcError().code());
        } finally {
            s3.client().closeGracefully();
            s3.transport().awaitForExit();
        }
    }

    /** D221 帧自洽尺：同会话两次 tools/list 名字集合逐值等（代帧字节对账的语义替代）。 */
    @Test
    @DisplayName("r3.10 列表自洽：两次 tools/list 集合恒等（替代对 D58 帧字节对账——D221）")
    void listSnapshotSelfConsistent() {
        McpLocalClient.Session s4 = McpLocalClient.newSession(
                List.of("-Dd61.mcp.device-tool.enabled=true"), CHILD_STDERR::add,
                Duration.ofSeconds(12), Duration.ofSeconds(12), null,
                McpTestServerMain.class.getName());
        try {
            s4.client().initialize();
            Set<String> first = s4.client().listTools().tools().stream()
                    .map(McpSchema.Tool::name).collect(Collectors.toSet());
            Set<String> second = s4.client().listTools().tools().stream()
                    .map(McpSchema.Tool::name).collect(Collectors.toSet());
            assertEquals(first, second);
            assertEquals(2, first.size());
        } finally {
            s4.client().closeGracefully();
            s4.transport().awaitForExit();
        }
    }

    /**
     * §10 L2 取证产物：client-negotiation.json（8 键）——全部取值自运行时
     * {@code getCurrentInitializationResult()} / {@code getServerInfo()} 实测对象与装配同源常量，
     * Jackson 序列化落盘后回读断言（禁手编 JSON；键序=任务书列序）。
     */
    @Test
    @DisplayName("r3.11 协商证据落盘：client-negotiation.json 8 键实测序列化")
    void negotiationEvidenceDump() throws Exception {
        var result = session.client().getCurrentInitializationResult();
        var argv = McpLocalClient.serverParameters(
                McpLocalClient.currentJavaExecutable(),
                System.getProperty("java.class.path"),
                List.of("-Dd61.mcp.device-tool.enabled=true", "-Dd61.test.bind=user"),
                McpTestServerMain.class.getName());
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        Object capabilities;
        try {
            capabilities = mapper.valueToTree(result.capabilities());
        } catch (RuntimeException re) {
            capabilities = String.valueOf(result.capabilities());
        }
        Map<String, Object> node = new java.util.LinkedHashMap<>();
        // §10.3 固定字段序：source/capturedAt/frame_sha256/protocolVersion/capabilities/
        // serverInfo ＋ 本代两键 clientInfo/capturedBy ＋ 取证增益两键 argv/transport。
        node.put("source", "com.zl.d61.mcp.McpClientRoundTripTest#negotiationEvidenceDump"
                + " jdk=" + System.getProperty("java.version")
                + " cwd=" + System.getProperty("user.dir")
                + " (client-side runtime capture; raw wire-frame bytes not retrievable via SDK"
                + " public API, frame_sha256 computed on Jackson canonical serialization of the"
                + " deserialized InitializeResult — declared in contract file)");
        node.put("capturedAt", java.time.Instant.now().toString());
        byte[] canon = mapper.writeValueAsBytes(result);
        node.put("frame_sha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(canon)));
        node.put("protocolVersion", result.protocolVersion());
        node.put("capabilities", capabilities);
        node.put("serverInfo", mapper.valueToTree(result.serverInfo()));
        node.put("clientInfo", Map.of("name", McpLocalSpec.CLIENT_NAME,
                "version", McpLocalSpec.CLIENT_VERSION));
        node.put("capturedBy", "McpSyncClient#getCurrentInitializationResult()");
        node.put("argv", java.util.stream.Stream
                .concat(java.util.stream.Stream.of(argv.getCommand()), argv.getArgs().stream())
                .toList());
        node.put("transport", "stdio");
        java.nio.file.Path out = java.nio.file.Path.of(System.getProperty("user.dir"),
                "..", "..", "docs", "evidence", "D61", "r01", "protocol", "client-negotiation.json");
        java.nio.file.Files.createDirectories(out.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(), node);
        var written = mapper.readTree(java.nio.file.Files.readString(out));
        assertEquals(result.protocolVersion(), written.get("protocolVersion").asText());
        assertEquals(McpLocalSpec.SERVER_NAME, written.get("serverInfo").get("name").asText());
        assertEquals(McpLocalSpec.CLIENT_NAME, written.get("clientInfo").get("name").asText());
        for (String key : List.of("source", "capturedAt", "frame_sha256", "protocolVersion",
                "capabilities", "serverInfo", "clientInfo", "capturedBy", "argv", "transport")) {
            assertTrue(written.has(key), "固定 8 键＋增益 2 键缺一：" + key);
        }
        assertEquals(64, written.get("frame_sha256").asText().length());
        assertTrue(written.get("argv").isArray() && written.get("argv").size() > 2);
    }
}
