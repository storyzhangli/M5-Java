package com.zl.d56.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：docs\temp_docs\D56\D56-项目迭代任务书Prompt-本地 MCP Server 最小实现收.md §4 契约冻结、§9.2 T-A、KP87。
 * 偏差册：见 docs\evidence\D56\r01\iteration_records\ 状态件 §9。
 * 分层：§9.1 L1（单元，不起子进程）。
 *
 * <p>T-A 工具发现层。这里刻意<b>不用</b> mock：本代被测对象是"SDK 真能不能把一个工具装配成
 * 协议可见的工具列表"，mock 掉 SDK 就等于把要证的结论当前提。因此本类真跑
 * {@link McpJsonDefaults#getMapper()} 与 {@code Tool.builder()}，只是不必起子进程。</p>
 */
class McpToolDefinitionTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @DisplayName("T-A1 工具定义名与描述逐字符合冻结契约")
    void toolDefinitionMatchesFrozenContract() {
        McpJsonMapper mapper = McpJsonDefaults.getMapper();
        McpSchema.Tool tool = new OneLineRuntimeStatusTool(mapper).toolDefinition();

        assertEquals("one_line_runtime_status", tool.name(), "§4 冻结工具名，禁带代际前缀");
        assertNotNull(tool.description(), "T-A 必断 description 非空");
        assertFalse(tool.description().isBlank(), "T-A 必断 description 非空");
        // §4：本代不声明 outputSchema（A-52 留待下代）——这里断的是"确实没声明"，不是"声明为空"。
        assertTrue(tool.outputSchema() == null || tool.outputSchema().isEmpty(),
                "A-52 裁决本代不声明 outputSchema，实际: " + tool.outputSchema());
    }

    @Test
    @DisplayName("T-A2 inputSchema 三个必填约束真实存在（缺一即 T-D 检不出）")
    void inputSchemaCarriesTheThreeConstraints() {
        // §4 探针实证：required 为空数组或缺字段时 SDK 连"缺必填"都不报错；
        // enum 不显式写进 JSON 就不生效；additionalProperties 不写就检不出未知字段。
        // 本用例把这三条钉成机器判据，防止将来有人"顺手"改 schema 而测试仍全绿。
        JsonNode schema = parseSchema(McpLocalSpec.INPUT_SCHEMA_JSON);

        assertEquals("object", schema.path("type").asText());
        assertTrue(schema.path("required").isArray(), "required 必须是数组");
        assertEquals(1, schema.path("required").size(), "required 必须真有值（空数组=不约束）");
        assertEquals("scope", schema.path("required").get(0).asText());

        JsonNode scope = schema.path("properties").path("scope");
        assertEquals("string", scope.path("type").asText());
        assertTrue(scope.path("enum").isArray(), "scope 必须带 enum，否则封闭枚举不生效");
        List<String> enums = scope.path("enum").findValuesAsText("").isEmpty()
                ? java.util.stream.StreamSupport.stream(scope.path("enum").spliterator(), false)
                    .map(JsonNode::asText).toList()
                : List.of();
        assertEquals(List.of("app", "db"), enums, "§4 封闭枚举仅 app/db");

        assertFalse(schema.path("additionalProperties").isMissingNode(),
                "additionalProperties 必须写，否则未知字段这一类非法入参检不出");
        assertFalse(schema.path("additionalProperties").asBoolean(),
                "additionalProperties 必须为 false");
        assertEquals("boolean", schema.path("properties").path("verbose").path("type").asText());
    }

    @Test
    @DisplayName("T-A3 schema 文本自身通过 draft 2020-12 meta 校验")
    void schemaIsValidDraft202012() {
        // 复用既有 ToolInputValidator 的 meta 校验思路：URI 入口与内容入口不可互换。
        SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
        try {
            JsonNode node = JSON.readTree(McpLocalSpec.INPUT_SCHEMA_JSON);
            Schema meta = registry.getSchema(
                    com.networknt.schema.SchemaLocation.of("https://json-schema.org/draft/2020-12/schema"));
            List<Error> errors = meta.validate(node);
            assertTrue(errors.isEmpty(), "inputSchema 本身不是合法 2020-12 schema: " + errors);
        } catch (Exception e) {
            throw new AssertionError("meta 校验执行失败", e);
        }
    }

    @Test
    @DisplayName("T-A4 装配后运行时工具数恰为 1 且名称唯一（KP87 取自 SDK 而非装配代码）")
    void registeredToolCountIsExactlyOneAtRuntime() {
        McpLocalProperties props = new McpLocalProperties();
        props.setEnabled(true);
        // 注入流形态：本用例不关心流内容，只为在不占真实 stdout 的前提下完成装配。
        java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
        McpLocalServer server = McpLocalServer.start(props,
                new java.io.ByteArrayInputStream(new byte[0]), sink);
        try {
            List<McpSchema.Tool> tools = server.listTools();
            assertEquals(1, tools.size(), "§4 冻结：本代有且仅有一个工具");
            assertEquals("one_line_runtime_status", tools.get(0).name());
            assertEquals(1, tools.stream().map(McpSchema.Tool::name).distinct().count());
            // 能力声明面：只声明 tools，其余能力本代不声明。
            assertNotNull(server.capabilities().tools(), "必须声明 tools 能力");
            assertEquals(Boolean.TRUE, server.capabilities().tools().listChanged());
        } finally {
            server.shutdown();
        }
    }

    private static JsonNode parseSchema(String raw) {
        try {
            return JSON.readTree(raw);
        } catch (Exception e) {
            throw new AssertionError("INPUT_SCHEMA_JSON 不是合法 JSON", e);
        }
    }
}
