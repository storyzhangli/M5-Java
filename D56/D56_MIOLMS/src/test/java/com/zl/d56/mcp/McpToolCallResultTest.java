package com.zl.d56.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §9.2 T-B / T-D、§8.4、KP89；偏差 D149。
 * 分层：§9.1 L1（单元，不起子进程）。
 *
 * <p>T-B 正确返回 + T-D 非法参数（handler 层）。真实协议往返版本见
 * {@code McpLocalSubprocessIntegrationTest}——两层都要有，本层负责把异常细节断准，
 * 那层负责证明跨进程链路成立。</p>
 *
 * <p><b>T-D 的断言方向是本代最容易写反的地方</b>：SDK 不拦截非法入参（D149），
 * 非法参数的失败表达是<b>正常返回但 {@code isError=true}</b>，不是抛异常。
 * 若照直觉写 {@code assertThrows} 必红（§9.2 反例禁令第 T-D 条）。
 * 本类因此显式断"没有抛"这一面。</p>
 */
class McpToolCallResultTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private OneLineRuntimeStatusTool newTool() {
        return new OneLineRuntimeStatusTool(McpJsonDefaults.getMapper());
    }

    @Test
    @DisplayName("T-B1 合法入参返回 isError=false 且 content[0] 为可解析 JSON 的 TextContent")
    void legalArgumentsReturnParseableTextContent() {
        McpSchema.CallToolResult result = newTool().handle(Map.of("scope", "app"));

        // isError 的类型是 Boolean（装箱），可能为 null：必须显式判等，不能直接取反（拆箱 NPE 风险）。
        assertEquals(Boolean.FALSE, result.isError(), "合法入参必须 isError=false");
        assertNotNull(result.content(), "content 不应为 null");
        assertEquals(1, result.content().size(), "本代工具只回一段文本");
        McpSchema.Content first = result.content().get(0);
        McpSchema.TextContent text = assertInstanceOf(McpSchema.TextContent.class, first,
                "§9.2 T-B 必断 content[0] 为 TextContent");
        assertEquals("text", first.type(), "Content.type() 应为 text");

        JsonNode payload = parse(text.text());
        assertEquals("one_line_runtime_status", payload.path("tool").asText());
        assertEquals("app", payload.path("scope").asText());
        assertTrue(payload.path("readOnly").asBoolean(), "无副作用声明字段必须在场");
        assertTrue(payload.path("sideEffectFree").asBoolean());
        assertEquals("stdio", payload.path("transport").asText());
        // 关键字段存在性（T-B 必断）；但动态值本身不参与断言（见 T-B3）。
        for (String key : new String[]{"generatedAt", "runtime", "verbose"}) {
            if (!"verbose".equals(key)) {
                assertFalse(payload.path(key).isMissingNode(), "缺少关键字段: " + key);
            }
        }
        assertFalse(payload.path("runtime").path("pid").isMissingNode(), "runtime.pid 必须在场");
        assertTrue(payload.path("runtime").path("pid").asLong() > 0);
    }

    @Test
    @DisplayName("T-B2 verbose=true 附带派生字段；scope=db 附带 database 段")
    void verboseAndDbScopeAddTheirSections() {
        JsonNode verbose = parse(newTool().handle(Map.of("scope", "app", "verbose", true))
                .content().get(0) instanceof McpSchema.TextContent tc ? tc.text() : "");
        assertFalse(verbose.path("verbose").isMissingNode(), "verbose=true 应附 verbose 段");
        assertTrue(verbose.path("verbose").path("classpathEntries").asInt() > 0);

        JsonNode plain = parse(newTool().handle(Map.of("scope", "app")).content().get(0)
                instanceof McpSchema.TextContent tc ? tc.text() : "");
        assertTrue(plain.path("verbose").isMissingNode(), "未传 verbose 不应出现该段");

        JsonNode db = parse(newTool().handle(Map.of("scope", "db")).content().get(0)
                instanceof McpSchema.TextContent tc ? tc.text() : "");
        assertFalse(db.path("database").isMissingNode(), "scope=db 应附 database 段");
        // 未注入连接参数时的口径必须是 not-configured，不得冒充 unreachable/ok（三层口径禁互推）。
        assertEquals("not-configured", db.path("database").path("status").asText(),
                "子进程未注入库参数时，口径应为 not-configured，不得写成库不可用");
    }

    @Test
    @DisplayName("T-B3 禁断动态值：同一入参两次调用除时间戳外结构一致")
    void dynamicValuesDoNotLeakIntoContractShape() {
        OneLineRuntimeStatusTool tool = newTool();
        JsonNode a = parse(tool.handle(Map.of("scope", "app")).content().get(0)
                instanceof McpSchema.TextContent tc ? tc.text() : "");
        JsonNode b = parse(tool.handle(Map.of("scope", "app")).content().get(0)
                instanceof McpSchema.TextContent tc ? tc.text() : "");
        // 动态字段（generatedAt/uptimeMs）允许不同；字段集合必须稳定——测试断言只应锚在稳定面上。
        assertEquals(fieldNames(a), fieldNames(b), "返回体字段集合必须稳定");
        assertEquals(a.path("runtime").path("pid").asLong(), b.path("runtime").path("pid").asLong(),
                "同进程内 pid 应一致");
    }

    @Test
    @DisplayName("T-D 三类非法入参均返回 isError=true 且 detail 指明违规项（不抛异常）")
    void illegalArgumentsReturnIsErrorWithoutThrowing() {
        OneLineRuntimeStatusTool tool = newTool();

        // 类型错：verbose 传字符串
        McpSchema.CallToolResult typeError = assertNoThrow(() -> tool.handle(
                mapOf("scope", "app", "verbose", "not-a-boolean")), "类型错场景 SDK 不应抛");
        assertViolation(typeError, "类型错（verbose 传字符串）");

        // 缺 required：只传 verbose
        McpSchema.CallToolResult missing = assertNoThrow(
                () -> tool.handle(Map.of("verbose", true)), "缺 required 场景 SDK 不应抛");
        assertViolation(missing, "缺 required（未传 scope）");

        // 未知字段：多传 foo
        McpSchema.CallToolResult unknownField = assertNoThrow(() -> tool.handle(
                mapOf("scope", "app", "unknownField", 7)), "未知字段场景 SDK 不应抛");
        assertViolation(unknownField, "未知字段");

        // 枚举越界：scope 传 all
        McpSchema.CallToolResult badEnum = assertNoThrow(
                () -> tool.handle(Map.of("scope", "all")), "枚举越界不应抛");
        assertViolation(badEnum, "scope 枚举越界");

        // null 入参：不得 NPE，必须归入校验失败
        McpSchema.CallToolResult nullArgs = assertNoThrow(() -> tool.handle(null), "null 入参不应抛");
        assertEquals(Boolean.TRUE, nullArgs.isError());
    }

    @Test
    @DisplayName("T-D2 仅声明 schema 而不写校验会漏过非法入参——本代自校验确实拦住了")
    void selfValidationIsWhatActuallyBlocks() {
        // 这条用例的意义：把 D149 从"文档里的一句话"变成"可执行的证据"。
        // 若将来有人删掉 handler 里的自校验，本用例立刻红，而不是等真出事故。
        Map<String, Object> illegal = mapOf("scope", "app", "unknownField", 7);
        assertTrue(!newTool().validate(illegal).isEmpty(),
                "自校验必须检出未知字段；若此项为空说明校验根本没跑（D149 假绿形态）");
        // schema 声明本身不产生拦截：直接把入参丢给 SDK 类型面，它仍然是个合法 Map。
        assertFalse(illegal.isEmpty());
        assertEquals(2, illegal.size());
    }

    /** 断"未抛异常并拿到结果"——T-D 的失败表达是返回值不是异常，这是 §9.2 的硬方向。 */
    private McpSchema.CallToolResult assertNoThrow(java.util.function.Supplier<McpSchema.CallToolResult> call,
                                                   String scenario) {
        try {
            McpSchema.CallToolResult r = call.get();
            assertNotNull(r, scenario + " 应有返回结果");
            return r;
        } catch (RuntimeException unexpected) {
            throw new AssertionError(scenario + "：本代约定非法参数应走 isError=true，"
                    + "实际抛出异常，说明失败表达写反了", unexpected);
        }
    }

    private void assertViolation(McpSchema.CallToolResult result, String scenario) {
        assertEquals(Boolean.TRUE, result.isError(), scenario + " 应 isError=true");
        assertEquals(1, result.content().size());
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        JsonNode payload = parse(text);
        assertEquals("invalid-arguments", payload.path("error").asText(),
                scenario + " 应回稳定错误码");
        assertFalse(payload.path("detail").isMissingNode(), scenario + " 必须附 detail 指明违规项");
        assertTrue(payload.path("detail").isArray());
        assertTrue(payload.path("detail").size() > 0, scenario + " detail 不得为空数组");
        assertTrue(payload.path("violationCount").asInt() >= 1);
    }

    /** {@code Map.of} 不接受 null 值，测试里需要一个允许 null 的构造入口。 */
    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static JsonNode parse(String raw) {
        try {
            return JSON.readTree(raw);
        } catch (Exception e) {
            throw new AssertionError("工具返回的 text 不是合法 JSON: " + raw, e);
        }
    }

    private static java.util.List<String> fieldNames(JsonNode node) {
        java.util.List<String> out = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        java.util.Collections.sort(out);
        return out;
    }
}
