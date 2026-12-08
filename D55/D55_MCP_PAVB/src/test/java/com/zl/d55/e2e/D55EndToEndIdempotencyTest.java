package com.zl.d55.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessTokenHasher;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.approval.TicketApprovalService.ApprovalOutcome;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U3 端到端幂等面（H58「重复请求真库行数」）。
 *
 * <p>幂等有三层，本类逐层分开证明，禁混为一谈：</p>
 * <ol>
 *   <li><b>库级唯一</b>：{@code uk_draft_key}/{@code uk_draft_id}/{@code uk_approval_audit_id}
 *       由 MySQL 直接拒重（抛 {@link DuplicateKeyException}），与代码无关；</li>
 *   <li><b>服务端复用</b>：同键重复请求时草稿<b>行数不增</b>、终态<b>单向不可变</b>；</li>
 *   <li><b>并发安全</b>：同一草稿多线程裁决，{@code ALLOWED} 恰一次（CAS 真库回读）。</li>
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
@DisplayName("U3 端到端幂等：库级唯一、重复不增行、并发单生效")
class D55EndToEndIdempotencyTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Path sink = D55E2eSupport.d55Evidence("r01/e5-idempotency.jsonl");

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TicketApprovalService approvalService;

    /** 主体凭据缺失才补插（幂等），保证本类不依赖外部是否跑过 seed-fixtures.sql。 */
    @BeforeEach
    void seedPrincipals() {
        D55E2eSupport.ensurePrincipals(jdbc);
    }

    @AfterAll
    void tearDown() {
        D55E2eSupport.cleanupOwnDrafts(jdbc);
    }

    // ==================== 库级唯一 ====================

    @Test
    @DisplayName("IDM-01 同 draft_key 二次写入——被 uk_draft_key 拒绝，行数恒 1")
    void duplicateDraftKeyIsRejectedByDb() {
        String id = D55E2eSupport.ownDraft(jdbc, "I01", "PENDING_APPROVAL");
        String key = jdbc.queryForObject("SELECT draft_key FROM one_ticket_draft WHERE draft_id = ?",
                String.class, id);
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO one_ticket_draft (draft_id,draft_key,user_id,session_id,fault_code,window_bucket,"
                        + "device_model,symptom_summary,ticket_category,draft_status,key_source) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id + "-DUP", key, "d55e2eUser", "s", "E-X", 1L, "M", "dup", "MAINTENANCE",
                "PENDING_APPROVAL", "UT"), "uk_draft_key 必须拒重");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_draft WHERE draft_key = ?",
                Integer.class, key).intValue(), "同键行数恒 1");
        record("IDM-01", "uk_draft_key", key, "rows=1");
    }

    @Test
    @DisplayName("IDM-02 同 draft_id 二次写入——被 uk_draft_id 拒绝")
    void duplicateDraftIdIsRejectedByDb() {
        String id = D55E2eSupport.ownDraft(jdbc, "I02", "PENDING_APPROVAL");
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO one_ticket_draft (draft_id,draft_key,user_id,session_id,fault_code,window_bucket,"
                        + "device_model,symptom_summary,ticket_category,draft_status,key_source) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, "key-" + id + "-X", "d55e2eUser", "s", "E-X", 1L, "M", "dup", "MAINTENANCE",
                "PENDING_APPROVAL", "UT"));
        assertEquals(1, D55E2eSupport.draftRowCount(jdbc, id));
        record("IDM-02", "uk_draft_id", id, "rows=1");
    }

    @Test
    @DisplayName("IDM-03 不同 draft_key 互不干扰——两草稿各自 1 行、状态独立")
    void distinctKeysDoNotCollide() {
        String a = D55E2eSupport.ownDraft(jdbc, "I03A", "PENDING_APPROVAL");
        String b = D55E2eSupport.ownDraft(jdbc, "I03B", "PENDING_APPROVAL");
        post(a, "approve");
        assertEquals("APPROVED", D55E2eSupport.draftStatus(jdbc, a));
        assertEquals("PENDING_APPROVAL", D55E2eSupport.draftStatus(jdbc, b), "不得跨草稿串改");
        record("IDM-03", "independent", a, b);
    }

    // ==================== 重复请求 ====================

    @Test
    @DisplayName("IDM-04 HTTP 连发三次批准——成功恰一次、4090 恰两次")
    void repeatApproveHasSingleWinner() {
        String id = D55E2eSupport.ownDraft(jdbc, "I04", "PENDING_APPROVAL");
        List<Integer> codes = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            codes.add(post(id, "approve").get("code").asInt());
        }
        assertEquals(1, codes.stream().filter(x -> x == 200).count(), "成功须恰一次，实得 " + codes);
        assertEquals(2, codes.stream().filter(x -> x == 4090).count(), "重复须全落 4090，实得 " + codes);
        record("IDM-04", "repeat x3", codes.toString(), null);
    }

    @Test
    @DisplayName("IDM-05 重复裁决期间草稿行数恒 1 且终态恒 APPROVED")
    void repeatDoesNotMultiplyRows() {
        String id = D55E2eSupport.ownDraft(jdbc, "I05", "PENDING_APPROVAL");
        for (int i = 0; i < 4; i++) {
            post(id, "approve");
        }
        assertEquals(1, D55E2eSupport.draftRowCount(jdbc, id), "H58：重复请求不得增行");
        assertEquals("APPROVED", D55E2eSupport.draftStatus(jdbc, id));
        assertEquals(4, D55E2eSupport.auditRows(jdbc, id), "四次请求四次留痕（1 ALLOWED + 3 DENIED）");
        record("IDM-05", "row invariant", "draft rows=1", "audit rows=4");
    }

    @Test
    @DisplayName("IDM-06 audit_id 全局唯一——uk_approval_audit_id 生效且本代行间互不相同")
    void auditIdsAreUnique() {
        String id = D55E2eSupport.ownDraft(jdbc, "I06", "PENDING_APPROVAL");
        post(id, "approve");
        post(id, "approve");
        List<String> ids = jdbc.queryForList(
                "SELECT audit_id FROM one_ticket_approval_audit WHERE draft_id = ?", String.class, id);
        assertEquals(ids.size(), Set.copyOf(ids).size(), "audit_id 不得重复，实得 " + ids);
        assertEquals(35, ids.get(0).length(), "audit_id 形如 AA- 前缀 + 32 位 hex = 35 字符，实得 " + ids.get(0));
        assertTrue(ids.get(0).startsWith("AA-"), "前缀须为 AA-，实得 " + ids.get(0));
        record("IDM-06", "uk audit_id", ids.toString(), null);
    }

    @Test
    @DisplayName("IDM-07 ALLOWED 审计行恰一条且 to_status 与库侧终态一致")
    void exactlyOneAllowedRow() {
        String id = D55E2eSupport.ownDraft(jdbc, "I07", "PENDING_APPROVAL");
        for (int i = 0; i < 3; i++) {
            post(id, "approve");
        }
        int allowed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM one_ticket_approval_audit WHERE draft_id = ? AND result = 'ALLOWED'",
                Integer.class, id).intValue();
        assertEquals(1, allowed, "ALLOWED 必须恰一次");
        String toStatus = jdbc.queryForObject(
                "SELECT to_status FROM one_ticket_approval_audit WHERE draft_id = ? AND result='ALLOWED'",
                String.class, id);
        assertEquals(D55E2eSupport.draftStatus(jdbc, id), toStatus, "审计 to_status 须等于库侧终态");
        record("IDM-07", "single ALLOWED", "to_status=" + toStatus, null);
    }

    @Test
    @DisplayName("IDM-08 服务级重复裁决同样单生效——与 HTTP 级结论一致")
    void serviceLevelRepeatMatchesHttp() {
        String id = D55E2eSupport.ownDraft(jdbc, "I08", "PENDING_APPROVAL");
        AuthContext admin = new AuthContext("d55e2eAdmin", "D55E2E", "D55-DEPT-A",
                Set.of("*"), AuthRole.ADMIN);
        ApprovalOutcome first = approvalService.decide(id, ApprovalAction.APPROVE, admin);
        ApprovalOutcome second = approvalService.decide(id, ApprovalAction.APPROVE, admin);
        assertTrue(first.allowed(), "首笔应放行");
        assertTrue(!second.allowed(), "次笔应被拒");
        assertNotNull(second.receipt().auditId());
        assertEquals(4090, second.code().getCode(), "服务级重复码须与 HTTP 级同值，实得 " + second.code());
        record("IDM-08", "service repeat", "first=ALLOWED", "second=" + second.code().getCode());
    }

    @Test
    @DisplayName("IDM-09 哈希实现同源——支撑件与 AccessTokenHasher 逐字相等（禁两套实现漂移）")
    void hashImplementationIsSameSource() {
        for (String token : new String[]{D55E2eSupport.TOK_ADMIN, D55E2eSupport.TOK_USER,
                D55E2eSupport.TOK_EXPIRED, D55E2eSupport.TOK_DISABLED}) {
            assertEquals(AccessTokenHasher.sha256Hex(token), D55E2eSupport.sha256Hex(token),
                    "哈希漂移: " + token);
        }
        assertEquals(64, D55E2eSupport.sha256Hex(D55E2eSupport.TOK_ADMIN).length());
        record("IDM-09", "hash parity", "4 tokens", null);
    }

    @Test
    @DisplayName("IDM-10 四线程并发批准同一草稿——ALLOWED 恰一次（真库 CAS，非内存计数）")
    void concurrentApproveSingleWinner() throws Exception {
        String id = D55E2eSupport.ownDraft(jdbc, "I10", "PENDING_APPROVAL");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tasks.add(() -> post(id, "approve").get("code").asInt());
            }
            List<Future<Integer>> futures = pool.invokeAll(tasks);
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : futures) {
                codes.add(f.get(30, TimeUnit.SECONDS));
            }
            assertEquals(1, codes.stream().filter(x -> x == 200).count(),
                    "并发下成功须恰一次，实得 " + codes);
            assertEquals(1, D55E2eSupport.draftRowCount(jdbc, id), "并发不得增行");
            assertEquals("APPROVED", D55E2eSupport.draftStatus(jdbc, id));
            record("IDM-10", "concurrent x4", codes.toString(), "rows=1");
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 工具方法 ====================

    private JsonNode post(String draftId, String action) {
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.AUTHORIZATION, "Bearer " + D55E2eSupport.TOK_ADMIN);
        ResponseEntity<String> resp = rest.exchange("/api/v1/ticket/drafts/" + draftId + "/" + action,
                HttpMethod.POST, new HttpEntity<>(h), String.class);
        try {
            return MAPPER.readTree(resp.getBody());
        } catch (Exception e) {
            throw new IllegalStateException("响应非 JSON :: " + resp.getBody(), e);
        }
    }

    private void record(String tag, String step, Object k1, Object k2) {
        D55E2eSupport.appendJsonl(sink, Map.of("ts", D55E2eSupport.nowStamp(), "tag", tag,
                "step", step, "detail", String.valueOf(k1), "db", String.valueOf(k2)));
    }
}
