// [D58-R01] 新增测试类（任务书 §9.2-6）。
package com.zl.d58.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：C4/D190 尺——SDK {@code Role} 枚举无 SYSTEM 的反射实证，与本代"单条 USER 消息"
 * 返回形态的一致性断言（"系统提示词"语义由契约件承担，不由字段承担——A-70）。
 * 判据来源：任务书 §9.2-6（3 例）。
 */
class McpPromptRoleTest {

    @Test
    @DisplayName("①Role 枚举值集恰={USER,ASSISTANT}（反射实测，D190 无 SYSTEM 坐实）")
    void roleEnumExactlyUserAssistant() {
        Set<String> roles = Arrays.stream(McpSchema.Role.values()).map(Enum::name)
                .collect(Collectors.toSet());
        assertEquals(Set.of("USER", "ASSISTANT"), roles,
                "值集若出现 SYSTEM（SDK 升级）本尺即炸——须重估 C4 映射并登记新 D 号");
    }

    @Test
    @DisplayName("②get 返回消息数=1 且 role=USER（A-70 已裁单条形态）")
    void singleUserMessage() {
        var result = ResourcePromptAssemblyFixture.promptProvider(
                        ResourcePromptAssemblyFixture.promptService(ResourcePromptAssemblyFixture.repoOf(
                                ResourcePromptAssemblyFixture.twoDeviceTemplates())))
                .get(new McpSchema.GetPromptRequest("device_customer_service", Map.of()));
        assertEquals(1, result.messages().size());
        assertEquals(McpSchema.Role.USER, result.messages().get(0).role());
    }

    @Test
    @DisplayName("③渲染文本在 content 的 TextContent.text()（非锚 Audio/Image 等其它 Content 型）")
    void textLandsInTextContent() {
        var result = ResourcePromptAssemblyFixture.promptProvider(
                        ResourcePromptAssemblyFixture.promptService(ResourcePromptAssemblyFixture.repoOf(
                                ResourcePromptAssemblyFixture.twoDeviceTemplates())))
                .get(new McpSchema.GetPromptRequest("device_customer_service",
                        Map.of("device_context", "CNC 主轴过热")));
        var msg = result.messages().get(0);
        assertInstanceOf(McpSchema.TextContent.class, msg.content());
        assertTrue(((McpSchema.TextContent) msg.content()).text().contains("CNC 主轴过热"));
    }
}
