package com.zl.d55.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.adapter.deepseek.DeepSeekChatAdapter;
import com.zl.d55.config.AiProperties;
import com.zl.d55.knowledge.KnowledgeCorpus;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import com.zl.d55.observability.ModelCallRecorder;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.rag.retrieval.RagRetrievalService;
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
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Z4（C18/P4 链记录）：MODEL_CALL → TOOL_CALL(SUCCESS) → MODEL_CALL 双跳闭环，
 * 测试态装配（stub ChatModel + 真实执行链），<b>不重启应用、不触网</b>。
 *
 * <p>诚实边界（§3.6 教训沿袭）：工具「被选中」在此是 stub 编排事实，非模型行为证据
 * （真实选择已由 D46 R02 在线取证 OB-2 闭环）；本用例证明的是<b>应用侧接线</b>——
 * 结果回注、审计事件形状、SUCCESS 臂真实语料命中。chain 文件 MODEL_CALL 条目显式
 * 记 mode=MOCK_PORT，禁冒充真实模型观测。</p>
 */
class Z4ChainRecordTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<ToolAuditRecord> sink = new ArrayList<>();

    private KnowledgeRetrievalService realCorpusService() {
        KnowledgeProperties props = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        return new KnowledgeRetrievalService(corpus, props);
    }

    private FaultManualSearchTool realTool() {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        return new FaultManualSearchTool(realCorpusService(), mock(RagRetrievalService.class),
                props, new com.zl.d55.access.AccessProperties());
    }

    @Test
    @DisplayName("C18 链闭环：toolCall→SUCCESS 回注→final 文本；链文件三事件同 traceId 且含真实命中臂")
    void chainRoundTripWithSuccessArm() throws Exception {
        // ① 真实执行链（T2 真 corpus），审计入内存 sink（X5/R03 捕获先例同法）
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        ToolAuditRecorder recorder = new ToolAuditRecorder(obs) {
            @Override
            public void emit(ToolAuditRecord record) {
                sink.add(record);
            }
        };
        ToolExecutionService exec = new ToolExecutionService(mock(DeviceStatusTool.class),
                realTool(), new ToolInputValidator(), recorder, ToolTestSupport.enabledProps());
        var auth = ToolTestSupport.auth("u-z4", "t-z4", "d-z4", Set.of("*"), AuthRole.USER);
        Map<String, Object> ctx = ToolExecutionService.controlledContext(auth,
                PermissionScope.of(auth, "*"), "trace-z4-chain", 5000L, "s-z4",
                "加工中心冷却液不足报警怎么处理");

        // ② stub ChatModel：第一轮选 search_fault_manual（应用侧接线对象），第二轮收敛文本
        ChatModel chatModel = mock(ChatModel.class);
        AssistantMessage withCall = AssistantMessage.builder().content("")
                .properties(Map.of())
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-z4", "function",
                        ToolNames.SEARCH_FAULT_MANUAL, "{\"query\":\"冷却液不足报警\",\"topK\":3}")))
                .build();
        AssistantMessage finalAnswer = new AssistantMessage(
                "依据手册[S1]：冷却液不足需先补充液位再复位报警，详见 DOC-CNC-COOLING-001。");
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(withCall))))
                .thenReturn(new ChatResponse(List.of(new Generation(finalAnswer))));

        AiProperties props = new AiProperties();
        props.setMode("deepseek");
        props.setModel("m-z4");
        props.setApiKey("sk-z4-test-credential-001"); // 禁含 "mock" 子串（validateCredential 防呆）
        ModelResilienceSupport resilience = new ModelResilienceSupport(
                new ModelExceptionClassifier(), new ModelResilienceProperties());
        ModelObservabilityProperties callObs = new ModelObservabilityProperties();
        callObs.setEnabled(false);
        @SuppressWarnings("unchecked")
        ObjectProvider<ToolExecutionService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exec);
        RemoteAiChatService service = new RemoteAiChatService(chatModel, props,
                new DeepSeekChatAdapter(), resilience,
                new ModelCallRecorder(callObs, List.of()), "reasoner-z4", provider);

        AiChatResult result = service.chatWithTools(
                new ChatInvocation("你是设备维修助手", "加工中心冷却液不足报警怎么处理", List.of()),
                new ThinkingSettings(false, null, false),
                new ToolTurnRequest(List.of(), ctx));

        // ③ 行为断言：双跳收敛 + 回注载荷=真实 corpus SUCCESS 信封
        verify(chatModel, times(2)).call(any(Prompt.class));
        assertEquals(finalAnswer.getText(), result.content());
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        List<Message> second = prompts.getAllValues().get(1).getInstructions();
        ToolResponseMessage trm = second.stream()
                .filter(m -> m.getMessageType() == MessageType.TOOL)
                .map(m -> (ToolResponseMessage) m).findFirst().orElse(null);
        assertNotNull(trm, "第二轮 prompt 必须含工具结果回注（ToolResponseMessage）");
        String response = trm.getResponses().get(0).responseData();
        assertTrue(response.contains("\"dataSource\":\"corpus\""), "回注必须携带实际命中路，实测=" + response);
        assertTrue(response.contains("DOC-"), "SUCCESS 臂必须承载真实语料命中标识");

        // ④ TOOL_CALL 审计事件 = 真实记录（非伪造）：D-47-001 修复后 resultCount=实际命中数
        assertEquals(1, sink.size());
        ToolAuditRecord toolCall = sink.get(0);
        assertEquals(ToolOutcome.SUCCESS, toolCall.outcome());
        assertEquals("search_fault_manual", toolCall.toolName());
        assertEquals("AVAILABLE", toolCall.dataOrigin());
        assertEquals("corpus", toolCall.dataSource());
        assertEquals("trace-z4-chain", toolCall.traceId());
        assertNotNull(toolCall.resultCount());
        assertTrue(toolCall.resultCount() >= 1 && toolCall.resultCount() <= 5,
                "D-47-001：resultCount=信封实际命中数（禁恒 1），实测=" + toolCall.resultCount());
        assertEquals(new ObjectMapper().readTree(response).path("resultCount").asInt(),
                toolCall.resultCount(), "审计计数与回注载荷一致（同源）");

        // ⑤ 链文件落盘：MODEL_CALL → TOOL_CALL → MODEL_CALL，同 traceId、evidenceSeq 递增
        ObjectNode e1 = MAPPER.createObjectNode();
        e1.put("event", "MODEL_CALL");
        e1.put("evidenceSeq", 1);
        e1.put("traceId", "trace-z4-chain");
        e1.put("round", 1);
        e1.put("mode", "MOCK_PORT"); // 诚实注记：stub 编排非真实模型观测（D46 R02 OB-2 已另行闭环）
        e1.put("decision", "TOOL_CALL");
        e1.put("toolName", ToolNames.SEARCH_FAULT_MANUAL);
        Map<String, Object> tc = new LinkedHashMap<>(toolCall.toOrderedMap());
        tc.put("evidenceSeq", 2);
        ObjectNode e2 = MAPPER.valueToTree(tc);
        ObjectNode e3 = MAPPER.createObjectNode();
        e3.put("event", "MODEL_CALL");
        e3.put("evidenceSeq", 3);
        e3.put("traceId", "trace-z4-chain");
        e3.put("round", 2);
        e3.put("mode", "MOCK_PORT");
        e3.put("decision", "FINAL");
        e3.put("contentChars", finalAnswer.getText().length());

        StringBuilder jsonl = new StringBuilder();
        for (ObjectNode n : List.of(e1, e2, e3)) {
            jsonl.append(MAPPER.writeValueAsString(n)).append('\n');
        }
        Path dir = ToolTestSupport.d55Evidence("chain");
        Path file = dir.resolve("chain-events.jsonl");
        ToolTestSupport.writeUtf8(file, jsonl.toString());
        List<String> lines = ToolTestSupport.readUtf8Lines(file);
        assertEquals(3, lines.size());
        assertEquals(List.of("MODEL_CALL", "TOOL_CALL", "MODEL_CALL"),
                lines.stream().map(l -> {
                    try {
                        return MAPPER.readTree(l).path("event").asText();
                    } catch (Exception ex) {
                        throw new AssertionError(ex);
                    }
                }).toList());
        assertEquals(Set.of("trace-z4-chain"),
                lines.stream().map(l -> {
                    try {
                        return MAPPER.readTree(l).path("traceId").asText();
                    } catch (Exception ex) {
                        throw new AssertionError(ex);
                    }
                }).collect(java.util.stream.Collectors.toSet()));
    }
}

