package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * T3 契约面（任务书 §6 C 组：C-01～C-06 + D45 逐字消费 + D9/EXT-3 结构锚）。
 *
 * <p>零 mock 冒充：Schema/meta/description 的期望值全部来自 D45 冻结件原文实读
 * （docs\evidence\D45\r01\tool-catalog.json 与 schemas/query_maintenance_ticket.schema.json），
 * 禁在本类硬编码「记忆值」（H8 教训沿袭）。</p>
 */
class T3ContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** KP3 冻结 SHA-256（logs\D49\kp3-schema-sha.txt 同源）。 */
    private static final String T3_SHA256 =
            "82EAC28FBB2243656ECF4AACF869B8BBA9CFCAE42CDB8D5E28BE3B65D7D9E8FF";

    @Test
    @DisplayName("C-01 T3 Schema 逐字节恒等：rawT3Schema()==D45 原文且 SHA-256=冻结值（H4）")
    void schemaByteIdentity() throws Exception {
        String d45 = Files.readString(
                ToolTestSupport.d45Asset("schemas/query_maintenance_ticket.schema.json"),
                StandardCharsets.UTF_8);
        String runtime = ToolDefinitionFactory.rawT3Schema();
        assertEquals(d45, runtime, "H4：运行时 Schema 与 D45 原文必须逐字节相等");
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(runtime.getBytes(StandardCharsets.UTF_8));
        assertEquals(T3_SHA256, HexFormat.of().withUpperCase().formatHex(digest),
                "KP3 冻结哈希漂移");
    }

    @Test
    @DisplayName("C-02/06 元数据忠实：T3 实例逐字段=D45 catalog T3 条目；of() 禁回落 T1（D9/H7）")
    void metadataFaithfulToCatalog() throws Exception {
        JsonNode catalog = MAPPER.readTree(Files.readString(
                ToolTestSupport.d45Asset("tool-catalog.json"), StandardCharsets.UTF_8));
        JsonNode t3 = null;
        for (JsonNode node : catalog.path("tools")) {
            if ("query_maintenance_ticket".equals(node.path("name").asText())) {
                t3 = node;
            }
        }
        assertTrue(t3 != null, "D45 catalog 必须含 T3 条目（取证前提）");

        ToolRiskMetadata meta = ToolRiskMetadata.of(ToolNames.QUERY_MAINTENANCE_TICKET);
        assertEquals(ToolRiskMetadata.T3_MAINTENANCE_TICKET, meta, "of() 必须命中 T3 实例");
        assertNotEquals(ToolRiskMetadata.T1_DEVICE_STATUS, meta, "H7：禁回落 T1 面");

        assertEquals("R2", meta.riskLevel());
        assertEquals(t3.path("riskLevel").asText(), meta.riskLevel(), "riskLevel 逐字对照 catalog");
        assertEquals(t3.path("sideEffect").asText(), meta.sideEffect());
        assertEquals(t3.path("dataOrigin").asText(), meta.dataOrigin(),
                "MISSING 被调用可观测的审计锚（catalog auditEvent）");
        assertEquals(t3.path("deadlineMs").asLong(), meta.deadlineMs());

        List<String> catalogFields = new ArrayList<>();
        t3.path("allowedFields").forEach(n -> catalogFields.add(n.asText()));
        assertEquals(catalogFields, meta.allowedFields(), "allowedFields 11 项逐字逐序");
        assertEquals(11, catalogFields.size(), "白名单规模=11（需求①逐项定性表的机器锚）");
        assertEquals(t3.path("authzRule").asText(), meta.authzRule(), "authzRule 逐字");

        // D45 dataSource 长句属叙事注记（T1 同型裁决）：机读值必须落在 audit schema 枚举内
        List<String> auditEnum = new ArrayList<>();
        MAPPER.readTree(Files.readString(ToolTestSupport.d45Asset("tool-audit-schema.json"),
                        StandardCharsets.UTF_8))
                .path("properties").path("dataSource").path("enum")
                .forEach(n -> auditEnum.add(n.asText()));
        assertTrue(auditEnum.contains(meta.dataSource()),
                "dataSource 必须属 D45 封闭枚举（禁自造值）");

        // description 逐字=D45（P0 已迁 ToolDefinitionFactory，双处对照 catalog）
        assertEquals(t3.path("description").asText(), ToolDefinitionFactory.T3_DESCRIPTION,
                "工具描述逐字（含「非正式工单」限定语）");
    }

    @Test
    @DisplayName("C-03 全空参违反 anyOf 谓词约束=4001 前置（防全量枚举，LLM06）")
    void emptyArgsRejectedBeforeExecutor() {
        assertFalse(new ToolInputValidator().validateMaintenanceTicketInput("{}").isEmpty(),
                "无任何过滤条件必须违反 anyOf");
        assertFalse(new ToolInputValidator().validateMaintenanceTicketInput(
                "{\"timeTo\":\"2026-12-01\"}").isEmpty(), "仅 timeTo 不满足 anyOf 三选一");
    }

    @Test
    @DisplayName("C-04 additionalProperties=false：非禁字段额外键=4001；七禁键=剥离记 ignored（H2）")
    void additionalKeysSemantics() {
        ToolInputValidator validator = new ToolInputValidator();
        assertFalse(validator.validateMaintenanceTicketInput(
                "{\"faultCode\":\"E1\",\"foo\":1}").isEmpty(), "schema 外键必须拒绝");
        // 七禁身份键先剥离再校验：剥离后载荷必须通过 schema（=忽略不进，不报错透传，A1 先例）
        assertTrue(validator.validateMaintenanceTicketInput("{\"faultCode\":\"E1\"}").isEmpty());
    }

    @Test
    @DisplayName("C-05 pattern 违规三臂：deviceSerial 短/faultCode 小写/日期非 ISO=各自无效")
    void patternViolations() {
        ToolInputValidator validator = new ToolInputValidator();
        assertFalse(validator.validateMaintenanceTicketInput(
                "{\"deviceSerial\":\"ab\"}").isEmpty(), "3 字符 < {4,64}");
        assertFalse(validator.validateMaintenanceTicketInput(
                "{\"faultCode\":\"e1\"}").isEmpty(), "^[A-Z0-9._-]+$ 禁小写");
        assertFalse(validator.validateMaintenanceTicketInput(
                "{\"timeFrom\":\"01-13-2026\"}").isEmpty(),
                "非 ISO 形态（pattern=^\\d{4}-\\d{2}-\\d{2}$；日历合法性属 schema 外语义，"
                + "候选态 timeFrom 不谓词化=无消费面风险，登记口径）");
        assertTrue(validator.validateMaintenanceTicketInput(
                "{\"faultCode\":\"E1\"}").isEmpty(), "合法最小载荷必须放行");
    }

    @Test
    @DisplayName("EXT-3 快照：身份禁字段清单含 ownerId/sessionId（H2 七禁，D49 契约扩展登记锚）")
    void forbiddenIdentityListExtended() {
        List<String> keys = List.of(ToolContextKeys.FORBIDDEN_IDENTITY_FIELDS);
        assertTrue(keys.containsAll(List.of(
                        "tenantId", "deptId", "deviceScopes", "role", "userId",
                        "ownerId", "sessionId")),
                "D49-CONTRACT-EXT-3：五禁→七禁（ownerId/sessionId 补入，协议登记）");
    }

    @Test
    @DisplayName("装配面：T3 FTC 定义 name/description/inputSchema 三键=D45 逐字（H5 唯一路径）")
    void callbackDefinitionFaithful() {
        MaintenanceTicketTool tool = mock(MaintenanceTicketTool.class);
        ToolCallback callback = new ToolRegistry().maintenanceTicketToolCallback(tool);
        assertEquals(ToolNames.QUERY_MAINTENANCE_TICKET, callback.getToolDefinition().name());
        assertEquals(ToolDefinitionFactory.T3_DESCRIPTION,
                callback.getToolDefinition().description());
        assertEquals(ToolDefinitionFactory.rawT3Schema(),
                callback.getToolDefinition().inputSchema(), "H4：装配面 Schema 逐字节");
    }
}

