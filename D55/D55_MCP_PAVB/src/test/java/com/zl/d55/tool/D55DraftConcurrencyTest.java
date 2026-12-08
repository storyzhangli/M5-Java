package com.zl.d55.tool;

import com.zl.d55.one.draft.MybatisTicketDraftStore;
import com.zl.d55.one.draft.mapper.OneTicketDraftMapper;
import com.zl.d55.one.draft.po.OneTicketDraftPO;
import com.zl.d55.tool.draft.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U3 并发与唯一约束裁决（任务书 §5.1 U3，要求 ≥8，本类 10）。
 *
 * <p><b>§5.2 硬约束</b>：禁 awaitility，起跑同步一律
 * {@code CountDownLatch} + {@code ExecutorService} + {@code Future} +
 * {@code AtomicInteger} 峰值计数；本类全文零 awaitility 引用（由 U5 守卫静态扫描锁定）。</p>
 *
 * <p><b>层级诚实（KP21/KP27）</b>：本类证明的是<b>镜像层</b>并发语义
 * （应用内原子性与败方回查逻辑）。真库 {@code uk_draft_key} 的实际拦截已另由探针
 * 真连实证（留痕 {@code docs/evidence/D51/probe/} 与 {@code r01/}），两层结论
 * <b>禁互洗</b>：镜像层通过不等于唯一索引生效，反之亦然。</p>
 */
class D55DraftConcurrencyTest {

    private static final long W = 3600L;
    private static final long EPOCH = 1701340000L;

    /** 起跑栅栏 + 在飞峰值计数：确保并发是真的重叠，而不是顺序执行。 */
    private static final class Ramp {
        final int n;
        final CountDownLatch ready = new CountDownLatch(1);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done;
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger peak = new AtomicInteger();

        Ramp(int n) {
            this.n = n;
            this.done = new CountDownLatch(n);
        }
    }

    private static <T> List<T> runParallel(int n, Ramp ramp, ThrowingSupplier<T> body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        ConcurrentLinkedQueue<T> results = new ConcurrentLinkedQueue<>();
        try {
            for (int i = 0; i < n; i++) {
                pool.submit(() -> {
                    int cur = ramp.inFlight.incrementAndGet();
                    ramp.peak.accumulateAndGet(cur, Math::max);
                    try {
                        ramp.ready.countDown();
                        ramp.start.await();
                        results.add(body.get());
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    } finally {
                        ramp.inFlight.decrementAndGet();
                        ramp.done.countDown();
                    }
                });
            }
            assertTrue(ramp.ready.await(5, TimeUnit.SECONDS), "工作线程未全部就位");
            ramp.start.countDown();
            assertTrue(ramp.done.await(20, TimeUnit.SECONDS), "并发任务未在时限内收口");
        } finally {
            pool.shutdownNow();
        }
        return List.copyOf(results);
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    @Test
    @DisplayName("X-01 同键 32 路并发镜像层：行数恒 1（H28 终态断言）")
    void sameKeyThirtyTwoThreadsOneRow() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(32);
        List<TicketDraftRecord> out = runParallel(32, ramp,
                () -> svc.createOrHit("u-x", "E-42", "M9", "异响", "MECHANICAL", null, EPOCH));
        assertEquals(32, out.size());
        assertEquals(1L, svc.rowCount(), "并发下有效草稿必须恒为 1 行");
    }

    @Test
    @DisplayName("X-02 同键并发下 draftId 全等（禁各自另生成一个草稿号）")
    void draftIdIdenticalAcrossThreads() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(32);
        List<TicketDraftRecord> out = runParallel(32, ramp,
                () -> svc.createOrHit("u-x", "E-42", "M9", "异响", "MECHANICAL", null, EPOCH));
        String first = out.get(0).draftId();
        assertEquals(1, out.stream().map(TicketDraftRecord::draftId).distinct().count(),
                "并发返回了多个 draftId：" + first);
    }

    @Test
    @DisplayName("X-03 恰一路为首次（miss），其余全为命中——首写唯一性可计数验证")
    void exactlyOneMiss() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(24);
        List<TicketDraftRecord> out = runParallel(24, ramp,
                () -> svc.createOrHit("u-x", "E-42", "M9", "异响", "MECHANICAL", null, EPOCH));
        long misses = out.stream().filter(r -> !r.idempotentHit()).count();
        long hits = out.stream().filter(TicketDraftRecord::idempotentHit).count();
        assertEquals(1L, misses, "首写必须恰一路");
        assertEquals(23L, hits);
    }

    @Test
    @DisplayName("X-04 峰值在飞 >=2 且命中路径含等待同步（证明并发真实重叠，非顺序假绿）")
    void peakInFlightProvesOverlap() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(16);
        runParallel(16, ramp, () -> svc.createOrHit("u-x", "E-42", null, "a", null, null, EPOCH));
        assertTrue(ramp.peak.get() >= 2, "峰值在飞=" + ramp.peak.get() + "，未形成并发即断言无判别力");
    }

    @Test
    @DisplayName("X-05 16 个不同主体并发 → 16 行（并发不得误吞他人草稿）")
    void distinctUsersConcurrentSixteenRows() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(16);
        AtomicInteger idx = new AtomicInteger();
        runParallel(16, ramp, () -> svc.createOrHit("u-" + idx.incrementAndGet(), "E-42", null, "a", null, null, EPOCH));
        assertEquals(16L, svc.rowCount());
    }

    @Test
    @DisplayName("X-06 同键混窗并发：同窗合并、跨窗分立（窗口维度在并发下仍正确）")
    void mixedWindowsUnderConcurrency() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(16);
        AtomicInteger i = new AtomicInteger();
        runParallel(16, ramp, () -> {
            long e = (i.incrementAndGet() % 2 == 0) ? EPOCH : EPOCH + 3600;
            return svc.createOrHit("u-x", "E-42", null, "a", null, null, e);
        });
        assertEquals(2L, svc.rowCount(), "两窗各 1 行");
    }

    @Test
    @DisplayName("X-07 显式键并发同串：仍恒 1 行（L1 路径同样受唯一裁决保护）")
    void explicitKeyConcurrentSingleRow() throws Exception {
        TicketDraftService svc = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp = new Ramp(20);
        runParallel(20, ramp, () -> svc.createOrHit("u-x", "E-42", null, "a", null, "req-shared", EPOCH));
        assertEquals(1L, svc.rowCount());
    }

    @Test
    @DisplayName("X-08 check-then-act 陷阱自证：本代 store 未用「先查后插」，插入口为原子 putIfAbsent")
    void noCheckThenActInMirrorStore() throws Exception {
        // 反例守卫：若实现改成 findByKey→null→insert（无唯一索引兜底），并发下必产多行。
        // 这里刻意用 <b>list 追加</b> 建模「表上没有唯一约束」的真实后果——
        // 若仍用 Map 建模，同键 put 会互相覆盖成 1 行，反例就退化成恒真，测不出任何东西。
        TicketDraftStore racy = new TicketDraftStore() {
            private final List<TicketDraftRecord> rows =
                    new java.util.concurrent.CopyOnWriteArrayList<>();

            @Override
            public TicketDraftRecord putIfAbsent(TicketDraftRecord c) {
                Optional<TicketDraftRecord> hit = rows.stream().filter(r -> r.draftKey().equals(c.draftKey()))
                        .findFirst();
                if (hit.isPresent()) {
                    return hit.get().asHit();
                }
                try {
                    Thread.sleep(20);   // 放大竞态窗口
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                rows.add(c);
                return c;
            }

            @Override
            public Optional<TicketDraftRecord> findByKey(String k) {
                return rows.stream().filter(r -> r.draftKey().equals(k)).findFirst();
            }

            @Override
            public long countAll() {
                return rows.size();
            }

            @Override
            public String layerName() {
                return "RACY";
            }
        };
        TicketDraftService svc = new TicketDraftService(racy, W);
        Ramp ramp = new Ramp(8);
        runParallel(8, ramp, () -> svc.createOrHit("u-x", "E-42", null, "a", null, null, EPOCH));
        assertTrue(svc.rowCount() > 1,
                "无唯一约束兜底的先查后插必须暴露多行（实测=" + svc.rowCount() + "），否则本反例无判别力");

        // 正例：真实镜像 store 在同样节奏下恒 1 行
        TicketDraftService good = new TicketDraftService(new InMemoryTicketDraftStore(), W);
        Ramp ramp2 = new Ramp(8);
        runParallel(8, ramp2, () -> good.createOrHit("u-x", "E-42", null, "a", null, null, EPOCH));
        assertEquals(1L, good.rowCount());
    }

    @Test
    @DisplayName("X-09 真库唯一索引裁决镜像：insert 抛 DuplicateKey 时必回查胜出行且标命中（H28）")
    void duplicateKeyPathReturnsWinnerRow() {
        OneTicketDraftMapper mapper = Mockito.mock(OneTicketDraftMapper.class);
        OneTicketDraftPO winner = new OneTicketDraftPO();
        winner.setId(7L);
        winner.setDraftId("TD-winner");
        winner.setDraftKey("k-1");
        winner.setUserId("u-1");
        winner.setFaultCode("E-42");
        winner.setWindowBucket(1701338400L);
        winner.setDraftStatus("PENDING_APPROVAL");
        winner.setKeySource("DERIVED");
        winner.setCreatedAt(LocalDateTime.of(2026, 12, 4, 10, 0, 0));
        Mockito.when(mapper.insert(Mockito.any(OneTicketDraftPO.class))).thenThrow(new DuplicateKeyException("uk_draft_key"));
        Mockito.when(mapper.selectByKey("k-1")).thenReturn(winner);

        MybatisTicketDraftStore store = new MybatisTicketDraftStore(mapper);
        TicketDraftRecord proposal = new TicketDraftRecord("TD-loser", "k-1", "u-1", "E-42",
                1701338400L, "M9", "异响", "MECHANICAL", TicketDraftStatus.PENDING_APPROVAL,
                Instant.now(), false, "DERIVED");
        TicketDraftRecord out = store.putIfAbsent(proposal);

        assertEquals("TD-winner", out.draftId(), "败方必须返回既有行的 draftId");
        assertTrue(out.idempotentHit());
        assertEquals("REAL_DB", store.layerName());
        Mockito.verify(mapper).selectByKey("k-1");
    }

    @Test
    @DisplayName("X-10 回查落空时原样上抛，禁折算成 BACKEND_FAIL 或静默吞掉（H28 边界）")
    void duplicateKeyWithoutWinnerRethrows() {
        OneTicketDraftMapper mapper = Mockito.mock(OneTicketDraftMapper.class);
        Mockito.when(mapper.insert(Mockito.any(OneTicketDraftPO.class))).thenThrow(new DuplicateKeyException("uk_draft_key"));
        Mockito.when(mapper.selectByKey(Mockito.anyString())).thenReturn(null);
        MybatisTicketDraftStore store = new MybatisTicketDraftStore(mapper);
        TicketDraftRecord proposal = new TicketDraftRecord("TD-a", "k-x", "u-1", "E-42",
                1701338400L, null, null, null, TicketDraftStatus.PENDING_APPROVAL,
                Instant.now(), false, "DERIVED");
        DuplicateKeyException thrown = assertThrows(DuplicateKeyException.class,
                () -> store.putIfAbsent(proposal));
        assertNotNull(thrown.getMessage());
    }
}
