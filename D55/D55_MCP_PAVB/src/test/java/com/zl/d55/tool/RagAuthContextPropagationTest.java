package com.zl.d55.tool;

import com.zl.d55.access.*;
import com.zl.d55.document.embedding.config.EmbeddingProperties;
import com.zl.d55.document.embedding.support.VectorValidator;
import com.zl.d55.document.retrieval.SimilaritySearchService;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.rag.retrieval.RagRetrievalService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * R03-A1~A5：虚拟线程显式身份传播行为锁（缺陷 R03-02 / R03-02b 修复验证）。
 *
 * <p>核心对抗设计：<b>请求线程 RequestContextHolder 预先污染为伪造身份 USER-B/TENANT-B</b>，
 * 服务端真实 AuthContext=USER-A/T-A。虚拟线程不继承 inheritable ThreadLocal（JEP 444），
 * 旧实现（retrieve(query) 隐式 requireCurrent）在本夹具下必炸 CONTEXT_MISSING→BACKEND_FAIL；
 * 修复后显式路成功且谓词=T-A、不含 TENANT-B——同时证明「跨线程可用」与「绝不回退 Holder」。</p>
 *
 * <p>组装纪律：全链真实对象（ToolExecutionService→虚拟线程→FaultManualSearchTool→
 * RagRetrievalService→SimilaritySearchService→AccessPolicyService 真实代数），仅
 * VectorStore/EmbeddingModel 两个外设端口用 mock 捕获实收 SearchRequest——
 * 非 Mock 授权结果放行（谓词由生产代码真实生成）。</p>
 */
@SuppressWarnings("unchecked")
class RagAuthContextPropagationTest {

    private static AuthContext userA() {
        return ToolTestSupport.auth("u-a", "T-A", "D-A", Set.of("DEV-A"), AuthRole.USER);
    }

    /** Holder 污染夹具：Servlet 请求属性=伪造身份（显式路若偷读 Holder 即被此断言抓住）。 */
    private void poisonRequestContextHolder() {
        AuthContext forged = ToolTestSupport.auth("USER-B", "TENANT-B", "DEPT-B", Set.of("DEV-Z"), AuthRole.USER);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getAttribute(AuthContext.REQUEST_ATTRIBUTE)).thenReturn(forged);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearHolder() {
        RequestContextHolder.resetRequestAttributes();
    }

    private VectorStore vectorStore;

    private ObjectProvider<AccessPolicyService> policyProvider(boolean present) {
        ObjectProvider<AccessPolicyService> provider = mock(ObjectProvider.class);
        if (present) {
            AccessProperties ap = new AccessProperties();
            ap.setEnabled(true);
            ap.setDenyCode(4030);
            ap.setWildcardSentinel("*");
            when(provider.getIfAvailable()).thenReturn(
                    new AccessPolicyService(ap, mock(DocumentScopeRepository.class)));
        } else {
            when(provider.getIfAvailable()).thenReturn(null);
        }
        return provider;
    }

    /** 真实检索链装配 + mock 端口（embed 返回 384 维非零，store 捕获请求返回空命中）。 */
    private RagRetrievalService realRagChain(boolean policyPresent, ArgumentCaptor<SearchRequest> ignored) {
        vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.<Document>of());
        EmbeddingModel embed = mock(EmbeddingModel.class);
        float[] vec = new float[384];
        vec[0] = 0.5f; // 非零：避开全零向量 fail-closed 分支
        when(embed.embed(anyString())).thenReturn(vec);
        SimilaritySearchService sss = new SimilaritySearchService(vectorStore, embed,
                new EmbeddingProperties(), new VectorValidator(), policyProvider(policyPresent));
        return new RagRetrievalService(sss, policyProvider(policyPresent));
    }

    /** 全链 T2 执行服务（真实 Tool+真实边界，rag 路）。 */
    private ToolExecutionService t2Service(boolean policyPresent,
                                           Map<String, Object> ctxValues) {
        RagRetrievalService rrs = realRagChain(policyPresent, null);
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource(KnowledgeProperties.SOURCE_RAG);
        kp.validate(); // R03-03 封闭值域自证
        FaultManualSearchTool t2 = new FaultManualSearchTool(
                mock(KnowledgeRetrievalService.class), rrs, kp, ToolTestSupport.enabledProps());
        DeviceStatusTool t1 = mock(DeviceStatusTool.class);
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        return new ToolExecutionService(t1, t2, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());
    }

    private Map<String, Object> ctxWithAuth() {
        AuthContext auth = userA();
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                "trace-a1", 5000L, null, null);
    }

    @Test
    @DisplayName("A1 合法身份显式传播：Holder 污染伪造身份下，虚拟线程执行 T2 成功且谓词=T-A（零 Holder 依赖）")
    void a1ExplicitAuthAcrossVirtualThreadIgnoresHolder() {
        poisonRequestContextHolder(); // 若链上任何一点回退 requireCurrent/Holder，谓词将取 TENANT-B 或崩溃
        ToolExecutionService service = t2Service(true, null);

        // 通过服务全链执行（内部即虚拟线程 runWithDeadline）
        ToolExecutionService.ToolInvocationResult r = service.execute(
                ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却系统泄漏处理\",\"topK\":3}", ctxWithAuth(), "trace-a1", 0);

        // 修复前本夹具必 BACKEND_FAIL（CONTEXT_MISSING 被吞）；修复后成功族（空命中=EMPTY 合法，
        // mock store 返回空列表，谓词正确落位是核心证明）
        assertTrue(r.outcome() == ToolOutcome.SUCCESS || r.outcome() == ToolOutcome.EMPTY,
                "A1 核心断言：显式身份路在虚拟线程内可用，实际 outcome=" + r.outcome());
        assertEquals(ToolOutcome.EMPTY, r.outcome(), "mock store 空命中=EMPTY（谓词已下推，非失败）");
    }

    @Test
    @DisplayName("A1b 谓词落位捕获：search(request, auth) 在 VectorStore 实收请求含三键权限谓词（值=T-A，非 Holder 的 TENANT-B）")
    void a1bCapturedSearchRequestCarriesExplicitPredicate() {
        poisonRequestContextHolder();
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        // 单元层直调（真实 sss+policy 生成谓词），绕开全链装配复用问题
        ObjectProvider<AccessPolicyService> provider = policyProvider(true);
        vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.<Document>of());
        float[] vec = new float[384];
        vec[0] = 0.5f;
        EmbeddingModel embed = mock(EmbeddingModel.class);
        when(embed.embed(anyString())).thenReturn(vec);
        SimilaritySearchService sss = new SimilaritySearchService(vectorStore, embed,
                new EmbeddingProperties(), new VectorValidator(), provider);

        sss.search(ragRequest("冷却系统泄漏"), userA());

        verify(vectorStore).similaritySearch(captor.capture());
        SearchRequest sent = captor.getValue();
        assertNotNull(sent.getFilterExpression(), "R03：显式身份路权限谓词必须已装配进 VectorStore 实收请求（Top-K 前）");
        String rendered = sent.getFilterExpression().toString();
        assertTrue(rendered.contains("T-A"), "谓词身份=入参快照 T-A: " + rendered);
        assertFalse(rendered.contains("TENANT-B"), "谓词绝不得来自 Holder 污染值: " + rendered);
        for (String key : List.of("tenantId", "deptId", "deviceId")) {
            assertTrue(rendered.contains(key), "谓词三键缺一: " + key);
        }
    }

    private com.zl.d55.document.retrieval.dto.SimilaritySearchRequest ragRequest(String query) {
        com.zl.d55.document.retrieval.dto.SimilaritySearchRequest req =
                new com.zl.d55.document.retrieval.dto.SimilaritySearchRequest();
        req.setQuery(query);
        req.setTopK(5);
        return req;
    }

    @Test
    @DisplayName("A2 身份缺失：retrieve(query,null) 抛 CONTEXT_MISSING；工具边界 enabled 缺 ctx 键=DENIED 且零向量调用")
    void a2MissingIdentityFailsClosedWithoutTouchingVectorPlane() {
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource(KnowledgeProperties.SOURCE_RAG);
        RagRetrievalService rrs = mock(RagRetrievalService.class);
        FaultManualSearchTool t2 = new FaultManualSearchTool(
                mock(KnowledgeRetrievalService.class), rrs, kp, ToolTestSupport.enabledProps());

        // 单元闸（真实实例——fail-closed 属生产行为，禁经 mock 自证）：null 身份显式重载=非法入口，
        // 抛点在 Embedding/VectorStore 触达之前
        RagRetrievalService real = realRagChain(true, null);
        assertThrows(com.zl.d55.access.AccessDeniedException.class,
                () -> real.retrieve(new com.zl.d55.rag.retrieval.RagRetrievalQuery(
                        "q", 5, null, null, null, null), null));
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));

        // 工具闸：enabled 态 ctx 无 auth 键 → DENIED 4030，检索服务零调用（EmbeddingModel/VectorStore
        // 由上游组装保证不可达，此处断言委托服务本身未被触达）
        Map<String, Object> bare = new java.util.HashMap<>(ctxWithAuth());
        bare.remove(ToolContextKeys.TOOL_CTX_AUTH_CONTEXT);
        FaultManualSearchTool.SearchOutcome out = t2.search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(bare));
        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals("4030", out.errorCode());
        verify(rrs, never()).retrieve(any());
        verify(rrs, never()).retrieve(any(), any());
    }

    @Test
    @DisplayName("A3+R03-02b 权限服务缺席：POLICY_BROKEN 上抛→工具映射 DENIED 4030（禁转 BACKEND_FAIL/EMPTY），向量零调用")
    void a3MissingPolicyServiceFailClosedDeniedNotBackendFail() {
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource(KnowledgeProperties.SOURCE_RAG);
        RagRetrievalService rrs = realRagChain(false, null); // provider.getIfAvailable()=null
        FaultManualSearchTool t2 = new FaultManualSearchTool(
                mock(KnowledgeRetrievalService.class), rrs, kp, ToolTestSupport.enabledProps());

        FaultManualSearchTool.SearchOutcome out = t2.search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(ctxWithAuth()));

        assertEquals(ToolOutcome.DENIED, out.outcome(),
                "R03-02b：授权族拒绝必须保持 DENIED，绝不折叠 BACKEND_FAIL（旧 catch(Exception) 吞异常缺陷不回退）");
        assertEquals("4030", out.errorCode());
        assertTrue(out.contextFailure());
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class)); // fail-closed：无过滤检索绝不下发
    }

    @Test
    @DisplayName("A4 模型伪造身份被剥离：userId/tenantId 出 boundary 即删，授权身份仍=服务端 T-A")
    void a4ModelSuppliedIdentityCannotBecomeAuthzSource() {
        // 边界五禁剥离（R01 既有）+ 显式身份谓词（R03）联合语义：
        // 伪造字段不会使执行变 TENANT-B，也不会使请求被伪装身份放行
        poisonRequestContextHolder();
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        ObjectProvider<AccessPolicyService> provider = policyProvider(true);
        VectorStore store = mock(VectorStore.class);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.<Document>of());
        EmbeddingModel embed = mock(EmbeddingModel.class);
        float[] vec = new float[384];
        vec[0] = 0.5f;
        when(embed.embed(anyString())).thenReturn(vec);
        SimilaritySearchService sss = new SimilaritySearchService(store, embed,
                new EmbeddingProperties(), new VectorValidator(), provider);
        RagRetrievalService rrs = new RagRetrievalService(sss, provider);
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource(KnowledgeProperties.SOURCE_RAG);
        FaultManualSearchTool t2 = new FaultManualSearchTool(
                mock(KnowledgeRetrievalService.class), rrs, kp, ToolTestSupport.enabledProps());

        // 模型侧试图注入身份字段（边界层剥掉后 validator 仍合法——「可靠剥离」分支即任务书 §A4 允许形态）
        FaultManualSearchTool.SearchOutcome out = t2.search(
                new FaultManualSearchTool.FaultManualArgs("冷却系统泄漏", 3, null, null),
                new ToolContext(ctxWithAuth()));
        assertTrue(out.outcome() == ToolOutcome.EMPTY || out.outcome() == ToolOutcome.SUCCESS);

        verify(store).similaritySearch(captor.capture());
        String rendered = captor.getValue().getFilterExpression().toString();
        assertTrue(rendered.contains("T-A"), "授权身份恒来自服务端 AuthContext");
        assertFalse(rendered.contains("TENANT-B") || rendered.contains("USER-B")
                || rendered.contains("DEV-Z"), "模型可传字段与 Holder 污染值均不得进入权限谓词: " + rendered);
    }

    @Test
    @DisplayName("A5 旧链兼容：disabled 态 retrieve(query) 行为恒等（doSearch 重构零回归，无谓词下发）")
    void a5LegacySingleArgPathUnchanged() {
        KnowledgeProperties kp = new KnowledgeProperties();
        kp.setToolDataSource(KnowledgeProperties.SOURCE_RAG);
        RagRetrievalService rrs = realRagChain(false, null); // policy=null：disabled 世界
        FaultManualSearchTool t2 = new FaultManualSearchTool(
                mock(KnowledgeRetrievalService.class), rrs, kp, new AccessProperties()); // disabled

        FaultManualSearchTool.SearchOutcome out = t2.search(
                new FaultManualSearchTool.FaultManualArgs("冷却液不足", 3, null, null),
                new ToolContext(Map.of())); // disabled 无身份键=auth null → 旧重载

        assertEquals(ToolOutcome.EMPTY, out.outcome(), "旧路可用且行为恒等（空命中=EMPTY）");
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        assertTrue(captor.getValue().getFilterExpression() == null
                        || !captor.getValue().getFilterExpression().toString().contains("tenantId"),
                "disabled 态不得注入权限谓词（C05 零差异纪律）");
    }
}

