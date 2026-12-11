// [D58-R01] 新增测试类（任务书 §9.2-5）。
package com.zl.d58.mcp;

import com.zl.d58.prompt.model.TemplateVariable;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：渲染语义尺（R-9）——get 通道对既有 render 五规则（§1.12，:165/:171/:181/:183/:193）
 * 的<b>原样透出</b>：MCP 侧零重写、零包装（既有异常消息是被测对象的一部分）。
 * 判据来源：任务书 §9.2-5（7 例）／§7.3。
 */
class McpPromptRenderTest {

    private static ResourcePromptAssemblyFixture.FakeRepo enabledRepo() {
        return ResourcePromptAssemblyFixture.repoOf(
                ResourcePromptAssemblyFixture.twoDeviceTemplates());
    }

    private static EquipmentPromptProvider provider(ResourcePromptAssemblyFixture.FakeRepo repo) {
        return ResourcePromptAssemblyFixture.promptProvider(
                ResourcePromptAssemblyFixture.promptService(repo));
    }

    @Test
    @DisplayName("①inputs=null 不抛（render :165 空表回落），渲染成功含默认值")
    void nullInputsFallsBackToDefaults() {
        var result = provider(enabledRepo())
                .get(new McpSchema.GetPromptRequest("technical_engineer", null));
        String text = ((McpSchema.TextContent) result.messages().get(0).content()).text();
        assertTrue(text.contains("通用设备故障排查"), "缺省回落 defaultValue（:183）" + text);
    }

    @Test
    @DisplayName("②未声明变量 → 既有消息前缀原样透出（:171，禁自造文案）")
    void undeclaredVariableKeepsServiceMessage() {
        var e = assertThrows(IllegalArgumentException.class, () -> provider(enabledRepo())
                .get(new McpSchema.GetPromptRequest("technical_engineer",
                        Map.of("bogus_key", "v1"))));
        assertTrue(e.getMessage().startsWith("传入了模板未声明的变量:"),
                "既有消息前缀必须原样: " + e.getMessage());
    }

    @Test
    @DisplayName("③缺必填（合成夹具改 required=true）→ 既有 :181 消息透出")
    void missingRequiredKeepsServiceMessage() {
        var repo = enabledRepo();
        repo.findAnyById("technical_engineer").ifPresent(t ->
                t.setVariables(new java.util.ArrayList<>(List.of(new TemplateVariable(
                        "engineering_scope", true, "必填化合成变量", null)))));
        var e = assertThrows(IllegalArgumentException.class, () -> provider(repo)
                .get(new McpSchema.GetPromptRequest("technical_engineer", Map.of())));
        assertTrue(e.getMessage().startsWith("缺少必填模板变量:"),
                "既有消息前缀必须原样: " + e.getMessage());
    }

    @Test
    @DisplayName("④注入值出现在渲染文本（正向端到端单元层）")
    void injectedValueAppearsInRenderedText() {
        var result = provider(enabledRepo()).get(new McpSchema.GetPromptRequest(
                "technical_engineer", Map.of("engineering_scope", "主轴冷却泵异常")));
        String text = ((McpSchema.TextContent) result.messages().get(0).content()).text();
        assertTrue(text.contains("主轴冷却泵异常"));
        assertEquals(ResourcePromptAssemblyFixture.DESC_TECH_ENGINEER, result.description(),
                "GetPromptResult.description=模板原文（同源禁另写）");
    }

    @Test
    @DisplayName("⑤变量错误消息不回显其它输入全文（:193 纪律经 MCP 通道保持）")
    void errorDoesNotEchoOtherInputValues() {
        var secret = "SECRET-VALUE-不允许出现在错误消息里-" + "x".repeat(100);
        var e = assertThrows(IllegalArgumentException.class, () -> provider(enabledRepo())
                .get(new McpSchema.GetPromptRequest("technical_engineer",
                        Map.of("bogus_key", secret, "engineering_scope", secret))));
        assertFalse(e.getMessage().contains(secret),
                "错误消息只带键名不带值全文: " + e.getMessage());
    }

    @Test
    @DisplayName("⑥get 未知 name → McpError 固定串（-32602 单元尺；线路归属 t14 冻结）")
    void unknownPromptNameFixedError() {
        var e = assertThrows(McpError.class, () -> provider(enabledRepo())
                .get(new McpSchema.GetPromptRequest("customer_service", Map.of())));
        assertEquals(McpLocalSpec.PROMPT_NOT_FOUND_MESSAGE, e.getMessage());
        assertFalse(e.getMessage().contains("customer_service"), "禁回显输入 name");
        assertEquals(-32602, e.getJsonRpcError().code(),
                "SDK 无 PROMPT_NOT_FOUND 常量（D188），本代实现取 INVALID_PARAMS——线路码以 t14 实测为准");
    }

    @Test
    @DisplayName("⑦DISABLED 模板 get 走既有停用异常（:181 链上三重过滤，原样透出）")
    void disabledTemplateGetRejected() {
        var repo = enabledRepo();
        repo.mutate("device_customer_service",
                com.zl.d58.prompt.model.TemplateStatus.DISABLED, false);
        // DISABLED 不在 definitions（清单侧）；get 侧三重过滤由 resolveEnabledRoleTemplate 承担——
        // 既有消息"场景…未启用/不存在"前缀在册（:141 链），MCP 零包装。
        var e = assertThrows(IllegalArgumentException.class, () -> provider(repo)
                .get(new McpSchema.GetPromptRequest("device_customer_service", Map.of())));
        assertTrue(e.getMessage().contains("device_customer_service")
                        || e.getMessage().contains("场景"),
                "既有停用/不存在消息原样透出: " + e.getMessage());
    }
}
