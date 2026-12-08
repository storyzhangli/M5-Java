package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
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
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * U3 轮次与调用数限次（需求②的「循环维」：模型不收敛时的双重上界与两处同名守卫）。
 *
 * <p>本代最重要的取证收获先写在代码前面：{@code RESOURCE_GUARD} 在仓库里有<b>两个站点</b>，
 * 终态表达并不相同——
 * ①执行侧 {@code ToolExecutionService}：次数超限 → {@code BACKEND_FAIL + "5002" + attempts=1}，
 * 执行体零调用（该形态被 {@code T3BoundaryTest.turnTotalGuard} 与
 * {@code X5ExecutionFailureTest.resourceGuardBlocksFifthCall} 双测锁定，属 H21 等价基线，禁改语义）；
 * ②服务侧 {@code RemoteAiChatService}：本回合已执行数达上限 → 不执行，直接回注
 * {@code {"error":"RESOURCE_GUARD","code":"5002"}} 文本。</p>
 *
 * <p>任务书 §1.3 的治理闸拓扑图把 {@code RESOURCE_GUARD} 终态画成
 * {@code DENIED + denyCode}，与两处实测均不符（{@code DENIED+denyCode} 是
 * {@code CONCURRENCY_GUARD} 的形态）。本类按实测行为写断言，图与文档须回改，
 * 详见 D55-01 偏差登记 D75。</p>
 *
 * <p><b>关于编译期常量的反证说明</b>：{@code MAX_TOOL_ROUNDS} 与
 * {@code MAX_TOOL_CALLS_PER_TURN} 均为 {@code static final int} 字面量初始化，
 * javac 在调用点直接内联，<b>运行期改不动</b>——所以任务书设想的「把常量置为极大值令守卫测试转红」
 * 在本仓不可执行，硬做只会得到假绿。本类改用两条可执行判据替代：
 * ①正例真触发（不收敛场景确实止于上界）；②早收敛负例不误伤（正常两轮链不受该闸影响）；
 * 链级维度的真反证走运行期旋钮 {@code applyGuardConfig}（DG/LB 双侧各一条）。</p>
 */
class D55LoopBoundTest {

    private final DeviceStatusTool deviceStatusTool = mock(DeviceStatusTool.class);
    private final MaintenanceTicketTool ticketTool = mock(MaintenanceTicketTool.class);
    private final ToolAuditRecorder recorder = mock(ToolAuditRecorder.class);

    private final ToolExecutionService realService = new ToolExecutionService(
            deviceStatusTool, null, ticketTool, null, null,
            new ToolInputValidator(), recorder, ToolTestSupport.enabledProps(), null);

    private static Map<String, Object> ctx() {
        return ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-lb", "t-lb", "d-lb", Set.of("*"), AuthRole.USER),
                null, "trace-lb", 5000L, "s-lb", "限次取证");
    }

    private static ChatResponse roundWithCalls(int callCount) {
        List<AssistantMessage.ToolCall> calls = new ArrayList<>();
        for (int i = 0; i < callCount; i++) {
            calls.add(new AssistantMessage.ToolCall("call-" + i, "function",
                    ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ1000001\"}"));
        }
        AssistantMessage message = AssistantMessage.builder().content("")
                .properties(Map.of()).toolCalls(calls).build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse converged(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private RemoteAiChatService serviceWith(ChatModel chatModel, ToolExecutionService exec) {
        AiProperties props = new AiProperties();
        props.setMode("deepseek");
        props.setModel("m-lb");
        props.setApiKey("sk-lb-test-credential-001");
        ModelResilienceSupport resilience = new ModelResilienceSupport(
                new ModelExceptionClassifier(), new ModelResilienceProperties());
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        @SuppressWarnings("unchecked")
        ObjectProvider<ToolExecutionService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exec);
        return new RemoteAiChatService(chatModel, props, new DeepSeekChatAdapter(),
                resilience, new ModelCallRecorder(obs, List.of()), "reasoner-lb", provider);
    }

    private ToolExecutionService stubExec(ToolExecutionService.ToolInvocationResult result) {
        ToolExecutionService exec = mock(ToolExecutionService.class);
        when(exec.execute(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(result);
        when(exec.chainWallBudgetMs()).thenReturn(ToolExecutionService.DEFAULT_CHAIN_MAX_WALL_MS);
        return exec;
    }

    // ==================== 上界常量与其算术关系 ====================

    @Test
    @DisplayName("LB-01 双上界关系：MAX_TOOL_ROUNDS == MAX_TOOL_CALLS_PER_TURN + 1 == 5")
    void roundCapIsCallCapPlusOne() {
        assertEquals(4, ToolExecutionService.MAX_TOOL_CALLS_PER_TURN);
        assertEquals(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN + 1,
                RemoteAiChatService.MAX_TOOL_ROUNDS,
                "+1 的语义是给模型留一次「无工具调用」的收敛出口，少一即永无出口");
    }

    @Test
    @DisplayName("LB-02 两常量均为编译期常量（本用例即「不做置值反证」的事实根据）")
    void capsAreCompileTimeConstants() throws Exception {
        Field rounds = RemoteAiChatService.class.getDeclaredField("MAX_TOOL_ROUNDS");
        Field calls = ToolExecutionService.class.getDeclaredField("MAX_TOOL_CALLS_PER_TURN");
        assertTrue(Modifier.isStatic(rounds.getModifiers()) && Modifier.isFinal(rounds.getModifiers()),
                "MAX_TOOL_ROUNDS 非 static final，反证口径说明需重写");
        assertTrue(Modifier.isStatic(calls.getModifiers()) && Modifier.isFinal(calls.getModifiers()));
        assertEquals(int.class, rounds.getType(), "非 int 则 javac 不会内联，反证可行性结论随之改变");
    }

    @Test
    @DisplayName("LB-03 轮次上界以 +1 表达而非另写字面量（消副本，H45 相关性约束）")
    void roundCapDerivesFromCallCap() throws Exception {
        String src = readSource("com/zl/d55/service/RemoteAiChatService.java");
        assertTrue(src.contains("MAX_TOOL_CALLS_PER_TURN + 1"),
                "轮次上界若改写为独立字面量 5，即成为第二份真值源");
        assertEquals(5, RemoteAiChatService.MAX_TOOL_ROUNDS, "推导结果与实值互证");
    }

    // ==================== 不收敛场景：双重上界真的生效 ====================

    @Test
    @DisplayName("LB-04 模型恒回 toolCalls：模型调用数被钳在上界，杜绝无界外呼")
    void modelCallsCappedWhenNeverConverging() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(roundWithCalls(1));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{\"matched\":false}", 1, List.of()));

        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备 EQ1000001 状态", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));

        verify(chatModel, times(RemoteAiChatService.MAX_TOOL_ROUNDS)).call(any(Prompt.class));
    }

    @Test
    @DisplayName("LB-05 同场景执行数恰为调用上界（轮次闸与次数闸各自独立收口）")
    void executionsCappedAtCallCap() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(roundWithCalls(2));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.SUCCESS, null, "{\"ok\":true}", 1, List.of()));

        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));

        verify(exec, times(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN))
                .execute(any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("LB-06 早收敛正对照：第二轮无 toolCalls 即正常出口，守卫不误伤（否则 LB-04 是恒真）")
    void convergingChainIsUnaffected() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(roundWithCalls(1))
                .thenReturn(converged("已按投影答复"));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{}", 1, List.of()));

        AiChatResult result = serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));

        verify(chatModel, times(2)).call(any(Prompt.class));
        verify(exec, times(1)).execute(any(), any(), any(), any(), anyInt(), anyInt());
        assertEquals("已按投影答复", result.content());
    }

    // ==================== 服务侧 RESOURCE_GUARD（第 2 站点） ====================

    @Test
    @DisplayName("LB-07 单轮 5 个 toolCalls：第 5 个不执行，回注 RESOURCE_GUARD 文本")
    void fifthCallInOneRoundIsNotExecuted() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(roundWithCalls(5))
                .thenReturn(converged("收口"));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.SUCCESS, null, "{\"ok\":true}", 1, List.of()));

        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "批量查", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));

        verify(exec, times(4)).execute(any(), any(), any(), any(), anyInt(), anyInt());
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        List<String> payloads = toolResponsePayloads(prompts.getAllValues().get(1));
        assertEquals(5, payloads.size(), "被拒的调用也必须回注，否则消息序列不完整、模型侧协议破口");
        assertTrue(payloads.get(4).contains("RESOURCE_GUARD"),
                "第 5 个调用的回注位须显式标注守卫拒绝，实测=" + payloads.get(4));
    }

    @Test
    @DisplayName("LB-08 服务侧 RESOURCE_GUARD 用 5002 族码，不新造码（H19 禁扩码）")
    void serviceSideGuardUsesExistingCode() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(roundWithCalls(5))
                .thenReturn(converged("收口"));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.SUCCESS, null, "{\"ok\":true}", 1, List.of()));
        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "批量查", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        assertTrue(toolResponsePayloads(prompts.getAllValues().get(1)).get(4).contains("5002"),
                "同族码纪律：资源不足一律 5002，禁为守卫另立错误码");
    }

    // ==================== 执行侧三闸的终态区分（纠正 §1.3 拓扑图） ====================

    @Test
    @DisplayName("LB-09 执行侧次数超限终态=BACKEND_FAIL+5002+attempts=1（非 DENIED+denyCode）")
    void executionSideResourceGuardTerminalState() {
        var r = realService.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(), "trace-lb-rg", 4, 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome(),
                "H21 等价基线：次数超限的历史终态是 BACKEND_FAIL，改它即改既有契约");
        assertEquals("5002", r.errorCode());
        assertEquals(1, r.attempts(), "守卫拒绝不计入重试，attempts 恒 1");
        verify(ticketTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("LB-10 DENIED+denyCode 属于并发闸，与次数闸同码不同终态（拓扑图须分列两支）")
    void concurrencyGuardIsTheDeniedBranch() {
        String src;
        try {
            src = readSource("com/zl/d55/tool/ToolExecutionService.java");
        } catch (IOException e) {
            throw new AssertionError("源码读取失败", e);
        }
        int resourceGuard = src.indexOf("RESOURCE_GUARD tool=");
        int concurrencyGuard = src.indexOf("CONCURRENCY_GUARD tool=");
        assertTrue(resourceGuard > 0 && concurrencyGuard > resourceGuard,
                "两闸裁决块顺序异常，静态对照失效");
        String resourceBranch = src.substring(resourceGuard, concurrencyGuard);
        assertTrue(resourceBranch.contains("ToolOutcome.BACKEND_FAIL"), "次数闸支路终态须为 BACKEND_FAIL");
        assertFalse(resourceBranch.contains("ToolOutcome.DENIED"),
                "次数闸若被判 DENIED，说明本用例与拓扑图之一已过时");
    }

    @Test
    @DisplayName("LB-11 族子上限：R2 族同回合第 4 次=5002 且不进执行体（族计数由循环侧下传）")
    void familySubCapBlocksFourthCall() {
        var r = realService.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(), "trace-lb-family", 1, 3);
        assertEquals("5002", r.errorCode());
        verify(ticketTool, never()).query(any(), any());
        assertEquals(MaintenanceTicketTool.MAX_TICKET_CALLS_PER_TURN, 3, "族上限值在册");
    }

    @Test
    @DisplayName("LB-12 循环侧按 riskLevel 分流计数：R2 传族计数、R1 传同名计数")
    void loopSideRoutesCountersByRiskLevel() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(roundWithCalls(1))
                .thenReturn(converged("收口"));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{}", 1, List.of()));
        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));
        ArgumentCaptor<Integer> sameTool = ArgumentCaptor.forClass(Integer.class);
        verify(exec).execute(any(), any(), any(), any(), anyInt(), sameTool.capture());
        assertEquals(0, sameTool.getValue(),
                "首轮该工具尚无历史计数；若非 0 说明计数自增点被挪到调用前（D9 上收语义破口）");
    }

    // ==================== 链级墙钟的下传（循环侧唯一旋钮） ====================

    @Test
    @DisplayName("LB-13 链级剩余量真被下传（有闸态：ctx 内出现 CHAIN 键且严格递减）")
    void chainRemainingIsPassedDown() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(roundWithCalls(1));
        ToolExecutionService exec = stubExec(new ToolExecutionService.ToolInvocationResult(
                ToolOutcome.EMPTY, null, "{}", 1, List.of()));
        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));
        ArgumentCaptor<Map<String, Object>> contexts = ArgumentCaptor.forClass(Map.class);
        verify(exec, times(4)).execute(any(), any(), contexts.capture(), any(), anyInt(), anyInt());
        List<Long> remaining = new ArrayList<>();
        for (Map<String, Object> passed : contexts.getAllValues()) {
            Object value = passed.get(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS);
            assertNotNull(value, "链级剩余量未下传=墙钟闸形同虚设");
            remaining.add(((Number) value).longValue());
        }
        for (int i = 1; i < remaining.size(); i++) {
            assertTrue(remaining.get(i) <= remaining.get(i - 1),
                    "剩余量必须单调不增，实测=" + remaining);
        }
    }

    @Test
    @DisplayName("LB-14 去闸态：chainWallBudgetMs≤0 时 ctx 原样下传，不注入链级键（行为恒等）")
    void chainWallZeroLeavesContextUntouched() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(roundWithCalls(1))
                .thenReturn(converged("收口"));
        ToolExecutionService exec = mock(ToolExecutionService.class);
        when(exec.execute(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new ToolExecutionService.ToolInvocationResult(
                        ToolOutcome.EMPTY, null, "{}", 1, List.of()));
        when(exec.chainWallBudgetMs()).thenReturn(0L);
        serviceWith(chatModel, exec).chatWithTools(
                new ChatInvocation("你是设备助手", "查设备", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx()));
        ArgumentCaptor<Map<String, Object>> contexts = ArgumentCaptor.forClass(Map.class);
        verify(exec).execute(any(), any(), contexts.capture(), any(), anyInt(), anyInt());
        assertFalse(contexts.getValue().containsKey(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS),
                "墙钟≤0 仍注入剩余量=把「不启用」实现成「立即耗尽」，语义相反");
    }

    @Test
    @DisplayName("LB-15 服务侧不另立墙钟数字：29000 字面量禁出现在 RemoteAiChatService")
    void loopSideCarriesNoChainBudgetLiteral() throws Exception {
        String src = stripComments(readSource("com/zl/d55/service/RemoteAiChatService.java"));
        assertFalse(src.contains("29000"), "循环侧出现预算字面量即第二真值源");
        assertTrue(src.contains("executionService.chainWallBudgetMs()"),
                "上限唯一来源须是执行侧读取位（H18）");
    }

    @Test
    @DisplayName("LB-16 TOOL_LOOP_GUARD 显式 WARN 在位（断链不静默，日志面可发现）")
    void loopGuardAnnouncesInLogs() throws Exception {
        String src = readSource("com/zl/d55/service/RemoteAiChatService.java");
        assertTrue(src.contains("TOOL_LOOP_GUARD"), "断链必须有显式日志标识，禁静默收敛");
        int index = src.indexOf("TOOL_LOOP_GUARD");
        assertTrue(src.lastIndexOf("log.warn", index) > 0, "该标识须在 WARN 级，INFO 级易被日志级别淹没");
    }

    @Test
    @DisplayName("LB-17 运行期真反证：同一执行体同一耗时，只拨链级剩余量→结论随之翻转")
    void chainClampIsDecisiveAtRuntime() {
        // 反证设计说明：MAX_TOOL_ROUNDS 是编译期常量，置极大值不可执行（见类注释）；
        // 链级剩余量是运行期真旋钮，故本用例用单变量法做真反证——
        // 执行体固定耗时 60ms，仅改变 ctx 内的剩余量，宽松态须成功、收紧态须超时。
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(60L);
            return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                    "{\"resultCount\":1,\"items\":[]}", 1, 24, false);
        });
        var generous = realService.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", withChainRemaining(5000L), "trace-lb-loose", 0);
        assertEquals(ToolOutcome.SUCCESS, generous.outcome(), "正例：预算充裕不得被链级闸误伤");

        var tight = realService.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", withChainRemaining(1L), "trace-lb-tight", 0);
        assertEquals(ToolOutcome.TIMEOUT, tight.outcome(),
                "负例：唯一变量是剩余量，若仍 SUCCESS 则钳制从未生效（假绿）");
        assertEquals("5002", tight.errorCode());
        assertEquals(1, tight.attempts(), "链级耗尽不发第二枪");
    }

    private static Map<String, Object> withChainRemaining(long chainRemainingMs) {
        Map<String, Object> merged = new HashMap<>(ctx());
        merged.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, chainRemainingMs);
        return merged;
    }

    private static List<String> toolResponsePayloads(Prompt prompt) {
        List<String> payloads = new ArrayList<>();
        for (Message message : prompt.getInstructions()) {
            if (message instanceof ToolResponseMessage responses) {
                responses.getResponses().forEach(item -> payloads.add(item.responseData()));
            }
        }
        return payloads;
    }

    private static Path mainSrcRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_ToolCalling_SA/src/main/java");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("main 源码根定位失败");
    }

    private static String readSource(String rel) throws IOException {
        return Files.readString(mainSrcRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }
}
