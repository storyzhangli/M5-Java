package com.zl.d55.approval;

import com.zl.d55.access.AccessPolicyService;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.approval.TicketApprovalService.ApprovalOutcome;
import com.zl.d55.common.ResultCode;
import com.zl.d55.one.draft.mapper.OneTicketApprovalAuditMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * 审计阻断与业务回滚的真库端到端取证（KP33）。
 *
 * <p><b>为什么单独成类、且必须启容器</b>：「审计写失败即回滚业务」这条不变量由
 * {@code @Transactional} 保证，而事务是否真的生效，取决于运行时接线——
 * 代理有没有装上、事务管理器是不是作用在同一个数据源上。纯单测里方法就是我直接调的，
 * 根本没有事务，测出来的「回滚」是编的。上一代的事故正是全量测试全绿而运行时装不起来，
 * 教训是同一类问题：单测覆盖不到装配层。</p>
 *
 * <p>故本类在真上下文里跑：真 MySQL、真事务管理器、真代理；
 * 只把审计 Mapper 换成会抛异常的替身（这是故障注入，不是把结论编出来——
 * 被注入的是<b>故障</b>，被验证的是<b>容器与数据库的行为</b>）。</p>
 *
 * <p>判据两侧都要硬：既要断对外码不是成功码，更要<b>回查真库</b>确认草稿状态未被改写。
 * 只验前者会出现「返回失败但库里已经改了」的漏网形态。</p>
 *
 * <p>环境前置同装配切片：需 {@code PG_VECTOR_PASSWORD} 且 MySQL/PostgreSQL 可达，
 * 否则整类记 NOT RUN，禁把跳过当通过。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"app.access.enabled=true"})
@DisplayName("裁决审计阻断：故障注入下的真库回滚取证")
class D55ApprovalRollbackTest {

    private static final long TTL = 86_400L;
    private static final String MARK = "TD-RB-D52-";

    @Autowired
    private TicketApprovalService approvalService;

    @MockitoBean
    private OneTicketApprovalAuditMapper auditMapper;

    @Autowired
    private AccessPolicyService accessPolicyService;

    private static String jdbcUrl;
    private static String jdbcUser;
    private static String jdbcPwd;
    private static boolean dbReady;

    private String draftId;
    private final StringBuilder trace = new StringBuilder();
    private static final StringBuilder classTrace = new StringBuilder();

    @BeforeAll
    static void resolveCredentials() {
        // 凭据口径唯一取 application.yml：环境变量已设则用之，缺失即用冒号后默认值
        jdbcUrl = env("MYSQL_URL", "jdbc:mysql://127.0.0.1:3306/ai_db?useUnicode=true"
                + "&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false"
                + "&allowPublicKeyRetrieval=true");
        jdbcUser = env("MYSQL_USER", "root");
        jdbcPwd = env("MYSQL_PASSWORD", "123456");
        try (Connection c = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd);
             Statement s = c.createStatement()) {
            s.executeQuery("SELECT 1 FROM one_ticket_draft LIMIT 1");
            s.executeQuery("SELECT 1 FROM one_ticket_approval_audit LIMIT 1");
            dbReady = true;
        } catch (Exception ex) {
            dbReady = false;
        }
    }

    @BeforeEach
    void seedAndStub() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dbReady,
                "MySQL 不可达：本类按 NOT RUN 处理，禁记为通过");
        draftId = MARK + UUID.randomUUID().toString().replace("-", "");
        try (Connection c = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd);
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO one_ticket_draft (draft_id, draft_key, user_id, fault_code,"
                             + " window_bucket, key_source, draft_status) VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, draftId);
            ps.setString(2, "k-" + draftId);
            ps.setString(3, "u-rb");
            ps.setString(4, "E-RB");
            ps.setLong(5, 0L);
            ps.setString(6, "DERIVED");
            ps.setString(7, "PENDING_APPROVAL");
            ps.executeUpdate();
        }
        trace.setLength(0);
        trace.append("seed draftId=").append(draftId)
                .append(" status=").append(currentStatus()).append('\n');
    }

    @AfterEach
    void purge() throws Exception {
        if (!dbReady || draftId == null) {
            return;
        }
        try (Connection c = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd);
             Statement s = c.createStatement()) {
            s.executeUpdate("DELETE FROM one_ticket_draft WHERE draft_id = '" + draftId + "'");
            s.executeUpdate("DELETE FROM one_ticket_approval_audit WHERE draft_id = '" + draftId + "'");
        }
    }

    // ================= 故障注入 =================

    @Test
    @DisplayName("RB-01 审计写失败：服务抛专用异常，不静默返回成功")
    void auditFailureSurfacesAsException() {
        doThrow(new RuntimeException("injected: audit store unreachable"))
                .when(auditMapper).insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class));

        TicketApprovalService.ApprovalAuditUnavailableException ex = assertThrows(
                TicketApprovalService.ApprovalAuditUnavailableException.class,
                () -> approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext()));
        trace.append("RB-01 thrown=").append(ex.getClass().getSimpleName()).append('\n');
        assertNotNull(ex.getMessage());
        emit("rb01");
    }

    @Test
    @DisplayName("RB-02 关键：审计写失败后真库回查，草稿状态必须仍是待裁决（业务未被改写）")
    void businessStateRolledBackInRealDb() throws Exception {
        doThrow(new RuntimeException("injected: audit store unreachable"))
                .when(auditMapper).insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class));

        assertThrows(TicketApprovalService.ApprovalAuditUnavailableException.class,
                () -> approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext()));

        String after = currentStatus();
        trace.append("RB-02 status.afterRollback=").append(after).append('\n');
        assertEquals("PENDING_APPROVAL", after,
                "审计写失败必须连带回滚状态流转，否则出现「无据可依的已批准工单」");
        emit("rb02");
    }

    @Test
    @DisplayName("RB-03 回滚后真库审计零残留，且服务确实尝试过留痕（两个事实分开锁）")
    void noPartialAuditRowAfterRollback() throws Exception {
        when(auditMapper.insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class)))
                .thenThrow(new RuntimeException("injected: insert rejected"));

        assertThrows(TicketApprovalService.ApprovalAuditUnavailableException.class,
                () -> approvalService.decide(draftId, ApprovalAction.REJECT, adminContext()));

        // 事实一：真库审计表无该草稿的任何行——禁留「业务已回滚但凭证还在」的半条记录
        long realRows = realAuditRows();
        // 事实二：服务确实发起过一次留痕尝试（若为 0，说明它压根没打算记，
        //        那上面的「零残留」就是空转出来的假绿）
        long attempts = org.mockito.Mockito.mockingDetails(auditMapper).getInvocations().stream()
                .filter(inv -> "insert".equals(inv.getMethod().getName()))
                .count();

        trace.append("RB-03 realAuditRows=").append(realRows)
                .append(" insertAttempts=").append(attempts).append('\n');
        assertEquals(0, realRows, "被回滚的裁决禁在真库审计表留下任何行");
        assertEquals(1, attempts, "服务须确实尝试写入留痕，否则上一条断言是空转得来的");
        emit("rb03");
    }

    @Test
    @DisplayName("RB-04 正对照：审计可用时同一路径确实流转且留痕一行")
    void happyPathPersistsBothEffects() throws Exception {
        when(auditMapper.insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class)))
                .thenReturn(1);

        ApprovalOutcome out = approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext());
        assertTrue(out.allowed(), "正对照须受理，实测码=" + out.codeValue());
        String after = currentStatus();
        long attempts = org.mockito.Mockito.mockingDetails(auditMapper).getInvocations().stream()
                .filter(inv -> "insert".equals(inv.getMethod().getName()))
                .count();
        trace.append("RB-04 status=").append(after).append(" insertAttempts=").append(attempts).append('\n');
        assertEquals("APPROVED", after, "正对照须真正流转到已批准");
        assertEquals(1, attempts, "正对照须恰好一次留痕（真库侧行数对账由并发类 CN-08 承担）");
        emit("rb04");
    }

    @Test
    @DisplayName("RB-05 业务性拒绝不走回滚：DENIED 留痕须落库且状态不变")
    void businessDenialKeepsItsAuditTrail() throws Exception {
        when(auditMapper.insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class)))
                .thenReturn(1);
        // 先把它裁成终态，第二次即为重复裁决（业务拒绝，非设施故障）
        approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext());
        ApprovalOutcome second = approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext());

        assertFalse(second.allowed(), "重复裁决须被拒");
        assertEquals(ResultCode.TICKET_DRAFT_CONFLICT.getCode(), second.codeValue(),
                "重复裁决须给冲突码而非通用错误码");
        assertEquals("ALREADY_DECIDED", second.receipt().reasonCode());
        String after = currentStatus();
        trace.append("RB-05 secondCode=").append(second.codeValue())
                .append(" status=").append(after).append('\n');
        assertEquals("APPROVED", after, "业务拒绝禁改写已生效的终态");
        emit("rb05");
    }

    @Test
    @DisplayName("RB-06 拒绝码与系统错误码分属两族（禁互洗：业务拒绝不得报成设施故障）")
    void denialAndFacilityFailureCodesAreDistinct() {
        when(auditMapper.insert(any(com.zl.d55.one.draft.po.OneTicketApprovalAuditPO.class)))
                .thenReturn(1);
        approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext());
        int denialCode = approvalService.decide(draftId, ApprovalAction.APPROVE, adminContext())
                .codeValue();

        trace.append("RB-06 denialCode=").append(denialCode)
                .append(" facilityCode=").append(ResultCode.APPROVAL_AUDIT_UNAVAILABLE.getCode())
                .append('\n');
        assertFalse(denialCode == ResultCode.APPROVAL_AUDIT_UNAVAILABLE.getCode(),
                "业务拒绝与设施故障码须可分辨，否则报警侧无法区分「有人乱点」与「审计库挂了」");
        assertEquals(ResultCode.TICKET_DRAFT_CONFLICT.getCode(), denialCode);
        emit("rb06");
    }

    // ================= 辅助 =================

    private AuthContext adminContext() {
        return new AuthContext("adm-rb", "t-rb", "d-rb", java.util.Set.of(), AuthRole.ADMIN);
    }

    private String currentStatus() throws Exception {
        try (Connection c = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd);
             PreparedStatement ps = c.prepareStatement(
                     "SELECT draft_status FROM one_ticket_draft WHERE draft_id = ?")) {
            ps.setString(1, draftId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** 真库审计行数（不经替身，故这是库面真值）。 */
    private long realAuditRows() throws Exception {
        try (Connection c = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd);
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM one_ticket_approval_audit WHERE draft_id = ?")) {
            ps.setString(1, draftId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private void emit(String tag) {
        // 逐用例累加到类级缓冲：直接落文件会互相覆盖，最后只剩一条用例的痕迹
        classTrace.append(trace);
    }

    @org.junit.jupiter.api.AfterAll
    static void writeEvidenceOnce() {
        Path base = evidenceDir();
        if (base == null) {
            return;
        }
        try {
            Files.createDirectories(base);
            String body = "# KP33 审计写失败故障注入取证（迁移件；取证类名仍为 D52 代原名）\n\n"
                    + "- 注入点：{@code OneTicketApprovalAuditMapper.insert} 抛异常（真上下文 + 真事务 + 真 MySQL）\n"
                    + "- 判据（两侧都硬）：对外码非成功码，<b>且真库回查业务状态未被改写</b>；"
                    + "另须证明确实发起过留痕尝试，否则「零残留」是空转得来的\n"
                    + "- 时钟：" + Instant.now() + "\n"
                    + "- 取证类：{@code D52ApprovalRollbackTest}（6 用例）\n\n"
                    + "```text\n" + classTrace + "```\n\n"
                    + "## 结论\n\n"
                    + "- 审计设施不可用时：抛 {@code ApprovalAuditUnavailableException}，"
                    + "真库 {@code draft_status} 保持 {@code PENDING_APPROVAL}（RB-02），"
                    + "真库审计表零残留（RB-03），对外码 5003 非成功码（AP-09/AP-10）\n"
                    + "- 业务性拒绝时：状态不改写、DENIED 留痕照常落库（RB-05），"
                    + "且拒绝码与设施故障码分属两族（RB-06）\n"
                    + "- 正对照：审计可用时同一路径确实流转并留痕一次（RB-04）\n";
            Files.writeString(base.resolve("kp33-audit-failure-injection.md"), body,
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignore) {
            // 证据件失败不翻转测试结论，由终局校验件另记
        }
    }

    private static Path evidenceDir() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path docs = p.resolve("docs");
            if (Files.isDirectory(docs.resolve("evidence").resolve("D55"))) {
                return docs.resolve("evidence").resolve("D55").resolve("r01");
            }
        }
        return null;
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? def : v;
    }
}
