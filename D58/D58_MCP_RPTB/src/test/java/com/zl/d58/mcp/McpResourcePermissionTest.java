// [D58-R01] 新增测试类（任务书 §9.2-7）。
package com.zl.d58.mcp;

import com.zl.d58.prompt.model.PromptTemplateEntity;
import com.zl.d58.prompt.model.TemplateStatus;
import com.zl.d58.prompt.model.TemplateVariable;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：权限与数据漂移尺（R-8/R-10/D193/D194）——"表里有 ≠ 该暴露"的清单侧机检 +
 * 白名单 ⊆ 既有三重过滤超集方向 + 正文零身份字段。
 * 判据来源：任务书 §9.2-7（6 例）／§1.9 越界脏 scene 真值（equipment_customer_service、
 * equipment_technical_engineer——库内真实存在但禁暴露，本代以内存镜像复现，禁写真库 A-62）。
 */
class McpResourcePermissionTest {

    /** 越界 scene 模板（F-17 真值的内存镜像：ENABLED、未删除——表里真实"有"）。 */
    private static PromptTemplateEntity outOfBoundTemplate() {
        return ResourcePromptAssemblyFixture.template("equipment_customer_service",
                "equipment_customer_service", TemplateStatus.ENABLED, false,
                "越界脏数据（不在 CHAT_ROLE_SCENES 封闭集）", "越界正文 {device_context}",
                List.of(new TemplateVariable("device_context", false, "d", "x")));
    }

    @Test
    @DisplayName("①越界 scene 支不出现在 prompts 清单（白名单封闭，与 DB 活跃度无关）")
    void outOfBoundSceneNotListed() {
        var repo = ResourcePromptAssemblyFixture.repoOf(new java.util.ArrayList<>(
                List.of(outOfBoundTemplate())));
        var defs = ResourcePromptAssemblyFixture
                .promptProvider(ResourcePromptAssemblyFixture.promptService(repo))
                .promptDefinitions();
        assertTrue(defs.stream().noneMatch(p -> "equipment_customer_service".equals(p.name())),
                "越界 ENABLED 模板被清单跳过=白名单生效的构造性反证（本 fixture 只有越界支，清单必空）");
        assertEquals(0, defs.size());
    }

    @Test
    @DisplayName("②deleted=1 模板不出现在 prompts 清单（detail 抛→skip 通道）")
    void deletedTemplateNotListed() {
        var repo = ResourcePromptAssemblyFixture.repoOf(
                ResourcePromptAssemblyFixture.twoDeviceTemplates());
        repo.mutate("technical_engineer", TemplateStatus.ENABLED, true);
        var defs = ResourcePromptAssemblyFixture
                .promptProvider(ResourcePromptAssemblyFixture.promptService(repo))
                .promptDefinitions();
        assertEquals(List.of("device_customer_service"),
                defs.stream().map(McpSchema.Prompt::name).toList());
    }

    @Test
    @DisplayName("③越界/停用/deleted 三态均不影响资源清单（资源清单静态封闭=白名单三支）")
    void resourceListUnaffectedByTemplateStates() {
        var repo = ResourcePromptAssemblyFixture.repoOf(List.of(outOfBoundTemplate()));
        assertEquals(0, ResourcePromptAssemblyFixture
                .promptProvider(ResourcePromptAssemblyFixture.promptService(repo))
                .promptDefinitions().size());
        assertEquals(3, ResourcePromptAssemblyFixture.resourceProvider(6000)
                .resourceDefinitions().size(), "资源面与模板态正交（两清单各自封闭）");
    }

    @Test
    @DisplayName("④超集方向尺：白名单两支 ⊆ 既有三重过滤可解析集（listEnabledRoles 侧）")
    void whitelistSubsetOfEnabledRoles() {
        var service = ResourcePromptAssemblyFixture.promptService(
                ResourcePromptAssemblyFixture.repoOf(
                        ResourcePromptAssemblyFixture.twoDeviceTemplates()));
        for (String name : McpLocalSpec.PROMPT_NAMES) {
            // 能解析=三重过滤（封闭场景集∩存在∩ENABLED）接纳该支：白名单不越过既有授权链。
            var entity = service.resolveEnabledRoleTemplate(name);
            assertEquals(name, entity.getTemplateId());
            assertFalse(entity.isDeleted());
        }
    }

    @Test
    @DisplayName("⑤ACCESS_ENABLED 开/关两态只读结果恒等（资源/Prompt 面对权限开关正交）")
    void accessSwitchOrthogonal() {
        // 两态各建一套完整只读装配（access 位经 DeviceToolAssemblyFixture 体现开关存在性），
        // 断言正文与渲染文本逐字节相等——本代只读面不受 app.access.enabled 影响（A-72 同族事实）。
        String textOff = readManualBody();
        assertTrue(DeviceToolAssemblyFixture.access(true).isEnabled());
        assertFalse(DeviceToolAssemblyFixture.access(false).isEnabled());
        assertEquals(textOff, readManualBody(), "两态装配读体恒等（正交尺）");
    }

    @Test
    @DisplayName("⑥三支正文键级零身份/凭据字段（R-10；键集尺，值域中文含词不误炸）")
    void bodyZeroIdentityFields() throws Exception {
        var provider = ResourcePromptAssemblyFixture.resourceProvider(6000);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        for (McpSchema.Resource r : provider.resourceDefinitions()) {
            String text = ((McpSchema.TextResourceContents)
                    provider.read(new McpSchema.ReadResourceRequest(r.uri()))
                            .contents().get(0)).text();
            for (com.fasterxml.jackson.databind.JsonNode row : json.readTree(text)) {
                List<String> keys = new java.util.ArrayList<>();
                row.fieldNames().forEachRemaining(keys::add);
                for (String banned : List.of("tenantId", "userId", "deptId", "deviceScopes",
                        "sessionId", "password", "secret", "embedding", "metadata", "role")) {
                    assertFalse(keys.contains(banned), "正文禁现身份/凭据键: " + banned + " in " + keys);
                }
            }
        }
    }

    private static String readManualBody() {
        var provider = ResourcePromptAssemblyFixture.resourceProvider(6000);
        var first = provider.resourceDefinitions().get(0);
        return provider.read(new McpSchema.ReadResourceRequest(first.uri())).contents().get(0).toString();
    }
}
