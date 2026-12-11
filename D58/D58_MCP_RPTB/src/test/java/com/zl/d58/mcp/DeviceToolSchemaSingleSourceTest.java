// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.tool.ToolDefinitionFactory;
import io.modelcontextprotocol.json.McpJsonDefaults;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L3 同源钉（DoD-3 三点同源的机检形态）。
 * 判据来源：任务书 DoD-3、KP101、§8.3；反例 19（内联第二契约）。
 *
 * <p>三点=①classpath 资源文件 ②{@code ToolCallback} 侧 {@code rawT1Schema()}
 * ③MCP 侧 {@code DeviceStatusMcpTool#schemaJson()}。任何两点不等=契约分叉。
 * 另钉反方向：D56 {@code McpLocalSpec} 的内联文本块形态<b>不得</b>被复制到设备工具——
 * 代码区若出现 deviceSerial schema 字面即为违例（§3.4）。</p>
 */
class DeviceToolSchemaSingleSourceTest {

    private DeviceStatusMcpTool tool() {
        var access = DeviceToolAssemblyFixture.access(true);
        return new DeviceStatusMcpTool(McpJsonDefaults.getMapper(),
                DeviceToolAssemblyFixture.service(access,
                        DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE)),
                DeviceToolAssemblyFixture.binding(DeviceToolAssemblyFixture.user(), access,
                        "s-fixture-1", DeviceToolAssemblyFixture.POSITIVE_MESSAGE));
    }

    @Test
    @DisplayName("DoD-3：MCP 侧 schema 文本与 classpath 资源逐字等（含首尾字节，非仅语义等）")
    void mcpSchemaEqualsClasspathResourceVerbatim() throws Exception {
        File resource = new File(GuardSourceScanner.moduleSrcDir("src/main/resources"),
                "tools/get_device_status.schema.json");
        String onDisk = Files.readString(resource.toPath(), StandardCharsets.UTF_8);
        assertEquals(onDisk, tool().schemaJson(),
                "MCP 侧 schema 与磁盘资源不再逐字一致——同源被破坏");
    }

    @Test
    @DisplayName("DoD-3：MCP 侧 schema 文本与 ToolCallback 侧 rawT1Schema 逐字等")
    void mcpSchemaEqualsToolCallbackSide() {
        assertEquals(ToolDefinitionFactory.rawT1Schema(), tool().schemaJson(),
                "同一工具出现两份契约文本（§3.4 分叉）");
    }

    @Test
    @DisplayName("路径常量复用：MCP 侧未重复书写字面，直接引用 T1_SCHEMA_RESOURCE")
    void resourcePathConstantIsShared() {
        assertEquals(ToolDefinitionFactory.T1_SCHEMA_RESOURCE, DeviceStatusMcpTool.SCHEMA_RESOURCE);
    }

    @Test
    @DisplayName("反向钉：McpLocalSpec 代码区不得混入设备 schema 字面（内联形态只许 D56 自造工具用）")
    void noInlineDeviceSchemaInLocalSpec() throws Exception {
        File spec = new File(GuardSourceScanner.moduleSrcDir("src/main/java"),
                "com/zl/d58/mcp/McpLocalSpec.java");
        String code = GuardSourceScanner.codeArea(spec);
        assertFalse(code.contains("deviceSerial"),
                "McpLocalSpec 出现 deviceSerial——第二契约被内联（反例 19）");
        assertFalse(code.contains("^[A-Za-z0-9._-]{4,64}$"),
                "McpLocalSpec 出现设备 pattern 字面——第二契约被内联（反例 19）");
    }

    @Test
    @DisplayName("反向钉：DeviceStatusMcpTool 代码区不含 schema 资源路径字面（引用常量才算同源）")
    void delegationFileNeverRepeatsResourcePath() throws Exception {
        File file = new File(GuardSourceScanner.moduleSrcDir("src/main/java"),
                "com/zl/d58/mcp/DeviceStatusMcpTool.java");
        String code = GuardSourceScanner.codeArea(file);
        assertFalse(code.contains("tools/get_device_status.schema.json"),
                "委派件重复书写资源路径字面——两点各改其一即可静默分叉（KP101 违例）");
    }
}
