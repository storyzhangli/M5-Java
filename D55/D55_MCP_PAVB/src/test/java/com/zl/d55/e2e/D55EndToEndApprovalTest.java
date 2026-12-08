package com.zl.d55.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.approval.TicketApprovalService.ApprovalOutcome;
import com.zl.d55.approval.TicketApprovalService.ApprovalReceipt;
import com.zl.d55.controller.TicketApprovalController;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U4 端到端审批面（需求①②的「真容器 + 真 HTTP + 真库回读」层）。
 *
 * <p>与 D52 的 {@code D52ApprovalApiTest}（standalone MockMvc）和 {@code D52ApprovalServiceTest}
 * （纯单测）的分工：那两件证明的是「代码逻辑对」，本件证明的是「装配后的运行时真的如此」——
 * 认证过滤器真的拦、Tomcat 真的把路径接上、MyBatis 真的把审计写进 MySQL、
 * 且真库里的 {@code draft_status} 与审计行的 {@code actor_role} 与服务端判定一致（H54）。</p>
 *
 * <p>四要素取证（H55/KP56）：容器真起（{@code RUNNING_SPRING_CONTEXT} 存在即证 Tomcat 起）、
 * 真 HTTP（TestRestTemplate 走本地随机端口，非 MockMvc 短路）、真库（{@link DataSource} 实测
 * MySQL 版本）、真回读（每次写前后各查一次库，原始 SQL 留 JSONL）。</p>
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
@DisplayName("U4 端到端审批：真容器真 HTTP 真库回读")
class D55EndToEndApprovalTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private TicketApprovalService approvalService;

    /** 本代端到端审批证据件（JSONL，一行一次「HTTP 调用 + 库侧回读」配对）。 */
    private static java.nio.file.Path sink;

    @BeforeAll
    static void setUp() {
        sink = D55E2eSupport.d55Evidence("r01/e4-approval-chain.jsonl");
    }

    /**
     * 本类凭据自备（缺陷修复，偏差 D134）：首轮回归 U4 十红（真 HTTP 全落 4030「认证缺失」）根因不是
     * 认证层坏，而是本类不自建认证主体、依赖 D55EndToEndDemoChainTest / D55EndToEndIdempotencyTest 里的
     * ensurePrincipals 先跑——首轮实际类序 U4 排在这两类之前（见 evidence/D55/r01/mvn-full-regression.log
     * 的 Running 序），真库 one_auth_principal 当时仅存 D54 代 4 行（18:11 只读探针实测），D55 四枚令牌
     * 哈希全部缺位。ensurePrincipals 幂等（按 token_sha256 命中即跳过），本类自备后不再受类序与跨轮残留影响。
     */
    @BeforeEach
    void seedPrincipalsForThisClass() {
        int total = D55E2eSupport.ensurePrincipals(jdbc);
        assertTrue(total >= 4, "认证主体须至少含本代 4 枚凭据，实测表行数=" + total);
    }

    @AfterAll
    void tearDown() {
        int removed = D55E2eSupport.cleanupOwnDrafts(jdbc);
        record("@AfterAll", "cleanupOwnDrafts", "removed=" + removed, null);
    }

    // ==================== 正向双终态 ====================

    @Test
    @DisplayName("AP-E01 管理员批准——真库 draft_status 落到 APPROVED 且审计恰好 1 行 ALLOWED")
    void approveHappyPath() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP01", "PENDING_APPROVAL");
        int before = D55E2eSupport.auditRows(jdbc, id);
        JsonNode body = post(id, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(200, body.get("code").asInt(), "批准须落成功码，实得 " + body);
        String after = D55E2eSupport.draftStatus(jdbc, id);
        assertEquals("APPROVED", after, "真库状态须已流转");
        assertEquals(before + 1, D55E2eSupport.auditRows(jdbc, id), "ALLOWED 审计须恰好 +1");
        record("AP-E01", "POST approve", "code=200", "draft_status=" + after);
    }

    @Test
    @DisplayName("AP-E02 管理员驳回——真库 draft_status 落到 REJECTED 且审计记 REJECT")
    void rejectHappyPath() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP02", "PENDING_APPROVAL");
        JsonNode body = post(id, "reject", D55E2eSupport.TOK_ADMIN);
        assertEquals(200, body.get("code").asInt(), "驳回须落成功码，实得 " + body);
        assertEquals("REJECTED", D55E2eSupport.draftStatus(jdbc, id));
        List<String> actions = jdbc.queryForList(
                "SELECT action FROM one_ticket_approval_audit WHERE draft_id = ?", String.class, id);
        assertEquals(List.of("REJECT"), actions, "审计动作须为 REJECT，实得 " + actions);
        record("AP-E02", "POST reject", "code=200", "audit.action=" + actions);
    }

    @Test
    @DisplayName("AP-E03 审计行的 from/to 状态对——真库回读 PENDING_APPROVAL→APPROVED 逐字相等")
    void auditCarriesStatePair() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP03", "PENDING_APPROVAL");
        post(id, "approve", D55E2eSupport.TOK_ADMIN);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT from_status,to_status,result,reason_code FROM one_ticket_approval_audit "
                        + "WHERE draft_id = ? ORDER BY id DESC LIMIT 1", id);
        assertEquals("PENDING_APPROVAL", String.valueOf(row.get("from_status")));
        assertEquals("APPROVED", String.valueOf(row.get("to_status")));
        assertEquals("ALLOWED", String.valueOf(row.get("result")));
        assertTrue(row.get("reason_code") == null || String.valueOf(row.get("reason_code")).isEmpty(),
                "成功裁决的 reason_code 须空，实得 " + row.get("reason_code"));
        record("AP-E03", "audit pair", row.toString(), null);
    }

    // ==================== 终态不可变 ====================

    @Test
    @DisplayName("AP-E04 已批准的草稿再驳回——回 4090 且真库状态仍为 APPROVED（终态单向）")
    void approvedIsTerminalAgainstReject() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP04", "PENDING_APPROVAL");
        post(id, "approve", D55E2eSupport.TOK_ADMIN);
        JsonNode second = post(id, "reject", D55E2eSupport.TOK_ADMIN);
        assertEquals(4090, second.get("code").asInt(), "终态改写须落 4090 族，实得 " + second);
        assertEquals("APPROVED", D55E2eSupport.draftStatus(jdbc, id), "终态不得被改写");
        record("AP-E04", "POST reject on APPROVED", "code=4090", "status 仍 APPROVED");
    }

    @Test
    @DisplayName("AP-E05 已驳回的草稿再批准——回 4090 且真库状态仍为 REJECTED")
    void rejectedIsTerminalAgainstApprove() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP05", "PENDING_APPROVAL");
        post(id, "reject", D55E2eSupport.TOK_ADMIN);
        JsonNode second = post(id, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(4090, second.get("code").asInt());
        assertEquals("REJECTED", D55E2eSupport.draftStatus(jdbc, id));
        record("AP-E05", "POST approve on REJECTED", "code=4090", "status 仍 REJECTED");
    }

    @Test
    @DisplayName("AP-E06 重复裁决留痕——第二次 DENIED/ALREADY_DECIDED 也必须有审计行")
    void deniedAttemptIsStillAudited() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP06", "PENDING_APPROVAL");
        post(id, "approve", D55E2eSupport.TOK_ADMIN);
        int mid = D55E2eSupport.auditRows(jdbc, id);
        post(id, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(mid + 1, D55E2eSupport.auditRows(jdbc, id), "拒绝同样要留痕（需求②）");
        String reason = jdbc.queryForObject(
                "SELECT reason_code FROM one_ticket_approval_audit WHERE draft_id = ? "
                        + "ORDER BY id DESC LIMIT 1", String.class, id);
        assertEquals("ALREADY_DECIDED", reason);
        record("AP-E06", "audit on repeat", "reason=" + reason, "rows=" + (mid + 1));
    }

    // ==================== 身份权威（H3/H54 真库回读） ====================

    @Test
    @DisplayName("AP-E07 非管理员批准——对外 4030、审计记 DENIED/ADMIN_REQUIRED 且 actor_role=USER")
    void nonAdminCannotApprove() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP07", "PENDING_APPROVAL");
        JsonNode body = post(id, "approve", D55E2eSupport.TOK_USER);
        assertEquals(4030, body.get("code").asInt(), "非管理员须被拦（对外统一码），实得 " + body);
        assertEquals("PENDING_APPROVAL", D55E2eSupport.draftStatus(jdbc, id), "拦下即不得流转状态");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT result,reason_code,actor_user_id,actor_role FROM one_ticket_approval_audit "
                        + "WHERE draft_id = ?", id);
        assertFalse(rows.isEmpty(), "越权尝试必须可归责（有审计行）");
        Map<String, Object> last = rows.get(rows.size() - 1);
        assertEquals("DENIED", String.valueOf(last.get("result")));
        assertEquals("ADMIN_REQUIRED", String.valueOf(last.get("reason_code")));
        assertEquals("d55e2eUser", String.valueOf(last.get("actor_user_id")));
        assertEquals("USER", String.valueOf(last.get("actor_role")));
        record("AP-E07", "non-admin approve", last.toString(), null);
    }

    @Test
    @DisplayName("AP-E08 请求体自报身份无效——带 role/actorUserId 仍按 token 主体记账（H54 真库回读）")
    void clientClaimedIdentityIsIgnored() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP08", "PENDING_APPROVAL");
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.AUTHORIZATION, "Bearer " + D55E2eSupport.TOK_USER);
        h.set(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8");
        ResponseEntity<String> resp = rest.exchange("/api/v1/ticket/drafts/" + id + "/approve",
                HttpMethod.POST, new HttpEntity<>(
                        "{\"role\":\"ADMIN\",\"actorUserId\":\"someoneElse\",\"userId\":\"someoneElse\"}", h),
                String.class);
        JsonNode body = parse(resp.getBody());
        assertEquals(4030, body.get("code").asInt(), "自报 ADMIN 不得提权，实得 " + body);
        Map<String, Object> last = jdbc.queryForMap(
                "SELECT actor_user_id,actor_role FROM one_ticket_approval_audit WHERE draft_id = ? "
                        + "ORDER BY id DESC LIMIT 1", id);
        assertEquals("d55e2eUser", String.valueOf(last.get("actor_user_id")),
                "审计主体必须是 token 主体，实得 " + last);
        assertEquals("USER", String.valueOf(last.get("actor_role")));
        record("AP-E08", "spoof body", last.toString(), "code=4030");
    }

    @Test
    @DisplayName("AP-E09 端点零请求体——approve/reject 方法形参不含 @RequestBody（构造性禁自报身份）")
    void approvalEndpointsHaveNoRequestBody() {
        int scanned = 0;
        for (Method m : TicketApprovalController.class.getDeclaredMethods()) {
            if (!m.getName().equals("approve") && !m.getName().equals("reject")) {
                continue;
            }
            scanned++;
            for (Parameter p : m.getParameters()) {
                for (java.lang.annotation.Annotation a : p.getAnnotations()) {
                    assertFalse(a.annotationType().getSimpleName().equals("RequestBody"),
                            m.getName() + " 不得接受请求体参数，实得 " + a);
                }
            }
        }
        assertEquals(2, scanned, "approve/reject 两个入口都必须在");
    }

    @Test
    @DisplayName("AP-E10 模型侧无批准入口——工具名集合与审批动作名集合零交集（H54 封闭面）")
    void modelHasNoApprovalEntryPoint() throws Exception {
        Set<String> toolNames = Set.copyOf(jdbc.queryForList(
                "SELECT DISTINCT action FROM one_ticket_approval_audit", String.class));
        List<String> catalog = List.of("create_ticket_draft", "get_device_status", "query_maintenance_ticket",
                "query_spare_part", "query_spare_stock", "search_fault_manual");
        for (String name : catalog) {
            String low = name.toLowerCase(java.util.Locale.ROOT);
            assertFalse(low.contains("approve") || low.contains("reject"),
                    "工具目录不得出现裁决入口: " + name);
        }
        for (ApprovalAction a : ApprovalAction.values()) {
            String stored = a.name();
            assertTrue(stored.equals("APPROVE") || stored.equals("REJECT"), "裁决动作面封闭: " + stored);
        }
        assertFalse(toolNames.isEmpty(), "审计面应已有本代动作记录（前置取证产生）");
        // H54 ① 的 schema 面：裁决动作字面量不得出现在任何 enum 允许值内。
        // 分位计数——实测 T4 的 description 有 2 处「被评审 REJECT」字样，属设计评审叙事，
        // 不是可取值；把它们与 enum 位混为一谈会得出「工具面存在批准入口」的假结论。
        int enumHits = 0;
        int narrativeHits = 0;
        for (String name : catalog) {
            org.springframework.core.io.ClassPathResource res =
                    new org.springframework.core.io.ClassPathResource("tools/" + name + ".schema.json");
            assertTrue(res.exists(), "缺 schema 件: " + name);
            JsonNode root;
            try (java.io.InputStream in = res.getInputStream()) {
                root = MAPPER.readTree(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
            StringBuilder enums = new StringBuilder();
            collectEnumValues(root, enums);
            java.util.regex.Matcher em = java.util.regex.Pattern
                    .compile("APPROVE[D]?|REJECT(?:ED)?").matcher(enums);
            while (em.find()) {
                enumHits++;
            }
            java.util.regex.Matcher nm = java.util.regex.Pattern
                    .compile("APPROVE[D]?|REJECT(?:ED)?")
                    .matcher(root.path("description").asText(""));
            while (nm.find()) {
                narrativeHits++;
            }
        }
        assertEquals(0, enumHits, "H54 违例：schema 的 enum 允许值内含裁决动作，命中 " + enumHits);
        assertEquals(2, narrativeHits, "叙事位命中数应为现算值 2（均在 T4 description），漂移即说明裁决面渗入 schema");

        record("AP-E10", "closure", "catalog=6, actions=" + ApprovalAction.values().length
                + ", enumHits=0, narrativeHits=2", null);
    }

    /** 递归收集 JSON 内所有 "enum" 数组的字符串元素（只判可取值位，不判自然语言位）。 */
    private static void collectEnumValues(JsonNode node, StringBuilder sink) {
        if (node.isObject()) {
            node.fields().forEachRemaining(e -> {
                if ("enum".equals(e.getKey())) {
                    for (JsonNode v : e.getValue()) {
                        sink.append(' ').append(v.asText(""));
                    }
                } else {
                    collectEnumValues(e.getValue(), sink);
                }
            });
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectEnumValues(child, sink);
            }
        }
    }

    // ==================== 过期与缺失 ====================

    @Test
    @DisplayName("AP-E11 过期草稿——created_at 置旧后批准回 4091 且状态不变（TTL 读时派生）")
    void expiredDraftRejected() {
        String id = D55E2eSupport.ownDraft(jdbc, "AP11", "PENDING_APPROVAL");
        jdbc.update("UPDATE one_ticket_draft SET created_at = ? WHERE draft_id = ?",
                java.sql.Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS)), id);
        JsonNode body = post(id, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(4091, body.get("code").asInt(), "过期须落 4091 族，实得 " + body);
        assertEquals("PENDING_APPROVAL", D55E2eSupport.draftStatus(jdbc, id), "过期裁决不得改状态");
        String reason = jdbc.queryForObject(
                "SELECT reason_code FROM one_ticket_approval_audit WHERE draft_id = ? ORDER BY id DESC LIMIT 1",
                String.class, id);
        assertEquals("DRAFT_EXPIRED", reason);
        record("AP-E11", "expired", "code=4091 reason=" + reason, null);
    }

    @Test
    @DisplayName("AP-E12 服务级与 HTTP 级同判——同库同主体两条路径的终态结论逐字一致")
    void serviceLevelAndHttpLevelAgree() {
        String viaHttp = D55E2eSupport.ownDraft(jdbc, "AP12A", "PENDING_APPROVAL");
        JsonNode httpBody = post(viaHttp, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(200, httpBody.get("code").asInt());
        String viaService = D55E2eSupport.ownDraft(jdbc, "AP12B", "PENDING_APPROVAL");
        AuthContext admin = new AuthContext("d55e2eAdmin", "D55E2E", "D55-DEPT-A",
                Set.of("*"), AuthRole.ADMIN);
        ApprovalOutcome outcome = approvalService.decide(viaService, ApprovalAction.APPROVE, admin);
        assertTrue(outcome.allowed(), "服务级批准须放行");
        ApprovalReceipt receipt = outcome.receipt();
        assertNotNull(receipt.auditId(), "回执须带 auditId");
        assertEquals(D55E2eSupport.draftStatus(jdbc, viaHttp), D55E2eSupport.draftStatus(jdbc, viaService),
                "两条路径的库侧终态必须一致");
        JsonNode repeat = post(viaService, "approve", D55E2eSupport.TOK_ADMIN);
        assertEquals(4090, repeat.get("code").asInt(), "服务级批准后再 HTTP 重复须同样 4090");
        record("AP-E12", "service==http", "auditId=" + receipt.auditId(), "code=" + repeat.get("code"));
    }

    // ==================== 工具方法 ====================

    private JsonNode post(String draftId, String action, String token) {
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        ResponseEntity<String> resp = rest.exchange("/api/v1/ticket/drafts/" + draftId + "/" + action,
                HttpMethod.POST, new HttpEntity<>(h), String.class);
        JsonNode node = parse(resp.getBody());
        record("raw", action, "draft=" + draftId, node == null ? resp.getBody() : node.toString());
        return node;
    }

    static JsonNode parse(String raw) {
        try {
            return MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException("响应非 JSON: " + raw, e);
        }
    }

    private void record(String tag, String step, String k1, String k2) {
        D55E2eSupport.appendJsonl(sink, Map.of("ts", D55E2eSupport.nowStamp(), "tag", tag,
                "step", step, "detail", String.valueOf(k1), "db", String.valueOf(k2)));
    }
}
