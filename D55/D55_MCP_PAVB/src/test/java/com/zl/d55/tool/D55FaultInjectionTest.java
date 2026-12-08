package com.zl.d55.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AuthRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * U4 故障注入（需求②「过期/无权/重复/失败」中的<b>失败</b>维，范式沿 D52 KP33）。
 *
 * <p>与 D52 那轮「审计写失败注入」不同，本轮注入点在<b>工具执行体</b>，要区分的是三条
 * 同名不同源的失败路径——它们的终态与枪数都不一样，混淆即等于把重试语义写错：
 * ①执行体<b>返回</b> {@code BACKEND_FAIL} → 过副作用闸，发第二枪（attempts=2）；
 * ②执行体<b>抛异常</b> → 沿 {@code catch (Exception)} 直接落终态（attempts=1，不重试）；
 * ③执行体<b>慢于 deadline</b> → {@code TIMEOUT}，属四类绝不重试清单（attempts=1）。</p>
 *
 * <p>并发类结论一律配<b>有闸 / 去闸</b>双面取证；等待只允许
 * {@link CountDownLatch} + {@link Future} + {@link AtomicInteger}，禁 awaitility
 * （轮询式等待在慢机上会飘红，且掩盖真实调度结论）。</p>
 *
 * <p>本类同时是 §9.2 的审计样例产件位：注入终态逐条落
 * {@code docs\evidence\D55\r01\audit-samples\d55-fi-*.json}（件名含 d55，≥4 件）。</p>
 */
class D55FaultInjectionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 代际标识常量（KP50）：样例件名一律由本常量拼装，禁在多处散落 {@code "d55"} 字面量——
     * D52 迁移件里 {@code tool-call-d50-audit-*.jsonl} 之所以在本代目录内仍以 d50 命名，
     * 正是前代把字面量写死在产件处、迁移替换面未覆盖所致（本代已登记为偏差）。
     */
    private static final String GEN = "d55";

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
                ToolTestSupport.auth("u-fi", "t-fi", "d-fi", Set.of("*"), AuthRole.USER),
                null, "trace-fi", deadlineMs, "s-fi", "故障注入取证");
    }

    private static Map<String, Object> ctxWithChain(long chainRemainingMs) {
        Map<String, Object> merged = new HashMap<>(ctx(null));
        merged.put(ToolContextKeys.TOOL_CTX_CHAIN_DEADLINE_MS, chainRemainingMs);
        return merged;
    }

    private static MaintenanceTicketTool.ExecutionOutcome okTicket() {
        String payload = "{\"origin\":\"CANDIDATE_PROJECTION\",\"resultCount\":1,"
                + "\"items\":[{\"faultCode\":\"E01\"}]}";
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.SUCCESS, null, payload,
                1, payload.getBytes(StandardCharsets.UTF_8).length, false);
    }

    private static MaintenanceTicketTool.ExecutionOutcome failTicket() {
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                "{\"error\":\"BACKEND_FAIL\"}", null, 21, false);
    }

    private ToolAuditRecord captureAudit() {
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder).emit(captor.capture());
        return captor.getValue();
    }

    // ==================== 三条失败路径的终态与枪数 ====================

    @Test
    @DisplayName("FI-01 执行体抛未预期异常：BACKEND_FAIL/5000/attempts=1（异常支不进重试）")
    void thrownExceptionLandsBackendFailSingleShot() {
        when(ticketTool.query(any(), any())).thenThrow(new IllegalStateException("注入：候选投影服务炸"));
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-thrown", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertEquals(1, r.attempts(), "抛异常沿 catch(Exception) 落终态，与返回 BACKEND_FAIL 不同支");
        assertNotNull(r.payloadJson(), "失败也必须有可回注载荷，禁 null 让模型侧解析破口");
        ToolAuditRecord audit = captureAudit();
        assertEquals(1, audit.attempt());
        assertNull(audit.retryCount(), "单枪禁伪造 retryCount");
        writeSample("d55-fi-thrown-exception.json", audit);
    }

    @Test
    @DisplayName("FI-02 执行体返回 BACKEND_FAIL：过闸后重试一枪，第二枪成功即 SUCCESS/2")
    void returnedBackendFailIsRetriedOnce() {
        when(ticketTool.query(any(), any())).thenReturn(failTicket(), okTicket());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-retry", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(2, r.attempts());
        verify(ticketTool, times(2)).query(any(), any());
        ToolAuditRecord audit = captureAudit();
        assertEquals(1, audit.retryCount(), "重试一枪的观测位");
        writeSample("d55-fi-backend-fail-retried.json", audit);
    }

    @Test
    @DisplayName("FI-03 两枪皆失败：止于 attempts=2，禁第三枪放大成本")
    void bothShotsFailStopsAtTwo() {
        when(ticketTool.query(any(), any())).thenReturn(failTicket(), failTicket());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-both", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals(2, r.attempts());
        verify(ticketTool, times(2)).query(any(), any());
        writeSample("d55-fi-double-fail.json", captureAudit());
    }

    @Test
    @DisplayName("FI-04 慢执行超 deadline：TIMEOUT/5002 且工作线程被真中断（非静默半截结果）")
    void slowExecutionIsTimedOutAndInterrupted() {
        AtomicBoolean interrupted = new AtomicBoolean();
        CountDownLatch started = new CountDownLatch(1);
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            started.countDown();
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException e) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return okTicket();
        });
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(120L), "trace-fi-slow", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertEquals("5002", r.errorCode());
        assertEquals(1, r.attempts(), "retryOnReadTimeout=false 冻结语义");
        assertTrue(started.getCount() == 0, "执行体未被调用则本用例是空转");
        assertTrue(interrupted.get(), "Future.cancel(true) 须真中断在飞线程，否则线程池会泄漏");
        writeSample("d55-fi-timeout.json", captureAudit());
    }

    @Test
    @DisplayName("FI-05 超时后线程中断标志被恢复（禁吞中断污染池内后续任务）")
    void interruptFlagIsRestoredAfterTimeout() throws Exception {
        AtomicBoolean flagKept = new AtomicBoolean();
        CountDownLatch entered = new CountDownLatch(1);
        when(sparePartTool.search(any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            try {
                Thread.sleep(1200L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                flagKept.set(Thread.currentThread().isInterrupted());
            }
            return new SparePartTool.SearchOutcome(ToolOutcome.SUCCESS, null,
                    "{\"resultCount\":0,\"items\":[]}", 0, 24, false, "corpus");
        });
        service.execute(ToolNames.QUERY_SPARE_PART,
                "{\"partKeyword\":\"密封圈\"}", ctx(100L), "trace-fi-int", 0, 0);
        assertTrue(entered.await(3, TimeUnit.SECONDS), "执行体未进入即空转");
        Thread.sleep(200L);
        assertTrue(flagKept.get(), "catch 内须重新置位中断标志（不清标志属吞中断）");
    }

    // ==================== 并发闸：有闸 / 去闸双面 ====================

    @Test
    @DisplayName("FI-06 有闸面：在飞占满 4 许可后新调用=DENIED/4030，执行体零调用")
    void concurrencyGateDeniesWhenExhausted() throws Exception {
        service.applyGuardConfig(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, null);
        assertEquals(4, service.concurrencyGate().maxInFlight());
        // 用 CountDownLatch(4) 且 await 必须由「四个都到位」才返回：上一版写 latch(1)，
        // 第一个任务计数即满足 await，断言时另三个可能还没抢到许可 —— 假红源于尺子，不是闸。
        // 不用 CyclicBarrier：它在触发后立即重置，若闸侧存在取消/重投，任务会二次抵达并把
        // 清理阶段的 holder.get 拖到超时（本轮实测即栽在此，栈顶为 FutureTask.get）。
        CountDownLatch inside = new CountDownLatch(4);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int i = 0; i < 4; i++) {
                pool.submit(() -> {
                    try {
                        service.concurrencyGate().submit(() -> {
                            inside.countDown();
                            release.await(10, TimeUnit.SECONDS);
                            return 1;
                        }, 9000L);
                    } catch (Exception ignored) {
                        // 许可耗尽或超时属本用例预期，结论由计数与终态断言给出
                    }
                });
            }
            assertTrue(inside.await(10, TimeUnit.SECONDS),
                    "四个占位任务未同时到位（余量=" + inside.getCount() + "），本用例退化为空测");
            assertTrue(!service.concurrencyGate().hasCapacity(), "四个许可应已占满");
            assertEquals(0, service.concurrencyGate().availablePermits(), "许可余量须归零");
            assertEquals(4, service.concurrencyGate().peakInFlight(), "峰值应真达到 4，否则未形成占满态");
            when(ticketTool.query(any(), any())).thenReturn(okTicket());
            var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                    "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-gate-on", 0);
            assertEquals(ToolOutcome.DENIED, r.outcome(), "并发超限属 DENIED 族，不落 5000 族");
            assertEquals("4030", r.errorCode());
            verify(ticketTool, never()).query(any(), any());
            writeSample("d55-fi-concurrency-denied.json", captureAudit());
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS),
                    "占位线程未在合理时间内退出，说明闸侧有任务泄漏，须留红而非静默放行");
        }
    }

    @Test
    @DisplayName("FI-07 去闸面：同占位量下许可放宽即照常执行（证明 FI-06 拒因确为闸）")
    void relaxedGateLetsTheSameCallThrough() throws Exception {
        service.applyGuardConfig(8, null);
        CountDownLatch occupy = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int i = 0; i < 4; i++) {
                pool.submit(() -> {
                    try {
                        service.concurrencyGate().submit(() -> {
                            occupy.countDown();
                            release.await(10, TimeUnit.SECONDS);
                            return 1;
                        }, 9000L);
                    } catch (Exception ignored) {
                        // 同 FI-06
                    }
                });
            }
            assertTrue(occupy.await(5, TimeUnit.SECONDS), "占位任务未就位");
            assertTrue(service.concurrencyGate().hasCapacity(), "8 许可下应有余量");
            when(ticketTool.query(any(), any())).thenReturn(okTicket());
            var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                    "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-gate-off", 0);
            assertEquals(ToolOutcome.SUCCESS, r.outcome(),
                    "与 FI-06 唯一差异是许可数——两态结论相反才构成对闸的证明");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("FI-08 峰值在飞不越闸：8 路并发注入下每路皆有终态且 peakInFlight ≤ maxInFlight")
    void peakInFlightNeverExceedsGate() throws Exception {
        service.concurrencyGate().resetPeak();
        AtomicInteger completed = new AtomicInteger();
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(30L);
            completed.incrementAndGet();
            return okTicket();
        });
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<ToolExecutionService.ToolInvocationResult>> futures = new ArrayList<>();
        List<ToolOutcome> terminals = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                final int index = i;
                futures.add(pool.submit(() -> service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                        "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-peak-" + index, 0)));
            }
            for (Future<ToolExecutionService.ToolInvocationResult> future : futures) {
                terminals.add(future.get(15, TimeUnit.SECONDS).outcome());
            }
        } finally {
            pool.shutdownNow();
        }
        long successes = terminals.stream().filter(o -> o == ToolOutcome.SUCCESS).count();
        long denied = terminals.stream().filter(o -> o == ToolOutcome.DENIED).count();
        assertEquals(8, terminals.size(), "八路必须全部返回终态（无悬挂即无泄漏）");
        assertEquals(8L, successes + denied,
                "终态只能落在 SUCCESS/DENIED 两支，实测=" + terminals);
        assertTrue(successes >= 1L, "全拒说明闸被写成恒拒，非并发调度结论");
        assertTrue(completed.get() <= 8, "执行体调用数不得越过提交数");
        int peak = service.concurrencyGate().peakInFlight();
        assertTrue(peak <= ToolExecutionService.MAX_TOOL_CALLS_PER_TURN,
                "峰值 " + peak + " 越闸，许可回收路径有漏");
        assertTrue(peak >= 1, "峰值恒 0 说明在飞计数从未累加，peak 断言属空转");
    }

    // ==================== 链级与身份注入 ====================

    @Test
    @DisplayName("FI-09 链级预算耗尽注入：CHAIN_BUDGET/TIMEOUT，执行体零调用")
    void chainBudgetExhaustedBlocksExecution() {
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            throw new IllegalStateException("链级已耗尽，本调用不得到达执行体");
        });
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctxWithChain(0L), "trace-fi-chain", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertTrue(r.payloadJson().contains("CHAIN_BUDGET"));
        verify(ticketTool, never()).query(any(), any());
        writeSample("d55-fi-chain-budget.json", captureAudit());
    }

    @Test
    @DisplayName("FI-10 执行体返回 null 载荷：不得 NPE 逃逸，终态归 BACKEND_FAIL 族")
    void nullExecResultDoesNotEscapeAsNpe() {
        when(spareStockTool.search(any(), any())).thenReturn(null);
        var r = service.execute(ToolNames.QUERY_SPARE_STOCK,
                "{\"partCode\":\"P-1\"}", ctx(null), "trace-fi-null", 0, 0);
        assertNotNull(r.outcome(), "空结果必须归入封闭七值之一，禁 null 逃逸到调用方");
        assertNotNull(r.payloadJson(), "空结果仍须有可回注载荷（A3 禁静默半截）");
    }

    @Test
    @DisplayName("FI-11 故障不改变审计落库次数：每次注入恰好 emit 一行（禁双记或漏记）")
    void eachInjectionEmitsExactlyOneAuditRow() {
        when(ticketTool.query(any(), any())).thenThrow(new IllegalStateException("注入"));
        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-one", 0);
        verify(recorder, times(1)).emit(any(ToolAuditRecord.class));
    }

    @Test
    @DisplayName("FI-12 故障样例落盘 audit-samples：本用例自带四条注入链，不依赖他法副作用")
    void failureSamplesAreArchivedWithNames() throws Exception {
        // 反顺序耦合设计（沿 D51NegativeGateTest.replayLandsInNewArtifact 的同型教训）：
        // 首版把产件分散到各用例、本用例只做目录计数，而 JUnit 不保证方法执行序，
        // 结果目录里只见到 3 件即翻红——产件断言必须由本用例自己完成，禁读别人的副作用。
        when(ticketTool.query(any(), any())).thenReturn(failTicket(), failTicket());
        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-fi-arch-1", 0);
        ToolAuditRecord duplicateResponse = captureLastAudit();
        writeSample("d55-fi-arch-double-fail.json", duplicateResponse);

        when(sparePartTool.search(any(), any())).thenReturn(
                new SparePartTool.SearchOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 21, false, "corpus"),
                new SparePartTool.SearchOutcome(ToolOutcome.SUCCESS, null,
                        "{\"resultCount\":1,\"items\":[]}", 1, 26, false, "corpus"));
        service.execute(ToolNames.QUERY_SPARE_PART, "{\"partKeyword\":\"密封圈\"}",
                ctx(null), "trace-fi-arch-2", 0, 0);
        ToolAuditRecord retried = captureLastAudit();
        writeSample("d55-fi-arch-backend-fail-retried.json", retried);

        when(spareStockTool.search(any(), any()))
                .thenThrow(new IllegalStateException("注入：库存源不可达"));
        service.execute(ToolNames.QUERY_SPARE_STOCK, "{\"partCode\":\"P-1\"}",
                ctx(null), "trace-fi-arch-3", 0, 0);
        ToolAuditRecord offline = captureLastAudit();
        writeSample("d55-fi-arch-thrown.json", offline);

        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET, "{\"faultCode\":\"E01\"}",
                ctxWithChain(0L), "trace-fi-arch-4", 0);
        ToolAuditRecord chainBudget = captureLastAudit();
        writeSample("d55-fi-arch-chain-budget.json", chainBudget);

        // 超时场景须自带（禁复用 FI-04 的记录：JUnit 不保证方法序，跨用例取值即顺序耦合）。
        when(deviceStatusTool.query(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(600L);
            return new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                    "{\"deviceSerial\":\"DEV-0001\"}", 1, 28, false);
        });
        service.execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"DEV-0001\"}",
                ctx(120L), "trace-fi-arch-5", 0);
        ToolAuditRecord timeout = captureLastAudit();
        assertEquals(ToolOutcome.TIMEOUT, timeout.outcome(), "超时样例若非 TIMEOUT 即注入未生效");

        // 限流场景：单许可闸 + 一条占位任务 → 新调用被拒。占位用单线程执行器，
        // 不引入并行断言（结论只依赖「许可被占住」这一确定状态）。
        service.applyGuardConfig(1, null);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch freePermit = new CountDownLatch(1);
        ExecutorService solo = Executors.newSingleThreadExecutor();
        ToolAuditRecord throttled;
        try {
            solo.submit(() -> {
                try {
                    service.concurrencyGate().submit(() -> {
                        holding.countDown();
                        freePermit.await(10, TimeUnit.SECONDS);
                        return 1;
                    }, 9000L);
                } catch (Exception ignored) {
                    // 占位任务自身被拒不影响本场景：占位成功与否由 holding/hasCapacity 断言给出
                }
            });
            assertTrue(holding.await(10, TimeUnit.SECONDS), "占位任务未就位，限流样例退化为空测");
            assertFalse(service.concurrencyGate().hasCapacity(), "单许可闸应已被占满");
            service.execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"DEV-0001\"}",
                    ctx(null), "trace-fi-arch-6", 0);
            throttled = captureLastAudit();
        } finally {
            freePermit.countDown();
            solo.shutdownNow();
            assertTrue(solo.awaitTermination(15, TimeUnit.SECONDS), "占位线程未退出，闸状态不可信");
            service.applyGuardConfig(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, null);
        }
        assertEquals(ToolOutcome.DENIED, throttled.outcome(), "限流样例须为 DENIED 族");

        // §6 R3 / KP50：审计样例为 JSONL，件名含代际标识且由常量拼装，键序与 toOrderedMap 同源。
        Map<String, ToolAuditRecord> jsonl = new LinkedHashMap<>();
        jsonl.put("tool-call-" + GEN + "-offline.jsonl", offline);
        jsonl.put("tool-call-" + GEN + "-retry-sideeffect.jsonl", retried);
        jsonl.put("tool-call-" + GEN + "-duplicate-response.jsonl", duplicateResponse);
        jsonl.put("tool-call-" + GEN + "-timeout.jsonl", timeout);
        jsonl.put("tool-call-" + GEN + "-throttle.jsonl", throttled);
        jsonl.put("tool-call-" + GEN + "-chain-budget.jsonl", chainBudget);
        for (Map.Entry<String, ToolAuditRecord> entry : jsonl.entrySet()) {
            writeJsonl(entry.getKey(), entry.getValue());
        }

        List<String> rows = new ArrayList<>();
        try (var stream = Files.list(ToolTestSupport.d55Evidence("audit-samples"))) {
            stream.filter(f -> f.getFileName().toString().startsWith("d55-fi-"))
                    .forEach(f -> rows.add(f.getFileName().toString()));
        }
        assertTrue(rows.size() >= 4,
                "§9.2 要求 audit-samples ≥4 件（件名含 d55），本用例自身即产 4 件，实测=" + rows);
        assertTrue(rows.stream().allMatch(n -> n.contains("d55")), "件名代际标识缺失");

        // 字段面复核只覆盖「本用例自己产的件」。首版这里遍历的是上面的目录扫描结果，
        // 等于把断言建在别的用例的副作用上：FI-15 后产的 d55-fi-fingerprint.json 是判据指纹表
        // （按设计不含 outcome/attempt 键），于是暴露出「单类跑绿、全量跑红」的顺序耦合
        // （R21 绿 / R22 红，同一类内两种方法顺序）。产件断言必须由产件者自己完成。
        List<String> ownArtifacts = new ArrayList<>(List.of(
                "d55-fi-arch-double-fail.json",
                "d55-fi-arch-backend-fail-retried.json",
                "d55-fi-arch-thrown.json",
                "d55-fi-arch-chain-budget.json"));
        ownArtifacts.addAll(jsonl.keySet());
        for (String name : ownArtifacts) {
            String json = Files.readString(ToolTestSupport.d55Evidence("audit-samples/" + name),
                    StandardCharsets.UTF_8);
            assertTrue(json.contains("\"outcome\""), name + " 缺 outcome 字段");
            assertTrue(json.contains("\"attempt\""), name + " 缺 attempt 观测位");
        }
        assertTrue(rows.containsAll(ownArtifacts.subList(0, 4)),
                "本用例的四个 .json 留痕件未全部落盘，实测目录=" + rows);

        // JSONL 面复核：键序必须与 toOrderedMap 完全同源，且不得落入参数原文或凭据（H9）。
        List<String> contractKeyOrder = new ArrayList<>(chainBudget.toOrderedMap().keySet());
        assertEquals(22, contractKeyOrder.size(),
                "审计契约键数须为 22（§3.2 实测口径），现算=" + contractKeyOrder.size());
        for (String name : jsonl.keySet()) {
            Path target = ToolTestSupport.d55Evidence("audit-samples/" + name);
            List<String> lines = Files.readAllLines(target, StandardCharsets.UTF_8);
            assertEquals(1, lines.size(), name + " 不是单行 JSONL，实测行数=" + lines.size());
            assertTrue(name.contains(GEN), "件名缺代际标识：" + name);
            Map<?, ?> parsed = MAPPER.readValue(lines.get(0), Map.class);
            assertEquals(contractKeyOrder, new ArrayList<>(parsed.keySet()),
                    name + " 键序与 toOrderedMap 不同源（LinkedHashMap 保序即契约）");
            Object digest = parsed.get("argsDigest");
            assertTrue(digest == null || digest.toString().length() <= 12,
                    name + " argsDigest 长度超 12，即可能写入参数原文");
            String lower = lines.get(0).toLowerCase();
            for (String secret : List.of("password", "apikey", "api_key", "secret", "credential")) {
                assertFalse(lower.contains("\"" + secret + "\""),
                        name + " 落入凭据字段（H9 禁记凭据）");
            }
        }
    }

    @Test
    @DisplayName("FI-13 注入全程不触冻结面：六 schema 与 ToolDefinitionFactory 哈希逐字节不变")
    void injectionLeavesFrozenContractUntouched() throws Exception {
        // D132：两枚锚由 M4/D54 实测值前移到本仓实测值——b644bb0 骨架把两件的 $id 里 zl.d54 等长改写为
        // zl.d55（各 1 行、字节数不变），校验结构逐行核对零差异；其余四件哈希与源逐位相同，锚未动。
        Map<String, String> expected = Map.of(
                "create_ticket_draft.schema.json",
                "bb91d697a53e344f3c8a9974206fd9fd038b6adb8a455e037224cf8b9df707d7",
                "get_device_status.schema.json",
                "06d3024fe1b6ce43233e6f770bd5da31fa5e9ff86cce4ee4a80f53d7c1004e28",
                "query_maintenance_ticket.schema.json",
                "82eac28fbb2243656ecf4aacf869b8bba9cfcae42cdb8d5e28be3b65d7d9e8ff",
                "query_spare_part.schema.json",
                "ab7ae9f37c497cc1c9b6e29ceb6375be282c0458e1b74b493a1e7966f4364ea2",
                "query_spare_stock.schema.json",
                "27a0d063788f9d9786aaf339fcd19cd32d6107873d5d53c3e37ff61465811bdd",
                "search_fault_manual.schema.json",
                "fd51cb5a84afce85f4734d822f74e300032974bebad567acac40d1c086246c27");
        Path tools = moduleMain().resolve("resources/tools");
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            String actual = sha256(Files.readAllBytes(tools.resolve(entry.getKey())));
            assertEquals(entry.getValue(), actual, entry.getKey() + " 冻结哈希漂移");
        }
    }

    @Test
    @DisplayName("FI-14 等待策略合规：本类无 awaitility import，同步只用 Latch/Future/Atomic")
    void noAwaitilityUsedInThisClass() throws Exception {
        // 判据必须扫 import 行而非源码 contains("awaitility")——
        // 后者会被本用例自己的字符串字面量与「禁 awaitility」注释命中（自指假红，R07 已实测）。
        Path self = moduleTest().resolve("java/com/zl/d55/tool/D55FaultInjectionTest.java");
        String src = Files.readString(self, StandardCharsets.UTF_8);
        assertFalse(java.util.regex.Pattern.compile("(?m)^\\s*import\\s+[^;]*waitility[^;]*;")
                .matcher(src).find(), "出现等待库 import 即违 §5.2 硬约束");
        assertTrue(src.contains("CountDownLatch") && src.contains("AtomicInteger")
                && src.contains("Future"), "并发结论须由显式同步原语给出");
    }

    /** 取最近一行审计（多注入串联时用；单注入用例仍用 captureAudit 的「恰好一行」强判据）。 */
    private ToolAuditRecord captureLastAudit() {
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder, org.mockito.Mockito.atLeastOnce()).emit(captor.capture());
        List<ToolAuditRecord> all = captor.getAllValues();
        return all.get(all.size() - 1);
    }

    // ==================== 产件与工具位 ====================

    private static Path moduleMain() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_MCP_PAVB/src/main");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("模块 main 根定位失败");
    }

    private static Path moduleTest() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_MCP_PAVB/src/test");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("模块 test 根定位失败");
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /**
     * JSONL 样例落盘（一行一条）。
     *
     * <p>此处刻意用 Jackson 默认紧凑输出，不用 writerWithDefaultPrettyPrinter：
     * JSONL 语义要求「一条记录一行」，美化输出会把单条拆成多行，
     * 下游按行解析（含本类回读断言）当场失效。键序直接取 toOrderedMap 返回值，
     * 禁在本方法内重排或补键——一旦补键，样例与真实日志面就不是同一份契约了。</p>
     */
    private static void writeJsonl(String name, ToolAuditRecord record) {
        try {
            ToolTestSupport.writeUtf8(ToolTestSupport.d55Evidence("audit-samples/" + name),
                    MAPPER.writeValueAsString(record.toOrderedMap()) + "\n");
        } catch (IOException e) {
            throw new AssertionError("JSONL 样例落盘失败（不静默）: " + name, e);
        }
    }

    /** 注入终态逐条落盘（运行产物，禁手编；写失败即断言失败，不静默跳过留证）。 */
    private static void writeSample(String name, ToolAuditRecord record) {
        try {
            Map<String, Object> row = new LinkedHashMap<>(record.toOrderedMap());
            row.put("injectedBy", "D55FaultInjectionTest");
            row.put("generation", "D55");
            ToolTestSupport.writeUtf8(ToolTestSupport.d55Evidence("audit-samples/" + name),
                    MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(row) + "\n");
        } catch (IOException e) {
            throw new AssertionError("审计样例落盘失败（不静默）: " + name, e);
        }
    }

    /**
     * 故障四元组拼装：{@code outcome|errorCode|attempts|载荷关键字}。
     *
     * <p>第四维刻意从<b>载荷实际串</b>里取而不是手写常量：若实现把两支不同故障折叠成同一载荷，
     * 本方法返回的键会自然相同并被下面的去重断言抓出——用手写常量则永远「互不相同」，恒真。</p>
     */
    private static String fingerprint(ToolExecutionService.ToolInvocationResult r,
                                      String... needleOrder) {
        for (String needle : needleOrder) {
            if (r.payloadJson() != null && r.payloadJson().contains(needle)) {
                return r.outcome() + "|" + r.errorCode() + "|" + r.attempts() + "|" + needle;
            }
        }
        return r.outcome() + "|" + r.errorCode() + "|" + r.attempts() + "|<no-marker>";
    }

    @Test
    @DisplayName("FI-15 六类故障指纹互不相同（H49 第四维用真日志捕，禁手写常量凑互异）")
    void faultFingerprintsAreMutuallyDistinct() throws Exception {
        ch.qos.logback.classic.Logger target = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(ToolExecutionService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> events =
                new ch.qos.logback.core.read.ListAppender<>();
        events.start();
        target.addAppender(events);
        Map<String, String> fp = new LinkedHashMap<>();
        try {
            // ① 离线面：未注册名短路（执行体不存在，载荷须为 UNKNOWN_OR_UNIMPLEMENTED_TOOL）
            fp.put("offline", fingerprint(
                    service.execute("no.such.tool", "{}", ctx(null), "trace-fi-fp-1", 0),
                    "UNKNOWN_OR_UNIMPLEMENTED_TOOL"));
            assertEquals(0, events.list.size(),
                    "未注册名支本就不写日志（TES:304-310 无 log 语句）——故其第四维只能取载荷关键字；"
                            + "若此断言转红，说明该支新增了日志且与异常支混淆：" + events.list);

            // ② 异常面：执行体真被调用后抛出（与①同码同 attempts，仅靠第四维区分，故必须捕日志）
            when(spareStockTool.search(any(), any()))
                    .thenThrow(new IllegalStateException("注入：指纹对照"));
            fp.put("exception", fingerprint(
                    service.execute(ToolNames.QUERY_SPARE_STOCK, "{\"partCode\":\"P-1\"}",
                            ctx(null), "trace-fi-fp-2", 0),
                    "系统繁忙", "BACKEND_FAIL"));

            // ③ 重复响应面：白名单内两枪皆失败（第四维 = attempts=2）
            when(ticketTool.query(any(), any())).thenReturn(failTicket(), failTicket());
            fp.put("duplicate", fingerprint(
                    service.execute(ToolNames.QUERY_MAINTENANCE_TICKET, "{\"faultCode\":\"E01\"}",
                            ctx(null), "trace-fi-fp-3", 0),
                    "系统繁忙", "BACKEND_FAIL"));

            // ④ 超时下界：显式短 deadline 真跑后被取消
            when(deviceStatusTool.query(any(), any())).thenAnswer(inv -> {
                Thread.sleep(600L);
                return new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"deviceSerial\":\"DEV-0001\"}", 1, 28, false);
            });
            fp.put("timeout", fingerprint(
                    service.execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"DEV-0001\"}",
                            ctx(120L), "trace-fi-fp-4", 0),
                    "TIMEOUT"));

            // ⑤ 链级耗尽：派发前拦截（与④同为 TIMEOUT/5002，靠载荷与「执行体零调用」区分）
            fp.put("chain-budget", fingerprint(
                    service.execute(ToolNames.QUERY_MAINTENANCE_TICKET, "{\"faultCode\":\"E01\"}",
                            ctxWithChain(0L), "trace-fi-fp-5", 0),
                    "CHAIN_BUDGET"));

            // ⑥ 限流：单许可闸占满后的拒绝（禁落 5000 族，H19）
            service.applyGuardConfig(1, null);
            CountDownLatch inside = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch quit = new CountDownLatch(1);
            ExecutorService solo = Executors.newSingleThreadExecutor();
            try {
                solo.submit(() -> {
                    try {
                        // 占位任务必须真阻塞：只 countDown 不 await 会立即归还许可，
                        // 于是 hasCapacity() 仍为真、⑥拿到 SUCCESS——首跑即因此翻红（见状态件 §9 自纠）。
                        service.concurrencyGate().submit(() -> {
                            inside.countDown();
                            release.await(10, TimeUnit.SECONDS);
                            return "occupied";
                        }, 30_000L);
                    } catch (Exception ignored) {
                        // 占位任务自身结局非本用例结论，占位成立与否由 inside/hasCapacity 断言给出
                    } finally {
                        quit.countDown();
                    }
                });
                assertTrue(inside.await(10, TimeUnit.SECONDS), "占位未就位，⑥退化为空测");
                assertFalse(service.concurrencyGate().hasCapacity(), "单许可闸应已被占满");
                assertEquals(0, service.concurrencyGate().availablePermits(),
                        "许可未真被占住则拒绝不会发生，本用例即假绿");
                fp.put("throttle", fingerprint(
                        service.execute(ToolNames.GET_DEVICE_STATUS,
                                "{\"deviceSerial\":\"DEV-0001\"}", ctx(null), "trace-fi-fp-6", 0),
                        "CONCURRENCY_GUARD"));
            } finally {
                release.countDown();
                assertTrue(quit.await(10, TimeUnit.SECONDS), "占位任务未退出，许可未归还");
                solo.shutdownNow();
                assertTrue(solo.awaitTermination(15, TimeUnit.SECONDS), "占位线程未退出");
                assertEquals(1, service.concurrencyGate().availablePermits(),
                        "归还后单许可闸应复原");
                service.applyGuardConfig(ToolExecutionService.MAX_TOOL_CALLS_PER_TURN, null);
            }

            // 主断言：六指纹两两不同（H49 判据原文「五类的四元组互不相同」，本代另拆链级为第六支）
            assertEquals(6, fp.size(), "指纹条数不符：" + fp);
            assertEquals(6, new java.util.LinkedHashSet<>(fp.values()).size(),
                    "存在两支折叠成同一四元组（即两图不同/终态互洗）：" + fp);
            assertFalse(fp.values().stream().anyMatch(v -> v.contains("<no-marker>")),
                    "有支取不到载荷关键字，第四维未被实测：" + fp);

            List<String> logged = new ArrayList<>();
            events.list.forEach(e -> logged.add(e.getFormattedMessage()));
            assertTrue(logged.stream().anyMatch(m -> m.contains("工具执行未预期异常")
                            && m.contains("java.lang.IllegalStateException")),
                    "KP41 要求「未预期异常不吞且 WARN 含根因类名」，实测日志面：" + logged);
            assertEquals(1, logged.stream().filter(m -> m.contains("工具执行未预期异常")).count(),
                    "异常日志须恰好 1 条，多记即另有支复用同一措辞：" + logged);
            assertTrue(logged.stream().anyMatch(m -> m.contains("CHAIN_BUDGET")),
                    "链级耗尽须留痕，实测：" + logged);
            assertEquals(1, logged.stream().filter(m -> m.contains("CHAIN_BUDGET")).count(),
                    "链级留痕须恰好 1 条：" + logged);
            assertTrue(logged.stream().anyMatch(m -> m.contains("CONCURRENCY_GUARD")
                            && m.contains("在飞已达")),
                    "限流前置支留痕须含「在飞已达」（区别于竞态兜底支的「提交时许可不足」），实测：" + logged);
            assertEquals(0, logged.stream().filter(m -> m.contains("提交时许可不足")).count(),
                    "本用例不该触达竞态兜底支（该支由 RP-24 单独锁），命中即两支混淆：" + logged);
            assertEquals(0, logged.stream().filter(m -> m.startsWith("RESOURCE_GUARD")).count(),
                    "本用例未注入次数超限，出现 RESOURCE_GUARD 说明前置状态未复原（跨用例污染）。"
                            + "注：并发支留痕文末含「与 RESOURCE_GUARD 同族」字样，"
                            + "故本条必须按前缀判定，contains 会假红（R19 实测命中 1 即此因）：" + logged);
        } finally {
            target.detachAppender(events);
            events.stop();
        }

        Map<String, Object> row = new LinkedHashMap<>(fp);
        row.put("injectedBy", "D55FaultInjectionTest#FI-15");
        row.put("generation", GEN);
        row.put("warnCount", events.list.size());
        ToolTestSupport.writeUtf8(ToolTestSupport.d55Evidence("audit-samples/d55-fi-fingerprint.json"),
                MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(row) + "\n");
    }

    @Test
    @DisplayName("FI-16 close() 后许可复原：取消真抵达执行体，finally 归还许可（DoD-5 第 3 款）")
    void closeReleasesPermitsAndInterruptReachesBody() throws Exception {
        ToolConcurrencyGate gate = new ToolConcurrencyGate(2);
        AtomicBoolean interruptedInBody = new AtomicBoolean();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch quit = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            try {
                gate.submit(() -> {
                    inside.countDown();
                    try {
                        Thread.sleep(20_000L);
                    } catch (InterruptedException e) {
                        interruptedInBody.set(true);
                    }
                    return "exited";
                }, 30_000L);
            } catch (Exception ignored) {
                // 停机支路下 submit 的返回形态非本用例结论
            } finally {
                quit.countDown();
            }
        }, "d55-fi16-holder");
        holder.setDaemon(true);
        holder.start();
        try {
            assertTrue(inside.await(5, TimeUnit.SECONDS), "占位任务未就位，本用例退化为空测");
            assertEquals(1, gate.availablePermits(), "占位前应占用 1 许可");
            assertEquals(1, gate.peakInFlight(), "峰值应为实测 1（非估算）");

            gate.close();

            assertTrue(quit.await(10, TimeUnit.SECONDS),
                    "close() 后占位任务未退出——许可将永久泄漏，闸单向收紧");
            assertTrue(interruptedInBody.get(),
                    "取消未抵达执行体：close() 只关池不取消任务，DoD-5 的「复原」不成立");
            assertEquals(2, gate.availablePermits(),
                    "close() 后许可须回到满值（靠 submit 的 finally 归还，非 close 自行补发）");
            assertFalse(gate.hasCapacity() == false, "满许可下闸应重新放行");
        } finally {
            holder.interrupt();
            holder.join(5000L);
        }
    }

    /**
     * FI-17（H50② 记录写失败可观测 · 本轮补口）。
     *
     * 背景：H50② 要求「记录写失败须有 WARN/ERROR 可观测」。逐行读实现（ToolAuditRecorder.emit L40-45）可知
     * 真实形态是：序列化抛异常时被 catch，改行 INFO 级最小摘要，载荷带 "error":"LOG_SERIALIZE_ERROR"，
     * 并保留 toolName / outcome 两字段，绝不向上抛（主流程不受影响）。
     *
     * 判据措辞差异（登记 D91）：可观测性靠**载荷标记**而非日志级别。本代不擅自把 INFO 改成 WARN
     * （改既有观测面 = 越界），故本用例锁「标记在册 + 不抛出」这一实际契约，并在文档写明检索方式。
     *
     * 手法：mock 一个 toOrderedMap() 必抛的 ToolAuditRecord（Mockito 5 内联 mock maker 支持 record），
     * 把 TOOL_CALL logger 的日志真捕下来断言兜底行；不使用 || 重言式。
     */
    @Test
    @DisplayName("FI-17 H50②：序列化失败落 LOG_SERIALIZE_ERROR 兜底行、保留 toolName/outcome、绝不向上抛")
    void auditEmitFailureIsObservable() {
        ch.qos.logback.classic.Logger toolCallLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
                .getLogger(ToolAuditRecorder.CALL_LOGGER_NAME);
        ch.qos.logback.classic.Level originalLevel = toolCallLogger.getLevel();
        List<String> emitted = new ArrayList<>();
        ch.qos.logback.core.Appender<ch.qos.logback.classic.spi.ILoggingEvent> capture =
                new ch.qos.logback.core.AppenderBase<ch.qos.logback.classic.spi.ILoggingEvent>() {
                    @Override
                    protected void append(ch.qos.logback.classic.spi.ILoggingEvent event) {
                        emitted.add(event.getFormattedMessage());
                    }
                };
        capture.setContext(toolCallLogger.getLoggerContext());
        capture.start();
        toolCallLogger.addAppender(capture);
        try {
            com.zl.d55.observability.ModelObservabilityProperties props =
                    new com.zl.d55.observability.ModelObservabilityProperties();
            props.setEnabled(true);
            ToolAuditRecorder recorder = new ToolAuditRecorder(props);

            ToolAuditRecord broken = org.mockito.Mockito.mock(ToolAuditRecord.class);
            org.mockito.Mockito.when(broken.toOrderedMap())
                    .thenThrow(new IllegalStateException("d55-fi17-serialize-boom"));
            org.mockito.Mockito.when(broken.toolName()).thenReturn("query_spare_stock");
            org.mockito.Mockito.when(broken.outcome()).thenReturn(ToolOutcome.BACKEND_FAIL);

            org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> recorder.emit(broken),
                    "H50②：写失败绝不得影响工具主流程");

            List<String> fallback = emitted.stream()
                    .filter(s -> s != null && s.startsWith("{\"event\":\"TOOL_CALL\"") && s.contains("LOG_SERIALIZE_ERROR"))
                    .toList();
            org.junit.jupiter.api.Assertions.assertEquals(1, fallback.size(),
                    "恰好一条兜底摘要行；实际全部捕获=" + emitted);
            String line = fallback.get(0);
            org.junit.jupiter.api.Assertions.assertTrue(line.contains("\"toolName\":\"query_spare_stock\""),
                    "兜底行须保留 toolName（否则故障后无从定位是哪个工具）：" + line);
            org.junit.jupiter.api.Assertions.assertTrue(line.contains("\"outcome\":\"BACKEND_FAIL\""),
                    "兜底行须保留终态：" + line);
            org.junit.jupiter.api.Assertions.assertFalse(line.contains("d55-fi17-serialize-boom"),
                    "兜底行不得把异常原文塞进载荷（防凭据/参数外泄）：" + line);
        } finally {
            toolCallLogger.detachAppender(capture);
            capture.stop();
            toolCallLogger.setLevel(originalLevel);
        }
    }

    /**
     * FI-18（H48④ 停机 WARN 支 · R02 轮补齐的最后一条未覆盖面）。
     *
     * H48④ 原文：「停机 2 s 未终止须出 WARN（ToolConcurrencyGate:132）」。R01 轮该支为 NOT RUN——
     * 原因是它需要一个**不配合停止**的执行体：普通 sleep 桩会被 cancel(true) 立刻打断，
     * awaitTermination 反而成功返回，WARN 永不触发（写了也是空测）。
     *
     * 手法：自建独立闸（不动 service 的共享闸，避免污染其他用例），执行体刻意吞掉 InterruptedException
     * 并持续清中断标志、总时长 3.2s > close() 内 awaitTermination(2s) ⇒ 必然观察到「未终止」，
     * WARN 与两条时间边界（等满 2s、不得无限等）都可确定断言。
     *
     * <p>本用例不只补覆盖面：R28d 首跑即以此抓出 pending.add 滞后于任务开跑的停机漏网缺陷（已定档 D96）
     * （D96：close() 时 drain 到空队列，取消与停机判定双双落空），据此把 submit 改为自建
     * FutureTask、先入 pending 再交执行器；R28e 复跑等满 2s 并如期落 1 条 CONCURRENCY_GUARD WARN。
     */
    @Test
    @DisplayName("FI-18 H48④：执行体不配合停止时 close() 等满 2s 并落 CONCURRENCY_GUARD WARN，不外抛、不死等")
    void closeWarnsWhenExecutorDoesNotTerminate() throws Exception {
        ch.qos.logback.classic.Logger gateLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
                .getLogger(ToolConcurrencyGate.class);
        ch.qos.logback.classic.Level originalLevel = gateLogger.getLevel();
        List<String> warnLines = new ArrayList<>();
        List<String> allLines = new ArrayList<>();
        ch.qos.logback.core.Appender<ch.qos.logback.classic.spi.ILoggingEvent> capture =
                new ch.qos.logback.core.AppenderBase<ch.qos.logback.classic.spi.ILoggingEvent>() {
                    @Override
                    protected void append(ch.qos.logback.classic.spi.ILoggingEvent event) {
                        allLines.add(event.getLevel() + " :: " + event.getFormattedMessage());
                        if (event.getLevel() == ch.qos.logback.classic.Level.WARN) {
                            warnLines.add(event.getFormattedMessage());
                        }
                    }
                };
        capture.setContext(gateLogger.getLoggerContext());
        capture.start();
        gateLogger.addAppender(capture);
        CountDownLatch started = new CountDownLatch(1);
        final long[] win = new long[3];
        final String[] exit = new String[2];
        Thread holder = null;
        try {
            ToolConcurrencyGate gate = new ToolConcurrencyGate(1);
            holder = new Thread(() -> {
                try {
                    gate.submit(() -> {
                        win[0] = System.currentTimeMillis();
                        started.countDown();
                        long end = System.currentTimeMillis() + 3200L;
                        while (System.currentTimeMillis() < end) {
                            try {
                                Thread.sleep(60L);
                            } catch (InterruptedException swallowMe) {
                                // 刻意吞中断：模拟不响应停止信号的滞留任务，这正是 WARN 支的唯一触发条件
                            }
                            Thread.interrupted();
                        }
                        win[1] = System.currentTimeMillis();
                        return 1;
                    }, 9000L);
                    win[2] = System.currentTimeMillis();
                    exit[0] = "RETURNED";
                } catch (Exception e) {
                    exit[0] = "THREW:" + e.getClass().getName() + " / " + e.getMessage();
                    exit[1] = String.valueOf(win[0]);
                    // cancel(true)/ExecutionException 属预期，结论由 WARN 与耗时断言给出
                }
            }, "d55-fi18-holder");
            holder.setDaemon(true);
            holder.start();
            org.junit.jupiter.api.Assertions.assertTrue(started.await(10, TimeUnit.SECONDS),
                    "占位任务未就位，本用例退化为空测");
            org.junit.jupiter.api.Assertions.assertEquals(0, gate.availablePermits(),
                    "唯一许可应被占位任务持有");
            org.junit.jupiter.api.Assertions.assertEquals(1, gate.peakInFlight(),
                    "计数须先于提交登记（D95 修复面），否则此处会低报为 0");

            gateLogger.warn("FI18-PROBE appender 控制组");
            long t0 = System.currentTimeMillis();
            gate.close();
            long cost = System.currentTimeMillis() - t0;
            boolean holderAlive = holder.isAlive();
            int permitsAfter = gate.availablePermits();

            List<String> hit = warnLines.stream()
                    .filter(s -> s != null && s.startsWith("CONCURRENCY_GUARD 执行器"))
                    .toList();
            org.junit.jupiter.api.Assertions.assertEquals(1, hit.size(),
                    "H48④：停机未终止须恰落 1 条 WARN；cost=" + cost + "ms holderAlive=" + holderAlive + " permitsAfter=" + permitsAfter + " win0=" + win[0] + " 体内时长ms=" + (win[1] - win[0]) + " submitReturnAt=" + win[2] + " exit=" + java.util.Arrays.toString(exit) + " 全部捕获=" + allLines);
            org.junit.jupiter.api.Assertions.assertTrue(cost >= 2000L,
                    "close() 应等满 awaitTermination(2s) 才判未终止，实测=" + cost + "ms");
            org.junit.jupiter.api.Assertions.assertTrue(cost < 6000L,
                    "close() 不得无限等待（须有上界），实测=" + cost + "ms");
        } finally {
            gateLogger.detachAppender(capture);
            capture.stop();
            gateLogger.setLevel(originalLevel);
            if (holder != null) {
                holder.join(8000L);
            }
        }
    }
}
