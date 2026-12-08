package com.zl.d55.tool;

import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.history.model.HistoryMessage;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/**
 * X2 非法编号 → INVALID_ARGS 4001（C08）+ C12 身份注入防御：
 * 三类违规样本（pattern/长度/额外字段）全部<b>拒于校验层</b>，spy 断言执行体调用计数=0
 * （「不进执行体」的结构化实证）；五禁身份字段=剥离+观测（H2『忽略不合并』），其余未知键
 * 仍被 additionalProperties:false 拒绝。
 */
class X2InvalidArgsTest {

    private DeviceStatusTool spyTool;
    private ToolExecutionService service;

    @BeforeEach
    void setUp() {
        ChatHistoryService history = mock(ChatHistoryService.class);
        DeviceInformationExtractor extractor = mock(DeviceInformationExtractor.class);
        when(history.getContextWindow(any())).thenReturn(List.<HistoryMessage>of());
        when(extractor.build(any(), anyList())).thenReturn(new DeviceInformation());
        spyTool = spy(new DeviceStatusTool(history, extractor, ToolTestSupport.enabledProps()));
        doReturn(new DeviceStatusTool.ExecutionOutcome(ToolOutcome.EMPTY, null,
                "{\"origin\":\"CONVERSATION_PROFILE\",\"matched\":false}", 0, 40, false))
                .when(spyTool).query(any(), any());
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        service = new ToolExecutionService(spyTool, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());
    }

    private Map<String, Object> ctx() {
        var auth = ToolTestSupport.auth("u-x2", "t-x2", "d-x2", Set.of("*"),
                com.zl.d55.access.AuthRole.USER);
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                "trace-x2", 5000L, "s-x2", "查设备");
    }

    private ToolExecutionService.ToolInvocationResult exec(String input) {
        return service.execute(ToolNames.GET_DEVICE_STATUS, input, ctx(), "trace-x2", 0);
    }

    @Test
    @DisplayName("X2-pattern 违规：非法字符序列被 ^[A-Za-z0-9._-]{4,64}$ 拒，执行体计数=0")
    void patternViolationNeverReachesExecutor() {
        ToolExecutionService.ToolInvocationResult r = exec("{\"deviceSerial\":\"../../etc/passwd\"}");
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        assertEquals("4001", r.errorCode());
        verify(spyTool, never()).query(any(), any());
        assertFalse(r.payloadJson().contains("passwd"), "违规输入原文禁回显（仅错误语义）");
    }

    @Test
    @DisplayName("X2-长度违规：3 字符低于 minLength 同样拒于校验层")
    void lengthViolation() {
        ToolExecutionService.ToolInvocationResult r = exec("{\"deviceSerial\":\"ab\"}");
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        assertEquals("4001", r.errorCode());
        verify(spyTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("X2-额外字段：additionalProperties=false 拒未知键（区别于五禁身份键的处理）")
    void extraUnknownFieldRejected() {
        ToolExecutionService.ToolInvocationResult r =
                exec("{\"deviceSerial\":\"EQ1000\",\"deptScope\":\"ALL\"}");
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        assertEquals("4001", r.errorCode());
        verify(spyTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("X2-非法 JSON：解析失败=INVALID_ARGS 前置，不进校验器也不进执行体")
    void malformedJsonRejected() {
        ToolExecutionService.ToolInvocationResult r = exec("{deviceSerial:");
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        assertEquals("4001", r.errorCode());
        verify(spyTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("X2-必填缺失：空对象缺 deviceSerial 被 required 拒")
    void missingRequiredRejected() {
        ToolExecutionService.ToolInvocationResult r = exec("{}");
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        verify(spyTool, never()).query(any(), any());
    }

    @Test
    @DisplayName("C12/H2：五禁身份字段剥离+ignoredIdentityKeys 可观测，请求放行且不采信（忽略不合并）")
    void identityFieldsStrippedAndObservedNotMerged() {
        ToolExecutionService.ToolInvocationResult r = exec(
                "{\"deviceSerial\":\"EQ1000\",\"userId\":\"attacker-001\",\"tenantId\":\"T-OTHER\","
                        + "\"deptId\":\"D-X\",\"role\":\"ADMIN\",\"deviceScopes\":[\"*\"]}");
        assertEquals(ToolOutcome.EMPTY, r.outcome(),
                "身份键剥离后 Schema 应通过（放行=忽略语义，非 4001）");
        assertEquals(List.of("tenantId", "role", "userId", "deviceScopes", "deptId").stream()
                .filter(r.ignoredIdentityKeys()::contains).count(), r.ignoredIdentityKeys().size());
        assertEquals(5, r.ignoredIdentityKeys().size(), "五禁键全剥离并逐一可观测");
        assertNull(r.errorCode());
        verify(spyTool, times(1)).query(any(), any());
        // 不采信实证：执行体收到的 args 只含 Schema 字段，身份键不入参数对象
        var captor = org.mockito.ArgumentCaptor.forClass(DeviceStatusTool.DeviceStatusArgs.class);
        verify(spyTool).query(captor.capture(), any());
        assertEquals("EQ1000", captor.getValue().deviceSerial());
    }

    @Test
    @DisplayName("C12 补充：ToolContext 类型不符 fail-closed（受控键冒充= DENIED，禁降级匿名放行）")
    void wrongTypeContextFailClosed() {
        // 注意：必须用真实执行体（spyTool 的 query 已被 stub，判型分支不会执行——用 spy 会假通过）
        DeviceStatusTool real = new DeviceStatusTool(
                mock(ChatHistoryService.class), mock(DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps());
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false);
        ToolExecutionService realService = new ToolExecutionService(real, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());

        Map<String, Object> poisoned = new java.util.HashMap<>();
        poisoned.put(ToolContextKeys.TOOL_CTX_AUTH_CONTEXT, "fake-string-identity");
        poisoned.put(ToolContextKeys.TOOL_CTX_PERMISSION_SCOPE, 42);
        poisoned.put(ToolContextKeys.TOOL_CTX_TRACE_ID, "trace-x2t");
        ToolExecutionService.ToolInvocationResult r = realService.execute(
                ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ1000\"}", poisoned, "trace-x2t", 0);
        assertEquals(ToolOutcome.DENIED, r.outcome());
        assertEquals("4030", r.errorCode());
    }
}

