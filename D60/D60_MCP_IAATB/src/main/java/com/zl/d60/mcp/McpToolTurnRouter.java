package com.zl.d60.mcp;

import com.zl.d60.access.AccessProperties;
import com.zl.d60.access.AuthContext;
import com.zl.d60.mcp.McpDialogBridgeHolder;
import com.zl.d60.mcp.McpDialogToolBridge;
import com.zl.d60.tool.ToolContextKeys;
import com.zl.d60.tool.ToolExecutionService;
import com.zl.d60.tool.ToolOutcome;
import io.modelcontextprotocol.json.McpJsonDefaults;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 对话工具回合路由器（R2 需求②的判定件）。
 *
 * <p><b>一句话职责</b>：在 AI 对话 ToolCallback 执行路径上，把 {@code get_device_status}
 * 的一次工具回合路由到 MCP 桥（P2 生产装配子进程），其余工具原样走既有
 * {@link ToolExecutionService#execute}。本件是<b>信道选择器</b>，不是第二执行通道——
 * 两条出路的权限治理都在同一张 {@code invokers} 表内完成（P2 侧即同码容器单例）。</p>
 *
 * <p><b>四条路由规则（逐条对应任务书②④⑤）</b>：
 * ①非桥目标工具 → 委托 {@code executionService.execute}（行为与 R01 逐参恒等）；
 * ②桥目标但 {@link McpDialogBridgeHolder#acquire()} 失败（断连/超时/服务不可用的统一
 * 入口形态）→ <b>fail-closed 回 BACKEND_FAIL，绝不回落本地执行</b>（C9：同请求因 P2
 * 存活与否换链路 = 静默降级，本件是该纪律在对话侧的最后守门人）；
 * ③arguments JSON 解析失败 → 委托本地 execute——非法参数在 MCP 信道上无定义载荷，
 * 交治理面既有 INVALID_ARGS 判型，禁本件自造第二套入参校验；
 * ④身份不经本件：桥目标调用的身份在 P2 装配期已绑（通道①），
 * {@code ctx} 里的对话侧身份键<b>不透传</b>进 MCP arguments——任务书⑤"可信身份由宿主侧
 * 绑定，不能依赖模型参数传递"在本件签名上即不可违反（callDeviceStatus 只收业务 Map）。</p>
 *
 * <p><b>装配条件</b>：与桥同闸（{@code app.mcp.client.dialog-bridge-enabled=true}）——
 * 默认关闭态容器内零本件，对话路径继续走 R01 原样直调（DoD-10 恒等面）。</p>
 *
 * <p>代际归属：M5-Java /  R2。判据：R2 任务书②③④⑤。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.mcp.client", name = "dialog-bridge-enabled", havingValue = "true")
public class McpToolTurnRouter {

    private final McpDialogBridgeHolder holder;
    private final ObjectProvider<ToolExecutionService> localFallback;
    /** §6.1 一致性闸的两个软依赖：任一 bean 缺席即整闸跳过（缺省恒等，H2）。 */
    private final ObjectProvider<AccessProperties> accessProvider;
    private final ObjectProvider<McpLocalProperties> propsProvider;

    public McpToolTurnRouter(McpDialogBridgeHolder holder,
                             ObjectProvider<ToolExecutionService> localFallback,
                             ObjectProvider<AccessProperties> accessProvider,
                             ObjectProvider<McpLocalProperties> propsProvider) {
        this.holder = holder;
        this.localFallback = localFallback;
        this.accessProvider = accessProvider;
        this.propsProvider = propsProvider;
    }

    /**
     * 回合执行入口——与 {@code ToolExecutionService#execute} 同形参同返回，
     * 使 {@code RemoteAiChatService} 调用点只换收件人、不改语义（R2 最小接线纪律）。
     */
    public ToolExecutionService.ToolInvocationResult route(
            String toolName, String rawInputJson, Map<String, Object> ctx, String traceId,
            int priorCalls, int sameToolCalls) {

        if (!McpDialogToolBridge.BRIDGE_TOOL_NAME.equals(toolName)) {
            return executeLocal(toolName, rawInputJson, ctx, traceId, priorCalls, sameToolCalls);
        }
        McpDialogToolBridge bridge = holder.acquire();
        if (bridge == null) {
            // 桥不可用（未开启态被条件闸挡住不会到这；此处只可能是建桥失败）：fail-closed。
            McpClientDiagnostics.emit("router", "route=BACKEND_FAIL reason=bridge-unavailable"
                    + " lastFailure=" + holder.lastFailure());
            return new ToolExecutionService.ToolInvocationResult(
                    ToolOutcome.BACKEND_FAIL, "5000",
                    McpDialogToolBridge.failPayload("5000", "MCP 桥接会话不可用（fail-closed，禁回落）"),
                    1, List.of());
        }
        Map<String, Object> args = parseArguments(rawInputJson);
        if (args == null) {
            // 规则③：非法 JSON 交治理面判 INVALID_ARGS（禁本件自造校验）。
            return executeLocal(toolName, rawInputJson, ctx, traceId, priorCalls, sameToolCalls);
        }
        // 规则⑤（D60/§6.1，修 D239）：绑定身份 ↔ 对话身份错配即 fail-closed，不进桥。
        ToolExecutionService.ToolInvocationResult mismatch = consistencyRefusal(ctx);
        if (mismatch != null) {
            return mismatch;
        }
        // 规则④：进桥的只有业务 args——ctx/traceId 一律不透传（身份宿主绑定的对话侧保证点）。
        McpDialogToolBridge.BridgeResult result = bridge.callDeviceStatus(args);
        return new ToolExecutionService.ToolInvocationResult(
                result.outcome(),
                result.errorCode(),
                result.payloadJson() != null ? result.payloadJson()
                        : McpDialogToolBridge.failPayload(nvl(result.errorCode(), "5000"),
                                "MCP 桥接调用失败: " + nvl(result.transportException(), "unknown")),
                1,
                List.of());
    }

    /**
     * §6.1 一致性闸。返回非 {@code null} 即"须拒绝且不得进桥"；回 {@code null} 表示放行或跳过。
     *
     * <p>三处跳过分支逐条对应 §6.1 条件表前3行（{@code access} 关/缺席、无对话身份源、
     * bind 空白）——跳过时行为与引入本闸前<b>逐字恒等</b>，这是 DoD-9 的恒等证明义务所在。</p>
     */
    private ToolExecutionService.ToolInvocationResult consistencyRefusal(Map<String, Object> ctx) {
        AccessProperties access = accessProvider == null ? null : accessProvider.getIfAvailable();
        McpLocalProperties props = propsProvider == null ? null : propsProvider.getIfAvailable();
        if (access == null || !access.isEnabled() || props == null) {
            return null;
        }
        Object declared = ctx == null ? null : ctx.get(ToolContextKeys.TOOL_CTX_AUTH_CONTEXT);
        AuthContext dialog = declared instanceof AuthContext a ? a : null;
        String kind = McpPrincipalConsistency.mismatch(dialog, props.getDeviceTool());
        if (kind == null) {
            return null;
        }
        // §6.2 诊断走既有事件通道（不碰 D45 冻结的审计 schema，不落明文，H88）。
        McpClientDiagnostics.emit("router", "route=DENIED reason=principal-mismatch kind=" + kind
                + " bound=" + McpPrincipalConsistency.subjectDigest(props.getDeviceTool().getBindUserId())
                + " dialog=" + McpPrincipalConsistency.subjectDigest(dialog.userId()));
        String denyCode = String.valueOf(access.getDenyCode());
        return new ToolExecutionService.ToolInvocationResult(ToolOutcome.DENIED, denyCode,
                McpDialogToolBridge.failPayload(denyCode, "绑定身份与对话身份不一致（fail-closed，禁跨身份委派）"),
                1, List.of());
    }

    /** 桥已建立与否的只读探测（E2E 取证面：P2 存活 + 工具清单集合尺）。 */
    public McpDialogToolBridge currentBridge() {
        return holder.current();
    }

    /** holder 直引（stderr 采样环取证入口，测试件在用）。 */
    public McpDialogBridgeHolder holder() {
        return holder;
    }

    private ToolExecutionService.ToolInvocationResult executeLocal(
            String toolName, String rawInputJson, Map<String, Object> ctx, String traceId,
            int priorCalls, int sameToolCalls) {
        ToolExecutionService service = localFallback.getIfAvailable();
        if (service == null) {
            return new ToolExecutionService.ToolInvocationResult(
                    ToolOutcome.BACKEND_FAIL, "5000",
                    McpDialogToolBridge.failPayload("5000", "工具执行服务未装配"),
                    0, List.of());
        }
        return service.execute(toolName, rawInputJson, ctx, traceId, priorCalls, sameToolCalls);
    }

    /** arguments → Map（仅对象形态合法；非对象/解析异常回 null 交规则③）。 */
    @SuppressWarnings("unchecked")
    static Map<String, Object> parseArguments(String rawInputJson) {
        if (rawInputJson == null || rawInputJson.isBlank()) {
            return Map.of();
        }
        try {
            Object parsed = McpJsonDefaults.getMapper().readValue(rawInputJson, Object.class);
            return parsed instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
        } catch (Exception parseFailure) {
            return null;
        }
    }

    private static String nvl(String v, String d) {
        return v == null || v.isBlank() ? d : v;
    }
}
