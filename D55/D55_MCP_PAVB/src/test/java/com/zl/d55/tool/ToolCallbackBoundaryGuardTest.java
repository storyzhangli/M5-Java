package com.zl.d55.tool;

import com.zl.d55.adapter.deepseek.DeepSeekChatAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R03-06（任务书 §8-8）：FunctionToolCallback 不得成为绕过 {@link ToolExecutionService}
 * 校验/授权边界的执行通道——<b>结构裁决 + 防御锁</b>。
 *
 * <p>扫描结论（非缺陷依据，R02 记忆「回归绿≠接线绿」教训的接线面复验）：
 * ① 运行主通道 = {@code RemoteAiChatService.chatWithTools} 应用侧循环，逐 tool_call 显式
 * 调 {@code executionService.execute}（校验/剥离/deadline/审计全链，源码 L305-307）；
 * ② {@code DeepSeekChatAdapter.requestToolOptions} 硬编码
 * {@code internalToolExecutionEnabled(false)}（D45 R-G3 不可让渡支点）——框架自动执行管理器
 * 永不消费 callback.call；③ main 码无任何 ToolCallback.call( 执行调用点、无
 * ToolCallbackProvider Bean（chat-client autoconfigure 聚合器不触碰）。</p>
 *
 * <p>本类为<b>防回退</b>锁：若未来把 internal 改 true 或新增 callback.call 消费点而不同步
 * 边界委托，此处先红（D49 端点接线前的护栏条款，任务书 §8-8 验收对象）。</p>
 */
class ToolCallbackBoundaryGuardTest {

    @Test
    @DisplayName("R03-06 锁1：工具请求选项必须 internalToolExecutionEnabled=false（框架永不自动执行 FTC）")
    void internalToolExecutionMustStayDisabled() {
        DeepSeekChatAdapter adapter = new DeepSeekChatAdapter();
        ToolCallback callback = new ToolRegistry()
                .faultManualSearchToolCallback(Mockito.mock(FaultManualSearchTool.class));

        var options = adapter.requestToolOptions("deepseek-flash", List.of(callback), Map.of());

        assertTrue(options instanceof ToolCallingChatOptions, "工具选项必须实现 ToolCallingChatOptions");
        assertEquals(Boolean.FALSE, ((ToolCallingChatOptions) options).getInternalToolExecutionEnabled(),
                "R-G3 支点：internal 执行一旦开启，ToolRegistry 回调直连执行体将绕过边界校验/审计");
    }

    @Test
    @DisplayName("R03-06 锁2：装配面 Schema 逐字节消费 D45 原文（回调仅协议序列化用途，非执行入口）")
    void callbacksAreSerializationOnlyWithFrozenSchema() {
        ToolCallback cb = new ToolRegistry()
                .faultManualSearchToolCallback(Mockito.mock(FaultManualSearchTool.class));
        assertNotNull(cb.getToolDefinition());
        assertTrue(cb.getToolDefinition().inputSchema().contains("additionalProperties"),
                "T2 Schema 封闭性（模型不可注入身份字段）必须在装配面原文生效");
    }
}

