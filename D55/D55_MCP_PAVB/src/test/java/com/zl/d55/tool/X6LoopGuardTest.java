package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.adapter.deepseek.DeepSeekChatAdapter;
import com.zl.d55.config.AiProperties;
import com.zl.d55.observability.ModelCallRecorder;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.resilience.ModelExceptionClassifier;
import com.zl.d55.resilience.ModelResilienceProperties;
import com.zl.d55.resilience.ModelResilienceSupport;
import com.zl.d55.service.AiChatResult;
import com.zl.d55.service.ChatInvocation;
import com.zl.d55.service.RemoteAiChatService;
import com.zl.d55.service.ThinkingSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * X6（R03-FIX1）：{@code chatWithTools} 应用侧循环的双缺陷验证——
 * ①轮次上限：模型每轮都回 toolCalls（不收敛）时，循环必须止于
 * {@code MAX_TOOL_ROUNDS = maxToolCallsPerTurn+1} 轮模型调用，杜绝无界外呼；
 * ②traceId 字面量：受控上下文缺 TOOL_CTX_TRACE_ID 键时，边界收到 null，
 * 绝不落字符串 {@code "null"}（R01 旧代码 String.valueOf 的审计污染）。
 *
 * <p>注入方式=stub ChatModel 恒回 toolCalls + stub ToolExecutionService（不触网）；
 * 全部断言指向 {@link RemoteAiChatService} 真实循环代码路径。</p>
 */
class X6LoopGuardTest {

    private ChatResponse alwaysToolCalls() {
        AssistantMessage msg = AssistantMessage.builder().content("")
                .properties(Map.of())
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function",
                        ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ1000001\"}")))
                .build();
        return new ChatResponse(List.of(new Generation(msg)));
    }

    private RemoteAiChatService serviceWith(ChatModel chatModel, ToolExecutionService exec) {
        AiProperties props = new AiProperties();
        props.setMode("deepseek");
        props.setModel("m-x6");
        // 注意：validateCredential 拒含 "mock" 子串的占位键（防呆设计），测试键须避开该词
        props.setApiKey("sk-x6-test-credential-001");
        ModelResilienceSupport resilience = new ModelResilienceSupport(
                new ModelExceptionClassifier(), new ModelResilienceProperties());
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        @SuppressWarnings("unchecked")
        ObjectProvider<ToolExecutionService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exec);
        return new RemoteAiChatService(chatModel, props, new DeepSeekChatAdapter(),
                resilience, new ModelCallRecorder(obs, List.of()), "reasoner-x6", provider);
    }

    private ToolExecutionService stubExecReturning(ToolExecutionService.ToolInvocationResult r) {
        ToolExecutionService exec = mock(ToolExecutionService.class);
        when(exec.execute(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(r);
        return exec;
    }

    private Map<String, Object> ctx(boolean withTraceId) {
        var auth = ToolTestSupport.auth("u-x6", "t-x6", "d-x6", Set.of("*"), AuthRole.USER);
        Map<String, Object> values = new HashMap<>(ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), withTraceId ? "trace-x6" : null,
                5000L, "s-x6", "我的设备 EQ1000001 状态"));
        values.remove(ToolContextKeys.TOOL_CTX_CURRENT_MESSAGE);
        if (!withTraceId) {
            values.remove(ToolContextKeys.TOOL_CTX_TRACE_ID);
        }
        return values;
    }

    @Test
    @DisplayName("X6-轮次闸：模型永不收敛时，模型调用恰好 MAX_TOOL_ROUNDS 次、执行恰好 4 次后止")
    void loopStopsAtRoundCap() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(alwaysToolCalls());
        ToolExecutionService exec = stubExecReturning(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{\"matched\":false}", 1, List.of()));

        AiChatResult result = serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "我的设备 EQ1000001 状态如何", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx(true)));

        // 无界循环修复实证：调用数被钳在轮次上界（旧代码此场景为无限循环+无限外呼）
        verify(chatModel, times(RemoteAiChatService.MAX_TOOL_ROUNDS)).call(any(Prompt.class));
        verify(exec, times(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN))
                .execute(any(), any(), any(), any(), anyInt(), anyInt());
        assertTrue(RemoteAiChatService.MAX_TOOL_ROUNDS
                == ToolExecutionService.MAX_TOOL_CALLS_PER_TURN + 1);
        // 强制收敛出口的返回语义如实：stub 文本为空串，不伪造非空答案
        assertEquals("", result.content());
    }

    @Test
    @DisplayName("X6-traceId 缺键：边界收到 null，不落字符串 \"null\"（R01 String.valueOf 缺陷回归锁）")
    void missingTraceIdPropagatesNull() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(alwaysToolCalls());
        ToolExecutionService exec = stubExecReturning(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{}", 1, List.of()));

        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备 EQ1000001", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx(false)));

        ArgumentCaptor<String> trace = ArgumentCaptor.forClass(String.class);
        verify(exec, times(4)).execute(any(), any(), any(), trace.capture(), anyInt(), anyInt());
        for (String t : trace.getAllValues()) {
            assertTrue(t == null, "缺键必须传 null，禁 \"null\" 字面量污染审计，实测=" + t);
        }
    }

    @Test
    @DisplayName("X6-正向路径：模型第二轮无 toolCalls → 收敛文本原样返回（守卫不误伤正常链）")
    void normalTwoRoundConvergenceUnaffected() {
        ChatModel chatModel = mock(ChatModel.class);
        AssistantMessage withCalls = AssistantMessage.builder().content("")
                .properties(Map.of())
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-9", "function",
                        ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ1000001\"}")))
                .build();
        AssistantMessage finalAnswer = new AssistantMessage("设备无登记投影");
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(withCalls))))
                .thenReturn(new ChatResponse(List.of(new Generation(finalAnswer))));
        ToolExecutionService exec = stubExecReturning(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{}", 1, List.of()));

        AiChatResult result = serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备 EQ1000001", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx(true)));

        verify(chatModel, times(2)).call(any(Prompt.class));
        verify(exec, times(1)).execute(any(), any(), any(), any(), anyInt(), anyInt());
        assertEquals("设备无登记投影", result.content());
    }
}

