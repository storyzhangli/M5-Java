package com.zl.d55.tool;

import com.zl.d55.access.*;
import com.zl.d55.document.embedding.config.EmbeddingProperties;
import com.zl.d55.document.embedding.support.VectorValidator;
import com.zl.d55.document.retrieval.SimilaritySearchService;
import com.zl.d55.document.retrieval.dto.SimilaritySearchRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * R03-M1~M10：租户/部门/设备权限矩阵行为锁（任务书 R03 §7）。
 *
 * <p>双证据分层：<b>代数层</b>=PermissionScope.matches 对三键数据的十行真值表
 * （chunk 级判定，规则源=冻结 PermissionScope，本类不改写只锁定）；
 * <b>谓词层</b>=真实 AccessPolicyService 生成的 Filter.Expression 经 VectorStore 实收
 * 捕获（含值级断言：T-A/D-A/DEV-A 出现在谓词、跨域值不出现）。
 * M9/M10 的 fail-closed 行为锁在 {@link RagAuthContextPropagationTest} A2/A3（同夹具不重复），
 * 本类以引用断言覆盖其矩阵行语义。</p>
 *
 * <p>USER-A 基准身份：u-a / T-A / D-A / devices={DEV-A}，角色 USER，哨兵 '*'。</p>
 */
@SuppressWarnings("unchecked")
class PermissionMatrixM1M10Test {

    private static final AccessProperties AP = enabledProps();
    private static final AccessPolicyService POLICY =
            new AccessPolicyService(AP, mock(DocumentScopeRepository.class));

    private static AccessProperties enabledProps() {
        AccessProperties p = new AccessProperties();
        p.setEnabled(true);
        p.setDenyCode(4030);
        p.setWildcardSentinel("*");
        return p;
    }

    private static AuthContext userA() {
        return ToolTestSupport.auth("u-a", "T-A", "D-A", Set.of("DEV-A"), AuthRole.USER);
    }

    private static PermissionScope scopeOf(AuthContext c) {
        return PermissionScope.of(c, "*");
    }

    // ---------------- 代数层：M1~M8 三键真值表 ----------------

    @Test
    @DisplayName("M1 同租户同部门同设备 → 允许")
    void m1ExactMatchAllows() {
        assertTrue(scopeOf(userA()).matches("T-A", "D-A", "DEV-A"));
    }

    @Test
    @DisplayName("M2 同租户跨部门+异设备 → 部门规则拒绝")
    void m2ForeignDeptDenied() {
        assertFalse(scopeOf(userA()).matches("T-A", "D-B", "DEV-B"),
                "dept∉{D-A,'*'} 且 device∉{DEV-A,'*'} 必须拒（AND 代数）");
    }

    @Test
    @DisplayName("M3 跨租户 → 拒绝（租户硬边界 H7）")
    void m3CrossTenantDenied() {
        assertFalse(scopeOf(userA()).matches("T-B", "D-A", "DEV-A"));
    }

    @Test
    @DisplayName("M4 同租户同部门跨设备 → 设备范围拒绝")
    void m4ForeignDeviceDenied() {
        assertFalse(scopeOf(userA()).matches("T-A", "D-A", "DEV-B"));
    }

    @Test
    @DisplayName("M5/M6/M7 缺 tenant/dept/device 元数据 → fail-closed 拒绝（D3 无标签=权限空间外）")
    void m5m6m7MissingKeysDenied() {
        PermissionScope s = scopeOf(userA());
        assertFalse(s.matches(null, "D-A", "DEV-A"), "缺 tenant 必须拒");
        assertFalse(s.matches("", "D-A", "DEV-A"), "空串 tenant 同缺键");
        assertFalse(s.matches("T-A", null, "DEV-A"), "非 admin 缺 dept 必须拒");
        assertFalse(s.matches("T-A", "D-A", null), "缺 device 且无 '*' 必须拒");
    }

    @Test
    @DisplayName("通配语义：dept='*' 或 device='*' 行对 USER 可见（冻结代数不扩不改）")
    void wildcardRowsVisible() {
        PermissionScope s = scopeOf(userA());
        assertTrue(s.matches("T-A", "*", "DEV-A"), "部门通配行可见");
        assertTrue(s.matches("T-A", "D-A", "*"), "设备通配行可见");
    }

    @Test
    @DisplayName("M8 ADMIN：租户内 bypass 部门/设备，但谓词仍锁本租户（不得跨租户）")
    void m8AdminScopedToTenantOnly() {
        AuthContext adminA = ToolTestSupport.auth("adm-a", "T-A", "D-A", Set.of(), AuthRole.ADMIN);
        PermissionScope s = scopeOf(adminA);
        assertTrue(s.matches("T-A", "D-Z", "DEV-Z"), "同租户内部门/设备 bypass");
        assertFalse(s.matches("T-B", "D-A", "DEV-A"), "跨租户仍拒（H7 ADMIN 不豁免租户边界）");
        // 谓词层：ADMIN 表达式只含 tenantId，不含 deptId/deviceId（bypass 的 SQL 证据）
        String rendered = POLICY.vectorPredicate(adminA).toString();
        assertTrue(rendered.contains("T-A") && rendered.contains("tenantId"));
        assertFalse(rendered.contains("deptId") || rendered.contains("deviceId"),
                "ADMIN 谓词不得混入部门/设备条件（代数=tenant eq 单条）: " + rendered);
    }

    // ---------------- 谓词层：VectorStore 实收请求的值级断言 ----------------

    @Test
    @DisplayName("M1~M4 谓词装配：USER-A 实收 SearchRequest 含三键+值 T-A/D-A/DEV-A，跨域值零出现")
    void predicateCarriesServerIdentityValuesOnly() {
        VectorStore store = mock(VectorStore.class);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.<Document>of());
        EmbeddingModel embed = mock(EmbeddingModel.class);
        float[] v = new float[384];
        v[0] = 0.5f;
        when(embed.embed(anyString())).thenReturn(v);
        ObjectProvider<AccessPolicyService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(POLICY);
        SimilaritySearchService sss = new SimilaritySearchService(store, embed,
                new EmbeddingProperties(), new VectorValidator(), provider);

        SimilaritySearchRequest req = new SimilaritySearchRequest();
        req.setQuery("冷却系统泄漏");
        req.setTopK(5);
        sss.search(req, userA());

        ArgumentCaptor<SearchRequest> cap = ArgumentCaptor.forClass(SearchRequest.class);
        org.mockito.Mockito.verify(store).similaritySearch(cap.capture());
        FilterExpressionInspector view = FilterExpressionInspector.of(cap.getValue());
        assertNotNull(view.rendered, "M 矩阵：权限谓词必须已下推进 VectorStore 实收请求");
        assertTrue(view.rendered.contains("tenantId") && view.rendered.contains("deptId")
                        && view.rendered.contains("deviceId"), "三键齐备: " + view.rendered);
        assertTrue(view.rendered.contains("T-A") && view.rendered.contains("D-A")
                        && view.rendered.contains("DEV-A"), "值级锁定服务端身份三元: " + view.rendered);
        for (String forbidden : List.of("T-B", "D-B", "DEV-B")) {
            assertFalse(view.rendered.contains(forbidden), "跨域值禁入谓词: " + forbidden);
        }
    }

    @Test
    @DisplayName("业务过滤共存：documentId 业务谓词与权限谓词 AND 组合（非替换，§5.3-4）")
    void businessPredicateAndCombinedWithAccess() {
        VectorStore store = mock(VectorStore.class);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.<Document>of());
        EmbeddingModel embed = mock(EmbeddingModel.class);
        float[] v = new float[384];
        v[0] = 0.5f;
        when(embed.embed(anyString())).thenReturn(v);
        ObjectProvider<AccessPolicyService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(POLICY);
        SimilaritySearchService sss = new SimilaritySearchService(store, embed,
                new EmbeddingProperties(), new VectorValidator(), provider);

        SimilaritySearchRequest req = new SimilaritySearchRequest();
        req.setQuery("伺服过载");
        req.setDocumentId("DOC-SERVO-TROUBLE-002");
        sss.search(req, userA());

        ArgumentCaptor<SearchRequest> cap = ArgumentCaptor.forClass(SearchRequest.class);
        org.mockito.Mockito.verify(store).similaritySearch(cap.capture());
        String rendered = cap.getValue().getFilterExpression().toString();
        assertTrue(rendered.contains("documentId") && rendered.contains("DOC-SERVO-TROUBLE-002"),
                "业务谓词保留: " + rendered);
        assertTrue(rendered.contains("tenantId") && rendered.contains("T-A"),
                "权限谓词 AND 共存: " + rendered);
        assertTrue(rendered.contains("AND"), "组合形态必须 AND（Top-K 前单表达式下推）");
    }

    @Test
    @DisplayName("M9/M10 引用锁：无身份=CONTEXT_MISSING、无权限服务=POLICY_BROKEN（行为主锁在 A2/A3，此处代数入口复证）")
    void m9m10ReferenceLock() {
        // M9：null 身份进谓词生成入口=fail-loud 拒绝（NPE 或显式异常均合法，禁静默生成空谓词）
        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> POLICY.vectorPredicate(null),
                "权限代数禁吞 null（链路更上游已 CONTEXT_MISSING 拒绝——见 A2）");
        // M10：provider 缺席场景的行为锁断言在 RagAuthContextPropagationTest.a3（POLICY_BROKEN→DENIED 4030）
        //    与 SimilaritySearchService/ RagRetrievalService javadoc 双登记，本类不重复装配
    }

    /** SearchRequest 实收谓词检视器（渲染文本+结构存在性）。 */
    private record FilterExpressionInspector(String rendered, boolean present) {
        static FilterExpressionInspector of(SearchRequest request) {
            var expr = request.getFilterExpression();
            return new FilterExpressionInspector(expr == null ? null : expr.toString(), expr != null);
        }
    }
}

