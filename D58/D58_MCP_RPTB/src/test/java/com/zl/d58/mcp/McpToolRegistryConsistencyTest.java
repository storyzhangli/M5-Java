// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L1 注册表一致性（DoD-10 的运行时判据 + §7.2 约束① fail-fast 三臂）。
 * 判据来源：任务书 DoD-2/DoD-10、KP106/KP109、§3.4 工具数口径。
 *
 * <p>工具数唯一尺={@code McpSyncServer#listTools()}（运行时真值），不用源码 grep
 * 或 spec 组装数替代（KP109）；装配链在 {@code McpLocalServer#start} 一处收口
 * （§8.1），本类同时钉住两个 fail-fast 入口守卫。</p>
 */
class McpToolRegistryConsistencyTest {

    private static InputStream in() {
        return new ByteArrayInputStream(new byte[0]);
    }

    private static ByteArrayOutputStream out() {
        return new ByteArrayOutputStream();
    }

    private static Set<String> toolNames(McpLocalServer server) {
        return server.listTools().stream()
                .map(McpSchema.Tool::name)
                .collect(Collectors.toSet());
    }

    @Test
    @DisplayName("默认关态：tools 恰 1 件且为 one_line_runtime_status（KP106 行为恒等，禁顺手多注册）")
    void defaultDisabledKeepsSingleTool() {
        McpLocalProperties props = new McpLocalProperties();
        assertFalse(props.getDeviceTool().isEnabled(), "device-tool.enabled 默认必须为 false（§7.2 约束①）");
        try (McpLocalServer server = McpLocalServer.start(props, in(), out())) {
            assertEquals(1, server.listTools().size(),
                    "本代不暴露业务工具时 tools 必须恰 1 件（D56 基线行为恒等）");
            assertEquals(Set.of("one_line_runtime_status"), toolNames(server));
        }
    }

    @Test
    @DisplayName("开启态：tools 恰 2 件且含 get_device_status（逐字名单，DoD-10）")
    void enabledRegistersExactlyTwoTools() {
        McpLocalProperties props = new McpLocalProperties();
        props.getDeviceTool().setEnabled(true);
        var access = DeviceToolAssemblyFixture.access(true);
        DeviceStatusMcpTool deviceTool = DeviceToolAssemblyFixture.assembledTool(access,
                DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE),
                DeviceToolAssemblyFixture.user(), "s-fixture-1",
                DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
        try (McpLocalServer server = McpLocalServer.start(props, in(), out(), deviceTool)) {
            List<McpSchema.Tool> tools = server.listTools();
            assertEquals(2, tools.size(), "开启态 tools 必须恰 2 件（多注册即 KP106 违例）");
            assertEquals(Set.of("one_line_runtime_status", "get_device_status"), toolNames(server));
        }
    }

    @Test
    @DisplayName("fail-fast ①：开关开而无委派件实例 → 拒装配（禁'配了却没暴露'静默形态）")
    void enabledWithoutServiceRefusesAssembly() {
        McpLocalProperties props = new McpLocalProperties();
        props.getDeviceTool().setEnabled(true);
        assertThrows(IllegalStateException.class,
                () -> McpLocalServer.start(props, in(), out(), (DeviceStatusMcpTool) null),
                "enabled=true 且无委派件必须拒启");
    }

    @Test
    @DisplayName("fail-fast ②：三参入口（子进程/演示链路）遇开关开同样拒启")
    void legacyThreeArgEntryRefusesWhenDeviceEnabled() {
        McpLocalProperties props = new McpLocalProperties();
        props.getDeviceTool().setEnabled(true);
        assertThrows(IllegalStateException.class,
                () -> McpLocalServer.start(props, in(), out()),
                "三参入口没有治理面来源，开启态必须拒启而非静默单工具");
    }

    @Test
    @DisplayName("transport 白名单守卫不被 D58 接线破坏：非 stdio 仍 fail-fast（D56 既有语义）")
    void transportWhitelistStillFailsFast() {
        McpLocalProperties props = new McpLocalProperties();
        props.setTransport("sse");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> McpLocalServer.start(props, in(), out()));
        assertTrue(error.getMessage().contains("stdio"));
        assertTrue(error.getMessage().contains("本代仅支持"));
    }

    @Test
    @DisplayName("开启态下第一件工具的规格不变（接线不得扰动 D56 既有工具面）")
    void existingToolSpecUnchangedWhenDeviceRegistered() {
        McpLocalProperties props = new McpLocalProperties();
        props.getDeviceTool().setEnabled(true);
        var access = DeviceToolAssemblyFixture.access(true);
        DeviceStatusMcpTool deviceTool = DeviceToolAssemblyFixture.assembledTool(access,
                DeviceToolAssemblyFixture.history(""), null, null, null);
        try (McpLocalServer server = McpLocalServer.start(props, in(), out(), deviceTool)) {
            McpSchema.Tool oneLine = server.listTools().stream()
                    .filter(t -> "one_line_runtime_status".equals(t.name()))
                    .findFirst().orElseThrow();
            assertEquals(McpLocalSpec.TOOL_NAME, oneLine.name());
            assertEquals(McpLocalSpec.TOOL_DESCRIPTION, oneLine.description());
            assertEquals(List.of("scope"), oneLine.inputSchema().required(),
                    "既有工具的 inputSchema 面被 D58 接线扰动");
        }
    }
}
