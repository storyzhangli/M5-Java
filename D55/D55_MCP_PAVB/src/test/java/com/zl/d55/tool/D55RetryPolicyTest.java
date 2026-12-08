package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * U2 重试策略（需求①「副作用操作默认不盲目重试」的落码验证，对应 H43 / A-24 / 偏差 D74）。
 *
 * <p><b>本类要证明的命题</b>：改码前 {@code runGuarded} 的重试判据只有
 * {@code outcome == BACKEND_FAIL} 一个条件，而类注释把重试安全性归因于
 * {@code sideEffect=NONE}——归因停留在注释上，代码从未读取该字段，即「口头契约未经守卫计」。
 * H43 之后判据变成「结果码 ∧ 副作用策略」二元合取，本类从三个独立面证明它真的在生效。</p>
 *
 * <p>三个面缺一不可，任一单独存在都不足以证明闸已接线：
 * ①<b>纯函数面</b>——直接调 {@code retrySafe} 与白名单常量，钉死取值域与 fail-closed 方向；
 * ②<b>反射面</b>——反射直调私有 {@code runGuarded}，对同一 {@code Callable} 只换
 * {@code sideEffect} 实参，用「两枪 / 一枪」的计数差做<b>双面敏感性反证</b>
 * （白名单内两枪、白名单外一枪），这是唯一能在不扩封闭枚举的前提下触达闸另一侧的方法；
 * ③<b>行为面</b>——经公开 {@code execute} 入口跑真实工具，断言 attempts/retryCount 与审计一致，
 * 证明六个在册工具的行为零漂移（H21 等价基线）。</p>
 *
 * <p>纪律：禁 awaitility（本类只用 {@link AtomicInteger} 计数与同步调用）；
 * 结论不依赖系统时钟；{@code MAX_ATTEMPTS} 为 D45 冻结值，本类只复算不改动。</p>
 */
class D55RetryPolicyTest {

    private final DeviceStatusTool deviceStatusTool = mock(DeviceStatusTool.class);
    private final FaultManualSearchTool faultManualSearchTool = mock(FaultManualSearchTool.class);
    private final MaintenanceTicketTool ticketTool = mock(MaintenanceTicketTool.class);
    private final SparePartTool sparePartTool = mock(SparePartTool.class);
    private final SpareStockTool spareStockTool = mock(SpareStockTool.class);
    private final TicketDraftTool ticketDraftTool = mock(TicketDraftTool.class);
    private final ToolAuditRecorder recorder = mock(ToolAuditRecorder.class);

    private final ToolExecutionService service = new ToolExecutionService(
            deviceStatusTool, faultManualSearchTool, ticketTool, sparePartTool, spareStockTool,
            new ToolInputValidator(), recorder, ToolTestSupport.enabledProps(), ticketDraftTool);

    private static Map<String, Object> ctx(Long deadlineMs) {
        return ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-rp", "t-rp", "d-rp", Set.of("*"), AuthRole.USER),
                null, "trace-rp", deadlineMs, "s-rp", "重试策略取证");
    }

    private ToolAuditRecord captureAudit() {
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder).emit(captor.capture());
        return captor.getValue();
    }

    private static MaintenanceTicketTool.ExecutionOutcome ticketFailOnce() {
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                "{\"error\":\"BACKEND_FAIL\"}", null, 21, false);
    }

    private static MaintenanceTicketTool.ExecutionOutcome ticketOk() {
        String payload = "{\"origin\":\"CANDIDATE_PROJECTION\",\"resultCount\":1,"
                + "\"items\":[{\"faultCode\":\"E01\"}]}";
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.SUCCESS, null, payload,
                1, payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, false);
    }

    /**
     * 反射直调私有 {@code runGuarded}，返回其中执行体被真正调用的次数。
     *
     * <p>存在理由：六个在册工具的 sideEffect 只有 NONE / DRAFT_ONLY 两种且均在白名单内，
     * 因此<b>经公开入口无法构造出「白名单外」的真实调用</b>——若只跑公开入口，
     * 本类的断言与 H43 落地前完全相同，等于假绿。此处借反射把 sideEffect 当作自变量拨动，
     * 其余入参一律不动，才得到真正的单变量反证。</p>
     *
     * <p>探针内只锁一条与结论无关的<b>恒等式</b> {@code attempts == 执行体调用次数}
     * （attempts 初值 1、发出第二枪时置 2），用以自证反射通道本身没有失真；
     * 结论性断言一律留给各用例，禁在探针里预设期望枪数（R04 曾因此误报四件）。</p>
     *
     * @param sideEffect 被拨动的唯一自变量
     * @param outcome    执行体每次返回的终态
     * @return 执行体调用次数（1=未重试，2=重试过）
     */
    private int countInvocationsThroughGate(String sideEffect, ToolOutcome outcome) throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Callable<ToolOutcome> body = () -> {
            calls.incrementAndGet();
            return outcome;
        };
        Function<ToolOutcome, ToolOutcome> identity = value -> value;
        Method gate = ToolExecutionService.class.getDeclaredMethod("runGuarded",
                Callable.class, long.class, String.class, String.class, Function.class);
        gate.setAccessible(true);
        Object guarded = gate.invoke(service, body, 5000L, "reflect-probe", sideEffect, identity);
        Method attemptsAccessor = guarded.getClass().getDeclaredMethod("attempts");
        attemptsAccessor.setAccessible(true);
        int reported = (int) attemptsAccessor.invoke(guarded);
        assertEquals(reported, calls.get(),
                "反射探针失真：attempts 与执行体实际调用次数不同源，本用例结论不可用");
        return calls.get();
    }

    // ==================== 面①：纯函数与取值域 ====================

    @Test
    @DisplayName("RP-01 白名单是显式常量集合且恰两值（H43②「禁 if/else 散落」的形态锁）")
    void whitelistIsExplicitConstantSet() {
        assertEquals(Set.of("NONE", "DRAFT_ONLY"), ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS,
                "白名单取值域漂移——每个值都必须能指到 ToolRiskMetadata 的在册实例");
        assertEquals(2, ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS.size());
    }

    @Test
    @DisplayName("RP-02 sideEffect=NONE 判可重试（T1..T5 只读零写库）")
    void noneIsRetrySafe() {
        assertTrue(ToolExecutionService.retrySafe("NONE"));
    }

    @Test
    @DisplayName("RP-03 sideEffect=DRAFT_ONLY 判可重试（入册依据是 uk_draft_key 库侧约束，非注释）")
    void draftOnlyIsRetrySafe() {
        assertTrue(ToolExecutionService.retrySafe("DRAFT_ONLY"));
    }

    @Test
    @DisplayName("RP-04 sideEffect=UNKNOWN 判不可重试（缺省拒绝：未声明副作用者不享有重试）")
    void unknownIsFailClosed() {
        assertFalse(ToolExecutionService.retrySafe("UNKNOWN"),
                "UNKNOWN 一旦被判可重试，H43 就退化为「默认放行」");
    }

    @Test
    @DisplayName("RP-05 sideEffect=null 判不可重试（fail-closed 含空值，禁 NPE 也禁放行）")
    void nullIsFailClosed() {
        assertFalse(ToolExecutionService.retrySafe(null));
    }

    @Test
    @DisplayName("RP-06 空串与大小写变体一律不可重试（字符串取值域须逐字匹配）")
    void caseAndBlankVariantsRejected() {
        assertFalse(ToolExecutionService.retrySafe(""));
        assertFalse(ToolExecutionService.retrySafe(" "));
        assertFalse(ToolExecutionService.retrySafe("none"), "小写 none 不得被宽松匹配放行");
        assertFalse(ToolExecutionService.retrySafe("draft_only"));
        assertFalse(ToolExecutionService.retrySafe("READ_ONLY"), "未来新造取值必须显式入册才有重试资格");
    }

    @Test
    @DisplayName("RP-07 完备性锁：六个在册实例的 sideEffect distinct 集合 ⊆ 白名单")
    void whitelistCoversAllRegisteredValues() {
        Set<String> declared = Set.of(
                ToolRiskMetadata.T1_DEVICE_STATUS, ToolRiskMetadata.T2_FAULT_MANUAL,
                ToolRiskMetadata.T3_MAINTENANCE_TICKET, ToolRiskMetadata.T4_SPARE_PART,
                ToolRiskMetadata.T5_SPARE_STOCK, ToolRiskMetadata.T6_TICKET_DRAFT)
                .stream().map(ToolRiskMetadata::sideEffect)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("NONE", "DRAFT_ONLY"), declared,
                "在册副作用取值与白名单不再一一对应——须重新逐值取证后显式决策");
        assertTrue(ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS.containsAll(declared),
                "存在已注册却不在白名单的取值=静默失去重试资格，属未声明的行为变更");
    }

    @Test
    @DisplayName("RP-08 UNKNOWN_METADATA 的副作用取值不入白名单（未注册名的审计面与重试面同向）")
    void unknownMetadataValueNotWhitelisted() {
        String unknownSideEffect = ToolRiskMetadata.UNKNOWN_METADATA.sideEffect();
        assertEquals("UNKNOWN", unknownSideEffect);
        assertFalse(ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS.contains(unknownSideEffect));
        assertNotEquals(ToolRiskMetadata.T1_DEVICE_STATUS.sideEffect(), unknownSideEffect,
                "禁把 UNKNOWN 元数据默认取成 T1 面（H7 名字忠实的副作用维度延伸）");
    }

    // ==================== 面②：反射单变量反证（闸的另一侧） ====================

    @Test
    @DisplayName("RP-09 反证正面：BACKEND_FAIL + NONE → 执行体恰好两枪")
    void gateAllowsRetryForNone() throws Exception {
        assertEquals(2, countInvocationsThroughGate("NONE", ToolOutcome.BACKEND_FAIL),
                "白名单内应重试且仅重试一次（MAX_ATTEMPTS=2 冻结）");
    }

    @Test
    @DisplayName("RP-10 反证同侧：BACKEND_FAIL + DRAFT_ONLY → 同样两枪（T6 未因加闸被剥夺资格）")
    void gateAllowsRetryForDraftOnly() throws Exception {
        assertEquals(2, countInvocationsThroughGate("DRAFT_ONLY", ToolOutcome.BACKEND_FAIL));
    }

    @Test
    @DisplayName("RP-11 反证另一侧：BACKEND_FAIL + UNKNOWN → 一枪即止（加闸前后的唯一差异点）")
    void gateBlocksRetryForUnknown() throws Exception {
        assertEquals(1, countInvocationsThroughGate("UNKNOWN", ToolOutcome.BACKEND_FAIL),
                "H43 未真正接线时本断言必红：白名单外仍会重试即证明判据仍是单条件");
    }

    @Test
    @DisplayName("RP-12 反证空值侧：BACKEND_FAIL + null → 一枪即止（缺省拒绝落在行为上）")
    void gateBlocksRetryForNull() throws Exception {
        assertEquals(1, countInvocationsThroughGate(null, ToolOutcome.BACKEND_FAIL));
    }

    @Test
    @DisplayName("RP-13 结果码闸独立有效：SUCCESS + NONE 也只一枪（合取的另一支不许被绕过）")
    void successNeverRetriedEvenIfWhitelisted() throws Exception {
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.SUCCESS));
    }

    @Test
    @DisplayName("RP-14 EMPTY/DENIED/INVALID_ARGS 三类非 BACKEND_FAIL 终态一律不重试")
    void otherOutcomesNeverRetried() throws Exception {
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.EMPTY));
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.DENIED));
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.INVALID_ARGS));
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.TIMEOUT),
                "retryOnReadTimeout=false 冻结语义：超时绝不重试（A3）");
        assertEquals(1, countInvocationsThroughGate("NONE", ToolOutcome.DISABLED));
    }

    // ==================== 面③：公开入口的行为零漂移（H21 等价基线） ====================

    @Test
    @DisplayName("RP-15 T3 行为面：BACKEND_FAIL 后重试成功=attempts=2/retryCount=1 忠实（加闸前后同值）")
    void t3BackendFailRetried() {
        when(ticketTool.query(any(), any())).thenReturn(ticketFailOnce(), ticketOk());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-rp-t3", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(2, r.attempts());
        ToolAuditRecord audit = captureAudit();
        assertEquals(2, audit.attempt());
        assertEquals(1, audit.retryCount(), "retryCount=attempts-1 观测位恒等（EXT-1）");
        assertEquals(audit.attempt() - 1, audit.retryCount());
    }

    @Test
    @DisplayName("RP-16 T1/T2 行为面：加闸后仍各重试一枪（NONE 在册，零漂移）")
    void t1AndT2StillRetried() {
        when(deviceStatusTool.query(any(), any())).thenReturn(
                new DeviceStatusTool.ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 21, false),
                new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"deviceSerial\":\"DEV-0001\"}", 1, 26, false));
        var r1 = service.execute(ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"DEV-0001\"}", ctx(null), "trace-rp-t1", 0);
        assertEquals(ToolOutcome.SUCCESS, r1.outcome());
        assertEquals(2, r1.attempts());
        verify(deviceStatusTool, times(2)).query(any(), any());

        when(faultManualSearchTool.search(any(), any())).thenReturn(
                new FaultManualSearchTool.SearchOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 21, false, "corpus"),
                new FaultManualSearchTool.SearchOutcome(ToolOutcome.SUCCESS, null,
                        "{\"resultCount\":1,\"items\":[]}", 1, 30, false, "corpus"));
        var r2 = service.execute(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"密封圈泄漏\"}", ctx(null), "trace-rp-t2", 0);
        assertEquals(ToolOutcome.SUCCESS, r2.outcome());
        assertEquals(2, r2.attempts(), "T2 也是 sideEffect=NONE，加闸不得改变其重试次数");
    }

    @Test
    @DisplayName("RP-17 T4/T5 行为面：族内两工具各重试一枪（R2 族不因副作用闸受扰）")
    void t4AndT5StillRetried() {
        when(sparePartTool.search(any(), any())).thenReturn(
                new SparePartTool.SearchOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 21, false, "corpus"),
                new SparePartTool.SearchOutcome(ToolOutcome.SUCCESS, null,
                        "{\"resultCount\":1,\"items\":[]}", 1, 28, false, "corpus"));
        var r4 = service.execute(ToolNames.QUERY_SPARE_PART,
                "{\"partKeyword\":\"密封圈\"}", ctx(null), "trace-rp-t4", 0, 0);
        assertEquals(2, r4.attempts());

        when(spareStockTool.search(any(), any())).thenReturn(
                new SpareStockTool.StockOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 21, false),
                new SpareStockTool.StockOutcome(ToolOutcome.SUCCESS, null,
                        "{\"resultCount\":1,\"items\":[]}", 1, 32, false));
        var r5 = service.execute(ToolNames.QUERY_SPARE_STOCK,
                "{\"partCode\":\"P-1\"}", ctx(null), "trace-rp-t5", 0, 0);
        assertEquals(2, r5.attempts());
    }

    @Test
    @DisplayName("RP-18 T6 行为面：DRAFT_ONLY 加闸后仍重试一枪（Q1 选 A 的实际代价=零行为变更）")
    void t6DraftRetriedOnce() {
        when(ticketDraftTool.create(any(), any())).thenReturn(
                new TicketDraftTool.DraftOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, null, 21, false),
                new TicketDraftTool.DraftOutcome(ToolOutcome.SUCCESS, null,
                        "{\"draftId\":\"D-1\",\"idempotentHit\":false}", "D-1", false, 28, false));
        var r = service.execute(ToolNames.CREATE_TICKET_DRAFT,
                "{\"symptomSummary\":\"漏油\",\"ticketCategory\":\"MECHANICAL\"}",
                ctx(null), "trace-rp-t6", 0, 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(2, r.attempts(),
                "若裁决改选 B（DRAFT_ONLY 不入白名单），本断言必翻为 1——该差异即 Q1 的可执行口径");
        verify(ticketDraftTool, times(2)).create(any(), any());
    }

    @Test
    @DisplayName("RP-19 未注册工具名：attempts=1 且执行体零调用（UNKNOWN 面根本进不了 runGuarded）")
    void unknownToolShortCircuitsBeforeGate() {
        var r = service.execute("d55_no_such_tool", "{}", ctx(null), "trace-rp-unk", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals(1, r.attempts(), "未注册名显式失败支=单枪，与副作用闸无关，禁混为闸生效");
        assertEquals("5000", r.errorCode());
        verify(ticketTool, never()).query(any(), any());
        verify(deviceStatusTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("RP-20 执行体抛异常 ≠ 返回 BACKEND_FAIL：异常支一枪即止（两路同名不同数）")
    void thrownExceptionIsNotRetried() {
        when(ticketTool.query(any(), any())).thenThrow(new IllegalStateException("注入：执行体炸"));
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-rp-ex", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertEquals(1, r.attempts(),
                "异常沿 catch(Exception) 落终态，不经返回值判定——本代登记该分岔，禁据此推断 BACKEND_FAIL 恒两枪");
        verify(ticketTool, times(1)).query(any(), any());
        ToolAuditRecord audit = captureAudit();
        assertEquals(1, audit.attempt());
        assertNull(audit.retryCount(),
                "单枪不得伪造 retryCount=0（L985 恒等式 attempts>1?attempts-1:null）");
    }

    @Test
    @DisplayName("RP-21 MAX_ATTEMPTS 冻结值未被 H43 改动（D45 契约，改它=改契约）")
    void maxAttemptsFrozen() {
        assertEquals(2, ToolExecutionService.MAX_ATTEMPTS);
        assertFalse(ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS.isEmpty());
    }

    @Test
    @DisplayName("RP-22 两枪皆 BACKEND_FAIL 时止于 attempts=2（禁三次以上放大成本）")
    void bothAttemptsFailStopsAtTwo() {
        when(ticketTool.query(any(), any())).thenReturn(ticketFailOnce(), ticketFailOnce());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-rp-both", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals(2, r.attempts());
        verify(ticketTool, times(2)).query(any(), any());
        ToolAuditRecord audit = captureAudit();
        assertEquals(1, audit.retryCount(), "两枪=一次重试，观测位如实");
    }

    @Test
    @DisplayName("RP-23 第二枪只享剩余预算（总预算语义）：慢首枪后的重试被压缩到剩余窗口内")
    void secondShotGetsOnlyRemainingBudget() {
        // 判据设计：单工具 deadline=1000ms；第一枪耗 700ms 后返回 BACKEND_FAIL（合法触发重试），
        // 第二枪需要 800ms 才能成功。若实现错误地给第二枪「满额」预算（=每枪翻倍成本），
        // 第二枪会在 800ms 处成功→终态 SUCCESS；正确实现只给剩余约 300ms→第二枪必然超时。
        // 因此「终态是否为 SUCCESS」即可判别，不依赖精确耗时测量（R04 首版用 sleep>deadline
        // 构造，结果第一枪自己就超时了，测的根本不是本命题，已纠）。
        AtomicInteger shots = new AtomicInteger();
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            int shot = shots.incrementAndGet();
            Thread.sleep(shot == 1 ? 700L : 800L);
            return shot == 1 ? ticketFailOnce() : ticketOk();
        });
        long t0 = System.nanoTime();
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(1000L), "trace-rp-budget", 0);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        assertEquals(2, r.attempts(), "第一枪已合法触发重试（否则本用例退化为超时用例）");
        assertNotEquals(ToolOutcome.SUCCESS, r.outcome(),
                "第二枪若拿满额预算才会成功——成功即证明每枪翻倍成本缺陷复现");
        assertTrue(elapsedMs < 1400L,
                "两枪满额最坏需 1500ms+；实测 " + elapsedMs + "ms 说明第二枪被钳制在剩余窗口");
    }

    /**
     * KP45 第二把锁：并发拒绝的<b>竞态兜底支</b>（{@code ToolExecutionService:894}）。
     *
     * <p>公开入口下这条支路几乎不可能稳定命中——{@code execute} 在 L329 先用
     * {@code hasCapacity()} 挡一道，能走到 L894 的只有「检查通过到真正 tryAcquire 之间
     * 许可被别人抢走」这个窗口。按 {@code ToolConcurrencyGate:71} 的实现，
     * {@code submit()} 内只有单次 {@code tryAcquire()}，不存在检查后的二次扣减，
     * 所以这条 catch 支路<b>在单线程下无法稳定构造</b>。</p>
     *
     * <p>本用例因此改变证法：不去伪造竞态，而是<b>直接断言两支路终态一致</b>——
     * 反射面把许可耗尽的闸喂给 {@code runGuarded}，让 L894 成为唯一可达支路，
     * 再与 L329 前置支路（本类 RP-14 与 {@code D55FaultInjectionTest} FI-06 实测 DENIED/4030）
     * 比对三要素。这比「多线程碰运气」更能说明「两条路径同裁决」这一契约本身。</p>
     */
    @Test
    @DisplayName("RP-24 竞态兜底支与前置支终态三要素全等（KP45 第二路，不靠多线程碰运气）")
    void raceFallbackMatchesPreCheckVerdict() throws Exception {
        service.applyGuardConfig(1, null);
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch free = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService solo =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<?> occupying = solo.submit(() -> {
            try {
                service.concurrencyGate().submit(() -> {
                    hold.countDown();
                    free.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    return 1;
                }, 9000L);
            } catch (Exception ignored) {
                // 占位任务自身的终态不是本用例结论，占位是否成功由 hold 断言给出
            }
        });
        try {
            assertTrue(hold.await(10, java.util.concurrent.TimeUnit.SECONDS),
                    "占位任务未就位，许可未被真占用，本用例退化为空测");
            assertFalse(service.concurrencyGate().hasCapacity(), "单许可闸应已被占满");
            AtomicInteger bodyCalls = new AtomicInteger();
            Callable<ToolOutcome> body = () -> {
                bodyCalls.incrementAndGet();
                return ToolOutcome.SUCCESS;
            };
            Method gate = ToolExecutionService.class.getDeclaredMethod("runGuarded",
                    Callable.class, long.class, String.class, String.class, Function.class);
            gate.setAccessible(true);
            Object guarded = gate.invoke(service, body, 5000L, "reflect-race", "NONE",
                    (Function<ToolOutcome, ToolOutcome>) value -> value);
            Method attemptsAccessor = guarded.getClass().getDeclaredMethod("attempts");
            attemptsAccessor.setAccessible(true);
            Object outcomeField = guarded.getClass().getDeclaredMethod("outcome").invoke(guarded);
            assertEquals(ToolOutcome.DENIED, outcomeField,
                    "竞态兜底支必须给 DENIED，落 BACKEND_FAIL 即违反 H19 映射表");
            String code = (String) guarded.getClass().getDeclaredMethod("code").invoke(guarded);
            assertEquals("4030", code, "兜底支错误码须与前置支同值（denyCode 唯一来源 AccessProperties）");
            assertEquals(0, bodyCalls.get(), "拒绝态下执行体一次都不该被调用");
            assertEquals(1, attemptsAccessor.invoke(guarded), "拒绝即止，禁在拒绝后再开第二枪");
        } finally {
            free.countDown();
            occupying.get(10, java.util.concurrent.TimeUnit.SECONDS);
            solo.shutdownNow();
            assertTrue(solo.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS),
                    "占位线程未退出，闸状态不可信");
            service.applyGuardConfig(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, null);
        }
    }
}
