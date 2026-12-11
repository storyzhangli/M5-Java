// [D58-R01] 新增测试类（任务书 §9.2-4）。
package com.zl.d58.mcp;

import com.zl.d58.prompt.model.TemplateStatus;
import com.zl.d58.prompt.model.TemplateVariable;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：H81 契约尺——两支 Prompt 定义与源模板逐字同源 + 陷阱二访问器反证。
 * 判据来源：任务书 §5.2 H81／§8.4 陷阱二（D189）／§9.2-4（6 例）。
 * 陷阱二反证逻辑：provider 使用 <b>4 参构造</b>（name,title,description,arguments）显式传
 * {@code title=null}——若 SDK 组件序与 javap 实测（F-23）不符，{@code description()} 将拿到
 * null 或错位值，本类断言即炸；"推断不进代码，反证只做在测试"（KP118）。
 */
class McpPromptContractTest {

    private static List<McpSchema.Prompt> defs() {
        var service = ResourcePromptAssemblyFixture.promptService(
                ResourcePromptAssemblyFixture.repoOf(ResourcePromptAssemblyFixture.twoDeviceTemplates()));
        return ResourcePromptAssemblyFixture.promptProvider(service).promptDefinitions();
    }

    private static McpSchema.Prompt byName(String n) {
        return defs().stream().filter(p -> n.equals(p.name())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("①两支 name 集恰=白名单（templateId 逐字，无第 3 支）")
    void namesExactlyWhitelist() {
        assertEquals(List.of("device_customer_service", "technical_engineer"),
                defs().stream().map(McpSchema.Prompt::name).toList(),
                "清单顺序=name 字典序（契约件注记）且集恰等于 H81 两支");
        assertEquals(2, McpLocalSpec.PROMPT_NAMES.size());
    }

    @Test
    @DisplayName("②description 与源模板逐字相等（H81 禁改写文案）")
    void descriptionsVerbatim() {
        assertEquals(ResourcePromptAssemblyFixture.DESC_TECH_ENGINEER,
                byName("technical_engineer").description());
        assertEquals(ResourcePromptAssemblyFixture.DESC_DEVICE_CUSTOMER_SERVICE,
                byName("device_customer_service").description());
    }

    @Test
    @DisplayName("③arguments 数量=1 且 name 与 TemplateVariable.name 同源")
    void argumentsSingleAndSameSource() {
        assertEquals(1, byName("technical_engineer").arguments().size());
        assertEquals("engineering_scope",
                byName("technical_engineer").arguments().get(0).name());
        assertEquals("device_context",
                byName("device_customer_service").arguments().get(0).name());
    }

    @Test
    @DisplayName("④arg.description/required 逐字段映射源声明（H81 映射纪律）")
    void argFieldsMappedFromTemplateVariable() {
        TemplateVariable v = ResourcePromptAssemblyFixture.twoDeviceTemplates().get(0).getVariables().get(0);
        McpSchema.PromptArgument a = byName("technical_engineer").arguments().get(0);
        assertEquals(v.description(), a.description());
        assertEquals(v.required(), a.required(),
                "required=false 必须原样透出（两支均带默认值，F-17 真值形态）");
    }

    @Test
    @DisplayName("⑤陷阱二反证：title()==null 且 description()==源值（4 参错位即炸）")
    void pitfallTwoAccessorCounterProof() {
        for (McpSchema.Prompt p : defs()) {
            assertNull(p.title(), "本代无 title——若非 null 说明组件序推断错误（D189 陷阱二）");
            assertEquals(ResourcePromptAssemblyFixture.DESC_TECH_ENGINEER.equals(p.description())
                            || ResourcePromptAssemblyFixture.DESC_DEVICE_CUSTOMER_SERVICE.equals(p.description()),
                    true, "description 必须落位真值（错位到 title 槽则本断言炸）");
        }
        McpSchema.PromptArgument a = byName("technical_engineer").arguments().get(0);
        assertNull(a.title(), "PromptArgument 同尺（4 参 name,title,description,required）");
    }

    @Test
    @DisplayName("⑥DISABLED 漂移：清单跳过该支并保另一支（R-8 落码形态，定义侧）")
    void disabledTemplateSkippedInDefinitions() {
        var repo = ResourcePromptAssemblyFixture.repoOf(
                ResourcePromptAssemblyFixture.twoDeviceTemplates());
        repo.mutate("technical_engineer", TemplateStatus.DISABLED, false);
        var defs = ResourcePromptAssemblyFixture
                .promptProvider(ResourcePromptAssemblyFixture.promptService(repo))
                .promptDefinitions();
        assertEquals(1, defs.size(), "DISABLED 模板不得出现在清单（表里有≠该暴露）");
        assertEquals("device_customer_service", defs.get(0).name());
    }
}
