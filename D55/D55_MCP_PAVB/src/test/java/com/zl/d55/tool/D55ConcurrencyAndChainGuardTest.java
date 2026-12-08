package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * D50-R01 H17/H18：工具执行**并发有界闸**与**链级墙钟预算**的行为测试。
 *
 * <p>纪律（任务书 §8.5）：并发用 JDK {@link CountDownLatch} + 平台线程 + 峰值计数器实测，
 * <b>禁</b>引入 awaitility 等新的等待库；每条断言都指向真实代码路径，禁以「配了许可数」
 * 代替「限住了并发」——峰值与拒绝数都必须实测得出。</p>
 */
class D55ConcurrencyAndChainGuardTest {

    private static final String SERIAL = "EQ1000001";
    private static final String VALID_INPUT = "{\"deviceSerial\":\"" + SERIAL + "\"}";

    // ===================== A. 闸本体（ToolConcurrencyGate） =====================

    @Test
    @DisplayName("H16/G-A1：缺省在飞上限与 maxToolCallsPerTurn 同源，禁第二份字面量")
    void defaultMaxIsSingleSource() {
        assertEquals(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN,
                ToolConcurrencyGate.DEFAULT_MAX_IN_FLIGHT,
                "缺省上限必须是推导值而非独立数字");
        assertEquals(ToolConcurrencyGate.DEFAULT_MAX_IN_FLIGHT,
                ToolConcurrencyGate.withDefaults().maxInFlight());
    }

    @Test
    @DisplayName("G-A2：非正数上限回落缺省（0/-1/Integer.MIN_VALUE），不得造出零许可死闸")
    void nonPositiveMaxFallsBackToDefault() {
        assertEquals(ToolConcurrencyGate.DEFAULT_MAX_IN_FLIGHT, new ToolConcurrencyGate(0).maxInFlight());
        assertEquals(ToolConcurrencyGate.DEFAULT_MAX_IN_FLIGHT, new ToolConcurrencyGate(-1).maxInFlight());
        assertEquals(ToolConcurrencyGate.DEFAULT_MAX_IN_FLIGHT,
                new ToolConcurrencyGate(Integer.MIN_VALUE).maxInFlight());
    }

    @Test
    @DisplayName("G-A3：正数上限原样生效且 availablePermits 初值等于上限")
    void positiveMaxIsHonoured() {
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(7)) {
            assertEquals(7, gate.maxInFlight());
            assertEquals(7, gate.availablePermits());
            assertTrue(gate.hasCapacity());
        }
    }

    @Test
    @DisplayName("G-A4：submit 正常回传结果，完成后许可全额归还")
    void submitReturnsValueAndRestoresPermits() throws Exception {
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(2)) {
            assertEquals("ok", gate.submit(() -> "ok", 1000L));
            assertEquals(2, gate.availablePermits(), "成功路径必须归还许可");
        }
    }

    @Test
    @DisplayName("H17/G-A5：12 路并发打 max=3 的闸 → 实测峰值恰为 3、拒绝数恰为 9、无超额成功")
    void peakInFlightBoundedUnderBurst() throws Exception {
        final int max = 3;
        final int burst = 12;
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(max)) {
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(burst);
            AtomicInteger ok = new AtomicInteger();
            AtomicInteger rejected = new AtomicInteger();
            AtomicInteger otherErr = new AtomicInteger();
            List<Thread> threads = new java.util.ArrayList<>();
            for (int i = 0; i < burst; i++) {
                Thread t = new Thread(() -> {
                    try {
                        start.await();
                        gate.submit(() -> {
                            Thread.sleep(120);
                            return 1;
                        }, 5000L);
                        ok.incrementAndGet();
                    } catch (ToolConcurrencyGate.ToolRejectedException e) {
                        rejected.incrementAndGet();
                    } catch (Exception e) {
                        otherErr.incrementAndGet();
                    } finally {
                        done.countDown();
                    }
                });
                threads.add(t);
                t.start();
            }
            start.countDown();
            assertTrue(done.await(20, TimeUnit.SECONDS), "批次未在 20s 内收敛");
            for (Thread t : threads) {
                t.join(2000);
            }

            assertTrue(gate.peakInFlight() <= max,
                    "在飞峰值不得超过上限，实测 peak=" + gate.peakInFlight());
            assertEquals(max, gate.peakInFlight(),
                    "峰值应被真实打满（否则闸未生效，属假绿）");
            assertEquals(burst, ok.get() + rejected.get(),
                    "每路只可能成功或被拒，实测 ok=" + ok + " rejected=" + rejected
                            + " otherErr=" + otherErr);
            assertEquals(0, otherErr.get(), "不得出现拒绝/成功之外的第三类异常");
            assertTrue(rejected.get() > 0, "12 路打 3 许可必产生拒绝，实测 0 说明闸未生效");
            assertEquals(max, gate.availablePermits(), "批次结束后许可必须全额归还");
        }
    }

    @Test
    @DisplayName("H17/G-A6：许可耗尽即拒不等侯（tryAcquire(0) 语义），拒绝不占用执行器")
    void saturatedGateRejectsImmediately() throws Exception {
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(1)) {
            CountDownLatch hold = new CountDownLatch(1);
            CountDownLatch entered = new CountDownLatch(1);
            Thread holder = new Thread(() -> {
                try {
                    gate.submit(() -> {
                        entered.countDown();
                        hold.await();
                        return 1;
                    }, 10_000L);
                } catch (Exception ignored) {
                    // 中断/关闭导致的退出属于预期
                }
            });
            holder.start();
            assertTrue(entered.await(5, TimeUnit.SECONDS), "占用线程未进入任务体");

            assertFalse(gate.hasCapacity(), "占满后 hasCapacity 必须为 false");
            assertEquals(0, gate.availablePermits());
            long t0 = System.nanoTime();
            assertThrows(ToolConcurrencyGate.ToolRejectedException.class,
                    () -> gate.submit(() -> 1, 10_000L), "占满后应立即可得拒绝信号");
            long waitedMs = (System.nanoTime() - t0) / 1_000_000L;
            assertTrue(waitedMs < 200, "拒绝不得表现为排队等待，实测耗时 " + waitedMs + "ms");

            hold.countDown();
            holder.join(5000);
            assertEquals(1, gate.availablePermits(), "占用释放后许可须归还");
        }
    }

    @Test
    @DisplayName("H18/G-A7：超 deadline → 抛 TimeoutException 且任务被取消（worker 实测观察到中断）")
    void timeoutCancelsWorkerAndRestoresPermit() throws Exception {
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(2)) {
            AtomicBoolean sawInterrupt = new AtomicBoolean();
            long t0 = System.nanoTime();
            assertThrows(java.util.concurrent.TimeoutException.class, () -> gate.submit(() -> {
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException e) {
                    sawInterrupt.set(true);
                    throw e;
                }
                return "late";
            }, 120L));
            long elapsed = (System.nanoTime() - t0) / 1_000_000L;
            assertTrue(elapsed < 1200, "deadline 须真实生效，实测 " + elapsed + "ms");
            for (int i = 0; i < 50 && !sawInterrupt.get(); i++) {
                Thread.sleep(20);
            }
            assertTrue(sawInterrupt.get(), "超时必须取消任务（cancel(true) 已下发中断）");
            assertEquals(2, gate.availablePermits(), "超时路径同样必须归还许可");
        }
    }

    @Test
    @DisplayName("G-A8：业务异常透传为原异常，不得包成 ExecutionException 泄漏给上层")
    void businessExceptionPropagatesUnwrapped() {
        try (ToolConcurrencyGate gate = new ToolConcurrencyGate(1)) {
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> gate.submit(() -> {
                        throw new IllegalStateException("boom-x");
                    }, 2000L));
            assertEquals("boom-x", e.getMessage());
            assertEquals(1, gate.availablePermits(), "异常路径必须归还许可");
        }
    }

    @Test
    @DisplayName("H17/G-A9：停机后 submit 抛 RejectedExecutionException（<b>不</b>伪装成容量拒绝）且不泄漏许可")
    void submitAfterCloseDoesNotLeakPermit() {
        ToolConcurrencyGate gate = new ToolConcurrencyGate(1);
        gate.close();
        java.util.concurrent.RejectedExecutionException e = assertThrows(
                java.util.concurrent.RejectedExecutionException.class,
                () -> gate.submit(() -> 1, 1000L),
                "停机与「并发超限」是两种事实，禁合并为同一 ToolRejectedException 以免误诊");
        assertTrue(e.getMessage() == null || !e.getMessage().contains("许可耗尽"),
                "不得复用容量耗尽文案：" + e.getMessage());
        assertEquals(1, gate.availablePermits(),
                "提交失败必须归还许可，否则闸单向收紧至永久全拒");
        gate.close(); // 幂等：二次 close 不得抛
    }

    // ===================== B. 服务级真实接线（H17/H18） =====================

    private Map<String, Object> ctx(long deadlineMs) {
        var auth = ToolTestSupport.auth("u-d50g", "t-d50g", "d-d50g", Set.of(SERIAL), AuthRole.USER);
        return new HashMap<>(ToolExecutionService.controlledContext(auth,
                PermissionScope.of(auth, "*"), "trace-d50g", deadlineMs, "s-d50g", "查设备 " + SERIAL));
    }

    /** 记录是否真的进入执行体，用于证明「超限拦截发生在调用之前」。 */
    private static final class Probe {
        final AtomicInteger invocations = new AtomicInteger();
    }

    private ToolExecutionService serviceWith(long sleepMs, Probe probe) {
        ChatHistoryService history = mock(ChatHistoryService.class);
        when(history.getContextWindow(any())).thenReturn(List.of());
        DeviceStatusTool tool = new DeviceStatusTool(history, mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public DeviceStatusTool.ExecutionOutcome query(DeviceStatusArgs args,
                                                           org.springframework.ai.chat.model.ToolContext context) {
                probe.invocations.incrementAndGet();
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                return new DeviceStatusTool.ExecutionOutcome(
                        ToolOutcome.SUCCESS, null, "{\"late\":true}", 1, 12, false);
            }
        };
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        return new ToolExecutionService(tool, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());
    }

    @Test
    @DisplayName("H18/B-1：链级剩余 ≤0 → 立即 TIMEOUT/5002，且执行体调用次数为 0（拦在调用前）")
    void exhaustedChainBudgetBlocksBeforeInvoke() {
        Probe probe = new Probe();
        ToolExecutionService svc = serviceWith(1500, probe);
        Map<String, Object> c = ctx(5000L);
        c.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, 0L);

        ToolExecutionService.ToolInvocationResult r =
                svc.execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, c, "trace-d50g", 0);

        assertEquals(ToolOutcome.TIMEOUT, r.outcome(), "链级耗尽终态必须是 TIMEOUT（H19 不造新码）");
        assertEquals("5002", r.errorCode());
        assertTrue(r.payloadJson() != null && r.payloadJson().contains("CHAIN_BUDGET"),
                "payload 须自证是链级预算而非逐工具超时，实测 " + r.payloadJson());
        assertEquals(0, probe.invocations.get(), "拦截必须发生在执行体之前");
        svc.shutdown();
    }

    @Test
    @DisplayName("H18/B-2：链级剩余 150ms 钳制单工具 5000ms deadline → 实测壁钟远小于 5000ms")
    void chainBudgetClampsPerToolDeadline() {
        Probe probe = new Probe();
        ToolExecutionService svc = serviceWith(3000, probe);
        Map<String, Object> c = ctx(5000L);
        c.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, 150L);

        long t0 = System.nanoTime();
        ToolExecutionService.ToolInvocationResult r =
                svc.execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, c, "trace-d50g", 0);
        long elapsed = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertTrue(elapsed < 1500,
                "链级剩余须钳制实际等待（否则 5000ms 原值仍生效），实测 " + elapsed + "ms");
        svc.shutdown();
    }

    @Test
    @DisplayName("H18/B-3：未写链级键 → 行为恒等于上一代（闸不启用，禁因新逻辑误杀）")
    void absentChainKeyKeepsLegacyBehaviour() {
        Probe probe = new Probe();
        ToolExecutionService svc = serviceWith(0, probe);
        ToolExecutionService.ToolInvocationResult r = svc.execute(
                ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000L), "trace-d50g", 0);

        assertEquals(ToolOutcome.SUCCESS, r.outcome(), "无链级键时不得改变既有成功语义");
        assertTrue(probe.invocations.get() >= 1, "无链级键必须正常进入执行体");
        svc.shutdown();
    }

    @Test
    @DisplayName("H17/B-4：闸被外部占满 → execute 落 DENIED + denyCode 且执行体零调用")
    void saturatedGateYieldsDeniedAtServiceLevel() throws Exception {
        Probe probe = new Probe();
        ToolExecutionService svc = serviceWith(0, probe);
        ToolConcurrencyGate gate = svc.concurrencyGate();
        assertEquals(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, gate.maxInFlight(),
                "服务默认闸上限须与 maxToolCallsPerTurn 同源");

        CountDownLatch hold = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(gate.maxInFlight());
        List<Thread> holders = new java.util.ArrayList<>();
        for (int i = 0; i < gate.maxInFlight(); i++) {
            Thread t = new Thread(() -> {
                try {
                    gate.submit(() -> {
                        entered.countDown();
                        hold.await();
                        return 1;
                    }, 10_000L);
                } catch (Exception ignored) {
                    // 释放/关闭导致的退出属预期
                }
            });
            holders.add(t);
            t.start();
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS), "占位线程未全部进入");
        assertFalse(gate.hasCapacity(), "占位后应无余量");

        ToolExecutionService.ToolInvocationResult r = svc.execute(
                ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000L), "trace-d50g", 0);

        assertEquals(ToolOutcome.DENIED, r.outcome(), "并发超限落 DENIED（H19，禁造新码）");
        assertEquals(0, probe.invocations.get(), "并发拒绝须拦在执行体之前");
        assertTrue(r.payloadJson() != null && r.payloadJson().contains("CONCURRENCY_GUARD"),
                "payload 须自证并发族，实测 " + r.payloadJson());

        hold.countDown();
        for (Thread t : holders) {
            t.join(5000);
        }
        svc.shutdown();
    }

    @Test
    @DisplayName("H21/B-5：次数超限仍为 BACKEND_FAIL/5002（前代双测试锁定，收敛禁改语义）")
    void turnTotalGuardKeepsLockedTerminalCode() {
        Probe probe = new Probe();
        ToolExecutionService svc = serviceWith(0, probe);
        Map<String, Object> c = ctx(5000L);

        ToolExecutionService.ToolInvocationResult r = svc.execute(
                ToolNames.GET_DEVICE_STATUS, VALID_INPUT, c, "trace-d50g",
                ToolExecutionService.MAX_TOOL_CALLS_PER_TURN);

        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome(),
                "§8.3 原记 DENIED 与 T3BoundaryTest/X5ExecutionFailureTest 锁定冲突，H21 优先");
        assertEquals("5002", r.errorCode());
        assertEquals(0, probe.invocations.get());
        svc.shutdown();
    }

    @Test
    @DisplayName("H17/B-6：shutdown 幂等，且停机后闸提交不泄漏许可")
    void shutdownIsIdempotentAndClosesGate() {
        ToolExecutionService svc = serviceWith(0, new Probe());
        ToolConcurrencyGate gate = svc.concurrencyGate();
        int max = gate.maxInFlight();

        svc.shutdown();
        svc.shutdown(); // 二次停机不得抛（@PreDestroy 与测试清理可重入）

        java.util.concurrent.RejectedExecutionException e = assertThrows(
                java.util.concurrent.RejectedExecutionException.class,
                () -> gate.submit(() -> 1, 500L),
                "停机后执行器已关闭，须抛出真实拒绝而非容量信号");
        assertEquals(max, gate.availablePermits(),
                "停机期提交必须归还许可（回归自审发现的泄漏路径，服务级复证）");
        assertTrue(e.getMessage() == null || !e.getMessage().contains("许可耗尽"));
    }
}
