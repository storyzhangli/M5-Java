package com.zl.d55.tool;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AuthRole;
import com.zl.d55.access.PermissionScope;
import com.zl.d55.device.DeviceInformationExtractor;
import com.zl.d55.device.model.DeviceInformation;
import com.zl.d55.history.ChatHistoryService;
import com.zl.d55.history.model.HistoryMessage;
import com.zl.d55.observability.ModelObservabilityProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * C16 审计三态真实样例（P4 主证据）：surefire JVM 内真实调用执行链，ListAppender 截获
 * {@code TOOL_CALL} logger 原文行，逐字落盘 {@code r01\audit-samples\*.jsonl}（禁手编——
 * 落盘内容=appender 捕获原文，测试只做等值搬运）。
 *
 * <p>三态=SUCCESS / EMPTY / INVALID_ARGS（外加 DENIED 第四样例，覆盖 4030 与 4001 两族码）。
 * 断言：22 键齐全（契约 20+EXT2）、traceId 关联、required 键非空、六不写扫描 0 命中
 * （无 toolInput 原文、无身份明文、无密钥样式、无堆栈、无 PII 手机号样式、无当前消息原文）。</p>
 */
class ToolAuditSamplesTest {

    private final ObjectMapper mapper = new ObjectMapper();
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

    private ToolExecutionService service(DeviceStatusTool tool) {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true);
        return new ToolExecutionService(tool, new ToolInputValidator(),
                new ToolAuditRecorder(obs), ToolTestSupport.enabledProps());
    }

    private DeviceStatusTool toolReturning(DeviceStatusTool.ExecutionOutcome outcome, int historyHits) {
        ChatHistoryService history = mock(ChatHistoryService.class);
        when(history.getContextWindow(any())).thenReturn(List.<HistoryMessage>of());
        DeviceInformationExtractor extractor = mock(DeviceInformationExtractor.class);
        when(extractor.build(any(), anyList())).thenReturn(new DeviceInformation());
        return new DeviceStatusTool(history, extractor, ToolTestSupport.enabledProps()) {
            @Override
            public ExecutionOutcome query(DeviceStatusArgs args,
                                          org.springframework.ai.chat.model.ToolContext context) {
                if (historyHits >= 0) {
                    return super.query(args, context); // 走真实投影路径（EMPTY 态）
                }
                return outcome; // SUCCESS 态受控载荷
            }
        };
    }

    private Map<String, Object> ctx(String traceId) {
        var auth = ToolTestSupport.auth("u-c16-" + traceId, "T-001", "D-001",
                Set.of("EQ1000001"), AuthRole.USER);
        return ToolExecutionService.controlledContext(auth, PermissionScope.of(auth, "*"),
                traceId, 5000L, "s-c16", "我的设备 EQ1000001 报错 E-42 怎么排查？");
    }

    @Test
    @DisplayName("C16：三态+DENIED 四样例真实落盘，22 键齐全、traceId 关联、六不写 0 命中")
    void auditThreeStateSamples() throws Exception {
        Path dir = ToolTestSupport.d55Evidence("audit-samples");

        // --- SUCCESS 态（受控执行体载荷=命中投影） ---
        var successCtx = ctx("d50-audit-success");
        service(toolReturning(new DeviceStatusTool.ExecutionOutcome(ToolOutcome.SUCCESS, null,
                "{\"origin\":\"CONVERSATION_PROFILE\",\"sourceType\":\"USER_STATED\","
                        + "\"deviceSerial\":\"EQ1000001\",\"deviceModel\":\"LP-9200\","
                        + "\"faultCode\":\"E-42\",\"occurrenceInfo\":\"开机自检时\",\"observedSymptoms\":[\"异响\"]}",
                1, 180, false), -1))
                .execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ1000001\"}",
                        successCtx, "d50-audit-success", 0);

        // --- EMPTY 态（真实投影路径，无匹配） ---
        var emptyCtx = ctx("d50-audit-empty");
        service(toolReturning(null, 0))
                .execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ9999999\"}",
                        emptyCtx, "d50-audit-empty", 0);

        // --- INVALID_ARGS 态（校验前置拒） ---
        var invalidCtx = ctx("d50-audit-invalid");
        service(toolReturning(null, 0))
                .execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"ab\"}",
                        invalidCtx, "d50-audit-invalid", 0);

        // --- DENIED 态（域外设备 4030） ---
        var deniedCtx = ctx("d50-audit-denied");
        service(toolReturning(null, 0))
                .execute(ToolNames.GET_DEVICE_STATUS, "{\"deviceSerial\":\"EQ8888888\"}",
                        deniedCtx, "d50-audit-denied", 0);

        // --- DISABLED 态（D49 新增：T3 执行体默认禁用显式回断，D6/C-5 审计面证据） ---
        ModelObservabilityProperties obs3 = new ModelObservabilityProperties();
        obs3.setEnabled(true);
        var t3Disabled = new MaintenanceTicketTool(new TicketCandidateStore(),
                mock(ChatHistoryService.class), ToolTestSupport.enabledProps(), false);
        var t3Service = new ToolExecutionService(null, null, t3Disabled,
                new ToolInputValidator(), new ToolAuditRecorder(obs3),
                ToolTestSupport.enabledProps());
        var disabledCtx = ToolExecutionService.controlledContext(
                ToolTestSupport.auth("u-c16-disabled", "T-001", "D-001",
                        Set.of("EQ1000001"), AuthRole.USER),
                PermissionScope.of(ToolTestSupport.auth("u-c16-disabled", "T-001", "D-001",
                        Set.of("EQ1000001"), AuthRole.USER), "*"),
                "d50-audit-disabled", null, "s-c16", "帮我查一下维修工单进度");
        t3Service.execute(ToolNames.QUERY_MAINTENANCE_TICKET,
                "{\"deviceSerial\":\"EQ1000001\"}", disabledCtx, "d50-audit-disabled", 0);

        assertEquals(5, appender.list.size(), "五样例=五条 TOOL_CALL 事件");
        int written = 0;
        for (ILoggingEvent event : appender.list) {
            String line = event.getFormattedMessage();
            JsonNode json = mapper.readTree(line);

            // 22 键齐全（契约 20 声明序 + EXT 2）
            for (String key : List.of("event", "traceId", "requestId", "toolName", "riskLevel",
                    "authzMode", "callerUser", "callerTenant", "effectiveScopeDigest", "argsDigest",
                    "argKeys", "outcome", "errorCode", "durationMs", "resultBytes", "resultCount",
                    "dataOrigin", "dataSource", "deadlineMs", "attempt",
                    "ignoredIdentityKeys", "retryCount")) {
                assertTrue(json.has(key), "键缺失: " + key);
            }
            assertEquals("TOOL_CALL", json.get("event").asText());
            String toolName = json.get("toolName").asText();
            boolean isT3 = "query_maintenance_ticket".equals(toolName);
            if (isT3) {
                // D49 新增样例族：T3 元数据忠实（R2/deadline 8000/dataOrigin MISSING——
                // catalog 逐字冻结值经审计面直通，禁回落 T1 值）
                assertEquals("R2", json.get("riskLevel").asText());
                assertEquals("MISSING", json.get("dataOrigin").asText());
                assertEquals(8000L, json.get("deadlineMs").asLong());
            } else {
                assertEquals("get_device_status", toolName);
                assertEquals("R1", json.get("riskLevel").asText());
                assertEquals("DERIVED", json.get("dataOrigin").asText());
                assertEquals(5000L, json.get("deadlineMs").asLong());
            }
            assertEquals("ENABLED", json.get("authzMode").asText());
            assertEquals("conversation_projection", json.get("dataSource").asText());
            assertTrue(json.get("traceId").asText().startsWith("d50-audit-"), "traceId 关联 MODEL_CALL 同链格式");
            assertFalse(json.get("argsDigest").asText().isEmpty());
            assertTrue(json.get("argsDigest").asText().length() == 12, "SHA-256 前 12 口径");
            // 六不写：原文/身份明文/密钥/堆栈/PII/当轮消息一律禁出
            assertFalse(line.contains("EQ1000001") || line.contains("EQ9999999")
                    || line.contains("EQ8888888"), "toolInput 原文值禁入审计（argsDigest only）");
            assertFalse(line.contains("怎么排查") || line.contains("报错")
                    || line.contains("维修工单进度"), "当轮消息原文禁入审计");
            assertFalse(line.contains("u-c16-"), "userId 明文禁入（仅 u-+shortSha12 掩码）");
            assertFalse(line.matches("(?s).*(sk-|Bearer |password|secret|-----BEGIN).*"), "密钥样式 0 命中");
            assertFalse(line.contains("at com."), "堆栈禁入");
            assertFalse(line.matches("(?s).*1[3-9]\\d{9}.*"), "手机号样式 PII 0 命中");

            String outcome = json.get("outcome").asText();
            switch (outcome) {
                case "SUCCESS" -> {
                    assertEquals(1, json.get("resultCount").asInt());
                    assertTrue(json.get("errorCode").isNull());
                }
                case "EMPTY" -> {
                    assertEquals(0, json.get("resultCount").asInt());
                    assertTrue(json.get("errorCode").isNull(), "EMPTY=200 族无错误码");
                }
                case "INVALID_ARGS" -> {
                    assertTrue(json.get("resultCount").isNull(), "失败态 resultCount=null 不填 0");
                    assertEquals("4001", json.get("errorCode").asText());
                }
                case "DENIED" -> assertEquals("4030", json.get("errorCode").asText());
                case "DISABLED" -> {
                    // D6/H9：DISABLED 显式回断非 EMPTY；tool 层无错误码（非 4030/4001/5000 族）
                    assertTrue(json.get("errorCode").isNull(), "DISABLED=显式回断态，无 HTTP 错误码语义");
                    assertTrue(json.get("resultCount").isNull(), "DISABLED 不产生结果计数");
                    assertTrue(isT3, "DISABLED 样例只允许挂在 T3 族");
                }
                default -> throw new AssertionError("样例出现未登记 outcome: " + outcome);
            }

            ToolTestSupport.writeUtf8(dir.resolve("tool-call-" + json.get("traceId").asText() + ".jsonl"),
                    line + System.lineSeparator());
            written++;
        }
        assertEquals(5, written);
        // 汇总索引（机读，供状态文件引用；同样由运行产物构成，非手编）
        ToolTestSupport.writeUtf8(dir.resolve("index.json"),
                mapper.writeValueAsString(Map.of(
                        "samples", List.of("d50-audit-success", "d50-audit-empty",
                                "d50-audit-invalid", "d50-audit-denied", "d50-audit-disabled"),
                        "keysPerSample", 22,
                        "sixNoWriteScan", "0 hits",
                        "capturedBy", "ListAppender(TOOL_CALL) @ surefire JVM")));
    }
}

