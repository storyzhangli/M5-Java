// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.tool.ToolContextKeys;
import com.zl.d58.tool.ToolExecutionService;
import com.zl.d58.tool.ToolNames;
import com.zl.d58.tool.ToolOutcome;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L1 四类负向之 INVALID_ARGS(4001) 与 BACKEND_FAIL(5000)/TIMEOUT(5002) 臂（§9.3-A/D）。
 * 判据来源：DoD-5、§4.2、KP102/KP103、反例 15（把非法入参当 EMPTY）。
 *
 * <p>每支负向都必须给出"没进执行体/没升级协议异常"的可观测证据：
 * 数据访问 stub 的 {@code never()} 计数即 §9.3-A1 的计数桩可观测面
 * （真治理面 + stub 数据层，装配真实度声明见夹具类头）。</p>
 */
class DeviceToolNegativePathTest {

    private ToolExecutionService service;
    private com.zl.d58.history.ChatHistoryService history;

    private DeviceStatusMcpTool tool(boolean accessEnabled, String windowMessage) {
        var access = DeviceToolAssemblyFixture.access(accessEnabled);
        history = DeviceToolAssemblyFixture.history(windowMessage);
        service = DeviceToolAssemblyFixture.service(access, history);
        return new DeviceStatusMcpTool(McpJsonDefaults.getMapper(), service,
                DeviceToolAssemblyFixture.binding(DeviceToolAssemblyFixture.user(), access,
                        "s-fixture-1", DeviceToolAssemblyFixture.POSITIVE_MESSAGE));
    }

    private static String code(McpSchema.CallToolResult r) {
        String text = r.content().stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(t -> ((McpSchema.TextContent) t).text())
                .findFirst().orElse("");
        return text;
    }

    @Test
    @DisplayName("A1 缺字段：isError=true 且 code=4001（禁止误分档 EMPTY=false），且未进投影")
    void missingRequiredFieldIs4001NotEmpty() {
        DeviceStatusMcpTool t = tool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = t.handle(Map.of());
        assertEquals(Boolean.TRUE, r.isError(), "非法入参必须 isError=true（反例 15）");
        assertTrue(code(r).contains("\"code\":\"4001\""), "回包必须携带既有稳定码 4001: " + code(r));
        assertTrue(code(r).contains("\"error\":\"INVALID_ARGS\""));
        Mockito.verify(history, Mockito.never()).getContextWindow(Mockito.anyString());
    }

    @Test
    @DisplayName("A2 值过短（pattern 违反）：4001，禁被语义放行成 EMPTY")
    void tooShortSerialIs4001() {
        DeviceStatusMcpTool t = tool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = t.handle(Map.of("deviceSerial", "x"));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(code(r).contains("\"code\":\"4001\""));
    }

    @Test
    @DisplayName("A3 类型错误（数字入 deviceSerial）：4001")
    void wrongTypeIs4001() {
        DeviceStatusMcpTool t = tool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = t.handle(Map.of("deviceSerial", 123));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(code(r).contains("\"code\":\"4001\""));
    }

    @Test
    @DisplayName("A4 未知字段 foo：additionalProperties=false 拒绝，4001")
    void unknownFieldIs4001() {
        DeviceStatusMcpTool t = tool(true, DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = t.handle(Map.of("deviceSerial", "DEV-A1", "foo", "bar"));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(code(r).contains("\"code\":\"4001\""));
    }

    @Test
    @DisplayName("D1 服务端投影抛错：5000 BACKEND_FAIL isError=true 且不升级为协议异常")
    void serverSideFailureIs5000NotProtocolError() {
        DeviceStatusMcpTool t = tool(true, null); // history.getContextWindow 抛
        McpSchema.CallToolResult r = t.handle(Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(code(r).contains("\"code\":\"5000\""), "服务端异常必须映射 5000: " + code(r));
        assertTrue(code(r).contains("\"error\":\"BACKEND_FAIL\""));
    }

    @Test
    @DisplayName("D2 表外工具名：既有表外支回 BACKEND_FAIL/UNKNOWN（禁新写第二拒绝面）")
    void unregisteredNameKeepsUnknownBranch() {
        var access = DeviceToolAssemblyFixture.access(true);
        service = DeviceToolAssemblyFixture.service(access,
                DeviceToolAssemblyFixture.history(""));
        ToolExecutionService.ToolInvocationResult r = service.execute(
                "not_in_table", "{}",
                ToolExecutionService.controlledContext(DeviceToolAssemblyFixture.user(), null,
                        "d58-neg-d2", null, null, null),
                "d58-neg-d2", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertTrue(r.payloadJson().contains("UNKNOWN_OR_UNIMPLEMENTED_TOOL"),
                "表外名 payload 必须走既有 UNKNOWN 语义串: " + r.payloadJson());
        assertTrue(DeviceStatusMcpTool.isErrorFor(r.outcome()));
    }

    @Test
    @DisplayName("TIMEOUT 侧证：链路预算耗尽 → 5002 映射 isError=true（KP103 逐态之一）")
    void chainDeadlineExhaustedIsTimeout5002() {
        var access = DeviceToolAssemblyFixture.access(true);
        service = DeviceToolAssemblyFixture.service(access,
                DeviceToolAssemblyFixture.history(""));
        Map<String, Object> ctx = new HashMap<>(ToolExecutionService.controlledContext(
                DeviceToolAssemblyFixture.user(), null, "d58-neg-timeout", null, null, null));
        ctx.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, -1000L); // 语义=剩余量（TES:355 注释），非绝对时间戳
        ToolExecutionService.ToolInvocationResult r = service.execute(
                ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"DEV-A1\"}", ctx,
                "d58-neg-timeout", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertEquals("5002", r.errorCode());
        assertTrue(DeviceStatusMcpTool.isErrorFor(r.outcome()));
    }

    @Test
    @DisplayName("七值映射穷尽（D182 现态）：SUCCESS/EMPTY=false，其余五值=true")
    void sevenValueMappingTableIsExhaustive() {
        assertFalse(DeviceStatusMcpTool.isErrorFor(ToolOutcome.SUCCESS));
        assertFalse(DeviceStatusMcpTool.isErrorFor(ToolOutcome.EMPTY));
        assertTrue(DeviceStatusMcpTool.isErrorFor(ToolOutcome.DENIED));
        assertTrue(DeviceStatusMcpTool.isErrorFor(ToolOutcome.INVALID_ARGS));
        assertTrue(DeviceStatusMcpTool.isErrorFor(ToolOutcome.BACKEND_FAIL));
        assertTrue(DeviceStatusMcpTool.isErrorFor(ToolOutcome.TIMEOUT));
        assertTrue(DeviceStatusMcpTool.isErrorFor(ToolOutcome.DISABLED),
                "DISABLED=显式回断，属失败档（D182 七值现态，任务书六值记载以实测为准）");
        assertEquals(7, ToolOutcome.values().length,
                "枚举新增未入映射表时本断言与 isErrorFor 的无 default switch 双重拦截");
    }
}
