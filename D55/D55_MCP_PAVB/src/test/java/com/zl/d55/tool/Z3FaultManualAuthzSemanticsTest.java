package com.zl.d55.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.*;
import com.zl.d55.knowledge.KnowledgeCorpus;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.rag.model.RetrievalStatus;
import com.zl.d55.rag.retrieval.RagRetrievalQuery;
import com.zl.d55.rag.retrieval.RagRetrievalResult;
import com.zl.d55.rag.retrieval.RagRetrievalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.vectorstore.filter.Filter;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Z3（Y2/C08 权限检索阶段生效 + Y3/C09 空败分道 + A5/A6 + O-D46-5 双键收敛）：
 * 语义正确性与诚实归因主战场。
 *
 * <p>权限证据<b>分层</b>（D6/熔断 5/6）：片段级过滤只有向量谓词路可证——本类做<b>结构证明</b>
 * （三键 AND 组合 + 装配先于 similaritySearch 的行序断言）；corpus chunk 实测无 tenant/dept/device
 * 字段，本路只能证工具级门禁 DENY，<b>禁表述为片段级过滤已实现</b>。向量表 0 行导致的 EMPTY
 * 属数据面事实（Y3 注明），与权限拒绝（DENIED 4030）、后端失败（BACKEND_FAIL 5000）互不冒充。</p>
 */
class Z3FaultManualAuthzSemanticsTest {

    private KnowledgeRetrievalService realCorpusService() {
        KnowledgeProperties props = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        return new KnowledgeRetrievalService(corpus, props);
    }

    private FaultManualSearchTool tool(KnowledgeRetrievalService krs, RagRetrievalService rrs,
                                       String route, AccessProperties access) {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource(route);
        return new FaultManualSearchTool(krs, rrs, props, access);
    }

    private ToolAuditRecorder recorder() {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        return spy(new ToolAuditRecorder(obs));
    }

    // ---------------- Y2 / C08 权限检索阶段生效 ----------------

    @Test
    @DisplayName("Y2 结构证明（向量路）：谓词含 tenantId/deptId/deviceId 三键 AND 组合（Top-K 前下推面）")
    void vectorPredicateThreeKeysAndCombined() {
        AccessProperties props = new AccessProperties();
        props.setEnabled(true);
        props.setWildcardSentinel("*");
        AccessPolicyService policy = new AccessPolicyService(props, mock(DocumentScopeRepository.class));
        AuthContext user = new AuthContext("u-y2", "t-y2", "d-y2", Set.of("EQ1000001"), AuthRole.USER);

        Filter.Expression pred = policy.vectorPredicate(user);
        // AST 实型 javap 实证：Expression(ExpressionType type, Operand left, Operand right)，无 operator()
        assertEquals(Filter.ExpressionType.AND, pred.type(), "谓词根必须是 AND 组合（Top-K 前下推面）");
        Set<String> keys = new HashSet<>();
        collectKeys(pred, keys);
        assertTrue(keys.contains(AccessPolicyService.KEY_TENANT), "缺 tenantId 键: " + keys);
        assertTrue(keys.contains(AccessPolicyService.KEY_DEPT), "缺 deptId 键: " + keys);
        assertTrue(keys.contains(AccessPolicyService.KEY_DEVICE), "缺 deviceId 键: " + keys);

        // 业务条件与权限条件 AND 合并（andWithAccess 单一代数源）：null 业务=纯权限谓词三键
        Filter.Expression merged = policy.andWithAccess(null, user);
        assertNotNull(merged);
        Set<String> mergedKeys = new HashSet<>();
        collectKeys(merged, mergedKeys);
        assertEquals(keys, mergedKeys, "null 业务条件合并后=纯权限谓词（代数同源，键集不漂移）");
    }

    /** Filter AST 键收集：递归 Expression/Group（1.1.8 实型，Group 持 content 单表达式）。 */
    private static void collectKeys(Filter.Operand node, Set<String> out) {
        if (node instanceof Filter.Key k) {
            out.add(k.key());
        } else if (node instanceof Filter.Expression e) {
            collectKeys(e.left(), out);
            collectKeys(e.right(), out);
        } else if (node instanceof Filter.Group g) {
            collectKeys(g.content(), out);
        }
    }

    static void collectKeysPublic(Filter.Expression exp, Set<String> out) {
        collectKeys(exp, out);
    }

    @Test
    @DisplayName("Y2 结构证明（装配位点）：filterExpression 装配行先于 similaritySearch 行（Top-K 前）")
    void filterAssembledBeforeTopK() throws Exception {
        Path svc = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (svc != null && !Files.isDirectory(svc.resolve("D55"))) {
            svc = svc.getParent();
        }
        assertNotNull(svc);
        List<String> lines = Files.readAllLines(
                svc.resolve("D55/D55_ToolCalling_SA/src/main/java/com/zl/d55/document/retrieval/SimilaritySearchService.java"),
                StandardCharsets.UTF_8);
        int assemble = -1;
        int search = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (assemble < 0 && lines.get(i).contains("builder.filterExpression(")) {
                assemble = i;
            }
            if (search < 0 && lines.get(i).contains("vectorStore.similaritySearch(")) {
                search = i;
            }
        }
        assertTrue(assemble >= 0 && search >= 0, "两处装配行必须存在（装配结构漂移即本锁红灯）");
        assertTrue(assemble < search, "权限谓词必须在 similaritySearch（Top-K 执行）之前装配，实测 "
                + assemble + " vs " + search);
    }

    @Test
    @DisplayName("Y2 corpus 路（D6 分层）：enabled 缺服务端上下文=DENIED 4030 零命中；禁表述为片段级过滤")
    void corpusToolLevelGateDenies() {
        AccessProperties enabled = ToolTestSupport.enabledProps();
        FaultManualSearchTool t = tool(realCorpusService(), mock(RagRetrievalService.class),
                "corpus", enabled);
        // enabled 态 ctx 无 AuthContext/PermissionScope → fail-closed DENIED（工具级门禁）
        FaultManualSearchTool.SearchOutcome denied = t.search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.DENIED, denied.outcome());
        assertEquals("4030", denied.errorCode());
        assertTrue(denied.contextFailure());
        assertNull(denied.dataSource(), "DENIED 终态无命中路标签（审计回落注册值）");
        // D6 诚实声明断言面：corpus 分片字段实测无权限键（若未来加字段，本锁提示更新语义）
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), new KnowledgeProperties());
        corpus.load();
        String fields = corpus.allChunks().get(0).toString();
        assertTrue(!fields.contains("tenant") && !fields.contains("dept") && !fields.contains("device"),
                "corpus 路权限语义=工具级门禁；此前提被数据面变更打破时必须重新裁决 D6");
    }

    // ---------------- Y3 / C09 空与失败分道 ----------------

    @Test
    @DisplayName("Y3-1 corpus 无匹配=EMPTY(200, errorCode=null, resultCount=0)，绝不落 FAILED")
    void corpusNoMatchIsEmptyNotFailed() throws Exception {
        // 词面经语料核查：bigram 企鹅/鹅滑/滑雪/雪板 在 knowledge JSON 中零出现（score=0→空）
        // （首版误用「冰箱滤芯」被词面命中判 SUCCESS——选词教训入 state）
        FaultManualSearchTool.SearchOutcome out = tool(realCorpusService(),
                mock(RagRetrievalService.class), "corpus", new AccessProperties()).search(
                new FaultManualSearchTool.FaultManualArgs("企鹅滑雪板", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.EMPTY, out.outcome());
        assertNull(out.errorCode(), "空结果 errorCode 必须 null（非 0 非 5000）");
        assertEquals(0, out.resultCount());
        assertEquals(0, new ObjectMapper().readTree(out.payloadJson()).path("resultCount").asInt());
    }

    @Test
    @DisplayName("Y3-2/A6 向量路 FAILED=BACKEND_FAIL 5000，禁降级 corpus 全表（corpus 服务零调用）")
    void ragFailureNeverDegradesToCorpus() {
        KnowledgeRetrievalService krs = mock(KnowledgeRetrievalService.class);
        RagRetrievalService rrs = mock(RagRetrievalService.class);
        when(rrs.retrieve(any(RagRetrievalQuery.class))).thenReturn(
                new RagRetrievalResult(RetrievalStatus.FAILED, List.of(), "检索服务执行失败，请稍后重试"));
        FaultManualSearchTool.SearchOutcome out = tool(krs, rrs, "rag_vector_store",
                new AccessProperties()).search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.BACKEND_FAIL, out.outcome());
        assertEquals("5000", out.errorCode());
        verify(krs, never()).search(any()); // 熔断：禁降级全表
    }

    @Test
    @DisplayName("Y3-3 向量表 0 行→EMPTY 且 dataSource=rag_vector_store（数据面归因，禁表述为权限生效）")
    void ragEmptyTableIsDataPlaneEmpty() {
        RagRetrievalService rrs = mock(RagRetrievalService.class);
        when(rrs.retrieve(any(RagRetrievalQuery.class))).thenReturn(
                new RagRetrievalResult(RetrievalStatus.EMPTY, List.of(), null));
        FaultManualSearchTool.SearchOutcome out = tool(mock(KnowledgeRetrievalService.class),
                rrs, "rag_vector_store", new AccessProperties()).search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.EMPTY, out.outcome());
        assertEquals("rag_vector_store", out.dataSource(), "0 行表如实记路（EMPTY 归因数据面非权限）");
        assertNull(out.errorCode());
    }

    @Test
    @DisplayName("Y3-4 检索服务抛异常=BACKEND_FAIL 5000（fail-closed，禁 catch-all 冒充空结果）")
    void serviceThrowIsBackendFail() {
        KnowledgeRetrievalService krs = mock(KnowledgeRetrievalService.class);
        when(krs.search(any())).thenThrow(new IllegalStateException("corpus IO boom"));
        FaultManualSearchTool.SearchOutcome out = tool(krs, mock(RagRetrievalService.class),
                "corpus", new AccessProperties()).search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.BACKEND_FAIL, out.outcome());
        assertEquals("5000", out.errorCode());
    }

    // ---------------- 审计忠实 + A5 + O-D46-5 双键 ----------------

    @Test
    @DisplayName("C15/H7 T2 审计=AVAILABLE + dataSource=corpus 实际路（T1 串值缺陷不回退）+ 双键恒等式")
    void t2AuditFaithfulAndAttemptKeysConverged() {
        ToolAuditRecorder rec = recorder();
        ToolExecutionService svc = new ToolExecutionService(mock(DeviceStatusTool.class),
                realToolCorpus(), new ToolInputValidator(), rec, ToolTestSupport.enabledProps());
        // execute 实签名五参：(toolName, rawInputJson, contextValues, traceId, priorCalls)
        ToolExecutionService.ToolInvocationResult r = svc.execute(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却液不足\"}", ctxFor("trace-c15"), "trace-c15", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        ArgumentCaptor<ToolAuditRecord> cap = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(rec, times(1)).emit(cap.capture());
        ToolAuditRecord audit = cap.getValue();
        assertEquals("search_fault_manual", audit.toolName());
        assertEquals("AVAILABLE", audit.dataOrigin(), "H7：T2 禁串 T1 的 DERIVED");
        assertEquals("corpus", audit.dataSource(), "D8：实际命中路");
        assertEquals("R1", audit.riskLevel());
        assertEquals("ENABLED", audit.authzMode());
        // O-D46-5 唯一口径：attempt=总枪数≥1；retryCount=attempt-1 仅当 attempt>1，否则 null
        assertNotNull(audit.attempt());
        assertTrue(audit.attempt() >= 1);
        if (audit.attempt() == 1) {
            assertNull(audit.retryCount(), "单枪成功不得伪造 retryCount=0");
        } else {
            assertEquals(audit.attempt() - 1, audit.retryCount());
        }
    }

    @Test
    @DisplayName("A5 disabled 态：门禁跳过语义继承，审计 authzMode=DISABLED 仍落")
    void disabledModeStillAudits() {
        ToolAuditRecorder rec = recorder();
        AccessProperties disabled = new AccessProperties(); // enabled=false
        ToolExecutionService svc = new ToolExecutionService(mock(DeviceStatusTool.class),
                realToolCorpus(), new ToolInputValidator(), rec, disabled);
        ToolExecutionService.ToolInvocationResult r = svc.execute(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却液不足\"}", Map.of(), "trace-a5", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome(), "disabled 态跳过工具级门禁（与 T1 A5 同语义）");
        ArgumentCaptor<ToolAuditRecord> cap = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(rec).emit(cap.capture());
        assertEquals("DISABLED", cap.getValue().authzMode());
        assertEquals("corpus", cap.getValue().dataSource());
    }

    private FaultManualSearchTool realToolCorpus() {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        return new FaultManualSearchTool(realCorpusService(), mock(RagRetrievalService.class),
                props, new AccessProperties());
    }

    private Map<String, Object> ctxFor(String traceId) {
        var auth = ToolTestSupport.auth("u-z3", "t-z3", "d-z3", Set.of("*"), AuthRole.USER);
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                traceId, 5000L, "s-z3", null);
    }
}


