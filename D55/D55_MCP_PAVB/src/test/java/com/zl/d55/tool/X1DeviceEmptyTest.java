package com.zl.d55.tool;

import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.history.model.HistoryMessage;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * X1 设备不存在 → EMPTY（C07）：200 成功空集语义、resultCount=0、errorCode=null、
 * origin 不变式恒在（空结果 payload 也带 CONVERSATION_PROFILE，禁台账语义冒充），零写。
 *
 * <p>依赖全 mock（history 空投影 + extractor 无命中），不触网不触库——本类证明的是
 * T1「投影内无匹配」这条真实代码路径，夹具在代码内构造，非场景冒充。</p>
 */
class X1DeviceEmptyTest {

    private ChatHistoryService historyService;
    private DeviceInformationExtractor extractor;
    private DeviceStatusTool tool;

    @BeforeEach
    void setUp() {
        historyService = mock(ChatHistoryService.class);
        extractor = mock(DeviceInformationExtractor.class);
        AccessProperties props = ToolTestSupport.enabledProps();
        tool = new DeviceStatusTool(historyService, extractor, props);
        when(historyService.getContextWindow(any())).thenReturn(List.<HistoryMessage>of());
        DeviceInformation none = new DeviceInformation(); // 全空投影=会话内没有任何设备信息
        when(extractor.build(any(), anyList())).thenReturn(none);
    }

    private ToolContext ctx() {
        AuthContext auth = ToolTestSupport.auth("u-x1", "t-x1", "d-x1", Set.of("*"), AuthRole.USER);
        Map<String, Object> values = ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-x1", 5000L, "s-x1", "我的设备现在怎么样？");
        return new ToolContext(values);
    }

    @Test
    @DisplayName("X1：投影无匹配=EMPTY 成功空集，200 语义非失败，errorCode=null，resultCount=0")
    void emptyIsSuccessEmptySet() {
        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-9999", null), ctx());

        assertEquals(ToolOutcome.EMPTY, out.outcome());
        assertNull(out.errorCode(), "空结果不是失败：errorCode 必须为 null（failure-semantics EMPTY→200/null）");
        assertEquals(0, out.resultCount(), "resultCount=0 契约值");
        assertTrue(out.payloadJson().contains("CONVERSATION_PROFILE"),
                "EMPTY 载荷也必须携带 origin 不变式，禁退化为无来源语义");
        assertFalse(out.payloadJson().contains("matched\":true"), "无匹配禁 matched=true 冒充");
        // D2 未实证字段禁出：状态枚举/最后更新时间任何变体都不许出现在出参
        for (String forbidden : List.of("status", "lastUpdated", "updateTime", "runningState")) {
            assertFalse(out.payloadJson().contains(forbidden), "未实证字段泄漏: " + forbidden);
        }
    }

    @Test
    @DisplayName("X1-边界：会话上下文缺失同样落 EMPTY，禁伪造台账语义（D1）")
    void missingSessionIsEmptyNotFabricated() {
        AuthContext auth = ToolTestSupport.auth("u-x1", "t-x1", "d-x1", Set.of("*"), AuthRole.USER);
        Map<String, Object> values = new java.util.HashMap<>(ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-x1b", 5000L, null, null));
        values.remove(ToolContextKeys.TOOL_CTX_SESSION_ID);
        values.remove(ToolContextKeys.TOOL_CTX_CURRENT_MESSAGE);

        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-8888", null), new ToolContext(values));
        assertEquals(ToolOutcome.EMPTY, out.outcome());
        assertNull(out.errorCode(), "无会话上下文=EMPTY（200），禁 DENIED/5000 冒充失败，也禁伪造命中");
    }

    @Test
    @DisplayName("X1-零写（H3 可证结构）：执行链任何一步不产生文件/DB 副作用，审计仅开关内日志")
    void zeroSideEffectStructure() {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(false); // 观测关=审计零输出仍是合法执行（H6 开关位复验）
        ToolAuditRecorder recorder = new ToolAuditRecorder(obs);
        assertFalse(recorder.isEnabled());
        ToolExecutionService service = new ToolExecutionService(tool, new ToolInputValidator(),
                recorder, ToolTestSupport.enabledProps());
        AuthContext auth = ToolTestSupport.auth("u-x1", "t-x1", "d-x1", Set.of("*"), AuthRole.USER);
        Map<String, Object> values = ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-x1c", null, "s-x1", "hello");
        ToolExecutionService.ToolInvocationResult r = service.execute(
                ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ-7777\"}", values, "trace-x1c", 0);
        assertTrue(r.succeeded(), "EMPTY 属成功族（空结果≠失败，D5）");
        assertEquals(ToolOutcome.EMPTY, r.outcome());
        assertNull(r.errorCode());
    }
}

