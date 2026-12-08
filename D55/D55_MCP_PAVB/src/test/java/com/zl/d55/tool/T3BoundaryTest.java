package com.zl.d55.tool;

import com.zl.d55.access.AuthRole;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * T3 边界层（{@link ToolExecutionService} 分派面）：D9 注册表恒等、D10 子上限、
 * Y-04/Y-05 守卫与重试忠实、Y-10 审计六不写、A-04 身份伪造剥离。
 */
class T3BoundaryTest {

    private final DeviceStatusTool deviceStatusTool = mock(DeviceStatusTool.class);
    private final MaintenanceTicketTool ticketTool = mock(MaintenanceTicketTool.class);
    private final ToolAuditRecorder recorder = mock(ToolAuditRecorder.class);
    private final ToolExecutionService service = new ToolExecutionService(
            deviceStatusTool, null, ticketTool, new ToolInputValidator(), recorder,
            ToolTestSupport.enabledProps());

    private static Map<String, Object> ctx(Long deadlineMs) {
        return ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-a", "t-1", "d-1", Set.of("*"), AuthRole.USER),
                null, "trace-bound", deadlineMs, "s-a", "查候选");
    }

    private static MaintenanceTicketTool.ExecutionOutcome success() {
        String payload = "{\"origin\":\"CANDIDATE_PROJECTION\",\"resultCount\":1,"
                + "\"items\":[{\"faultCode\":\"E01\"}]}";
        return new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.SUCCESS, null, payload,
                1, payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, false);
    }

    private ToolAuditRecord captureAudit() {
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder).emit(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("D9 恒等：表外工具名=显式 5000，审计落实际名+UNKNOWN 元数据（禁借 T1 面）")
    void unknownToolExplicitFail() {
        var r = service.execute("no_such_tool", "{}", ctx(null), "trace-x", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        ToolAuditRecord audit = captureAudit();
        assertEquals("no_such_tool", audit.toolName(), "H7/D9 名字忠实");
        assertEquals("UNKNOWN", audit.riskLevel());
        assertNotEquals(ToolRiskMetadata.T1_DEVICE_STATUS.riskLevel(), audit.riskLevel());
    }

    @Test
    @DisplayName("D9 恒等：T1 支路行为不变（注册表化重构回归锚——mock 委托计数=1）")
    void t1DispatchUnchanged() {
        when(deviceStatusTool.query(any(), any())).thenReturn(
                new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                        "{\"deviceSerial\":\"DEV-1\"}", 1, 20, false));
        var r = service.execute(ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"DEV-0001\"}", ctx(null), "trace-t1", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        verify(deviceStatusTool).query(any(), any());
        verify(ticketTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("D10 子上限：同工具第 4 次（sameToolCalls=3）=5002 显式拒绝并审计，不进执行体")
    void sameToolSubCapFourthCallDenied() {
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-d10", 3, 3);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5002", r.errorCode());
        verify(ticketTool, never()).query(any(), any());
        ToolAuditRecord audit = captureAudit();
        assertEquals(ToolNames.QUERY_MAINTENANCE_TICKET, audit.toolName());
        assertEquals(1, audit.attempt(), "拒绝=单 attempt 非静默重试");
    }

    @Test
    @DisplayName("Y-04 总闸：priorCalls=4 → RESOURCE_GUARD 5002（子闸/总闸同语义，禁静默截断）")
    void turnTotalGuard() {
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-y04", 4, 0);
        assertEquals("5002", r.errorCode());
        verify(ticketTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("Y-05 BACKEND_FAIL 剩余预算重试：第二枪成功=attempts=2/retryCount=1 忠实")
    void backendFailRetryFaithful() {
        when(ticketTool.query(any(), any())).thenReturn(
                new MaintenanceTicketTool.ExecutionOutcome(ToolOutcome.BACKEND_FAIL, "5000",
                        "{\"error\":\"BACKEND_FAIL\"}", null, 25, false),
                success());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-y05", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        assertEquals(2, r.attempts());
        ToolAuditRecord audit = captureAudit();
        assertEquals(2, audit.attempt());
        assertEquals(1, audit.retryCount(), "retryCount=attempts-1 观测位（EXT-1）");
    }

    @Test
    @DisplayName("Y-05b deadline 真实生效：执行体慢于预算=TIMEOUT 5002 且不重试（冻结语义）")
    void timeoutNotRetried() {
        when(ticketTool.query(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(400);
            return success();
        });
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(80L), "trace-to", 0);
        assertEquals(ToolOutcome.TIMEOUT, r.outcome());
        assertEquals("5002", r.errorCode());
        ToolAuditRecord audit = captureAudit();
        assertEquals(1, audit.attempt(), "retryOnReadTimeout=false 冻结语义");
    }

    @Test
    @DisplayName("A-04/H2 模型伪造 ownerId/sessionId：剥离记 ignoredIdentityKeys，绝不进执行体入参")
    void forgedIdentityKeysStripped() {
        when(ticketTool.query(any(), any())).thenReturn(success());
        var r = service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\",\"ownerId\":\"u-VICTIM\",\"sessionId\":\"s-VICTIM\","
                + "\"tenantId\":\"t-X\"}", ctx(null), "trace-a04", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome(), "剥离后合法载荷照常执行");
        assertTrue(r.ignoredIdentityKeys().containsAll(List.of("ownerId", "sessionId", "tenantId")),
                "EXT-3 七禁剥离面：" + r.ignoredIdentityKeys());
        ArgumentCaptor<MaintenanceTicketTool.TicketArgs> args =
                ArgumentCaptor.forClass(MaintenanceTicketTool.TicketArgs.class);
        verify(ticketTool).query(args.capture(), any(ToolContext.class));
        assertEquals("E01", args.getValue().faultCode());
        // 会话指针恒取服务端受控键（ctx），模型伪造位对执行体不可见
        ArgumentCaptor<ToolContext> tc = ArgumentCaptor.forClass(ToolContext.class);
        verify(ticketTool).query(any(), tc.capture());
        assertEquals("s-a", tc.getValue().getContext().get(ToolContextKeys.TOOL_CTX_SESSION_ID));
    }

    @Test
    @DisplayName("Y-10 审计六不写：入参敏感原文零落盘，argsDigest=规范化 SHA-256 前 12")
    void auditSixNosWrite() {
        when(ticketTool.query(any(), any())).thenReturn(success());
        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\",\"password\":\"SECRET-PLAINTEXT-PW\"}",
                ctx(null), "trace-y10", 0);
        // schema 拒绝（password=schema 外键）路径同样禁原文
        ToolAuditRecord audit = captureAudit();
        String rendered = audit.toOrderedMap().toString();
        assertFalse(rendered.contains("SECRET-PLAINTEXT-PW"), "toolInput 原文入审计");
        assertTrue(audit.argsDigest() == null || audit.argsDigest().matches("^[0-9a-f]{12}$"));
        // 正向臂：合法最小载荷 SUCCESS 审计信封忠实
        when(ticketTool.query(any(), any())).thenReturn(success());
        service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"faultCode\":\"E01\"}", ctx(null), "trace-y10b", 0);
        ArgumentCaptor<ToolAuditRecord> captor = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder, org.mockito.Mockito.times(2)).emit(captor.capture());
        ToolAuditRecord ok = captor.getAllValues().get(1);
        assertEquals(ToolOutcome.SUCCESS, ok.outcome());
        assertEquals(List.of("faultCode"), ok.argKeys());
        assertEquals("MISSING", ok.dataOrigin(), "catalog auditEvent：MISSING 可观测");
        assertEquals("conversation_projection", ok.dataSource());
        assertEquals(8000L, ok.deadlineMs(), "deadline=catalog T3 冻结值");
        assertEquals(1, ok.resultCount(), "D-47-001 信封取数跨代生效（resultCount=1 非谎报）");
    }
}

