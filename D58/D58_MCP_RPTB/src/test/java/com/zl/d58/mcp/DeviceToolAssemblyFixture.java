// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.access.AccessProperties;
import com.zl.d58.access.AuthContext;
import com.zl.d58.access.AuthRole;
import com.zl.d58.device.DeviceInformationExtractor;
import com.zl.d58.history.ChatHistoryService;
import com.zl.d58.history.model.HistoryMessage;
import com.zl.d58.observability.ModelObservabilityProperties;
import com.zl.d58.tool.DeviceStatusTool;
import com.zl.d58.tool.ToolAuditRecorder;
import com.zl.d58.tool.ToolExecutionService;
import com.zl.d58.tool.ToolInputValidator;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：测试装配的<b>共享支撑类</b>（非测试类，不带 Test 后缀）。
 * 判据来源：任务书 §9.3 夹具口径（A-62 不批 → 身份夹具全走内存构造，record 直构合法且必要）、
 * §3.2 C1（业务逻辑留在原服务 → 测试装配的是<b>真治理面</b>，只 stub 数据访问层）。
 *
 * <p><b>装配真实度声明（状态件同源，禁隐瞒）</b>：本夹具构造的是
 * 「真 ToolExecutionService + 真 ToolInputValidator + 真 ToolAuditRecorder + 真 DeviceStatusTool
 * + 真 DeviceInformationExtractor」的完整委派链，仅 {@code ChatHistoryService} 为 stub——
 * 它是 MyBatis mapper 的宿主，真实例需要 DB 会话行；A-62 未批（禁 DML），
 * 且 §9.3-D1 明令允许 test-scope 桩。<b>副作用对账不靠本夹具</b>，由
 * {@code DeviceToolSideEffectGuardTest} 真连库逐值断言承担（DoD-7/DoD-8 分层）。</p>
 *
 * <p><b>夹具身份族命名</b>：d58e2eAdmin / d58e2eUser（与库内 d54e2e 前缀、d55e2e 前缀四态同构，
 * A-62 建议形态的内存镜像）；可见域 {@code ["DEV-A1"]} 与 {@code ["*"]} 两类同 F-29 真值。</p>
 */
final class DeviceToolAssemblyFixture {

    /** §F-23 正向夹具文本：DEV-A1 同时满足 schema pattern 与 device_scopes=["DEV-A1"]。 */
    static final String POSITIVE_MESSAGE = "设备编号 DEV-A1 出现异常振动，型号 MX-3000";

    /** EMPTY 夹具文本：无任何可被 SERIAL 正则命中的编号（F-23 的 EMPTY 尺，非"库无台账"）。 */
    static final String NO_SERIAL_MESSAGE = "设备出现异常振动，请协助排查";

    /** 越权目标编号：在 device_scopes=["DEV-A1"] 可见域之外（B2 用）。 */
    static final String OUT_OF_SCOPE_SERIAL = "DEV-B7";

    private DeviceToolAssemblyFixture() {
    }

    static AccessProperties access(boolean enabled) {
        AccessProperties a = new AccessProperties();
        a.setEnabled(enabled);
        return a;
    }

    static AuthContext user() {
        return new AuthContext("d58e2eUser", "D58E2E", "D58-DEPT-A", Set.of("DEV-A1"), AuthRole.USER);
    }

    static AuthContext admin() {
        return new AuthContext("d58e2eAdmin", "D58E2E", "D58-DEPT-A", Set.of("*"), AuthRole.ADMIN);
    }

    /**
     * 数据访问层桩。三种行为面：
     * ①{@code windowUserMessage == null} → {@code getContextWindow} 抛（§9.3-D1 服务端异常构造）；
     * ②非空 → 返回含该条用户消息的历史窗口（可给 EMPTY 用空串）；
     * ③{@code requireOwnedSession}：{@code s-other-*} 会话一律按既有语义抛归属拒绝
     *   （B4：不存在/非归属同一异常同一码，天然不泄漏会话存在性）；其余放行。
     */
    static ChatHistoryService history(String windowUserMessage) {
        ChatHistoryService history = Mockito.mock(ChatHistoryService.class);
        if (windowUserMessage == null) {
            Mockito.when(history.getContextWindow(Mockito.anyString()))
                    .thenThrow(new IllegalStateException("fixture projection read failure"));
        } else {
            List<HistoryMessage> window = new ArrayList<>();
            if (!windowUserMessage.isEmpty()) {
                window.add(message(windowUserMessage));
            }
            Mockito.when(history.getContextWindow(Mockito.anyString())).thenReturn(window);
        }
        Mockito.when(history.requireOwnedSession(Mockito.anyString(), Mockito.anyString()))
                .thenAnswer(invocation -> {
                    String sessionId = invocation.getArgument(1);
                    if (sessionId != null && sessionId.startsWith("s-other-")) {
                        throw new IllegalArgumentException("会话不存在或无权访问");
                    }
                    return null;
                });
        return history;
    }

    static HistoryMessage message(String content) {
        HistoryMessage m = new HistoryMessage();
        m.setSessionId("s-fixture-1");
        m.setOwnerId("d58e2eUser");
        m.setSequenceNo(1);
        m.setRole("user");
        m.setContent(content);
        m.setStatus(com.zl.d58.history.model.MessageStatus.COMPLETED);
        return m;
    }

    /** 真治理面（T1-only 短构造：T2..T6 传 null=显式 UNKNOWN 支，与 D1 表外用例面一致）。 */
    static ToolExecutionService service(AccessProperties access, ChatHistoryService history) {
        DeviceStatusTool deviceStatusTool =
                new DeviceStatusTool(history, new DeviceInformationExtractor(), access);
        return new ToolExecutionService(deviceStatusTool, new ToolInputValidator(),
                new ToolAuditRecorder(new ModelObservabilityProperties()), access);
    }

    /** 通道①装配时绑定的唯一推导形态（scope 经 PermissionScope.of，禁手拼）。 */
    static McpPrincipalBinding binding(AuthContext auth, AccessProperties access,
                                       String sessionId, String currentMessage) {
        return McpPrincipalBinding.of(auth, access, "d58-fixture-trace-0001", null, sessionId, currentMessage);
    }

    /**
     * D183 装配责任外移后的完整委派件构造点（数据访问类型只出现在 test 夹具与本方法，
     * mcp 主包代码区保持零命中——G-2 尺的机检成立前提）。
     */
    static DeviceStatusMcpTool assembledTool(AccessProperties access, ChatHistoryService history,
                                             AuthContext auth, String sessionId, String currentMessage) {
        return new DeviceStatusMcpTool(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                service(access, history),
                auth == null ? null : binding(auth, access, sessionId, currentMessage));
    }
}
