package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * X5 工具执行异常（C11）：四类受控异常（TIMEOUT / BACKEND_FAIL×重试 / 未预期异常 / 资源守卫）
 * 各自分类正确、<b>不静默成功</b>、重试 ≤2、deadline 真实生效（Future.get 壁钟可测）。
 *
 * <p>注入方式=受控 stub 执行体（可控耗时/返回/抛掷），非网络模拟；每条断言都指向真实
 * {@link ToolExecutionService} 代码路径（deadline Future、重试循环、异常分类）。</p>
 */
class X5ExecutionFailureTest {

    private Map<String, Object> ctx(long deadlineMs) {
        var auth = ToolTestSupport.auth("u-x5", "t-x5", "d-x5", Set.of(SERIAL), AuthRole.USER);
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                "trace-x5", deadlineMs, "s-x5", "查设备 " + SERIAL);
    }

    private static final String SERIAL = "EQ1000001";
    private static final String VALID_INPUT = "{\"deviceSerial\":\"" + SERIAL + "\"}";

    private ToolExecutionService serviceWith(DeviceStatusTool tool) {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false); // 本类断言执行语义；审计样例在 ToolAuditSamplesTest 单独真实落盘
        return new ToolExecutionService(tool, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());
    }

    @Test
    @DisplayName("X5-TIMEOUT：执行体超 deadline → outcome=TIMEOUT/5002，attempts=1（不重试），壁钟 < deadline+500ms")
    void timeoutIsClassifiedAndNotRetried() {
        ChatHistoryService history = mock(ChatHistoryService.class);
        when(history.getContextWindow(any())).thenReturn(List.of());
        DeviceStatusTool slow = new DeviceStatusTool(history, mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                return new ExecutionOutcome(ToolOutcome.SUCCESS, null, "{\"late\":true}", 1, 12, false);
            }
        };
        long start = System.currentTimeMillis();
        ToolExecutionService.ToolInvocationResult r = serviceWith(slow)
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(80), "trace-x5", 0);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertEquals("5002", r.errorCode());
        assertEquals(1, r.attempts(), "TIMEOUT 不重试（failure-semantics 冻结：retryOnReadTimeout=false）");
        assertFalse(r.succeeded(), "禁静默成功");
        assertTrue(elapsed < 580, "deadline 必须真实生效（Future.get 80ms+调度余量），实测 " + elapsed + "ms");
        assertNotNull(r.payloadJson());
        assertFalse(r.payloadJson().contains("\"late\":true"), "超时不得回注半截/迟到结果（A3）");
    }

    @Test
    @DisplayName("X5-BACKEND_FAIL：只读幂等重试 ≤maxAttempts=2，二次仍败=BACKEND_FAIL 5000，attempts=2")
    void backendFailRetriesBounded() {
        AtomicInteger calls = new AtomicInteger();
        DeviceStatusTool failing = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                calls.incrementAndGet();
                return new ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\",\"code\":\"5000\"}", null, 40, false);
            }
        };
        ToolExecutionService.ToolInvocationResult r = serviceWith(failing)
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000), "trace-x5", 0);

        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertEquals(2, r.attempts());
        assertEquals(2, calls.get(), "执行体调用次数=重试上界实证（≤2，禁失控重试）");
        assertFalse(r.succeeded());
    }

    @Test
    @DisplayName("X5-重试后恢复：首败重二次成功 → SUCCESS，attempts=2（重试语义正向面）")
    void retryThenRecovers() {
        AtomicInteger calls = new AtomicInteger();
        DeviceStatusTool flaky = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                if (calls.incrementAndGet() == 1) {
                    return new ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                            "{\"error\":\"BACKEND_FAIL\"}", null, 22, false);
                }
                return new ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"origin\":\"CONVERSATION_PROFILE\",\"matched\":true}", 1, 48, false);
            }
        };
        ToolExecutionService.ToolInvocationResult r = serviceWith(flaky)
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000), "trace-x5", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(2, r.attempts());
        assertTrue(r.succeeded());
    }

    @Test
    @DisplayName("X5-未预期异常：RuntimeException 分类 BACKEND_FAIL/5000，不吞异常语义（payload 显式错误）")
    void unexpectedThrowClassified() {
        DeviceStatusTool boom = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                throw new IllegalStateException("simulated-projector-failure");
            }
        };
        ToolExecutionService.ToolInvocationResult r = serviceWith(boom)
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000), "trace-x5", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
        assertFalse(r.succeeded(), "D8：禁 catch-all 静默冒充空结果");
        assertTrue(r.payloadJson().contains("BACKEND_FAIL"));
    }

    @Test
    @DisplayName("X5-资源守卫：priorCalls≥4 拒绝执行（RESOURCE_GUARD），执行体零调用，复用 5002 族不扩码")
    void resourceGuardBlocksFifthCall() {
        AtomicInteger calls = new AtomicInteger();
        DeviceStatusTool counted = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                calls.incrementAndGet();
                return new ExecutionOutcome(ToolOutcome.SUCCESS, null, "{\"hit\":true}", 1, 12, false);
            }
        };
        ToolExecutionService.ToolInvocationResult r = serviceWith(counted)
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, ctx(5000), "trace-x5",
                        ToolExecutionService.MAX_TOOL_CALLS_PER_TURN);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5002", r.errorCode());
        assertEquals(0, calls.get(), "守卫必须拒于执行体之前");
        assertTrue(r.payloadJson().contains("RESOURCE_GUARD"));
    }

    @Test
    @DisplayName("X5-未实装工具显式失败：T2/T3/T4 名字到达执行层=BACKEND_FAIL，禁冒充（MISSING 语义）")
    void unimplementedToolFailsExplicitly() {
        DeviceStatusTool plain = new DeviceStatusTool(mock(ChatHistoryService.class),
                mock(DeviceInformationExtractor.class), ToolTestSupport.enabledProps());
        for (String name : List.of(ToolNames.SEARCH_FAULT_MANUAL,
                ToolNames.QUERY_MAINTENANCE_TICKET, ToolNames.QUERY_SPARE_PART)) {
            ToolExecutionService.ToolInvocationResult r = serviceWith(plain)
                    .execute(name, VALID_INPUT, ctx(5000), "trace-x5", 0);
            assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome(), name + " 禁静默成功");
            assertFalse(r.succeeded());
        }
    }

    @Test
    @DisplayName("X5-deadline 唯一来源复验：ctx 无 TOOL_CTX_DEADLINE_MS 时用 catalog 冻结 5000（审计 deadlineMs=5000）")
    void deadlineSingleSourceFallback() {
        var auth = ToolTestSupport.auth("u-x5d", "t-x5d", "d-x5d", Set.of(SERIAL), AuthRole.USER);
        Map<String, Object> values = new java.util.HashMap<>(ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-x5d", null, "s-x5d", "查"));
        values.remove(ToolContextKeys.TOOL_CTX_DEADLINE_MS);

        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        List<String> emitted = new java.util.ArrayList<>();
        ToolAuditRecorder recorder = new ToolAuditRecorder(obs) {
            @Override
            public void emit(ToolAuditRecord record) {
                emitted.add(String.valueOf(record.deadlineMs()));
                super.emit(record);
            }
        };
        DeviceStatusTool tool = new DeviceStatusTool(mock(ChatHistoryService.class),
                mock(DeviceInformationExtractor.class), ToolTestSupport.enabledProps());
        new ToolExecutionService(tool, new ToolInputValidator(), recorder,
                ToolTestSupport.enabledProps())
                .execute(ToolNames.GET_DEVICE_STATUS, VALID_INPUT, values, "trace-x5d", 0);
        assertEquals(1, emitted.size());
        assertEquals("5000", emitted.get(0), "缺省 deadline=catalog T1=5000（H5 无新配置键）");
    }

    /** 编译期引用消警：DeviceInformation 参与真实投影链（EMPTY 判定依赖其空值语义）。 */
    @SuppressWarnings("unused")
    private static final Class<?> PROJECTION_TYPE = DeviceInformation.class;
}

