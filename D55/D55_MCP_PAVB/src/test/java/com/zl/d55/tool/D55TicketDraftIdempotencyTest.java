package com.zl.d55.tool;

import com.zl.d55.tool.draft.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U2 草稿服务层（任务书 §5.1 U2，要求 ≥14，本类 18）。
 *
 * <p><b>存储层</b>：本类走 {@link InMemoryTicketDraftStore}（镜像层），
 * 真库层由 {@code D51DraftConcurrencyTest} 的 Mapper 桩与建表留痕分别承担；
 * 两层结论<b>禁互洗</b>——镜像层通过不代表唯一索引生效，反之亦然。</p>
 */
class D55TicketDraftIdempotencyTest {

    private static final long W = 3600L;
    private static final long E1 = 1701340000L;   // 桶起点 1701338400
    private static final long E2 = 1701342000L;   // 次窗起点

    private TicketDraftService newService() {
        return new TicketDraftService(new InMemoryTicketDraftStore(), W);
    }

    @Test
    @DisplayName("S-01 首次调用产草稿：idempotentHit=false 且行数 1")
    void firstCallCreates() {
        TicketDraftService svc = newService();
        TicketDraftRecord r = svc.createOrHit("u-1", "E-42", "M9", "机器异响", "MECHANICAL", null, E1);
        assertNotNull(r);
        assertEquals(false, r.idempotentHit());
        assertEquals(1L, svc.rowCount());
    }

    @Test
    @DisplayName("S-02 同键再入命中：回既有 draftId，行数仍 1（R2 主断言）")
    void secondCallHitsExisting() {
        TicketDraftService svc = newService();
        TicketDraftRecord first = svc.createOrHit("u-1", "E-42", "M9", "机器异响", "MECHANICAL", null, E1);
        TicketDraftRecord second = svc.createOrHit("u-1", "E-42", "M9", "机器异响", "MECHANICAL", null, E1);
        assertEquals(first.draftId(), second.draftId(), "重复调用不得另生成效工单草稿");
        assertEquals(1L, svc.rowCount());
        assertTrue(second.idempotentHit());
    }

    @Test
    @DisplayName("S-03 命中不改内容：createdAt / keySource 与首写逐字一致")
    void hitKeepsOriginalFields() {
        TicketDraftService svc = newService();
        TicketDraftRecord first = svc.createOrHit("u-1", "E-42", "M9", "机器异响", "MECHANICAL", null, E1);
        TicketDraftRecord second = svc.createOrHit("u-1", "E-42", "M9", "换了描述", "ELECTRICAL", null, E1 + 60);
        assertEquals(first.createdAt(), second.createdAt());
        assertEquals(first.keySource(), second.keySource());
        assertEquals(first.faultCodeNorm(), second.faultCodeNorm());
        assertEquals(1L, svc.rowCount());
    }

    @Test
    @DisplayName("S-04 不同 userId 同故障同窗 → 两条草稿（主体维度生效）")
    void differentUserTwoRows() {
        TicketDraftService svc = newService();
        svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", null, E1);
        svc.createOrHit("u-2", "E-42", "M9", "a", "MECHANICAL", null, E1);
        assertEquals(2L, svc.rowCount());
    }

    @Test
    @DisplayName("S-05 同用户不同故障码 → 两条草稿（业务键维度生效）")
    void differentFaultCodeTwoRows() {
        TicketDraftService svc = newService();
        svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", null, E1);
        svc.createOrHit("u-1", "E-77", "M9", "a", "MECHANICAL", null, E1);
        assertEquals(2L, svc.rowCount());
    }

    @Test
    @DisplayName("S-06 跨窗第 2 行属既定语义（KP23 窗口裁决：窗口外不去重）")
    void crossWindowCreatesSecondRow() {
        TicketDraftService svc = newService();
        TicketDraftRecord a = svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", null, E1);
        TicketDraftRecord b = svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", null, E2);
        assertNotEquals(a.draftId(), b.draftId(), "跨窗应视为新一轮故障描述");
        assertEquals(2L, svc.rowCount());
        assertFalse(a.idempotentHit());
        assertFalse(b.idempotentHit());
    }

    @Test
    @DisplayName("S-07 L1 显式键跨窗仍去重（显式优先，覆盖窗口语义）")
    void explicitKeyDedupesAcrossWindows() {
        TicketDraftService svc = newService();
        TicketDraftRecord a = svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", "req-abc", E1);
        TicketDraftRecord b = svc.createOrHit("u-1", "E-42", "M9", "a", "MECHANICAL", "req-abc", E2);
        assertEquals(a.draftId(), b.draftId());
        assertEquals(1L, svc.rowCount());
        assertEquals(TicketDraftService.KEY_SOURCE_EXPLICIT, b.keySource());
    }

    @Test
    @DisplayName("S-08 显式键路径的 draftKey 就是原串（不做哈希，可人工比对）")
    void explicitKeyStoredRaw() {
        TicketDraftService svc = newService();
        TicketDraftRecord r = svc.createOrHit("u-1", "E-42", null, "a", null, "req-xyz", E1);
        assertEquals("req-xyz", r.draftKey());
        assertEquals(TicketDraftService.KEY_SOURCE_EXPLICIT, r.keySource());
    }

    @Test
    @DisplayName("S-09 缺省路径 keySource=DERIVED 且键为派生摘要")
    void derivedKeySourceFlag() {
        TicketDraftService svc = newService();
        TicketDraftRecord r = svc.createOrHit("u-1", "E-42", null, "a", null, null, E1);
        assertEquals(TicketDraftService.KEY_SOURCE_DERIVED, r.keySource());
        assertEquals(IdempotencyKeyFactory.deriveDraftKey("u-1", "E-42", E1, W), r.draftKey());
    }

    @Test
    @DisplayName("S-10 显式键与派生键互不相干：同请求换 requestKey 即另生一行（显式语义即调用方自持）")
    void differentExplicitKeysCreateSeparateRows() {
        TicketDraftService svc = newService();
        svc.createOrHit("u-1", "E-42", null, "a", null, "req-1", E1);
        svc.createOrHit("u-1", "E-42", null, "a", null, "req-2", E1);
        assertEquals(2L, svc.rowCount(), "显式键由调用方自持，服务层不得偷偷回落派生键");
    }

    @Test
    @DisplayName("S-11 空 requestKey 视为未提供，回落派生键（禁把空串当有效锚）")
    void blankExplicitKeyFallsBackToDerived() {
        TicketDraftService svc = newService();
        TicketDraftRecord r = svc.createOrHit("u-1", "E-42", null, "a", null, "   ", E1);
        assertEquals(TicketDraftService.KEY_SOURCE_DERIVED, r.keySource());
    }

    @Test
    @DisplayName("S-12 非法 requestKey 显式抛错，禁静默改用派生键")
    void illegalExplicitKeyThrows() {
        TicketDraftService svc = newService();
        assertThrows(IllegalArgumentException.class,
                () -> svc.createOrHit("u-1", "E-42", null, "a", null, "bad key|with pipe", E1));
        assertEquals(0L, svc.rowCount(), "拒绝路径不得留下半行");
    }

    @Test
    @DisplayName("S-13 新建草稿恒待裁决（值集本代已扩三值，创建路径仍只产出首值）")
    void statusAlwaysPendingApproval() {
        TicketDraftService svc = newService();
        TicketDraftRecord r = svc.createOrHit("u-1", null, null, "a", null, null, E1);
        // 这条仍是本代要守的语义：建单入口禁直接产出终态，裁决只能走 HTTP 审批面
        assertEquals(TicketDraftStatus.PENDING_APPROVAL, r.status());
        // 前代此处断言 values().length == 1 兼验「单值封闭」。本代终态值已存在，
        // 封闭性改由「创建路径恒首值」+ 守卫件的三值序断言共同承担
        assertEquals(3, TicketDraftStatus.values().length);
    }

    @Test
    @DisplayName("S-14 窗口值确由构造注入（回读位=3600；H25 非硬编码的运行时证据）")
    void windowIsInjectedNotHardcoded() {
        TicketDraftService svc = newService();
        assertEquals(3600L, svc.windowSeconds());
        TicketDraftService narrow = new TicketDraftService(new InMemoryTicketDraftStore(), 900L);
        assertEquals(900L, narrow.windowSeconds());
    }

    @Test
    @DisplayName("S-15 窗口粒度决定去重边界：同一秒对宽窗同键、窄窗异键")
    void windowGranularityChangesDedup() {
        TicketDraftService wide = newService();
        TicketDraftService narrow = new TicketDraftService(new InMemoryTicketDraftStore(), 900L);
        wide.createOrHit("u-1", "E-42", null, "a", null, null, E1);
        wide.createOrHit("u-1", "E-42", null, "a", null, null, E1 + 1800);
        assertEquals(1L, wide.rowCount(), "宽窗（3600s）内两次调用应同键");
        narrow.createOrHit("u-1", "E-42", null, "a", null, null, E1);
        narrow.createOrHit("u-1", "E-42", null, "a", null, null, E1 + 1800);
        assertEquals(2L, narrow.rowCount(), "窄窗（900s）内相隔 1800s 应跨窗");
    }

    @Test
    @DisplayName("S-16 非正窗口在构造期即拒（配置笔误不得静默退化为全同键）")
    void nonPositiveWindowRejectedAtCtor() {
        assertThrows(IllegalArgumentException.class,
                () -> new TicketDraftService(new InMemoryTicketDraftStore(), 0L));
        assertThrows(IllegalArgumentException.class,
                () -> new TicketDraftService(new InMemoryTicketDraftStore(), -5L));
    }

    @Test
    @DisplayName("S-17 内容字段不参与裁决：型号/摘要/类别全变仍同键")
    void contentDoesNotAffectKey() {
        TicketDraftService svc = newService();
        TicketDraftRecord a = svc.createOrHit("u-1", "E-42", "M9", "异响", "MECHANICAL", null, E1);
        TicketDraftRecord b = svc.createOrHit("u-1", "E-42", "M30", "冒烟且停机", "ELECTRICAL", null, E1);
        assertEquals(a.draftKey(), b.draftKey());
        assertEquals(a.draftId(), b.draftId());
        assertTrue(b.idempotentHit());
    }

    @Test
    @DisplayName("S-18 findByKey 命中回对象、未命中回 null；draftId 唯一且 createdAt 可回读")
    void findByKeyAndIdentity() {
        TicketDraftService svc = newService();
        TicketDraftRecord a = svc.createOrHit("u-1", "E-42", null, "a", null, null, E1);
        assertNotNull(svc.findByKey(a.draftKey()));
        assertNull(svc.findByKey("no-such-key"));
        assertTrue(a.draftId().startsWith("TD-"), "草稿标识须带 TD- 前缀以区别正式工单号");
        assertEquals(35, a.draftId().length(), "TD-(3) + UUID v4 去横线(32) = 35");
        assertEquals(Instant.ofEpochSecond(E1), a.createdAt());
        assertEquals("MIRROR", svc.storeLayer());
    }
}
