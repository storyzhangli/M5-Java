// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.tool.ToolInputValidator;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L1 契约断言（协议可见面逐字对照 §4.1 冻结表）。
 * 判据来源：任务书 DoD-1/DoD-4、§4.1 名称与描述冻结、KP98/KP99/KP102。
 *
 * <p>本类断言的每一项都是<b>协议对端可观测</b>的字段：名称拼写、description 逐字、
 * schema 三约束、七禁字段零出现。"描述差不多就行"不可接受（§4.1：既有 description
 * 含 H2 段身份禁带声明，另写短话=丢约束）。</p>
 */
class DeviceToolContractTest {

    private DeviceStatusMcpTool tool() {
        AccessPropertiesHolder holder = new AccessPropertiesHolder();
        return new DeviceStatusMcpTool(McpJsonDefaults.getMapper(),
                DeviceToolAssemblyFixture.service(holder.access, holder.history),
                DeviceToolAssemblyFixture.binding(DeviceToolAssemblyFixture.user(), holder.access,
                        "s-fixture-1", DeviceToolAssemblyFixture.POSITIVE_MESSAGE));
    }

    /** 小工具类：一次构造同时给出 access 与 history（避免夹具内重复 mock 配置漂移）。 */
    private static final class AccessPropertiesHolder {
        final com.zl.d58.access.AccessProperties access = DeviceToolAssemblyFixture.access(true);
        final com.zl.d58.history.ChatHistoryService history =
                DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
    }

    @Test
    @DisplayName("①名称逐字：与 ToolNames.GET_DEVICE_STATUS 同一常量（禁 MCP 侧重打字面）")
    void toolNameIsTheSingleSharedConstant() {
        McpSchema.Tool def = tool().toolDefinition();
        assertEquals(com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS, def.name());
        assertEquals("get_device_status", def.name());
    }

    @Test
    @DisplayName("①description 逐字等于 schema 文件内字段（§4.1 冻结，含 H2 身份禁带声明）")
    void descriptionIsVerbatimFromSchemaFile() throws Exception {
        String fromTool = tool().toolDefinition().description();
        String schemaText = tool().schemaJson();
        String fromFile = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(schemaText).path("description").asText();
        assertEquals(fromFile, fromTool);
        assertTrue(fromTool.contains("本 Schema 禁出现 tenantId/deptId/deviceScopes/role/userId 字段"),
                "description 必须携带 H2 段身份禁带声明（丢失=契约被截短）");
    }

    @Test
    @DisplayName("①schema 三约束原样：required 1 元素 / pattern 逐字 / additionalProperties=false")
    void schemaCarriesTheThreeFrozenConstraints() {
        McpSchema.JsonSchema input = tool().toolDefinition().inputSchema();
        assertEquals("object", input.type());
        assertEquals(List.of("deviceSerial"), input.required());
        assertEquals(Boolean.FALSE, input.additionalProperties());
        Object serialProp = input.properties().get("deviceSerial");
        assertTrue(serialProp instanceof java.util.Map, "deviceSerial 属性缺失");
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> serial = (java.util.Map<String, Object>) serialProp;
        assertEquals("string", serial.get("type"));
        assertEquals("^[A-Za-z0-9._-]{4,64}$", String.valueOf(serial.get("pattern")));
    }

    @Test
    @DisplayName("G-1：schema 结构面七禁字段零出现（键名/required 元素为尺；description 的 H2 声明文本豁免——S121 尺修正）")
    void schemaStructureNeverCarriesIdentityFieldNames() throws Exception {
        com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(tool().schemaJson());
        java.util.Set<String> keys = new java.util.TreeSet<>();
        collectKeys(root, keys);
        for (String forbidden : List.of("tenantId", "deptId", "deviceScopes", "role",
                "userId", "ownerId", "sessionId")) {
            assertFalse(keys.contains(forbidden),
                    "身份字段作为 schema 键出现（§4.5 边界违例）: " + forbidden);
            for (com.fasterxml.jackson.databind.JsonNode req : root.findValues("required")) {
                for (com.fasterxml.jackson.databind.JsonNode el : req) {
                    assertFalse(forbidden.equals(el.asText()),
                            "身份字段进入 required 清单: " + forbidden);
                }
            }
        }
    }

    private static void collectKeys(com.fasterxml.jackson.databind.JsonNode node,
                                    java.util.Set<String> sink) {
        if (node.isObject()) {
            node.fieldNames().forEachRemaining(f -> {
                sink.add(f);
                collectKeys(node.get(f), sink);
            });
        } else if (node.isArray()) {
            node.forEach(child -> collectKeys(child, sink));
        }
    }

    @Test
    @DisplayName("draft 元自洽：经既有校验器装载，正向零错误、缺字段/短值/类型错均有错误")
    void schemaIsSelfConsistentUnderDraft202012Pipeline() {
        ToolInputValidator validator = new ToolInputValidator();
        assertTrue(validator.validate(com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"DEV-A1\"}").isEmpty(), "正向夹具必须被接受");
        assertFalse(validator.validate(com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS, "{}").isEmpty(),
                "缺必填必须被拒绝");
        assertFalse(validator.validate(com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"x\"}").isEmpty(), "违反 pattern 必须被拒绝");
        assertFalse(validator.validate(com.zl.d58.tool.ToolNames.GET_DEVICE_STATUS,
                "{\"deviceSerial\":\"DEV-A1\",\"foo\":1}").isEmpty(),
                "additionalProperties=false 必须拒绝未知字段");
    }

    @Test
    @DisplayName("构造 fail-fast：治理面实例为 null 即拒绝装配（禁静默降级直连形态）")
    void nullGovernanceRefusesConstruction() {
        assertThrows(IllegalStateException.class, () -> new DeviceStatusMcpTool(
                McpJsonDefaults.getMapper(), null, null));
    }
}
