package com.zl.d55.tool;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.service.AiChatResult;
import com.zl.d55.service.ChatInvocation;
import com.zl.d55.service.MockAiChatService;
import com.zl.d55.service.ThinkingSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * X4 模型未选工具（C10）：mock 主链带工具声明调用后，{@code TOOL_CALL} logger 事件数=0，
 * 主链走直答、无副作用、不回退。
 *
 * <p><b>边界声明（§3.6，禁冒充）</b>：mock 态「未选工具」是平凡真——mock 无模型决策，
 * 本测试证明的是「声明工具而模型未选择时应用侧零执行副作用」这一应用侧不变式
 * （MockAiChatService.chatWithTools 显式委托无工具路径 + Recorder 不被触碰），
 * 不是「真实模型面对同等输入不会调用工具」。后者属 L5，NOT RUN。</p>
 */
class X4NoToolCallTest {

    private ListAppender<ILoggingEvent> appender;
    private Logger toolCallLogger;

    @BeforeEach
    void attach() {
        toolCallLogger = (Logger) LoggerFactory.getLogger(ToolAuditRecorder.CALL_LOGGER_NAME);
        appender = new ListAppender<>();
        appender.start();
        toolCallLogger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        toolCallLogger.detachAppender(appender);
    }

    @Test
    @DisplayName("C10：带工具声明的 mock 调用=TOOL_CALL 事件 0 条 + 直答文本 + 无任何执行痕迹")
    void declaredToolButNotSelectedProducesZeroAuditEvents() {
        MockAiChatService service = new MockAiChatService();
        var auth = ToolTestSupport.auth("u-x4", "t-x4", "d-x4", Set.of("*"), AuthRole.USER);
        Map<String, Object> ctxValues = ToolExecutionService.controlledContext(
                auth, PermissionScope.of(auth, "*"), "trace-x4", 5000L, "s-x4", "我的设备 EQ1000 现在怎么样");
        var registry = new ToolRegistry();
        var tool = new DeviceStatusTool(
                org.mockito.Mockito.mock(com.zl.d55.history.ChatHistoryService.class),
                org.mockito.Mockito.mock(com.zl.d55.device.DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps());
        ToolTurnRequest request = new ToolTurnRequest(
                List.of(registry.deviceStatusToolCallback(tool)), ctxValues);

        AiChatResult result = service.chatWithTools(
                new ChatInvocation("你是设备助手", "我的设备 EQ1000 现在怎么样", List.of()),
                new ThinkingSettings(false, null, false), request);

        assertNotNull(result);
        assertEquals(0, appender.list.size(),
                "模型未选工具时 TOOL_CALL 事件必须=0（声明≠执行，H6）");
        assertNotNull(result.content());
        // 主链不回退：结果与无工具旧路径逐字段同构（同为 mock 直答语义）
        AiChatResult plain = service.chat(
                new ChatInvocation("你是设备助手", "我的设备 EQ1000 现在怎么样", List.of()),
                new ThinkingSettings(false, null, false));
        assertEquals(plain.content(), result.content(),
                "X4 语义=直答不受工具声明影响（无副作用不回退）");
    }
}

