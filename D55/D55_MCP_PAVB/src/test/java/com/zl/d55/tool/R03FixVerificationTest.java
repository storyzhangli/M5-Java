package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * R03 修复验证（FIX-2/3/4/5 各一条行为锁；不改 X1–X5 既有断言，防弱化）。
 *
 * <p>审计捕获=匿名覆写 {@link ToolAuditRecorder#emit} 内存收集（X5 deadlineSingleSourceFallback
 * 同法先例）；断言对象均为真实 {@link ToolExecutionService}/{@link DeviceStatusTool} 代码路径产物。</p>
 */
class R03FixVerificationTest {

    private static final String SERIAL = "EQ1000001";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<ToolAuditRecord> sink = new ArrayList<>();

    private ToolExecutionService capturingService(DeviceStatusTool tool) {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        ToolAuditRecorder recorder = new ToolAuditRecorder(obs) {
            @Override
            public void emit(ToolAuditRecord record) {
                sink.add(record); // 仅内存捕获；样例落盘由 ToolAuditSamplesTest 专职
            }
        };
        return new ToolExecutionService(tool, new ToolInputValidator(), recorder,
                ToolTestSupport.enabledProps());
    }

    private Map<String, Object> ctx(long deadlineMs) {
        var auth = ToolTestSupport.auth("u-r03", "t-r03", "d-r03", Set.of(SERIAL), AuthRole.USER);
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                "trace-r03", deadlineMs, "s-r03", "查设备 " + SERIAL);
    }

    private DeviceStatusTool plainTool() {
        ChatHistoryService history = mock(ChatHistoryService.class);
        when(history.getContextWindow(any())).thenReturn(List.of());
        return new DeviceStatusTool(history, mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps());
    }

    @Test
    @DisplayName("FIX-2 未知工具审计忠实：TOOL_CALL.toolName=实际请求名，不再冒充 get_device_status")
    void unknownToolAuditNameFidelity() {
        ToolExecutionService service = capturingService(plainTool());
        ToolExecutionService.ToolInvocationResult r = service.execute(
                "dangerous_write_tool", "{\"deviceSerial\":\"" + SERIAL + "\"}", ctx(5000L),
                "trace-r03", 0);

        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals(1, sink.size());
        ToolAuditRecord rec = sink.get(0);
        assertEquals("dangerous_write_tool", rec.toolName(),
                "审计名必须=实际请求名（冒充 T1 = H6 忠实性破坏）");
        // d49-CC-1 契约升级（d49-protocol.json auditContract 登记）：H7 后元数据按实际 toolName
        // 查表分派——未注册名不再借 T1 的 R1/DERIVED 面，UNKNOWN 三键是更强的忠实性断言（非弱化）
        assertEquals("UNKNOWN", rec.riskLevel(), "名字不可知时元数据必须 UNKNOWN 面（CC-1，禁冒充 T1 记录面）");
        assertEquals("UNKNOWN", rec.dataOrigin(), "CC-1：dataOrigin 同面 UNKNOWN");
        assertEquals("UNKNOWN", rec.dataSource(), "CC-1：dataSource 同面 UNKNOWN");
        assertEquals("5000", rec.errorCode());
    }

    @Test
    @DisplayName("FIX-4 argsDigest 键序无关：等价 toolInput（仅禁键位置不同）digest 相等，剥离纪律不回退")
    void argsDigestOrderIndependent() {
        ToolExecutionService service = capturingService(plainTool());
        // 两版输入仅「被剥离五禁键 userId」位置不同——旧实现按原文键序出 digest，两版不等
        String inputA = "{\"userId\":\"spoof\",\"deviceSerial\":\"" + SERIAL + "\"}";
        String inputB = "{\"deviceSerial\":\"" + SERIAL + "\",\"userId\":\"spoof\"}";
        service.execute(ToolNames.GET_DEVICE_STATUS, inputA, ctx(5000L), "trace-r03a", 0);
        service.execute(ToolNames.GET_DEVICE_STATUS, inputB, ctx(5000L), "trace-r03b", 0);

        assertEquals(2, sink.size());
        assertEquals(sink.get(0).argsDigest(), sink.get(1).argsDigest(),
                "规范化口径=键序无关（sorted canonical）");
        assertEquals(List.of("userId"), sink.get(0).ignoredIdentityKeys(), "剥离观测不回退（H2）");
        assertEquals(ToolOutcome.EMPTY, sink.get(0).outcome(), "剥离后仍走真实校验执行链");
        // 反向锁：不同参数 digest 必须不同（防恒定值假通过），走真实 execute 路径
        service.execute(ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"OTHER9999\"}", ctx(5000L), "trace-r03c", 0);
        assertEquals(3, sink.size());
        assertNotEquals(sink.get(0).argsDigest(), sink.get(2).argsDigest());
    }

    @Test
    @DisplayName("FIX-3 投影含控制字符/引号/反斜杠：SUCCESS payload 仍为合法 JSON 且字段值往返无损")
    void projectionControlCharsStayValidJson() throws Exception {
        DeviceInformation info = mock(DeviceInformation.class);
        when(info.getDeviceSerial()).thenReturn(SERIAL);
        when(info.getDeviceModel()).thenReturn("A50");
        when(info.getFaultCode()).thenReturn("E-42\n启动阶段报出\t复现\r再发");
        when(info.getOccurrenceInfo()).thenReturn("现场记录\"含引号\"与 C:\\temp\\log");
        when(info.getObservedSymptoms()).thenReturn(Set.of("异响\u0001控制符", "停机"));

        DeviceInformationExtractor extractor = mock(DeviceInformationExtractor.class);
        when(extractor.build(anyString(), anyList())).thenReturn(info);
        ChatHistoryService history = mock(ChatHistoryService.class);
        when(history.getContextWindow(any())).thenReturn(List.of());
        AccessProperties props = ToolTestSupport.enabledProps();

        var auth = ToolTestSupport.auth("u-r03q", "t-r03", "d-r03", Set.of(SERIAL), AuthRole.USER);
        Map<String, Object> values = ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-r03q", 5000L, "s-r03q", "查 " + SERIAL);
        DeviceStatusTool.ExecutionOutcome exec = new DeviceStatusTool(history, extractor, props)
                .query(new DeviceStatusTool.DeviceStatusArgs(SERIAL, null), new ToolContext(values));

        assertEquals(ToolOutcome.SUCCESS, exec.outcome());
        JsonNode parsed = MAPPER.readTree(exec.payloadJson()); // 旧实现此行抛 JsonParseException
        assertEquals("E-42\n启动阶段报出\t复现\r再发", parsed.get("faultCode").asText(),
                "控制字符转义后语义往返无损");
        assertEquals("现场记录\"含引号\"与 C:\\temp\\log", parsed.get("occurrenceInfo").asText());
        assertEquals(2, parsed.get("observedSymptoms").size());
        assertTrue(parsed.get("observedSymptoms").toString().contains("异响"),
                "Set 语义不锁顺序，只锁成员与转义合法性");
        assertNotNull(parsed.get("origin"));
    }

    @Test
    @DisplayName("FIX-5 重试总预算：第二枪只享剩余 deadline——慢二枪不再获得满额而假成功")
    void retryUsesRemainingDeadlineBudgetOnly() {
        AtomicInteger calls = new AtomicInteger();
        DeviceStatusTool flaky = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args, ToolContext context) {
                if (calls.incrementAndGet() == 1) {
                    sleep(40);
                    return new ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                            "{\"error\":\"BACKEND_FAIL\"}", null, 25, false);
                }
                sleep(500); // 第二枪慢于剩余预算（总 200ms-已耗 40ms）
                return new ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"lateSuccess\":true}", 1, 20, false);
            }
        };
        long start = System.currentTimeMillis();
        ToolExecutionService.ToolInvocationResult r = capturingService(flaky)
                .execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"" + SERIAL + "\"}",
                        ctx(200L), "trace-r03", 0);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(2, calls.get(), "重试仍发生（只读幂等语义保留）");
        assertEquals(ToolOutcome.TIMEOUT, r.outcome(),
                "剩余预算内未完成=TIMEOUT（旧实现第二枪满额 200ms→500ms 完成→迟到 SUCCESS 假通过）");
        assertEquals("5002", r.errorCode());
        assertEquals(2, r.attempts());
        assertTrue(elapsed < 700, "总耗时受总预算约束（200 deadline+调度余量），实测 " + elapsed + "ms");
        assertTrue(r.payloadJson().contains("TIMEOUT"), "迟到结果禁回注（A3）");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}

