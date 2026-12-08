package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthRole;
import com.zl.d55.device.dto.FaultTicketCandidate;
import com.zl.d55.device.model.CandidateStatus;
import com.zl.d55.device.model.InformationSource;
import com.zl.d55.device.model.TicketCategory;
import com.zl.d55.history.ChatHistoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * T3 执行体面（任务书 §6 A 组越权 + Y 组边界，L1/L2 层：真 store+mock 历史）。
 *
 * <p>权限链断言纪律（KP7）：越权臂必须证「4030 非 5000 非 200 空」且
 * <b>读取动作 never()</b>——T3 数据源=会话候选投影，getContextWindow 的同型锁落为
 * {@code store.entriesOf} never()（口径差异登记双文档，语义=拒绝先于读取）。</p>
 */
class T3ExecutionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static FaultTicketCandidate candidate(String summary, String model, String faultCode) {
        return new FaultTicketCandidate(summary, TicketCategory.ELECTRICAL, model, faultCode,
                List.of("指示灯不亮"), List.of("采购批次"), "不确定项：现场照片缺失",
                CandidateStatus.CANDIDATE, InformationSource.SESSION_INFERRED);
    }

    /** 被测件：真 store（可 spy）+ mock 归属门禁 + enabled 开关参数化。 */
    private record Fixture(TicketCandidateStore store, ChatHistoryService history,
                           MaintenanceTicketTool tool) {
    }

    private Fixture fixture(boolean enabled, boolean spyStore) {
        TicketCandidateStore store = spyStore
                ? spy(new TicketCandidateStore()) : new TicketCandidateStore();
        // requireOwnedSession 非 void：默认 mock 返回 null=归属通过；拒绝臂各自 doThrow 覆写
        ChatHistoryService history = mock(ChatHistoryService.class);
        AccessProperties props = ToolTestSupport.enabledProps();
        return new Fixture(store, history,
                new MaintenanceTicketTool(store, history, props, enabled));
    }

    private static Map<String, Object> ctx(String userId, String sessionId) {
        return ToolExecutionService.controlledContext(
                ToolTestSupport.auth(userId, "t-1", "d-1", Set.of("*"), AuthRole.USER),
                null, "trace-t3", null, sessionId, "当轮消息");
    }

    private static MaintenanceTicketTool.ExecutionOutcome run(MaintenanceTicketTool tool,
                                                              String json) throws Exception {
        JsonNode node = MAPPER.readTree(json);
        return tool.query(new MaintenanceTicketTool.TicketArgs(
                text(node, "deviceSerial"), text(node, "faultCode"),
                text(node, "timeFrom"), text(node, "timeTo")), new ToolContext(ctx("u-a", "s-a")));
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).asText() : null;
    }

    // ===================== ticketRef 派生（D4） =====================

    @Test
    @DisplayName("D4 ticketRef：确定性纯函数 + CAND-<12hex> 形态 + 不同候选不同编号")
    void ticketRefDeterministic() {
        FaultTicketCandidate c1 = candidate("设备启动失败", "M-100", "E01");
        FaultTicketCandidate c2 = candidate("设备启动失败", "M-100", "E02");
        String ref = MaintenanceTicketTool.ticketRefOf(c1);
        assertEquals(ref, MaintenanceTicketTool.ticketRefOf(candidate(
                "  设备启动失败  ", "M-100", "E01")), "规范化串→trim 后恒等（L1 纯函数）");
        assertTrue(ref.matches("^CAND-[0-9a-f]{12}$"), "形态锚：" + ref);
        assertNotEqualsSame(ref, MaintenanceTicketTool.ticketRefOf(c2));
        assertTrue(ref.substring(5).matches("^[0-9a-f]{12}$"));
        assertFalse(MaintenanceTicketTool.ticketRefOf(c1).matches("^TK[0-9]{12}$"),
                "D3/H7 反证：禁伪造正式工单编号形态");
    }

    private static void assertNotEqualsSame(String a, String b) {
        assertFalse(a.equals(b), "不同规范化输入必须产生不同投影标识");
    }

    // ===================== 列表/详情双视图（D1） =====================

    @Test
    @DisplayName("D1 列表视图：本会话候选全量投影；faultCode 过滤命中/未命中=EMPTY NO_MATCH")
    void listViewAndFaultCodeFilter() throws Exception {
        Fixture f = fixture(true, false);
        FaultTicketCandidate c1 = candidate("启动失败", "M-100", "E01");
        FaultTicketCandidate c2 = candidate("散热异常", "M-200", "E07");
        f.store.record("s-a", c1, "HIGH");
        f.store.record("s-a", c2, "MEDIUM");

        var out = run(f.tool, "{\"deviceSerial\":\"ANYDEV-1\"}");
        assertEquals(ToolOutcome.SUCCESS, out.outcome());
        JsonNode payload = MAPPER.readTree(out.payloadJson());
        assertEquals(2, payload.path("resultCount").asInt());
        assertEquals(2, payload.path("items").size());
        String item0 = payload.path("items").get(0).toString();
        assertTrue(item0.contains("\"ticketRef\":\"CAND-"), "列表条目须携投影标识供详情寻址");

        var hit = run(f.tool, "{\"faultCode\":\"E07\"}");
        assertEquals(ToolOutcome.SUCCESS, hit.outcome());
        JsonNode hitPayload = MAPPER.readTree(hit.payloadJson());
        assertEquals(1, hitPayload.path("resultCount").asInt());
        assertEquals("散热异常", hitPayload.path("items").get(0)
                .path("symptomSummary").asText());

        var miss = run(f.tool, "{\"faultCode\":\"E99\"}");
        assertEquals(ToolOutcome.EMPTY, miss.outcome());
        assertEquals("NO_MATCH", MAPPER.readTree(miss.payloadJson())
                .path("reason").asText(), "EMPTY 非失败（H9）且与 Y-01 可区分");
    }

    @Test
    @DisplayName("D1 详情视图：CAND- 前缀经 deviceSerial 参数位进入（冻结 Schema 零扩展）")
    void detailsViewViaSchemaLegalParam() throws Exception {
        Fixture f = fixture(true, false);
        FaultTicketCandidate c = candidate("启动失败", "M-100", "E01");
        f.store.record("s-a", c, "HIGH");
        String ref = MaintenanceTicketTool.ticketRefOf(c);

        var out = run(f.tool, "{\"deviceSerial\":\"" + ref + "\"}");
        assertEquals(ToolOutcome.SUCCESS, out.outcome());
        JsonNode payload = MAPPER.readTree(out.payloadJson());
        assertEquals(ref, payload.path("ticketRef").asText());
        assertEquals("SESSION_PROJECTION", payload.path("ticketRefType").asText());
        assertFalse(payload.path("formalTicket").asBoolean(), "D4/H7：禁冒充正式工单");
        assertEquals("CANDIDATE_PROJECTION", payload.path("origin").asText(), "H7 origin 恒定");

        // C-02/D5：出参键集 = 11 白名单 + 3 结构位，逐键核对（confidenceLevel 有源在位）
        Set<String> business = Set.of("symptomSummary", "ticketCategory", "deviceModel",
                "faultCode", "observedSymptoms", "missingInformation", "uncertaintyNote",
                "candidateStatus", "confidenceLevel", "sourceType", "origin");
        Set<String> structural = Set.of("ticketRef", "ticketRefType", "formalTicket",
                "projectionType");
        List<String> unexpected = new ArrayList<>();
        payload.fieldNames().forEachRemaining(k -> {
            if (!business.contains(k) && !structural.contains(k)) {
                unexpected.add(k);
            }
        });
        assertEquals(List.of(), unexpected, "白名单外键出现（H1 敏感字段最小化被破）");
    }

    // ===================== Y 组 =====================

    @Test
    @DisplayName("Y-01 无候选会话=EMPTY+200 语义（非失败），reason 与 Y-02 可区分")
    void emptySession() throws Exception {
        Fixture f = fixture(true, false);
        var out = run(f.tool, "{\"faultCode\":\"E01\"}");
        assertEquals(ToolOutcome.EMPTY, out.outcome());
        assertNull(out.errorCode(), "EMPTY 非错误态（H9 不混淆）");
        assertEquals("NO_CANDIDATES_IN_SESSION",
                MAPPER.readTree(out.payloadJson()).path("reason").asText());
    }

    @Test
    @DisplayName("Y-02 合法 ticketRef 不在本会话候选集=NOT_FOUND 语义（禁与存储异常混淆）")
    void ticketRefNotFoundDistinctFromStorageError() throws Exception {
        Fixture f = fixture(true, false);
        f.store.record("s-a", candidate("其他", "M-1", "E00"), "LOW");
        var out = run(f.tool, "{\"deviceSerial\":\"CAND-000000000000\"}");
        assertEquals(ToolOutcome.EMPTY, out.outcome(), "5000 族缺席=非存储异常");
        JsonNode payload = MAPPER.readTree(out.payloadJson());
        assertEquals("TICKET_REF_NOT_FOUND", payload.path("reason").asText());
        assertNotEqualsSame(payload.path("reason").asText(), "NO_CANDIDATES_IN_SESSION");
    }

    @Test
    @DisplayName("Y-03 ticketRef 非法后缀（非 12hex）=4001；schema 宽 pattern 由此兜底")
    void malformedTicketRef() throws Exception {
        Fixture f = fixture(true, false);
        var out = run(f.tool, "{\"deviceSerial\":\"CAND-zzzzzzzzzzzz\"}");
        assertEquals(ToolOutcome.INVALID_ARGS, out.outcome());
        assertEquals("4001", out.errorCode());
    }

    @Test
    @DisplayName("Y-11 ticketRef 大小写变体（cand- 前缀/大写 hex 后缀）须分派详情视图并回显规范形")
    void ticketRefCaseVariants() throws Exception {
        Fixture f = fixture(true, false);
        FaultTicketCandidate c = candidate("启动失败", "M-100", "E01");
        String canonical = MaintenanceTicketTool.ticketRefOf(c);
        f.store.record("s-a", c, "HIGH");
        // 变体①前缀小写：修复前 startsWith 失配→被列表视图静默吞并（items 数组），属误答
        var out1 = run(f.tool, "{\"deviceSerial\":\"cand-" + canonical.substring(5) + "\"}");
        assertEquals(ToolOutcome.SUCCESS, out1.outcome(), "小写前缀必须分派至详情视图");
        JsonNode p1 = MAPPER.readTree(out1.payloadJson());
        assertEquals("TICKET_REF", p1.path("projectionType").asText());
        assertFalse(p1.has("items"), "误走列表视图=吞并语义，回归禁止");
        assertEquals(canonical, p1.path("ticketRef").asText(), "出参恒回显规范形（禁回显输入变体）");
        // 变体②后缀大写：12hex 大小写等价命中（sha12 值同一，无歧义合并）
        var out2 = run(f.tool,
                "{\"deviceSerial\":\"CAND-" + canonical.substring(5).toUpperCase() + "\"}");
        assertEquals(ToolOutcome.SUCCESS, out2.outcome());
        assertEquals(canonical, MAPPER.readTree(out2.payloadJson()).path("ticketRef").asText());
    }

    @Test
    @DisplayName("Y-06/D6 开关 false=DISABLED 显式回断（禁静默空），且位于读取之前")
    void disabledStateExplicitRefusal() throws Exception {
        Fixture f = fixture(false, true);
        var out = run(f.tool, "{\"faultCode\":\"E01\"}");
        assertEquals(ToolOutcome.DISABLED, out.outcome());
        assertEquals("TOOL_DISABLED", MAPPER.readTree(out.payloadJson()).path("error").asText());
        assertNull(out.errorCode(), "DISABLED 非权限/参数失败，无 deny-code 语义");
        verify(f.store, never()).entriesOf(anyString());
        verify(f.history, never()).requireOwnedSession(anyString(), anyString());
    }

    @Test
    @DisplayName("Y-07 uncertaintyNote 身份证/手机号样式出参脱敏（LogMaskingUtils 口径修正件）")
    void contentPatternMasking() throws Exception {
        Fixture f = fixture(true, false);
        FaultTicketCandidate leaky = new FaultTicketCandidate("启动失败",
                TicketCategory.UNKNOWN, "M-100", "E01",
                List.of("客户 13812345678 来电"), List.of(),
                "联系人身份证 50010119900101123X，手机 13900001111",
                CandidateStatus.CANDIDATE, InformationSource.USER_STATED);
        f.store.record("s-a", leaky, "HIGH");
        var out = run(f.tool, "{\"deviceSerial\":\"DEV-0001\"}");
        String payload = out.payloadJson();
        assertFalse(payload.contains("13812345678"), "手机号未脱敏");
        assertFalse(payload.contains("50010119900101123X"), "身份证未脱敏");
        assertFalse(payload.contains("13900001111"), "手机号未脱敏");
        assertTrue(payload.contains("**********"), "掩码形态在位");
    }

    @Test
    @DisplayName("Y-08/D5 置信度无源=字段显式缺省+missingInformation 标注，禁假 HIGH")
    void confidenceLevelNoFakeDefault() throws Exception {
        Fixture f = fixture(true, false);
        f.store.record("s-a", candidate("启动失败", "M-100", "E01"), null);
        var out = run(f.tool, "{\"faultCode\":\"E01\"}");
        JsonNode item = MAPPER.readTree(out.payloadJson()).path("items").get(0);
        assertFalse(item.has("confidenceLevel"), "缺源必须缺省，禁假 HIGH");
        assertTrue(item.path("missingInformation").toString().contains("confidenceLevel"),
                "缺口须在 missingInformation 显式标注（D5）");
    }

    @Test
    @DisplayName("Y-09 出参零命中：order_info 列/租户 ID/ownerId 不入模型可见面（H2/H7）")
    void noBackendIdentityLeak() throws Exception {
        Fixture f = fixture(true, false);
        f.store.record("s-a", candidate("启动失败", "M-100", "E01"), "HIGH");
        var out = run(f.tool, "{\"faultCode\":\"E01\"}");
        String payload = out.payloadJson();
        for (String banned : List.of("order_info", "tenantId", "ownerId", "t-1", "u-a")) {
            assertFalse(payload.contains(banned), "出参泄漏位命中: " + banned);
        }
    }

    // ===================== A 组 =====================

    @Test
    @DisplayName("A-01 同用户跨会话：仅本会话候选可见（会话隔离=store 键空间）")
    void crossSessionIsolation() throws Exception {
        Fixture f = fixture(true, false);
        f.store.record("s-a", candidate("A会话候选", "M-A", "E01"), "HIGH");
        f.store.record("s-b", candidate("B会话候选", "M-B", "E02"), "HIGH");
        var out = run(f.tool, "{\"deviceSerial\":\"DEV-0001\"}");
        JsonNode payload = MAPPER.readTree(out.payloadJson());
        assertEquals(1, payload.path("resultCount").asInt());
        assertEquals("A会话候选", payload.path("items").get(0)
                .path("symptomSummary").asText());
        assertFalse(out.payloadJson().contains("B会话候选"));
    }

    @Test
    @DisplayName("A-02/KP7 真臂：B 身份读 A 会话=4030（非 5000 非空），读取动作 never()")
    void crossUserDeniedBeforeRead() throws Exception {
        Fixture f = fixture(true, true);
        doThrow(new IllegalArgumentException("会话不存在或无权访问"))
                .when(f.history).requireOwnedSession("u-b", "s-a");
        Map<String, Object> values = ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-b", "t-2", "d-2", Set.of("*"), AuthRole.USER),
                null, "trace-t3b", null, "s-a", "查");
        var out = f.tool.query(new MaintenanceTicketTool.TicketArgs("DEV-0001", null, null, null),
                new ToolContext(values));
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals("4030", out.errorCode(), "KP7 判据：4030 而非 5000/200 空");
        verify(f.store, never()).entriesOf(anyString());
    }

    @Test
    @DisplayName("A-03 跨租户：同归属门禁向量 4030，禁返部分结果")
    void crossTenantDeniedNoPartial() throws Exception {
        Fixture f = fixture(true, true);
        doThrow(new IllegalArgumentException("会话不存在或无权访问"))
                .when(f.history).requireOwnedSession("u-x", "s-a");
        Map<String, Object> values = ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-x", "t-OTHER", "d-9", Set.of("*"), AuthRole.USER),
                null, "trace-t3t", null, "s-a", "查");
        var out = f.tool.query(new MaintenanceTicketTool.TicketArgs(null, "E01", null, null),
                new ToolContext(values));
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals("4030", out.errorCode());
        assertFalse(out.payloadJson().contains("items"), "部分结果=违规");
        verify(f.store, never()).entriesOf(anyString());
    }

    @Test
    @DisplayName("H2 fail-closed：enabled 态缺 AuthContext=DENIED，禁降级匿名读")
    void missingAuthContextFailClosed() {
        Fixture f = fixture(true, true);
        Map<String, Object> values = new java.util.HashMap<>();
        values.put(ToolContextKeys.TOOL_CTX_SESSION_ID, "s-a");
        var out = f.tool.query(new MaintenanceTicketTool.TicketArgs("DEV-1", null, null, null),
                new ToolContext(values));
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertTrue(out.contextFailure());
        verify(f.store, never()).entriesOf(anyString());
    }

    // ===================== 容量守卫（L1） =====================

    @Test
    @DisplayName("store 容量：单会话超上限丢最旧（投影=近期候选集语义）")
    void storeCapacityGuard() {
        TicketCandidateStore store = new TicketCandidateStore();
        for (int i = 0; i < TicketCandidateStore.MAX_ENTRIES_PER_SESSION + 5; i++) {
            store.record("s-cap", candidate("候选-" + i, "M-1", "E0" + i), "LOW");
        }
        List<TicketCandidateStore.Entry> entries = store.entriesOf("s-cap");
        assertEquals(TicketCandidateStore.MAX_ENTRIES_PER_SESSION, entries.size());
        assertEquals("候选-5", entries.get(0).candidate().symptomSummary(), "最旧先丢");
    }
}

