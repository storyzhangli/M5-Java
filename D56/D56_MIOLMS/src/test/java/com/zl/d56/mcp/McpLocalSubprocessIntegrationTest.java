package com.zl.d56.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §2 需求① DoD-1/DoD-2、§9.1 L2、§9.2 T-A..T-D、§8.5；KP87/KP88/KP89/KP90。
 * 偏差册：见 docs\evidence\D56\r01\iteration_records\ 状态件 §9。
 * 分层：§9.1 <b>L2 集成</b>——真实 {@code java} 子进程，两个 OS 进程。
 *
 * <p><b>本类是 DoD-1 的执行体</b>。任务书明令"单 JVM direct 调用即判 FAIL"，
 * 所以这里没有任何本地 new Server：父进程只持有 Client，Server 跑在另一个 JVM 里，
 * 二者之间只有 stdin/stdout 管道。跨进程这件事本身就是要证的结论，不能用函数调用冒充。</p>
 *
 * <p><b>双 PID 的取法</b>（KP90）：子进程 PID 来自工具返回值
 * {@code runtime.pid}——它由子进程自己的 {@code ProcessHandle.current()} 产生，
 * 父进程无法伪造。父 PID 在测试进程取。两值不等即证明确有第二个 OS 进程参与，
 * 而不是"看起来跨进程"。</p>
 */
@TestMethodOrder(MethodOrderer.DisplayName.class)
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class McpLocalSubprocessIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static McpSyncClient client;
    private static McpSchema.InitializeResult initResult;
    private static final List<String> CHILD_STDERR = new CopyOnWriteArrayList<>();
    /** 子进程 PID，从工具返回值里取（见类注释）。 */
    private static final AtomicLong CHILD_PID = new AtomicLong(-1L);

    @BeforeAll
    static void startRealSubprocess() throws Exception {
        // D57-R02/A-61（D172 修）：起本轮前先清上轮孤儿（mvn 中断轮次的残留在此收口，
        // 正常轮次扫描即零命中，行为恒等）。
        McpLocalClient.reclaimStrays(java.time.Duration.ofSeconds(1));
        client = McpLocalClient.launch(List.of(), CHILD_STDERR::add);
        initResult = client.initialize();
    }

    @AfterAll
    static void stopSubprocess() throws Exception {
        if (client != null) {
            client.closeGracefully();
        }
        // D57-R02/A-61：兜底扫残留——@AfterAll 只覆盖"本类跑完"的路径；宽限 3s 后强杀。
        McpLocalClient.reclaimStrays(java.time.Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("DoD-1a 跨进程握手成立且协商版本为实测值（非 LATEST 值，D151）")
    void handshakeAcrossProcesses() {
        assertNotNull(initResult.protocolVersion(), "握手必须回协议版本");
        // D151 实测：Stdio + Sync 单会话协商到 2024-11-05，而 jar 内 LATEST_PROTOCOL_VERSION=2025-11-25。
        // 文档与断言都必须写"协商值"，把 LATEST 当运行时事实即违 §13 反例第 4 条。
        assertEquals("2024-11-05", initResult.protocolVersion(),
                "协商协议版本实测值；若上游 SDK 改动使本值变化，须重测并同步文档，不得反向放宽断言");
        assertEquals("2.0", McpSchema.JSONRPC_VERSION, "JSONRPC 版本常量");
        // LATEST 是 jar 内常量，与协商值不同源——两者并列断言，正是 D151 的证据形态。
        assertEquals("2025-11-25", McpSchema.LATEST_PROTOCOL_VERSION);
        assertNotEquals(McpSchema.LATEST_PROTOCOL_VERSION, initResult.protocolVersion(),
                "D151：协商值 ≠ LATEST 值");

        assertEquals("d56-local-server", initResult.serverInfo().name());
        assertEquals("1.0.0", initResult.serverInfo().version());
        assertNotNull(initResult.capabilities().tools(), "只声明 tools 能力");
        assertTrue(client.isInitialized());
    }

    @Test
    @DisplayName("DoD-1b T-A 跨进程 tools/list：恰一工具、名逐字、描述非空")
    void toolDiscoveryAcrossProcess() {
        McpSchema.ListToolsResult tools = client.listTools();
        assertEquals(1, tools.tools().size(), "§4 冻结：本代有且仅有一个工具");
        McpSchema.Tool tool = tools.tools().get(0);
        assertEquals("one_line_runtime_status", tool.name());
        assertFalse(tool.description().isBlank(), "T-A 必断 description 非空");
        // §9.2 反例禁令：禁断 inputSchema 的 record 内部字段布局（SDK 版本敏感）。
        // 这里只断"确实带了 inputSchema"这一层，不深挖其内部结构。
        assertNotNull(tool.inputSchema(), "inputSchema 应随工具下发");
    }

    @Test
    @DisplayName("DoD-1c T-B 跨进程 tools/call 正常返回，且双 PID 证明确有两进程")
    void toolCallAcrossProcessShowsTwoPids() throws Exception {
        McpSchema.CallToolResult result = client.callTool(
                new McpSchema.CallToolRequest("one_line_runtime_status", java.util.Map.of("scope", "app")));

        assertEquals(Boolean.FALSE, result.isError(), "T-B 必断 isError=false");
        McpSchema.TextContent text = assertInstanceOf(McpSchema.TextContent.class,
                result.content().get(0), "T-B 必断 content[0] 为 TextContent");
        JsonNode payload = JSON.readTree(text.text());
        assertEquals("one_line_runtime_status", payload.path("tool").asText());
        assertEquals("stdio", payload.path("transport").asText());

        long childPid = payload.path("runtime").path("pid").asLong();
        long parentPid = ProcessHandle.current().pid();
        assertTrue(childPid > 0, "子进程应报出自己的 pid");
        CHILD_PID.set(childPid);
        // KP90 核心：两个不同 OS 进程。同进程内 direct 调用会让这两个值相等，从而在此暴露。
        assertNotEquals(parentPid, childPid,
                "父/子 PID 必须不同，否则说明没有真起子进程（违 DoD-1）");

        // 中文字段经管道传输后不得乱码（编码硬令的验收面）。
        assertTrue(payload.toString().contains("one_line_runtime_status"));
        assertFalse(text.text().contains("Ã"), "疑似编码错乱的替换符，说明未带 -Dfile.encoding=UTF-8");

        // 双 PID 留痕：打印在<b>测试进程</b> stdout（由 surefire 捕获落 report 文件），
        // 与子进程的协议信道无关，不触 §8.5 对 main 侧的 System.out 禁令。
        System.out.println("[d56-transcript] parentPid=" + parentPid + " childPid=" + childPid
                + " twoDistinctOsProcesses=" + (parentPid != childPid)
                + " protocolVersion=" + initResult.protocolVersion()
                + " serverInfo=" + initResult.serverInfo().name() + "@" + initResult.serverInfo().version()
                + " isError=" + result.isError());
        System.out.println("[d56-transcript] tools/call(one_line_runtime_status,{\"scope\":\"app\"}) -> "
                + text.text());
    }

    @Test
    @DisplayName("T-C 未知工具：跨进程抛 McpError，且消息恒为固定串（D150）")
    void unknownToolThrowsAcrossProcess() {
        // §9.2 硬方向：未知工具是协议层失败 → 必须 assertThrows；写 isError==true 必红。
        McpError error = assertThrows(McpError.class,
                () -> client.callTool(new McpSchema.CallToolRequest("no_such_tool_xyz",
                        java.util.Map.of("scope", "app"))),
                "未知工具应抛 McpError（协议层失败）");

        String message = String.valueOf(error.getMessage());
        // D150：消息恒为硬编码串，<b>不回填</b>请求的工具名。故禁断"消息含请求名"（§9.2 禁令）。
        assertEquals("Unknown tool: invalid_tool_name", message,
                "实测 SDK 话术为固定串；若按请求名断言必红");
        assertFalse(message.contains("no_such_tool_xyz"),
                "D150 可观测性缺陷：异常消息不回填请求的工具名");
        assertNotNull(error.getJsonRpcError(), "应带 JSON-RPC error 结构");
        // 实测纠偏（登记 D161）：任务书 §8.4 表格把"未知工具"归入 METHOD_NOT_FOUND 族，
        // 但真链路取到的 code 是 -32602，即 INVALID_PARAMS（-32601 才是 METHOD_NOT_FOUND）。
        // 按项目规则"文件声明与实测冲突时以实测为准"，此处钉实测值，并保留反向钉子。
        assertEquals(McpSchema.ErrorCodes.INVALID_PARAMS, error.getJsonRpcError().code(),
                "实测：未知工具映射到 JSON-RPC INVALID_PARAMS(-32602)，非 METHOD_NOT_FOUND(-32601)");
        assertEquals(-32602, error.getJsonRpcError().code(), "错误码字面值须与 javap 实测的 INVALID_PARAMS 全等");
        assertNotEquals(McpSchema.ErrorCodes.METHOD_NOT_FOUND, error.getJsonRpcError().code(),
                "本代留痕：不得把实测的 INVALID_PARAMS 洗成 METHOD_NOT_FOUND");
    }

    @Test
    @DisplayName("T-D 非法参数：跨进程正常返回且 isError=true（不抛，D149 由服务端自校验兜住）")
    void illegalArgumentsReturnIsErrorAcrossProcess() {
        // §9.2 硬方向：非法参数是业务层失败 → 断 isError=true；写 assertThrows 必红。
        McpSchema.CallToolResult typeError = client.callTool(new McpSchema.CallToolRequest(
                "one_line_runtime_status", java.util.Map.of("scope", "app", "verbose", "not-a-boolean")));
        assertEquals(Boolean.TRUE, typeError.isError(), "非法参数应 isError=true 而非抛异常");

        McpSchema.CallToolResult missing = client.callTool(new McpSchema.CallToolRequest(
                "one_line_runtime_status", java.util.Map.of("verbose", true)));
        assertEquals(Boolean.TRUE, missing.isError(), "缺 required 应 isError=true");

        McpSchema.CallToolResult unknownField = client.callTool(new McpSchema.CallToolRequest(
                "one_line_runtime_status", java.util.Map.of("scope", "app", "foo", 1)));
        assertEquals(Boolean.TRUE, unknownField.isError(), "未知字段应 isError=true");

        McpSchema.CallToolResult badEnum = client.callTool(new McpSchema.CallToolRequest(
                "one_line_runtime_status", java.util.Map.of("scope", "all")));
        assertEquals(Boolean.TRUE, badEnum.isError(), "枚举越界应 isError=true");

        for (McpSchema.CallToolResult r : List.of(typeError, missing, unknownField, badEnum)) {
            String t = ((McpSchema.TextContent) r.content().get(0)).text();
            JsonNode node;
            try {
                node = JSON.readTree(t);
            } catch (Exception e) {
                throw new AssertionError("detail 应为 JSON: " + t, e);
            }
            assertEquals("invalid-arguments", node.path("error").asText());
            assertTrue(node.path("detail").size() > 0, "detail 必须指明违规项");
        }
    }

    @Test
    @DisplayName("KP88 子进程诊断确实走 stderr，stdout 未被污染（否则握手根本不可能成功）")
    void serverDiagnosticsGoToStderrOnly() {
        assertFalse(CHILD_STDERR.isEmpty(),
                "Server 侧有诊断输出，应全部落在 stderr；此处收集为空说明取证通路本身有问题");
        boolean sawStartup = CHILD_STDERR.stream().anyMatch(l -> l.contains("[d56-mcp] server started"));
        assertTrue(sawStartup, "应收集到启动诊断行，实际: " + CHILD_STDERR);
        // 信道纯净性的反向证明：stdout 若被 println 污染，上面的 initialize/listTools/callTool
        // 会因 JSON-RPC 帧解析失败而直接抛错——本类前四个用例能过，本身即 stdout 纯净的证据。
        assertTrue(CHILD_STDERR.stream().noneMatch(l -> l.trim().startsWith("{\"jsonrpc\"")),
                "stderr 不应混入协议帧（协议帧只该在 stdout）");
    }

    private static void assertNotNull(Object o, String msg) {
        org.junit.jupiter.api.Assertions.assertNotNull(o, msg);
    }
}
