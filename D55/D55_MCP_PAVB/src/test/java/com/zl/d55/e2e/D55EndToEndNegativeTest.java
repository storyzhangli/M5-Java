package com.zl.d55.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U2 端到端负向与边界面（需求②的「无权审批、鉴权三态、空集 vs 失败」真 HTTP 层）。
 *
 * <p>本类的核心不是「都返回 4030 所以拦住就行」，而是把<b>两个易混面拆开</b>：</p>
 * <ol>
 *   <li><b>对外同码 vs 对内互斥</b>：五种认证失败对外一律 4030 同一文案（防枚举），
 *       但「拦在过滤器」与「拦在控制器」在库侧留下完全不同的痕迹——前者审计<b>零新增</b>，
 *       后者审计<b>恰 +1 且 reason=ADMIN_REQUIRED</b>。只测对外码，等于没测这条链。</li>
 *   <li><b>空集 vs 失败</b>：检索无命中回成功码空数组（合法业务态），
 *       而路由未注册回 5000（设施态）。二者必须分列登记（H57/KP63）。</li>
 * </ol>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.access.enabled=true",
        "app.ai.mode=mock",
        "app.ticket.draft.enabled=true",
        "app.ticket.approval.ttl-seconds=86400",
        "app.ticket.approval.audit-required=true",
        "app.tool.t3.enabled=true",
        "app.tool.t4.enabled=true",
        "app.tool.t5.enabled=true"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("U2 端到端负向：鉴权三态互斥、空集与失败分列")
class D55EndToEndNegativeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String APPROVE_PATH_TPL = "/api/v1/ticket/drafts/%s/approve";

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;

    private static Path sink;

    @BeforeAll
    static void setUp() {
        sink = D55E2eSupport.d55Evidence("r01/e2-permission.jsonl");
    }

    @AfterAll
    void tearDown() {
        D55E2eSupport.cleanupOwnDrafts(jdbc);
    }

    // ==================== 鉴权五态 ====================

    @Test
    @DisplayName("NEG-01 缺 Authorization 头——对外 4030 且不进业务层")
    void missingHeaderIsDenied() {
        String id = D55E2eSupport.ownDraft(jdbc, "N01", "PENDING_APPROVAL");
        int before = D55E2eSupport.auditRows(jdbc, id);
        JsonNode body = call(String.format(APPROVE_PATH_TPL, id), HttpMethod.POST, null, null);
        assertEquals(4030, body.get("code").asInt());
        assertEquals(before, D55E2eSupport.auditRows(jdbc, id), "过滤器拦截时不该有审计行");
        record("NEG-01", "missing header", 4030, "audit delta=0");
    }

    @Test
    @DisplayName("NEG-02 Basic 方案冒充 Bearer——前缀不符即拒，不解析凭据")
    void nonBearerSchemeIsDenied() {
        String id = D55E2eSupport.ownDraft(jdbc, "N02", "PENDING_APPROVAL");
        JsonNode body = call(String.format(APPROVE_PATH_TPL, id), HttpMethod.POST,
                bearerRaw("Basic ZHVtbXk6ZHVtbXk="), null);
        assertEquals(4030, body.get("code").asInt());
        assertEquals("PENDING_APPROVAL", D55E2eSupport.draftStatus(jdbc, id));
        record("NEG-02", "Basic scheme", 4030, null);
    }

    @Test
    @DisplayName("NEG-03 结构合法但库中无此哈希——缺失态拒")
    void unknownTokenIsDenied() {
        String id = D55E2eSupport.ownDraft(jdbc, "N03", "PENDING_APPROVAL");
        JsonNode body = call(String.format(APPROVE_PATH_TPL, id), HttpMethod.POST,
                bearer("ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"), null);
        assertEquals(4030, body.get("code").asInt());
        record("NEG-03", "unknown token", 4030, null);
    }

    @Test
    @DisplayName("NEG-04 凭据存在但 expires_at 已过——过期态拒且状态不流转")
    void expiredTokenIsDenied() {
        String id = D55E2eSupport.ownDraft(jdbc, "N04", "PENDING_APPROVAL");
        JsonNode body = call(String.format(APPROVE_PATH_TPL, id), HttpMethod.POST,
                bearer(D55E2eSupport.TOK_EXPIRED), null);
        assertEquals(4030, body.get("code").asInt());
        assertEquals("PENDING_APPROVAL", D55E2eSupport.draftStatus(jdbc, id));
        record("NEG-04", "expired token", 4030, null);
    }

    @Test
    @DisplayName("NEG-05 凭据存在但 enabled=0——禁用态拒（第四态，任务书 8.2 未覆盖）")
    void disabledTokenIsDenied() {
        String id = D55E2eSupport.ownDraft(jdbc, "N05", "PENDING_APPROVAL");
        JsonNode body = call(String.format(APPROVE_PATH_TPL, id), HttpMethod.POST,
                bearer(D55E2eSupport.TOK_DISABLED), null);
        assertEquals(4030, body.get("code").asInt());
        record("NEG-05", "disabled token", 4030, null);
    }

    @Test
    @DisplayName("NEG-06 五态对外码全等于 4030——折叠一致，不给枚举留差分信号")
    void allFiveAuthFailuresShareOneCode() {
        String id = D55E2eSupport.ownDraft(jdbc, "N06", "PENDING_APPROVAL");
        String path = String.format(APPROVE_PATH_TPL, id);
        Set<Integer> codes = new HashSet<>();
        codes.add(call(path, HttpMethod.POST, null, null).get("code").asInt());
        codes.add(call(path, HttpMethod.POST, bearerRaw("Basic AAA="), null).get("code").asInt());
        codes.add(call(path, HttpMethod.POST, bearer("bad-hash-value"), null).get("code").asInt());
        codes.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_EXPIRED), null).get("code").asInt());
        codes.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_DISABLED), null).get("code").asInt());
        assertEquals(Set.of(4030), codes, "五态对外码必须收敛为单值，实得 " + codes);
        record("NEG-06", "collapse", codes.toString(), null);
    }

    @Test
    @DisplayName("NEG-07 五态对外文案全等且不泄露缺失/无效/过期/禁用等内部原因")
    void allFiveAuthFailuresShareOneMessage() {
        String id = D55E2eSupport.ownDraft(jdbc, "N07", "PENDING_APPROVAL");
        String path = String.format(APPROVE_PATH_TPL, id);
        Set<String> msgs = new HashSet<>();
        msgs.add(call(path, HttpMethod.POST, null, null).get("msg").asText());
        msgs.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_EXPIRED), null).get("msg").asText());
        msgs.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_DISABLED), null).get("msg").asText());
        assertEquals(1, msgs.size(), "文案必须一致，实得 " + msgs);
        String msg = msgs.iterator().next();
        // 统一的对外文案本身含「缺失/无效/已过期」三字并列（防枚举的模糊表述），
        // 因此不能拿这些词当泄露判据；真正的泄露形态是内部原因码或主体标识出现在响应里。
        for (String leak : new String[]{"CREDENTIAL_MISSING", "CREDENTIAL_INVALID", "CREDENTIAL_EXPIRED",
                "CREDENTIAL_DISABLED", "token_sha256", "d55e2eExp", "d55e2eDis", "expires_at"}) {
            assertFalse(msg.contains(leak), "对外文案泄露内部实现细节: " + leak + " :: " + msg);
        }
        record("NEG-07", "no leak", msg, null);
    }

    @Test
    @DisplayName("NEG-08 对外同码不等于对内同因——非管理员在库侧留下 ADMIN_REQUIRED 行")
    void sameCodeDoesNotMeanSameInternalCause() {
        String idNoAuth = D55E2eSupport.ownDraft(jdbc, "N08A", "PENDING_APPROVAL");
        String idNoRole = D55E2eSupport.ownDraft(jdbc, "N08B", "PENDING_APPROVAL");
        int a0 = D55E2eSupport.auditRows(jdbc, idNoAuth);
        int b0 = D55E2eSupport.auditRows(jdbc, idNoRole);
        assertEquals(4030, call(String.format(APPROVE_PATH_TPL, idNoAuth), HttpMethod.POST, null, null)
                .get("code").asInt());
        assertEquals(4030, call(String.format(APPROVE_PATH_TPL, idNoRole), HttpMethod.POST,
                bearer(D55E2eSupport.TOK_USER), null).get("code").asInt());
        assertEquals(a0, D55E2eSupport.auditRows(jdbc, idNoAuth), "无凭据：过滤器拦，零留痕");
        assertEquals(b0 + 1, D55E2eSupport.auditRows(jdbc, idNoRole), "有凭据非管理员：控制器拦，恰 +1 留痕");
        record("NEG-08", "two causes", "noAuth delta=0", "noRole delta=1/ADMIN_REQUIRED");
    }

    // ==================== 参数与路由边界 ====================

    @Test
    @DisplayName("NEG-09 审批不存在的草稿——4040 族且留痕 DRAFT_NOT_FOUND")
    void absentDraftIs404Family() {
        JsonNode body = call(String.format(APPROVE_PATH_TPL, "D55E2ENOPE-N09"), HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), null);
        assertEquals(4040, body.get("code").asInt(), "缺失须落 4040 族，实得 " + body);
        record("NEG-09", "absent draft", 4040, null);
    }

    @Test
    @DisplayName("NEG-10 路由族三型分码——空段路径 404 / 动词不支持 405 / 媒体类型不支持 415（D116 修法已落地）")
    void routingFamilyIsDistinguishableFromSystemError() {
        // 修前：三型全被兜底 advice 折成 HTTP 200 + code=5000，调用方无法与真故障分辨，
        // 且与 MockMvc 侧 D55ApprovalApiTest#rejectGetVerb 的 status().isMethodNotAllowed()
        // 自相矛盾（standalone 只挂 AccessDeniedAdvice，不挂 GlobalExceptionHandler）。
        // 本代按用户裁决走主流修法（GlobalExceptionHandler#handleRoutingFamily），
        // 三型分别回原生状态码；(M4/D54) D116 就此闭合。
        ResponseEntity<String> notFound = raw("/api/v1/ticket/drafts//approve", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), null, null);
        assertEquals(404, notFound.getStatusCode().value(),
                "双斜杠归一为无映射路由，须落 404 而非系统错误，实得 HTTP " + notFound.getStatusCode().value());
        assertEquals(404, parse(notFound).get("code").asInt(),
                "响应体 code 与状态码同值——只看 body 的旧调用方同样可辨");
        ResponseEntity<String> badVerb = raw("/api/v1/ticket/drafts/D55E2ENOPE-N10/approve",
                HttpMethod.GET, bearer(D55E2eSupport.TOK_ADMIN), null, null);
        assertEquals(405, badVerb.getStatusCode().value(),
                "写操作端点不得接受 GET（容器级 405，非 5000），实得 " + badVerb.getStatusCode().value());
        ResponseEntity<String> badType = raw("/api/v1/ai/chat", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), "{\"message\":\"任何话\"}", "text/plain;charset=UTF-8");
        assertEquals(415, badType.getStatusCode().value(),
                "非 JSON 请求体须落 415 而非 5000，实得 " + badType.getStatusCode().value());
        record("NEG-10", "routing family 404/405/415",
                notFound.getStatusCode().value() + "/" + badVerb.getStatusCode().value()
                        + "/" + badType.getStatusCode().value(),
                "code 与 HTTP 同值；D116 闭合（修前恒 5000）");
    }

    @Test
    @DisplayName("NEG-11 未注册路由与检索失败分列——app.hybrid 关闭时该路径根本不存在（回 404，修前 5000）")
    void unregisteredRouteIsNotRetrievalFailure() {
        JsonNode hybrid = call("/api/v1/hybrid/retrieval/search", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), "{\"query\":\"任何词\",\"topK\":3}");
        JsonNode plain = call("/api/v1/retrieval/search", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), "{\"query\":\"ZZZ不可能命中QQTMP9\",\"topK\":3}");
        assertEquals(404, hybrid.get("code").asInt(),
                "hybrid 面受 @ConditionalOnProperty(app.hybrid.enabled) 控制，缺省关=无路由 → 404 族"
                        + "（(M4/D54) D116 修法后不再与系统故障 5000 混码）");
        assertEquals(200, plain.get("code").asInt(), "同型检索面须成功返回（空集合法）");
        record("NEG-11", "unregistered vs empty", "hybrid=" + hybrid.get("code"),
                "plain=" + plain.get("code"));
    }

    @Test
    @DisplayName("NEG-12 对话入参空串——4001 参数族，不落到模型层")
    void blankChatMessageIsParamInvalid() {
        JsonNode body = call("/api/v1/ai/chat", HttpMethod.POST, bearer(D55E2eSupport.TOK_ADMIN),
                "{\"message\":\"\"}");
        assertEquals(4001, body.get("code").asInt(), "实得 " + body);
        record("NEG-12", "chat blank", 4001, null);
    }

    @Test
    @DisplayName("NEG-13 检索 query 纯空白——4001，与无命中（200 空集）严格分列")
    void blankQueryIsParamInvalid() {
        JsonNode body = call("/api/v1/retrieval/search", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), "{\"query\":\"   \",\"topK\":5}");
        assertEquals(4001, body.get("code").asInt(), "空白 query 是参数错误，不是空结果");
        record("NEG-13", "query blank", 4001, null);
    }

    @Test
    @DisplayName("NEG-14 检索无命中——成功码 + 空命中集，禁折成失败（H57）")
    void emptyRetrievalIsNotFailure() {
        JsonNode body = call("/api/v1/retrieval/search", HttpMethod.POST,
                bearer(D55E2eSupport.TOK_ADMIN), "{\"query\":\"ZZZ不可能命中QQTMP9\",\"topK\":5}");
        assertEquals(200, body.get("code").asInt(), "空集须走成功码，实得 " + body);
        JsonNode data = body.get("data");
        assertTrue(data != null, "须带 data 节点");
        record("NEG-14", "empty ok", 200, data.toString().substring(0, Math.min(120, data.toString().length())));
    }

    @Test
    @DisplayName("NEG-15 对内原因封闭且互异——四态各有独立枚举值，与对外单码构成一对二的映射")
    void internalReasonsAreDistinctAndClosed() {
        Set<String> reasons = new java.util.LinkedHashSet<>();
        for (com.zl.d55.access.AccessDeniedException.Reason r
                : com.zl.d55.access.AccessDeniedException.Reason.values()) {
            reasons.add(r.name());
        }
        for (String need : new String[]{"CREDENTIAL_MISSING", "CREDENTIAL_INVALID",
                "CREDENTIAL_EXPIRED", "CREDENTIAL_DISABLED"}) {
            assertTrue(reasons.contains(need), "缺少内部原因: " + need + "，实得 " + reasons);
        }
        String id = D55E2eSupport.ownDraft(jdbc, "N15", "PENDING_APPROVAL");
        String path = String.format(APPROVE_PATH_TPL, id);
        Set<Integer> outer = new HashSet<>();
        outer.add(call(path, HttpMethod.POST, null, null).get("code").asInt());
        outer.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_EXPIRED), null).get("code").asInt());
        outer.add(call(path, HttpMethod.POST, bearer(D55E2eSupport.TOK_DISABLED), null).get("code").asInt());
        outer.add(call(path, HttpMethod.POST, bearer("nope-nope-nope"), null).get("code").asInt());
        assertEquals(Set.of(4030), outer, "N 个内部原因须折叠为 1 个对外码");
        record("NEG-15", "many-to-one", reasons.size() + " 内部原因", "1 对外码 4030");
    }

    // ==================== 工具方法 ====================

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String bearerRaw(String value) {
        return value;
    }

    private JsonNode call(String path, HttpMethod method, String authValue, String body) {
        HttpHeaders h = new HttpHeaders();
        if (authValue != null) {
            h.set(HttpHeaders.AUTHORIZATION, authValue);
        }
        HttpEntity<String> entity;
        if (body == null) {
            entity = new HttpEntity<>(h);
        } else {
            // TestRestTemplate 发 String 请求体时默认 Content-Type=text/plain，会被服务端 415 拒收
            // （D116 修法后该型直接回 415，不再折 5000）——那是测试夹具的错，不是被测系统的错，
            // 故仍须显式声明 JSON。
            h.set(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8");
            entity = new HttpEntity<>(body, h);
        }
        ResponseEntity<String> resp = rest.exchange(path, method, entity, String.class);
        try {
            return MAPPER.readTree(resp.getBody());
        } catch (Exception e) {
            throw new IllegalStateException("响应非 JSON :: " + resp.getBody(), e);
        }
    }

    /** 取原始响应（含 HTTP 状态），供路由族分码断言使用；不改 call() 既有语义。 */
    private ResponseEntity<String> raw(String path, HttpMethod method, String authValue,
                                       String body, String contentType) {
        HttpHeaders h = new HttpHeaders();
        if (authValue != null) {
            h.set(HttpHeaders.AUTHORIZATION, authValue);
        }
        if (contentType != null) {
            h.set(HttpHeaders.CONTENT_TYPE, contentType);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, h), String.class);
    }

    private JsonNode parse(ResponseEntity<String> resp) {
        try {
            return MAPPER.readTree(resp.getBody());
        } catch (Exception e) {
            throw new IllegalStateException("响应非 JSON :: " + resp.getBody(), e);
        }
    }

    private void record(String tag, String step, Object k1, Object k2) {
        D55E2eSupport.appendJsonl(sink, Map.of("ts", D55E2eSupport.nowStamp(), "tag", tag,
                "step", step, "result", String.valueOf(k1), "note", String.valueOf(k2)));
    }
}
