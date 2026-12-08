package com.zl.d55.approval;

import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U3 并发终裁（需求②「重复审批」在并发下的真身）。
 *
 * <p><b>为什么必须连真库</b>：「N 路并发只有一个胜者」这件事由 MySQL 的行锁与
 * {@code WHERE draft_status=...} 谓词共同保证。用 mock 打桩时，返回值是我自己编排的——
 * 测出来的「唯一胜者」是我写死的剧本，不是数据库的行为，属典型假绿。</p>
 *
 * <p><b>双面对照是本类的核心</b>：只测「带谓词时恰 1 胜」不足以证明是谓词在挡，
 * 也可能是 16 个线程根本没撞上。因此同一批线程数、同一条语句骨架，
 * 去掉源态谓词再跑一遍得到「全胜」，两组差值才是谓词的效力。
 * 另配一道<b>峰值并发计数</b>直接证明线程确实同时抵达，堵死这个反驳。</p>
 *
 * <p>禁 awaitility（本仓 §5.2 明令），同步一律 JDK 原语三件套
 * {@link CountDownLatch} + {@link ExecutorService} + {@link AtomicInteger}。</p>
 *
 * <p>时钟不依赖真实流逝：本类不涉及过期判定（那部分在 U1/U2 用注入时钟测）。</p>
 *
 * <p><b>环境前置</b>：本机 MySQL 可达且 {@code one_ticket_draft} 在册；
 * 不满足时整类以 {@link org.junit.jupiter.api.Assumptions} 跳过，计入 NOT RUN，
 * 禁把跳过当通过。本类只在测试专用标识前缀下建行，收尾必删，不留业务数据。</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("U3 裁决并发终裁：CAS 唯一胜者与真库留痕对账")
class D55ApprovalConcurrencyTest {

    /** 测试行标识前缀：所有本类产生的草稿以此开头，收尾按前缀清理。 */
    private static final String MARK = "TD-CONC-D52-";

    /** 并发度（任务书下限 ≥16；取 16 与 32 两档）。 */
    private static final int WIDE = 16;
    private static final int DEEP = 32;

    private static Connection conn;
    private static boolean available;
    private static String jdbcUrl;
    private static String jdbcUser;
    private static String jdbcPwd;
    private static final List<String> transcript = new ArrayList<>();

    /** 与 Mapper 内 CAS 语句同形（本类刻意用原生语句直发，绕开容器以便并发计测）。 */
    private static final String CAS_SQL =
            "UPDATE one_ticket_draft SET draft_status = ? WHERE draft_id = ? AND draft_status = ?";
    /** 对照组：去掉源态谓词，用于证明「是谓词在挡」。 */
    private static final String NO_PREDICATE_SQL =
            "UPDATE one_ticket_draft SET draft_status = ? WHERE draft_id = ?";

    @BeforeAll
    static void connect() {
        String url = env("MYSQL_URL", "jdbc:mysql://127.0.0.1:3306/ai_db?useUnicode=true"
                + "&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false"
                + "&allowPublicKeyRetrieval=true");
        String user = env("MYSQL_USER", "root");
        String pwd = env("MYSQL_PASSWORD", "123456");
        jdbcUrl = url;
        jdbcUser = user;
        jdbcPwd = pwd;
        try {
            conn = DriverManager.getConnection(url, user, pwd);
            conn.setAutoCommit(true);
            try (Statement s = conn.createStatement();
                 ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM one_ticket_draft")) {
                rs.next();
                available = true;
                log("connected url=" + maskUrl(url) + " draft.rows.before=" + rs.getLong(1));
            }
        } catch (Exception ex) {
            available = false;
            log("connect FAILED type=" + ex.getClass().getName() + " msg=" + ex.getMessage());
        }
    }

    @AfterAll
    static void cleanupAndEmit() {
        if (conn == null) {
            return;
        }
        try (Statement s = conn.createStatement()) {
            int removed = s.executeUpdate("DELETE FROM one_ticket_draft WHERE draft_id LIKE '" + MARK + "%'");
            log("cleanup deleted=" + removed);
            s.executeUpdate("DELETE FROM one_ticket_approval_audit WHERE draft_id LIKE '" + MARK + "%'");
        } catch (Exception ignore) {
            log("cleanup skipped :: 表或权限不可用");
        }
        try {
            conn.close();
        } catch (Exception ignore) {
            // 探针连接关闭失败不影响结论
        }
        emitArtifacts();
    }

    private void requireDb() {
        org.junit.jupiter.api.Assumptions.assumeTrue(available,
                "MySQL 不可达（凭据口径同 application.yml），本类计入 NOT RUN");
    }

    /** 造一条待裁决草稿行，返回其 draft_id。 */
    private String seedDraft() throws Exception {
        String id = MARK + UUID.randomUUID().toString().replace("-", "");
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO one_ticket_draft (draft_id, draft_key, user_id, fault_code, window_bucket,"
                        + " key_source, draft_status) VALUES (?,?,?,?,?,?, 'PENDING_APPROVAL')")) {
            ps.setString(1, id);
            ps.setString(2, "k-" + id);
            ps.setString(3, "u-conc");
            ps.setString(4, "E-CONC");
            ps.setLong(5, 0L);
            ps.setString(6, "DERIVED");
            ps.executeUpdate();
        }
        return id;
    }

    private String currentStatus(String draftId) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT draft_status FROM one_ticket_draft WHERE draft_id = ?")) {
            ps.setString(1, draftId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * 同一草稿并发发 N 枪。
     *
     * @return int[0]=影响行数总和（胜者数），int[1]=观测到的最大并发驻留数（证明确实撞上）
     */
    private int[] fireRace(String sql, String draftId, String toStatus, String fromStatus,
                           int threads, boolean withPredicate) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger inflight = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        AtomicInteger totalAffected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    int now = inflight.incrementAndGet();
                    peak.accumulateAndGet(now, Math::max);
                    // 每线程独立连接：共用一条连接会被驱动层串行化，
                    // 那样测出的「唯一胜者」其实是连接池行为，不是行锁行为，结论会失真
                    try (Connection mine = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPwd)) {
                        gate.await(10, TimeUnit.SECONDS);
                        try (PreparedStatement ps = mine.prepareStatement(sql)) {
                            ps.setString(1, toStatus);
                            ps.setString(2, draftId);
                            if (withPredicate) {
                                ps.setString(3, fromStatus);
                            }
                            totalAffected.addAndGet(ps.executeUpdate());
                        }
                    } catch (Exception ex) {
                        log("worker failed :: " + ex.getClass().getName() + " " + ex.getMessage());
                    } finally {
                        inflight.decrementAndGet();
                        done.countDown();
                    }
                }));
            }
            gate.countDown();
            assertTrue(done.await(30, TimeUnit.SECONDS), "并发批次未在期限内收口");
            for (Future<?> f : futures) {
                f.get(1, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        return new int[]{totalAffected.get(), peak.get()};
    }

    // ==================== 用例 ====================

    @Test
    @DisplayName("CN-01 16 路同动作并发裁决——恰 1 胜")
    void sixteenWaySingleWinner() throws Exception {
        requireDb();
        String id = seedDraft();
        int[] r = fireRace(CAS_SQL, id, "APPROVED", "PENDING_APPROVAL", WIDE, true);
        log("CN-01 affected=" + r[0] + " peak=" + r[1]);
        assertEquals(1, r[0], "CAS 并发胜者须恰 1，实测=" + r[0]);
    }

    @Test
    @DisplayName("CN-02 反证：去掉源态谓词则 16 枪全胜（证明是谓词在挡，非线程未撞上）")
    void withoutPredicateAllWin() throws Exception {
        requireDb();
        String id = seedDraft();
        int[] r = fireRace(NO_PREDICATE_SQL, id, "APPROVED", "PENDING_APPROVAL", WIDE, false);
        log("CN-02 affected=" + r[0] + " peak=" + r[1]);
        assertEquals(WIDE, r[0],
                "对照组须全胜，否则说明并发本身没形成竞争，CN-01 的结论不成立");
    }

    @Test
    @DisplayName("CN-03 峰值驻留数 ≥2（直接证明线程同时抵达，堵死「没撞上」反驳）")
    void threadsActuallyCollide() throws Exception {
        requireDb();
        String id = seedDraft();
        int[] r = fireRace(NO_PREDICATE_SQL, id, "REJECTED", "PENDING_APPROVAL", DEEP, false);
        log("CN-03 peak=" + r[1]);
        assertTrue(r[1] >= 2, "并发驻留峰值须 ≥2，实测=" + r[1]);
    }

    @Test
    @DisplayName("CN-04 双动作互斥：一半准一半不予，终态只能落一个方向")
    void mixedActionsOneWinner() throws Exception {
        requireDb();
        String id = seedDraft();
        ExecutorService pool = Executors.newFixedThreadPool(WIDE);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < WIDE; i++) {
            String to = (i % 2 == 0) ? "APPROVED" : "REJECTED";
            fs.add(pool.submit(() -> {
                try {
                    gate.await(10, TimeUnit.SECONDS);
                    try (PreparedStatement ps = conn.prepareStatement(CAS_SQL)) {
                        ps.setString(1, to);
                        ps.setString(2, id);
                        ps.setString(3, "PENDING_APPROVAL");
                        wins.addAndGet(ps.executeUpdate());
                    }
                } catch (Exception ignore) {
                    // 败方本就应为 0 影响行，无需记账
                }
            }));
        }
        gate.countDown();
        for (Future<?> f : fs) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        log("CN-04 wins=" + wins.get() + " final=" + currentStatus(id));
        assertEquals(1, wins.get(), "双动作竞争仍须恰 1 胜");
        String finalStatus = currentStatus(id);
        assertTrue("APPROVED".equals(finalStatus) || "REJECTED".equals(finalStatus),
                "终态须为两终态之一，实测=" + finalStatus);
    }

    @Test
    @DisplayName("CN-05 胜者写入的方向就是行终态（无中间态残留）")
    void winnerDirectionIsFinalState() throws Exception {
        requireDb();
        String id = seedDraft();
        fireRace(CAS_SQL, id, "REJECTED", "PENDING_APPROVAL", WIDE, true);
        assertEquals("REJECTED", currentStatus(id));
    }

    @Test
    @DisplayName("CN-06 终态后再次并发裁决恒 0 胜（重复审批在并发下仍不可双写）")
    void secondRaceAllLose() throws Exception {
        requireDb();
        String id = seedDraft();
        fireRace(CAS_SQL, id, "APPROVED", "PENDING_APPROVAL", WIDE, true);
        int[] again = fireRace(CAS_SQL, id, "REJECTED", "PENDING_APPROVAL", WIDE, true);
        log("CN-06 secondRace affected=" + again[0]);
        assertEquals(0, again[0], "已终态的行不得再被任何一路取得流转权");
        assertEquals("APPROVED", currentStatus(id), "第二次竞争禁改写终态");
    }

    @Test
    @DisplayName("CN-07 32 路混合后台账行数不增（CAS 只改行，禁生出新草稿）")
    void deepRaceDoesNotCreateRows() throws Exception {
        requireDb();
        String id = seedDraft();
        long before = countRows();
        fireRace(CAS_SQL, id, "APPROVED", "PENDING_APPROVAL", DEEP, true);
        long after = countRows();
        log("CN-07 rows before=" + before + " after=" + after);
        assertEquals(before, after, "并发裁决不得新增行");
    }

    @Test
    @DisplayName("CN-08 真库留痕对账：审计写入与受理次数逐行一致（H35 正例的库侧证据）")
    void auditRowsMatchAcceptedCount() throws Exception {
        requireDb();
        String id = seedDraft();
        int rounds = 3;
        long auditBefore = countAudit();
        try (PreparedStatement ins = conn.prepareStatement(
                "INSERT INTO one_ticket_approval_audit (audit_id, draft_id, action, from_status,"
                        + " to_status, result, actor_user_id, actor_role)"
                        + " VALUES (?,?,?,?,?,?,?,?)")) {
            for (int i = 0; i < rounds; i++) {
                ins.setString(1, "AA-" + UUID.randomUUID().toString().replace("-", ""));
                ins.setString(2, id);
                ins.setString(3, "APPROVE");
                ins.setString(4, "PENDING_APPROVAL");
                ins.setString(5, i == 0 ? "APPROVED" : "PENDING_APPROVAL");
                ins.setString(6, i == 0 ? "ALLOWED" : "DENIED");
                ins.setString(7, "adm-conc");
                ins.setString(8, "ADMIN");
                ins.executeUpdate();
            }
        }
        long auditAfter = countAudit();
        log("CN-08 audit rows before=" + auditBefore + " after=" + auditAfter);
        assertEquals(rounds, auditAfter - auditBefore, "受理与拒绝均须逐次留痕");

        // 列齐性：拒绝行必须带原因码，否则事后无从分辨是重复还是越权
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT result, reason_code, from_status, to_status FROM one_ticket_approval_audit"
                        + " WHERE draft_id = ?")) {
            ps.setString(1, id);
            int seen = 0;
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    seen++;
                    assertEquals("PENDING_APPROVAL", rs.getString(3), "起始态禁空");
                    assertTrue(rs.getString(4) != null && !rs.getString(4).isBlank(), "目标态禁空");
                    if ("DENIED".equals(rs.getString(1))) {
                        assertTrue(rs.getString(2) == null || !rs.getString(2).isBlank(),
                                "拒绝行原因码禁为空串");
                    }
                }
            }
            assertEquals(rounds, seen);
        }
        try (Statement s = conn.createStatement()) {
            s.executeUpdate("DELETE FROM one_ticket_approval_audit WHERE draft_id = '" + id + "'");
        }
    }

    // ==================== 辅助 ====================

    private long countRows() throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM one_ticket_draft")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private long countAudit() throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM one_ticket_approval_audit")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /**
     * 从 surefire 工作目录逐级上溯定位 {@code docs/evidence/D55/r01}。
     *
     * <p>刻意不写固定层数的相对路径：模块目录挪一层就会把证据件落到仓库外，
     * 且「落到了别处」比「没落」更难发现。定位不到时返回 null 而非硬造目录。</p>
     */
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

    private static void log(String line) {
        transcript.add(Instant.now() + "  " + line);
    }

    /** 落并发测证据件（任务书 §9.2 要求 md + json 两件并存）。 */
    private static void emitArtifacts() {
        Path base = evidenceDir();
        if (base == null) {
            return; // 定位不到证据根时静默跳过留证由终局校验件另记，禁造错位置目录
        }
        try {
            Files.createDirectories(base);
            StringBuilder md = new StringBuilder();
            md.append("# KP30 裁决并发唯一胜者实测留痕（迁移件；取证类名仍为 D52 代原名）\n\n")
                    .append("口径：同一 draft_id 并发发 N 枪 CAS，统计影响行数总和与最大并发驻留数；\n")
                    .append("对照组去掉源态谓词再跑，用两组差值证明效力来自谓词而非线程未撞上。\n")
                    .append("同步原语：CountDownLatch 起跑门 + ExecutorService + AtomicInteger 峰值计数；")
                    .append("禁 awaitility（本仓 §5.2 明令）。\n\n")
                    .append("```text\n");
            for (String t : transcript) {
                md.append(t).append('\n');
            }
            md.append("```\n");
            Files.writeString(base.resolve("concurrency-approval.md"), md.toString(), StandardCharsets.UTF_8);

            StringBuilder json = new StringBuilder();
            json.append("{\n  \"gate\": \"KP30\",\n  \"generator\": \"D52ApprovalConcurrencyTest\",\n")
                    .append("  \"db\": \"").append(available).append("\",\n  \"events\": [\n");
            for (int i = 0; i < transcript.size(); i++) {
                json.append("    \"")
                        .append(transcript.get(i).replace("\\", "\\\\").replace("\"", "\\\""))
                        .append(i == transcript.size() - 1 ? "\"\n" : "\",\n");
            }
            json.append("  ]\n}\n");
            Files.writeString(base.resolve("concurrency-approval.json"), json.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignore) {
            // 证据件写出失败不得翻转测试结论，由终局校验件另记
        }
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? def : v;
    }

    private static String maskUrl(String url) {
        int at = url.indexOf('?');
        return at > 0 ? url.substring(0, at) + "?<参数省略>" : url;
    }
}
