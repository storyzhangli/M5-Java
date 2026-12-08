package com.zl.d55.tool;

import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.history.model.ChatSession;
import com.zl.d55.history.model.HistoryMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * R03-X1~X4：T1 会话归属校验行为锁（任务书 R03 §4.3，缺陷 R03-01 修复验证）。
 *
 * <p>验收链必须为「身份校验 → 会话归属校验 → 历史窗口读取 → 设备投影」，
 * 绝不能是「历史窗口读取 → 会话归属校验」——X2/X3 以
 * {@code getContextWindow()} 调用次数=0 结构性证明读取发生在拒绝之后不可达。
 * X3 与 X2 输出逐字段一致，证明「不存在」与「非归属」对外同语义（不泄漏存在性）。</p>
 *
 * <p>夹具纪律：归属校验复用生产唯一规则源 {@code requireOwnedSession}——本类 mock 其
 * <b>真实行为契约</b>（通过=返回会话；拒绝=抛 IllegalArgumentException，与
 * ChatHistoryService L287-298 实测异常类型一致），非 Mock 授权结果放行。</p>
 */
class DeviceStatusSessionOwnershipTest {

    private ChatHistoryService historyService;
    private DeviceInformationExtractor extractor;
    private DeviceStatusTool tool;
    private AccessProperties props;

    @BeforeEach
    void setUp() {
        historyService = mock(ChatHistoryService.class);
        extractor = mock(DeviceInformationExtractor.class);
        props = ToolTestSupport.enabledProps();
        tool = new DeviceStatusTool(historyService, extractor, props);
    }

    /** USER-A 会话命中投影：deviceSerial 与投影一致 → SUCCESS（X1 正常路径基准）。 */
    private void stubOwnedSessionReadable() {
        ChatSession session = new ChatSession();
        session.setSessionId("s-own");
        session.setOwnerId("u-a");
        when(historyService.requireOwnedSession(eq("u-a"), eq("s-own"))).thenReturn(session);
        when(historyService.getContextWindow("s-own")).thenReturn(List.<HistoryMessage>of());
        DeviceInformation info = new DeviceInformation();
        info.setDeviceSerial("EQ-0001");
        info.setDeviceModel("VMC-850");
        when(extractor.build(any(), anyList())).thenReturn(info);
    }

    private ToolContext ctxFor(AuthContext auth, String sessionId) {
        Map<String, Object> values = ToolExecutionService.controlledContext(
                auth, auth == null ? null : PermissionScope.of(auth, "*"),
                "trace-r03", 5000L, sessionId, "设备 EQ-0001 现在状态如何？");
        return new ToolContext(values);
    }

    private static AuthContext userA() {
        return ToolTestSupport.auth("u-a", "T-A", "D-A", Set.of("*"), AuthRole.USER);
    }

    @Test
    @DisplayName("X1 本人会话：归属校验通过→允许读取历史窗口→工具正常执行（SUCCESS 命中）")
    void x1OwnSessionPassesThrough() {
        stubOwnedSessionReadable();
        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-0001", null), ctxFor(userA(), "s-own"));

        assertEquals(ToolOutcome.SUCCESS, out.outcome(), "本人会话必须正常执行");
        assertTrue(out.payloadJson().contains("EQ-0001"));
        verify(historyService).requireOwnedSession("u-a", "s-own");
        verify(historyService).getContextWindow("s-own"); // 校验通过后才可读
    }

    @Test
    @DisplayName("X2 他人会话：DENIED 4030 且 getContextWindow 调用次数=0（读取前拒绝）")
    void x2ForeignSessionDeniedBeforeAnyRead() {
        when(historyService.requireOwnedSession(eq("u-a"), eq("s-victim")))
                .thenThrow(new IllegalArgumentException("会话不存在或无权访问"));

        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-0001", null), ctxFor(userA(), "s-victim"));

        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals(String.valueOf(props.getDenyCode()), out.errorCode());
        verify(historyService, never()).getContextWindow(any()); // 结构证明：拒绝在读取之前
    }

    @Test
    @DisplayName("X3 不存在会话：与 X2 完全同语义（outcome/errorCode/message 逐字段等，不泄漏存在性）")
    void x3MissingSessionSameDenialSemantics() {
        when(historyService.requireOwnedSession(eq("u-a"), eq("s-none")))
                .thenThrow(new IllegalArgumentException("会话不存在或无权访问"));

        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-0001", null), ctxFor(userA(), "s-none"));

        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals(String.valueOf(props.getDenyCode()), out.errorCode());
        // 与 X2 输出等值=统一拒绝语义锁（requireOwnedSession 单点实现保证，此处断言工具面不外扩差异）
        assertTrue(out.payloadJson().contains("会话不存在或无权访问"),
                "拒绝消息必须为统一语义，禁区分『不存在』与『非归属』");
        verify(historyService, never()).getContextWindow(any());
    }

    @Test
    @DisplayName("X4 身份上下文缺失（enabled）：DENIED，requireOwnedSession/getContextWindow 均零调用")
    void x4MissingAuthContextDeniedWithoutTouchingHistory() {
        Map<String, Object> values = new java.util.HashMap<>(
                ToolExecutionService.controlledContext(userA(), PermissionScope.of(userA(), "*"),
                        "trace-r03x4", 5000L, "s-own", "hello"));
        values.remove(ToolContextKeys.TOOL_CTX_AUTH_CONTEXT); // 判型 fail-closed 分支

        DeviceStatusTool.ExecutionOutcome out = tool.query(
                new DeviceStatusTool.DeviceStatusArgs("EQ-0001", null), new ToolContext(values));

        assertEquals(ToolOutcome.DENIED, out.outcome());
        assertEquals(String.valueOf(props.getDenyCode()), out.errorCode());
        assertTrue(out.contextFailure());
        verify(historyService, never()).requireOwnedSession(any(), any());
        verify(historyService, never()).getContextWindow(any());
    }
}

