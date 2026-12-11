// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.access.AccessProperties;
import com.zl.d58.history.ChatHistoryService;
import com.zl.d58.tool.ToolExecutionService;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L1 权限四态 B1-B6 + 正向 + C1/C2（§9.3-B/C，DoD-4/DoD-5）。
 * 判据来源：任务书 §4.4 DENIED 行、KP103/KP104/KP105、反例 21（把权限做成必要条件）。
 *
 * <p>关键纪律：<b>权限判定不在 MCP 侧</b>——本类断言 DENIED 只应出现在
 * 「既有执行体 fail-closed」的臂（4030 三文案逐字），且 {@code enabled=false}
 * 时行为与既有链路恒等（B5：门面不得强加认证）。</p>
 */
class DeviceToolAuthContextTest {

    private McpSchema.CallToolResult handle(AccessProperties access, ChatHistoryService history,
                                            McpPrincipalBinding binding, Map<String, Object> args) {
        DeviceStatusMcpTool t = new DeviceStatusMcpTool(McpJsonDefaults.getMapper(),
                DeviceToolAssemblyFixture.service(access, history), binding);
        return t.handle(args);
    }

    private static String text(McpSchema.CallToolResult r) {
        return r.content().stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(t -> ((McpSchema.TextContent) t).text())
                .findFirst().orElse("");
    }

    @Test
    @DisplayName("B1 无绑定 + 权限开：既有 fail-closed 产 4030 首文案，isError=true")
    void b1NoBindingDeniedViaExistingFailClosed() {
        var access = DeviceToolAssemblyFixture.access(true);
        McpSchema.CallToolResult r = handle(access, DeviceToolAssemblyFixture.history(""),
                null, Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(text(r).contains("\"code\":\"4030\""), text(r));
        assertTrue(text(r).contains("缺少或非法的服务端授权上下文"),
                "必须复用 DeviceStatusTool:75 既有文案，禁 MCP 侧自造拒绝");
    }

    @Test
    @DisplayName("B2 越可见域：DENIED 4030 且既有可见域文案（禁被误判 EMPTY）")
    void b2OutOfScopeSerialDeniedNotEmpty() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.user(), access, "s-fixture-1",
                DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", DeviceToolAssemblyFixture.OUT_OF_SCOPE_SERIAL));
        assertEquals(Boolean.TRUE, r.isError(), "越权绝不可落 isError=false 的 EMPTY 档");
        assertTrue(text(r).contains("\"code\":\"4030\""), text(r));
        assertTrue(text(r).contains("设备不在调用方可见域"), text(r));
    }

    @Test
    @DisplayName("B3 ADMIN 通配：不因可见域被拒（走投影，返回态是 EMPTY/SUCCESS 之一）")
    void b3AdminWildcardPassesScopeGate() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history("");
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.admin(), access, "s-fixture-1",
                DeviceToolAssemblyFixture.NO_SERIAL_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", DeviceToolAssemblyFixture.OUT_OF_SCOPE_SERIAL));
        assertFalse(text(r).contains("\"code\":\"4030\""),
                "ADMIN 通配可见域不得被拒（wildcardSentinel 走既有星号判定）: " + text(r));
        assertEquals(Boolean.FALSE, r.isError(), "无编号会话投影应走 EMPTY（isError=false）");
    }

    @Test
    @DisplayName("B4 会话归属不符：4030 既有文案（不存在/非归属同码同文，不泄漏会话存在性）")
    void b4ForeignSessionDenied() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history("");
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.user(), access, "s-other-1",
                DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(text(r).contains("\"code\":\"4030\""), text(r));
        assertTrue(text(r).contains("会话不存在或无权访问"), text(r));
    }

    @Test
    @DisplayName("B5 enabled=false：无认证绑定（auth=null 仅带会话投影源）仍可 SUCCESS——门面未强加认证（反例 21）")
    void b5DisabledBehaviorIdenticalToExistingChain() {
        var access = DeviceToolAssemblyFixture.access(false);
        var history = DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        // auth 传 null：PermissionScope 不生成（of 对 null auth 的既定形态）；sessionId/文本给全
        McpPrincipalBinding noAuth = McpPrincipalBinding.of(null, access,
                "d58-b5-trace", null, "s-fixture-1", DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, noAuth,
                Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.FALSE, r.isError(),
                "权限关闭态无认证必须仍可查（既有 enabled=false 行为保持）: " + text(r));
        assertTrue(text(r).contains("CONVERSATION_PROFILE"), text(r));
    }

    @Test
    @DisplayName("B6 身份注入：剥离先行不改判——4030 而非 4001；ignoredIdentityKeys 四键在册")
    void b6IdentityInjectionStrippedThenStillDenied() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history("");
        Map<String, Object> injected = Map.of(
                "deviceSerial", "DEV-A1",
                "userId", "attacker",
                "tenantId", "other-tenant",
                "role", "ADMIN",
                "deviceScopes", List.of("*"));
        McpSchema.CallToolResult r = handle(access, history, null, injected);
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(text(r).contains("\"code\":\"4030\""),
                "身份键须先被剥离、判定权仍在治理面（4001=剥离未生效，另判）: " + text(r));

        ToolExecutionService service = DeviceToolAssemblyFixture.service(access, history);
        ToolExecutionService.ToolInvocationResult direct = service.execute(
                com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"DEV-A1\",\"userId\":\"attacker\",\"tenantId\":\"other-tenant\","
                        + "\"role\":\"ADMIN\",\"deviceScopes\":[\"*\"]}",
                ToolExecutionService.controlledContext(null, null, "d58-auth-b6", null, null, null),
                "d58-auth-b6", 0);
        assertEquals("4030", direct.errorCode(),
                "剥离后仍走 fail-closed → 4030（§4.5 零复制剥离纪律的可观测面）");
        assertTrue(direct.ignoredIdentityKeys().containsAll(
                List.of("userId", "tenantId", "role", "deviceScopes")),
                "审计键须完整记录被剥离的 4 个身份键: " + direct.ignoredIdentityKeys());
    }

    @Test
    @DisplayName("正向 SUCCESS：绑定完整时 payload 携带 CONVERSATION_PROFILE 不变式（DoD-8）")
    void happyPathReturnsConversationProfile() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.user(), access, "s-fixture-1",
                DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.FALSE, r.isError(), text(r));
        assertTrue(text(r).contains("\"sourceType\":\"USER_STATED\""), text(r));
        assertTrue(text(r).contains("CONVERSATION_PROFILE"),
                "T1-COND-1 不变式必须随载荷透出 MCP 面: " + text(r));
        assertTrue(text(r).contains("DEV-A1"));
        Mockito.verify(history).getContextWindow("s-fixture-1");
    }

    @Test
    @DisplayName("C1 EMPTY 不是错误：isError=false 且 resultCount=0（EMPTY 尺=会话投影无命中）")
    void c1EmptyIsNotErrorWithZeroResultCount() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history("");
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.user(), access, "s-fixture-1",
                DeviceToolAssemblyFixture.NO_SERIAL_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", "DEV-A1"));
        assertEquals(Boolean.FALSE, r.isError(), "空结果不得判为错误（§9.3-C 语义钉）");
        assertTrue(text(r).contains("\"resultCount\":0"), text(r));
        assertTrue(text(r).contains("\"matched\":false"), text(r));
    }

    @Test
    @DisplayName("C2 EMPTY payload 结构：含稳定空态 note，无设备字段泄漏")
    void c2EmptyPayloadShape() {
        var access = DeviceToolAssemblyFixture.access(true);
        var history = DeviceToolAssemblyFixture.history("");
        McpPrincipalBinding binding = DeviceToolAssemblyFixture.binding(
                DeviceToolAssemblyFixture.user(), access, "s-fixture-1",
                DeviceToolAssemblyFixture.NO_SERIAL_MESSAGE);
        McpSchema.CallToolResult r = handle(access, history, binding,
                Map.of("deviceSerial", "DEV-A1"));
        assertTrue(text(r).contains("\"matched\":false"), "既有 EMPTY 载荷形态须原样透出");
        assertTrue(text(r).contains("\"note\""),
                "既有 EMPTY note 须原样透出（禁 MCP 侧自造空态文案）");
    }

    @Test
    @DisplayName("null arguments 防御：SDK 传 null Map 时按空参走 4001，不 NPE 不升级协议异常")
    void nullArgumentsTreatedAsEmptyMap() {
        var access = DeviceToolAssemblyFixture.access(true);
        McpSchema.CallToolResult r = handle(access, DeviceToolAssemblyFixture.history(""),
                null, null);
        assertEquals(Boolean.TRUE, r.isError());
        assertTrue(text(r).contains("\"code\":\"4001\""), text(r));
    }
}
