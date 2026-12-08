package com.zl.d55.approval;

import com.zl.d55.tool.draft.TicketDraftStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U1 状态与过期判定（需求①的状态面 + 两条封闭性机器锁）。
 *
 * <p>本类不看数据库、不看 HTTP，只锁三件事：值集封闭且序敏感、终态不可逆、
 * 过期是纯函数现算而非入库态。之所以把「{@code EXPIRED} 不得成为枚举常量」
 * 写成断言而不是靠评审口头承诺：把它加成第四个值看起来是「更完整地表达过期」，
 * 实际会让每次过期判定都变成一次写库，而系统里没有事件源能正确说出
 * 「谁在何时把它置为过期」，这是最容易被顺手做错的取舍。</p>
 */
@DisplayName("U1 草稿状态封闭性与过期纯函数")
class D55ApprovalStatusTest {

    private static final Instant T0 = Instant.parse("2026-12-05T00:00:00Z");
    private static final long TTL = 86_400L;

    // ---------- 值集封闭 ----------

    @Test
    @DisplayName("ST-01 values() 长度恒 3（运行时为权威，文本正则仅辅证）")
    void valuesLength() {
        assertEquals(3, TicketDraftStatus.values().length);
    }

    @Test
    @DisplayName("ST-02 值序敏感：待裁决 → 准 → 不予，禁重排")
    void valuesOrder() {
        assertArrayEquals(new TicketDraftStatus[]{
                TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.APPROVED,
                TicketDraftStatus.REJECTED}, TicketDraftStatus.values());
    }

    @Test
    @DisplayName("ST-03 三个值都能从入库字面量回读（round-trip 无损）")
    void fromValueRoundTrip() {
        for (TicketDraftStatus s : TicketDraftStatus.values()) {
            assertEquals(s, TicketDraftStatus.fromValue(s.name()), s.name() + " 回读须恒等");
        }
    }

    @Test
    @DisplayName("ST-04 null 字面量显式拒（禁回落首值）")
    void nullRejected() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue(null));
    }

    @Test
    @DisplayName("ST-05 空串显式拒")
    void blankRejected() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue(""));
    }

    @Test
    @DisplayName("ST-06 大小写不得被静默吞掉")
    void caseSensitive() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("pending_approval"));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("approved"));
    }

    @Test
    @DisplayName("ST-07 过期禁成为入库态（EXPIRED 必须落在值集之外）")
    void expiredMustNotBeStorable() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("EXPIRED"),
                "过期若可入库则需事件源，本系统无定时任务也无触发器");
    }

    @Test
    @DisplayName("ST-08 正式工单态禁混入草稿值集（草稿面与正式面分离的枚举侧证据）")
    void formalMustNotBeStorable() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("FORMAL"));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("CLOSED"));
    }

    @Test
    @DisplayName("ST-09 源码文本内无第四个常量声明（值集与文本双向核）")
    void enumSourceHasExactlyThreeConstants() throws Exception {
        String src = readStatusSource();
        int declared = 0;
        for (String line : src.split("\n", -1)) {
            String t = line.trim();
            if (t.matches("^(PENDING_APPROVAL|APPROVED|REJECTED)[,;]?$")) {
                declared++;
            }
            assertFalse(t.matches("^EXPIRED[,;]?$"), "状态件里出现了过期常量：" + t);
        }
        assertEquals(3, declared, "常量声明行数须恰 3，实测=" + declared);
    }

    // ---------- 终态语义 ----------

    @Test
    @DisplayName("ST-10 待裁决非终态")
    void pendingIsNotTerminal() {
        assertFalse(TicketDraftStatus.PENDING_APPROVAL.terminal());
    }

    @Test
    @DisplayName("ST-11 两个裁决结果皆终态")
    void bothVerdictsTerminal() {
        assertTrue(TicketDraftStatus.APPROVED.terminal());
        assertTrue(TicketDraftStatus.REJECTED.terminal());
    }

    // ---------- 过期纯函数五例 + 三个异常入参 ----------

    @Test
    @DisplayName("ST-12 时限内一刻（ttl-1）未过期")
    void beforeBoundaryNotExpired() {
        assertFalse(TicketDraftStatus.isExpired(T0, TTL, T0.plusSeconds(TTL - 1)));
    }

    @Test
    @DisplayName("ST-13 恰在时限整点（ttl）判过期——边界取闭区间")
    void atBoundaryExpired() {
        assertTrue(TicketDraftStatus.isExpired(T0, TTL, T0.plusSeconds(TTL)),
                "边界口径写死为 now-createdAt >= ttl 即过期");
    }

    @Test
    @DisplayName("ST-14 越界一刻（ttl+1）过期")
    void afterBoundaryExpired() {
        assertTrue(TicketDraftStatus.isExpired(T0, TTL, T0.plusSeconds(TTL + 1)));
    }

    @Test
    @DisplayName("ST-15 时间锚缺失按 fail-closed 判过期（无法证明未过期即不给有利裁决）")
    void missingCreatedAtFailsClosed() {
        assertTrue(TicketDraftStatus.isExpired(null, TTL, T0),
                "真库该列 NOT NULL，null 只可能来自内存桩或映射缺漏，属必须暴露的异常态");
    }

    @Test
    @DisplayName("ST-16 现在时刻缺失显式拒（禁静默用系统时钟补位）")
    void nullNowRejected() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.isExpired(T0, TTL, null));
    }

    @Test
    @DisplayName("ST-17 时限非正显式拒（禁把 0 或负数当作永不过期）")
    void nonPositiveTtlRejected() {
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.isExpired(T0, 0L, T0));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.isExpired(T0, -1L, T0));
    }

    @Test
    @DisplayName("ST-18 终态行永不算过期（状态维度的过期入口）")
    void terminalNeverExpires() {
        Instant farFuture = T0.plusSeconds(TTL * 100);
        assertFalse(TicketDraftStatus.APPROVED.expiredAt(T0, TTL, farFuture));
        assertFalse(TicketDraftStatus.REJECTED.expiredAt(T0, TTL, farFuture));
        assertTrue(TicketDraftStatus.PENDING_APPROVAL.expiredAt(T0, TTL, farFuture));
    }

    @Test
    @DisplayName("ST-19 过期判定无副作用（同入参重复调用结果恒等，不推进任何状态）")
    void expiryIsPure() {
        Instant now = T0.plusSeconds(TTL + 5);
        boolean first = TicketDraftStatus.PENDING_APPROVAL.expiredAt(T0, TTL, now);
        for (int i = 0; i < 1000; i++) {
            assertEquals(first, TicketDraftStatus.PENDING_APPROVAL.expiredAt(T0, TTL, now));
        }
        assertEquals(3, TicketDraftStatus.values().length, "纯函数调用不得改变值集");
    }

    // ---------- CAS SQL 文本锁（H33 判据的静态一半） ----------

    @Test
    @DisplayName("ST-20 流转 SQL 的 WHERE 必同时含源态谓词与行定位谓词")
    void casSqlShape() throws Exception {
        String sql = extractCasSql();
        int whereAt = sql.indexOf("WHERE");
        assertTrue(whereAt > 0, "流转语句必须带 WHERE 子句");
        String where = sql.substring(whereAt);
        assertTrue(where.contains("draft_status"), "WHERE 缺源态谓词：" + where);
        assertTrue(where.contains("draft_id"), "WHERE 缺行定位谓词：" + where);
        assertTrue(sql.contains("SET draft_status"), "写的是状态列：" + sql);
    }

    @Test
    @DisplayName("ST-21 流转语句禁把源态写成常量兜底（须由参数供，否则终态互转会误判）")
    void casSourceStatusIsParameterized() throws Exception {
        String sql = extractCasSql();
        assertTrue(sql.contains("draft_status = #{fromStatus}"),
                "源态须为参数占位，实测语句=" + sql);
    }

    @Test
    @DisplayName("ST-22 流转语句不写 updated_at（该列由库侧 ON UPDATE 维护，双源必漂移）")
    void casDoesNotTouchUpdatedAt() throws Exception {
        String sql = extractCasSql();
        String setClause = sql.substring(sql.indexOf("SET"), sql.indexOf("WHERE"));
        assertFalse(setClause.contains("updated_at"), "SET 列表禁含 updated_at：" + setClause);
    }

    private static String extractCasSql() throws Exception {
        Path p = Path.of("src/main/java/com/zl/d55/one/draft/mapper/OneTicketDraftMapper.java")
                .toAbsolutePath().normalize();
        assertTrue(Files.exists(p), "Mapper 源件不存在：" + p);
        String src = Files.readString(p, StandardCharsets.UTF_8);
        int at = src.indexOf("compareAndSetStatus");
        assertTrue(at > 0, "未找到 CAS 方法");
        int ann = src.lastIndexOf("@Update", at);
        assertTrue(ann > 0, "CAS 方法未标注更新语句");
        String seg = src.substring(ann, at);
        // 注解语句在源码里被拆成「@Update("... 」与续行「+ "...」两种形态，
        // 按行首引号过滤会整段落空；改为直接抽全部字符串字面量再拼接。
        StringBuilder sql = new StringBuilder();
        java.util.regex.Matcher lm = java.util.regex.Pattern.compile("\"([^\"]*)\"").matcher(seg);
        while (lm.find()) {
            sql.append(lm.group(1));
        }
        String out = sql.toString();
        assertTrue(out.toUpperCase().contains("UPDATE ONE_TICKET_DRAFT"),
                "语句须只作用于草稿表：" + out);
        // 返回原文而非大写副本：占位符名（#{fromStatus}）是判定「源态由参数供」的依据，
        // 统一转大写会让断言与源码字面量对不上号
        return out;
    }

    private static String readStatusSource() throws Exception {
        Path p = Path.of("src/main/java/com/zl/d55/tool/draft/TicketDraftStatus.java")
                .toAbsolutePath().normalize();
        assertTrue(Files.exists(p), "状态件不存在：" + p);
        return Files.readString(p, StandardCharsets.UTF_8);
    }
}
