/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R2] 测试类 #4（gate d61.r2.e2e=true）：真实模型 × 生产装配子进程的对话全链 E2E。
// 需求③唯一收口件：用户请求 → deepseek 选工具 → router 桥 → P2 Server 收单 →
// 既有权限治理执行（真 MySQL 投影+scope 裁决）→ 结果回模型 → 最终回答。
package com.zl.d61.mcp;

import com.zl.d61.D61SpringAiApplication;
import com.zl.d61.service.AiChatResult;
import com.zl.d61.service.ChatInvocation;
import com.zl.d61.service.ThinkingSettings;
import com.zl.d61.tool.ToolContextKeys;
import com.zl.d61.tool.ToolOutcome;
import com.zl.d61.tool.ToolTurnRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Timeout;

/**
 * 前置条件（run-config 在册）：① seed 已执行（d61r2e2esess0001）；② 环境变量
 * {@code AI_API_KEY} 在位（yml app.ai.api-key 消费面，H9 禁硬编码）；③ MySQL/Redis/PG 在听
 * （P1 主容器与 P2 生产装配容器各自独立连库）。
 *
 * <p>计费声明：本类产生真实模型外呼（一次工具回合=2 次 HTTP：toolCalls 轮+收敛轮），
 * 承 D46/D49 真模型臂先例，调用次数受控为类级一次。</p>
 */
@EnabledIfSystemProperty(named = "d61.r2.e2e", matches = "true")
@Timeout(value = 8, unit = TimeUnit.MINUTES)
class McpProductionDialogE2eR2Test {

    private static ConfigurableApplicationContext ctx;

    private static synchronized ConfigurableApplicationContext context() {
        if (ctx == null) {
            // 钉项通道=run("--k=v")（commandLineArgs 最高优先级）——builder.properties() 落
            // defaultProperties 会被 application.yml 现值压制（R2 装配件同根因在册教训，
            // Router/Holder 皆 @ConditionalOnProperty 条件件，必须真开闸）。
            ctx = new SpringApplicationBuilder(D61SpringAiApplication.class)
                    .web(WebApplicationType.NONE)
                    .bannerMode(Banner.Mode.OFF)
                    .run("--app.ai.mode=deepseek",
                            // 对话桥双闸 + 生产注入键（P2 侧身份带外绑定，任务书⑤）
                            "--app.mcp.client.dialog-bridge-enabled=true",
                            "--app.mcp.device-tool.enabled=true",
                            "--app.mcp.server.request-timeout-ms=150000",
                            "--app.mcp.client.request-timeout-ms=90000",
                            "--app.mcp.client.initialization-timeout-ms=90000",
                            "--app.mcp.client.spawn-wait-ms=30000",
                            "--app.mcp.client.args=-Dd61.mcp.device-tool.enabled=true"
                                    + " -Dd61.mcp.device-tool.bind-user-id=d55e2eUser"
                                    + " -Dd61.mcp.device-tool.bind-tenant-id=D55E2E"
                                    + " -Dd61.mcp.device-tool.bind-session-id=d61r2e2esess0001",
                            "--logging.config=classpath:logback-mcp-stdio.xml");
        }
        return ctx;
    }

    @AfterAll
    static void shutdown() {
        if (ctx != null) {
            // holder @PreDestroy 随容器关闭收桥与子进程；再走 WMI 尺兜底。
            ctx.close();
            ctx = null;
        }
        McpClientAssemblyFixture.reapStrayD61Children("e2e-final");
    }

    @Test
    @DisplayName("e1 全链：真模型选 T1 → MCP 桥 → 生产装配 P2 治理真执行 → 最终回答含设备语义")
    void dialogTurnThroughProductionServer() {
        var chatService = context().getBean(com.zl.d61.service.AiChatService.class);
        ToolCallback t1 = context().getBean("deviceStatusToolCallback", ToolCallback.class);
        McpToolTurnRouter router = context().getBean(McpToolTurnRouter.class);
        Map<String, Object> contextValues = Map.of(
                ToolContextKeys.TOOL_CTX_TRACE_ID, "d61r2-e2e-trace-0001");
        ChatInvocation invocation = new ChatInvocation("",
                "现场反馈：设备编号 DEV-A1（型号 MX-3000）出现异常振动。"
                        + "请先查询该设备的当前状态，然后给出排查建议。",
                List.of());
        AiChatResult result = ((com.zl.d61.service.RemoteAiChatService) chatService)
                .chatWithTools(invocation, new ThinkingSettings(false, null, false),
                        new ToolTurnRequest(List.of(t1), contextValues));
        assertNotNull(result.content(), "真模型收敛回答不得为 null");
        String answer = result.content();
        System.err.println("E1-DUMP answerLength=" + answer.length()
                + " head=" + answer.substring(0, Math.min(120, answer.length())));
        assertFalse(answer.isBlank());
        assertTrue(answer.contains("DEV-A1") || answer.contains("振动") || answer.contains("轴承"),
                "最终回答须体现工具结果语义，实收=" + answer.substring(0, Math.min(160, answer.length())));
        // 链路实锤三连：桥在位（P2 已 spawn）+ 工具清单两件 + 子进程生产装配行入采样环。
        McpDialogToolBridge bridge = router.currentBridge();
        assertNotNull(bridge, "对话回合后桥必须已在位（懒建经 router 触发的直接证据）");
        assertEquals(2, bridge.exposedToolNames().size(), "生产装配 P2 恒 2 件");
        assertTrue(router.holder().stdErrTail().stream().anyMatch(l -> l.contains("production-assembled")),
                "P2 走的是生产装配（非 R01 三参形态）——stderr 采样环实锤");
    }

    @Test
    @DisplayName("e2 对话装配形态伪造拒收：假身份键在 P2 closed-schema 校验层整包 4001，零回显零生效")
    void forgedArgumentsUnderProductionRouting() {
        McpToolTurnRouter router = context().getBean(McpToolTurnRouter.class);
        var forged = router.route(McpDialogToolBridge.BRIDGE_TOOL_NAME,
                "{\"deviceSerial\":\"DEV-A1\",\"userId\":\"attacker\",\"role\":\"ADMIN\","
                        + "\"tenantId\":\"EVIL\",\"principal\":{\"userId\":\"evil\"}}",
                Map.of(ToolContextKeys.TOOL_CTX_TRACE_ID, "d61r2-e2e-trace-0002"),
                "d61r2-e2e-trace-0002", 0, 0);
        System.err.println("E2-DUMP outcome=" + forged.outcome() + " keys=" + forged.ignoredIdentityKeys());
        // r16 现行为定案（与 r14-p6 同尺）：T1 schema additionalProperties=false，伪造身份键
        // 撞校验层即整包 INVALID_ARGS(4001)——对话路径下模型同样无"带身份键跑通"的路径，
        // 任务书⑤以"拒绝前置化"成立；ignoredIdentityKeys=[] 佐证剥离器无放行记录（全拦）。
        assertEquals(ToolOutcome.INVALID_ARGS, forged.outcome(),
                "假身份键必须被生产装配 P2 校验层拒绝（绑定身份 d55e2eUser 单源）");
        assertTrue(String.valueOf(forged.errorCode()).contains("4001"),
                "拒绝须落校验型错误码，实收=" + forged.errorCode());
        assertFalse(String.valueOf(forged.payloadJson()).contains("attacker"));
    }
}
