// [D58-R01] 新增测试类（任务书 §9.2-8）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：装配与能力声明尺（§5.5/§7.2）——三条缺件/静默组合拒启规则逐条一臂 +
 * 关闭态装配恒等（单元层；能力帧级恒等由 t15 承担）。
 * 判据来源：任务书 §7.2 拒启规则 1-3／§9.2-8（7 例）／D183 装配外移先例。
 */
class McpExposureCapabilityTest {

    private static final int MAX = 6000;

    private record Pipe4(PipedInputStream serverIn, PipedOutputStream clientOut,
                         PipedInputStream clientIn, PipedOutputStream serverOut) {
        static Pipe4 create() throws Exception {
            var si = new PipedInputStream(4096);
            var co = new PipedOutputStream(si);
            var ci = new PipedInputStream(4096);
            var so = new PipedOutputStream(ci);
            return new Pipe4(si, co, ci, so);
        }
    }

    @Test
    @DisplayName("①拒启规则1：resource.enabled=true 缺 FaultManualResourceProvider")
    void resourceEnabledMissingProvider() throws Exception {
        var p = Pipe4.create();
        var e = assertThrows(IllegalStateException.class, () -> McpLocalServer.start(
                ResourcePromptAssemblyFixture.rptOn(MAX), p.serverIn(), p.serverOut(), null, null,
                ResourcePromptAssemblyFixture.promptProvider(ResourcePromptAssemblyFixture.promptService(
                        ResourcePromptAssemblyFixture.repoOf(
                                ResourcePromptAssemblyFixture.twoDeviceTemplates())))));
        assertTrue(e.getMessage().contains("FaultManualResourceProvider"), e.getMessage());
    }

    @Test
    @DisplayName("②拒启规则2：prompt.enabled=true 缺 EquipmentPromptProvider")
    void promptEnabledMissingProvider() throws Exception {
        var p = Pipe4.create();
        var e = assertThrows(IllegalStateException.class, () -> McpLocalServer.start(
                ResourcePromptAssemblyFixture.rptOn(MAX), p.serverIn(), p.serverOut(), null,
                ResourcePromptAssemblyFixture.resourceProvider(MAX), null));
        assertTrue(e.getMessage().contains("EquipmentPromptProvider"), e.getMessage());
    }

    @Test
    @DisplayName("③拒启规则3：子开关开而总开关关（静默组合禁止，§7.2-3）")
    void subSwitchWithoutMaster() throws Exception {
        var p = Pipe4.create();
        var props = ResourcePromptAssemblyFixture.props(false, true, MAX, false);
        var e = assertThrows(IllegalStateException.class, () -> McpLocalServer.start(
                props, p.serverIn(), p.serverOut(), null,
                ResourcePromptAssemblyFixture.resourceProvider(MAX), null));
        assertTrue(e.getMessage().contains("总开关"), e.getMessage());
    }

    @Test
    @DisplayName("④关闭态装配成功且工具数=1（与 D57 装配形态恒等——四参委托等价六参 null,null）")
    void allDisabledKeepsD57Shape() throws Exception {
        var p = Pipe4.create();
        var props = ResourcePromptAssemblyFixture.props(true, false, MAX, false);
        var s1 = McpLocalServer.start(props, p.serverIn(), p.serverOut());
        try {
            assertEquals(1, s1.listTools().size(), "关态只暴露 one_line_runtime_status");
        } finally {
            s1.close();
        }
        var q = Pipe4.create();
        var s2 = McpLocalServer.start(props, q.serverIn(), q.serverOut(), null, null, null);
        try {
            assertEquals(1, s2.listTools().size());
        } finally {
            s2.close();
        }
    }

    @Test
    @DisplayName("⑤全开全件装配成功（六参正路径；能力/清单帧级验证在 t9/t13）")
    void allEnabledWithPartsAssembles() throws Exception {
        var p = Pipe4.create();
        var server = McpLocalServer.start(ResourcePromptAssemblyFixture.rptOn(MAX),
                p.serverIn(), p.serverOut(), null,
                ResourcePromptAssemblyFixture.resourceProvider(MAX),
                ResourcePromptAssemblyFixture.promptProvider(ResourcePromptAssemblyFixture.promptService(
                        ResourcePromptAssemblyFixture.repoOf(
                                ResourcePromptAssemblyFixture.twoDeviceTemplates()))));
        try {
            assertEquals(1, server.listTools().size(), "本例 device-tool 关，工具面不受资源开关影响");
        } finally {
            server.close();
        }
    }

    @Test
    @DisplayName("⑥validate 值域：maxChars 上下界外均 ISE（[1024,65536] 闭区间）")
    void maxCharsBounds() {
        var lo = ResourcePromptAssemblyFixture.props(true, true, 1023, false);
        assertTrue(assertThrows(IllegalStateException.class, lo::validate)
                .getMessage().contains("max-chars"));
        var hi = ResourcePromptAssemblyFixture.props(true, true, 65537, false);
        assertThrows(IllegalStateException.class, hi::validate);
        var edgeLo = ResourcePromptAssemblyFixture.props(true, true, 1024, false);
        edgeLo.validate();
        var edgeHi = ResourcePromptAssemblyFixture.props(true, true, 65536, false);
        edgeHi.validate();
    }

    @Test
    @DisplayName("⑦值域校验不看 enabled——'配置写错'与'功能没开'分离（transport 纪律同构）")
    void boundsIndependentOfEnabled() {
        var props = ResourcePromptAssemblyFixture.props(true, false, 999, false);
        assertThrows(IllegalStateException.class, props::validate,
                "resource 关闭态仍拒越界值（§6.2-4 落点=validate 统一兜底，登记 D201）");
    }
}
