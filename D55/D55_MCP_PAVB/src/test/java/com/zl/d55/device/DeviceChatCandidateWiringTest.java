package com.zl.d55.device;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.device.dto.DeviceChatRequest;
import com.zl.d55.device.dto.FaultTicketCandidate;
import com.zl.d55.device.model.*;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.history.model.ChatSession;
import com.zl.d55.prompt.PromptTemplateService;
import com.zl.d55.prompt.model.PromptTemplateEntity;
import com.zl.d55.service.AiChatResult;
import com.zl.d55.service.AiChatService;
import com.zl.d55.service.ChatInvocation;
import com.zl.d55.service.ThinkingSettings;
import com.zl.d55.tool.MaintenanceTicketTool;
import com.zl.d55.tool.TicketCandidateStore;
import com.zl.d55.tool.ToolExecutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * D49 T3 数据源接线面（R02 F-01 覆盖缺口修复件）：{@link DeviceChatService#handle} L108
 * {@code candidateStore.record(...)} 是候选投影<b>唯一生产者</b>，R01 全测试目录对该类零引用
 * （与 D47 R02「生产类零覆盖」同型教训），本类以真 store + mock 六依赖锁定接线语义。
 *
 * <p>断言纪律：W1 字段一致性（candidate/confidenceLevel/createdAt 逐位）；W2 D5 双源之 null
 * 传播并端到端消费（T3 列表视图缺省臂）；W3 非候选轮不落条目；W4 异常轮 failTurn 闭环且
 * store 零残留（禁半写投影）。</p>
 */
class DeviceChatCandidateWiringTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SID = "s-wire-1";

    private TicketCandidateStore store;
    private ChatHistoryService historyService;
    private ClarificationService clarificationService;
    private FaultTicketCandidateService candidateService;
    private AiChatService aiChatService;
    private DeviceChatService service;

    private static FaultTicketCandidate candidate(String summary, String faultCode) {
        return new FaultTicketCandidate(summary, TicketCategory.ELECTRICAL, "M-100", faultCode,
                List.of("指示灯不亮"), List.of("采购批次"), "不确定项：现场照片缺失",
                CandidateStatus.CANDIDATE, InformationSource.SESSION_INFERRED);
    }

    private static ClarificationService.ClarificationResult clarify(
            ConfidenceLevel level) {
        return new ClarificationService.ClarificationResult(false, List.of("采购批次"),
                null, "不确定项：现场照片缺失", level, false);
    }

    @BeforeEach
    void setUp() {
        store = new TicketCandidateStore();
        PromptTemplateService promptTemplateService = mock(PromptTemplateService.class);
        historyService = mock(ChatHistoryService.class);
        DeviceInformationExtractor extractor = mock(DeviceInformationExtractor.class);
        clarificationService = mock(ClarificationService.class);
        candidateService = mock(FaultTicketCandidateService.class);
        aiChatService = mock(AiChatService.class);
        service = new DeviceChatService(promptTemplateService, historyService, extractor,
                clarificationService, candidateService, store, aiChatService);

        PromptTemplateEntity template = mock(PromptTemplateEntity.class);
        when(template.getTemplateId()).thenReturn("tpl-dev-1");
        when(template.getVersion()).thenReturn(3);
        when(promptTemplateService.resolveEnabledRoleTemplate(anyString())).thenReturn(template);
        when(promptTemplateService.render(any(), any())).thenReturn("system-prompt");

        ChatSession session = new ChatSession();
        session.setSessionId(SID);
        when(historyService.startTurn(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(new ChatHistoryService.TurnStart(session, null));
        when(historyService.getContextWindow(anyString())).thenReturn(List.of());
        when(extractor.build(any(), any())).thenReturn(mock(DeviceInformation.class));
        when(aiChatService.chat(any(ChatInvocation.class), any(ThinkingSettings.class)))
                .thenReturn(new AiChatResult(
                        "mock", "qwen-test", true, false, "正常答复正文", null));
    }

    private DeviceChatRequest request(String message) {
        return new DeviceChatRequest("device_customer_service", null, message, Map.of());
    }

    @Test
    @DisplayName("W1 候选轮：store 落 1 条目且 candidate/confidenceLevel/createdAt 逐位一致")
    void candidateRoundRecordedFaithfully() {
        FaultTicketCandidate c = candidate("启动失败", "E01");
        when(clarificationService.evaluate(any())).thenReturn(clarify(ConfidenceLevel.HIGH));
        when(candidateService.build(any(), any())).thenReturn(c);

        service.handle(request("设备启动不起来了"), "u-1");

        List<TicketCandidateStore.Entry> entries = store.entriesOf(SID);
        assertEquals(1, entries.size(), "接线断链=投影零条目，T3 永远 EMPTY");
        TicketCandidateStore.Entry e = entries.get(0);
        assertEquals(c, e.candidate(), "条目候选必须与本轮构建结果恒等（禁旁路重建）");
        assertEquals("HIGH", e.confidenceLevel(), "D5 双源之二：澄清枚举名直传");
        assertNotNull(e.createdAt(), "生成时刻为 D45 过滤参数参考位");
    }

    @Test
    @DisplayName("W2 confidenceLevel null → Entry null，且 T3 列表投影走 D5 缺省臂（禁假 HIGH）")
    void nullConfidencePropagatesToT3DefaultArm() throws Exception {
        when(clarificationService.evaluate(any())).thenReturn(clarify(null));
        when(candidateService.build(any(), any())).thenReturn(candidate("散热异常", "E07"));
        service.handle(request("设备风扇很响"), "u-1");

        assertEquals(1, store.entriesOf(SID).size());
        assertNull(store.entriesOf(SID).get(0).confidenceLevel());

        AccessProperties props = new AccessProperties();
        props.setEnabled(true);
        props.setDenyCode(4030);
        props.setWildcardSentinel("*");
        MaintenanceTicketTool tool = new MaintenanceTicketTool(store,
                mock(ChatHistoryService.class), props, true);
        Map<String, Object> ctx = ToolExecutionService.controlledContext(
                new AuthContext("u-1", "t-1", "d-1", Set.of("*"), AuthRole.USER),
                null, "trace-wire", null, SID, "查询工单");
        var out = tool.query(new MaintenanceTicketTool.TicketArgs(null, null, null, null),
                new ToolContext(ctx));
        assertEquals(com.zl.d55.tool.ToolOutcome.SUCCESS, out.outcome());
        JsonNode payload = MAPPER.readTree(out.payloadJson());
        assertFalse(payload.path("items").get(0).has("confidenceLevel"),
                "null 置信度必须字段缺省（假 HIGH=违规）");
        String missing = payload.path("items").get(0).path("missingInformation").toString();
        assertTrue(missing.contains("confidenceLevel"), "缺口声明必须并入 missingInformation（D5）");
    }

    @Test
    @DisplayName("W3 非候选轮（build=null）：store 不落条目（record 守卫，禁伪条目）")
    void nullCandidateLeavesNoEntry() {
        when(clarificationService.evaluate(any())).thenReturn(clarify(ConfidenceLevel.MEDIUM));
        when(candidateService.build(any(), any())).thenReturn(null);
        service.handle(request("随便聊聊"), "u-1");
        assertEquals(0, store.entriesOf(SID).size());
    }

    @Test
    @DisplayName("W4 模型调用异常轮：failTurn 闭环、异常上抛、store 零残留（禁半写投影）")
    void exceptionRoundLeavesStoreClean() {
        when(clarificationService.evaluate(any())).thenReturn(clarify(ConfidenceLevel.HIGH));
        when(aiChatService.chat(any(ChatInvocation.class), any(ThinkingSettings.class)))
                .thenThrow(new IllegalStateException("boom"));
        assertThrows(IllegalStateException.class, () -> service.handle(request("设备启动失败"), "u-1"));
        verify(historyService).failTurn(any(), eq("IllegalStateException"), eq("IllegalStateException"));
        assertEquals(0, store.entriesOf(SID).size(),
                "record 位于 chat 之后——异常轮必须无候选残留");
    }

    @Test
    @DisplayName("W5 同会话两轮候选：按时间序 2 条目（列表视图旧→新）")
    void multiRoundOrdering() {
        when(clarificationService.evaluate(any())).thenReturn(clarify(ConfidenceLevel.HIGH));
        when(candidateService.build(any(), any()))
                .thenReturn(candidate("启动失败", "E01"))
                .thenReturn(candidate("散热异常", "E07"));
        service.handle(request("第一轮"), "u-1");
        service.handle(request("第二轮"), "u-1");
        List<TicketCandidateStore.Entry> entries = store.entriesOf(SID);
        assertEquals(2, entries.size());
        assertEquals("E01", entries.get(0).candidate().faultCode());
        assertEquals("E07", entries.get(1).candidate().faultCode());
    }
}

