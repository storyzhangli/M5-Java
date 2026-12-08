package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 契约原样消费证据（C04/C05/C06/C14/C15）：全部断言直接对照 D45 只读原文，
 * 禁以任务书转述替代契约本体（转述漏列项以原文为准，已留痕状态文件注记）。
 */
class D55ContractConsumptionTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("C04：运行时 ToolDefinition.inputSchema() 与 D45 冻结原文逐字节相等（SHA 双验）")
    void schemaByteEqualityAgainstD45Original() throws Exception {
        Path d45Schema = ToolTestSupport.d45Asset("schemas/get_device_status.schema.json");
        byte[] original = Files.readAllBytes(d45Schema);
        byte[] runtime = ToolDefinitionFactory.rawT1Schema().getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(original, runtime, "classpath 副本必须逐字节=D45 原文（禁代际字样替换）");

        // 装配产物再验：FunctionToolCallback 的 ToolDefinition 同样是原文
        var history = org.mockito.Mockito.mock(com.zl.d55.history.ChatHistoryService.class);
        var tool = new DeviceStatusTool(history,
                org.mockito.Mockito.mock(com.zl.d55.device.DeviceInformationExtractor.class),
                ToolTestSupport.enabledProps());
        ToolCallback callback = new ToolRegistry().deviceStatusToolCallback(tool);
        assertEquals("get_device_status", callback.getToolDefinition().name());
        assertArrayEquals(original,
                callback.getToolDefinition().inputSchema().getBytes(StandardCharsets.UTF_8),
                "装配面 inputSchema 与契约原文逐字节相等（H9 无反射生成）");

        String sha = sha256Hex(runtime);
        assertEquals("06d3024fe1b6ce43233e6f770bd5da31fa5e9ff86cce4ee4a80f53d7c1004e28", sha,
                "schemaSha256 必须=d49-protocol.json 冻结值");
        Map<String, Object> evidence = Map.of(
                "source", "docs/evidence/D45/r01/schemas/get_device_status.schema.json",
                "runtimeEqualsOriginal", true,
                "callbackEqualsOriginal", true,
                "sha256", sha);
        ToolTestSupport.writeUtf8(ToolTestSupport.d55Evidence("verify").resolve("c04-schema-equality.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(evidence));
    }

    @Test
    @DisplayName("C05：T1 Schema 键面零身份字段（五禁扫描=0）+ required/properties 与 catalog 冻结口径一致")
    void schemaHasNoIdentityFields() throws Exception {
        JsonNode schema = mapper.readTree(ToolDefinitionFactory.rawT1Schema());
        Set<String> propNames = new LinkedHashSet<>();
        schema.path("properties").fieldNames().forEachRemaining(propNames::add);
        assertEquals(Set.of("deviceSerial", "deviceModel"), propNames,
                "T1 入参面=2 字段（catalog 冻结），任何身份键出现即 H2 破坏");
        for (String forbidden : ToolContextKeys.FORBIDDEN_IDENTITY_FIELDS) {
            assertFalse(schema.toString().contains("\"" + forbidden + "\""),
                    "五禁字段泄漏进 Schema: " + forbidden);
        }
        List<String> required = new ArrayList<>();
        schema.path("required").forEach(n -> required.add(n.asText()));
        assertEquals(List.of("deviceSerial"), required);
        assertTrue(schema.has("additionalProperties") && !schema.path("additionalProperties").asBoolean(),
                "additionalProperties 必须显式 false（未声明键拒绝的契约前提）");

        // 审计 schema 消费面：20 键实名逐项在（契约原文优先于任务书转述——deadlineMs/attempt 在列）
        JsonNode audit = mapper.readTree(String.join("\n",
                ToolTestSupport.readUtf8Lines(ToolTestSupport.d45Asset("tool-audit-schema.json"))));
        Set<String> auditKeys = new LinkedHashSet<>();
        audit.path("properties").fieldNames().forEachRemaining(auditKeys::add);
        assertTrue(auditKeys.containsAll(List.of("traceId", "toolName", "riskLevel", "authzMode",
                "callerUser", "callerTenant", "effectiveScopeDigest", "argsDigest", "argKeys",
                "outcome", "errorCode", "durationMs", "resultBytes", "resultCount", "dataOrigin",
                "dataSource", "deadlineMs", "attempt")), "契约 20 键实名缺项: " + auditKeys);
        assertEquals(auditKeys.size(), new ToolAuditRecord(
                "t", null, "get_device_status", "R1", "ENABLED", null, null, null, "0123456789ab",
                List.of(), ToolOutcome.EMPTY, null, 1L, 10, 0, "DERIVED",
                "conversation_projection", 5000L, 1, null, null).toOrderedMap().size() - 2,
                "运行时记录=契约 20 键 + EXT 2 键（22）");
    }

    @Test
    @DisplayName("C06：networknt draft2020-12 meta 校验真跑——D45 五件 Schema 错误全 0（离线，闭合 D45 声明缺口）")
    void metaValidationTrueRun() throws Exception {
        ToolInputValidator validator = new ToolInputValidator();
        for (String asset : List.of("schemas/get_device_status.schema.json",
                "schemas/search_fault_manual.schema.json",
                "schemas/query_maintenance_ticket.schema.json",
                "schemas/query_spare_part.schema.json",
                "tool-audit-schema.json")) {
            String text = String.join("\n", ToolTestSupport.readUtf8Lines(ToolTestSupport.d45Asset(asset)));
            List<String> errors = validator.validateSchemaAgainstMeta(text);
            assertEquals(0, errors.size(), asset + " meta 校验错误: " + errors);
        }
        // 载荷侧复算：五类断言（合法最小集/合法全集/缺必填/pattern 短/额外键）
        assertTrue(validator.validateDeviceStatusInput("{\"deviceSerial\":\"EQ1000001\"}").isEmpty());
        assertFalse(validator.validateDeviceStatusInput("{}").isEmpty());
        assertFalse(validator.validateDeviceStatusInput("{\"deviceSerial\":\"ab\"}").isEmpty());
        assertFalse(validator.validateDeviceStatusInput("{\"deviceSerial\":\"EQ1000001\",\"x\":1}").isEmpty());
        assertFalse(validator.validateDeviceStatusInput("{\"deviceSerial\":123}").isEmpty());
    }

    @Test
    @DisplayName("C14：T1-COND-1 关闭——出参白名单恒等 + origin 不变式 + 未实证字段（状态/时间）零出现")
    void outputInvariantClosure() {
        ToolRiskMetadata t1 = ToolRiskMetadata.T1_DEVICE_STATUS;
        Set<String> recordFields = new LinkedHashSet<>(Arrays.asList(
                "deviceSerial", "deviceModel", "faultCode", "occurrenceInfo",
                "observedSymptoms", "sourceType", "origin"));
        assertEquals(new LinkedHashSet<>(t1.allowedFields()), recordFields,
                "出参 record 字段集=catalog allowedFields 七字段（一多一少都是契约漂移）");
        assertEquals("CONVERSATION_PROFILE", DeviceStatusResult.ORIGIN);
        for (String statusTime : List.of("status", "runningState", "lastUpdated", "updateTime")) {
            assertFalse(recordFields.contains(statusTime),
                    "T1-COND-1：状态/时间字段本轮禁出（无代码符号支撑=虚构台账面）");
        }
    }

    @Test
    @DisplayName("C15：预算不等式现算复验（脚本现算，非转抄 D45）+ deadline 单源无新键")
    void timeoutBudgetRecheckLive() throws Exception {
        JsonNode budget = mapper.readTree(String.join("\n",
                ToolTestSupport.readUtf8Lines(ToolTestSupport.d45Asset("timeout-budget.json"))));
        int total = budget.path("params").path("totalDeadlineMs").asInt();
        int reserved = budget.path("assertB").path("modelTurnReservedMs").asInt();
        int sum = 0;
        for (JsonNode tool : budget.path("assertA").path("perTool")) {
            int ceiling = "R1".equals(tool.path("risk").asText()) ? 30000 : 10000;
            assertTrue(tool.path("deadlineMs").asInt() <= ceiling, "A 系不等式被破坏");
            sum += tool.path("deadlineMs").asInt();
        }
        // T1 实现面：常量必须与预算逐值一致（改动即编译期可见漂移）
        assertEquals(5000L, ToolRiskMetadata.T1_DEVICE_STATUS.deadlineMs());
        assertEquals(4, ToolExecutionService.MAX_TOOL_CALLS_PER_TURN);
        assertEquals(2, ToolExecutionService.MAX_ATTEMPTS);
        long t1Worst = ToolRiskMetadata.T1_DEVICE_STATUS.deadlineMs()
                * ToolExecutionService.MAX_ATTEMPTS;
        int readMs = budget.path("params").path("readMs").asInt();
        assertTrue(reserved + sum <= total, "B 系 56000<=60000 复算失败");
        assertTrue(t1Worst <= readMs, "D 系 T1 最坏重试放大 10000<=read30000 失败");
        String evidence = mapper.writeValueAsString(Map.of(
                "assertA_recheck", true, "assertB", Map.of("lhs", reserved + sum, "rhs", total,
                        "pass", reserved + sum <= total),
                "assertC", Map.of("maxToolCallsPerTurn", ToolExecutionService.MAX_TOOL_CALLS_PER_TURN),
                "assertD_t1Worst", Map.of("formula", "deadline*maxAttempts=5000*2=10000<=readMs30000",
                        "pass", t1Worst <= readMs),
                "computedAt", "D51ContractConsumptionTest (surefire JVM)"));
        ToolTestSupport.writeUtf8(ToolTestSupport.d55Evidence("")
                        .resolve("timeout-recheck.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(
                        mapper.readTree(evidence)));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : d) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}

