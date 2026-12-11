// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L3 继承守卫 + 配置一致性（§9.4 G-6/G-7 + 数字尺现算，DoD-12）。
 * 判据来源：任务书 §9.4（Controller=21 / spring.ai.mcp=0 / logback 逐字节不变 / 顶级 app: 唯一 /
 * 数字尺 399→401→403 现算禁手数）、§7.2 约束①（开关默认关）、KP112。
 *
 * <p>"文件数/键数"一律扫描时现算并逐值断言，禁止把期望值写死为上一代记忆
 * （D181/D182 实证：出件数字与磁盘现态不符）。</p>
 */
class DeviceToolTransportExposureGuardTest {

    private static final File MAIN_ROOT = GuardSourceScanner.moduleSrcDir("src/main/java");

    @Test
    @DisplayName("DoD-12/G-6：主源码计数现算=403（399+2+2 新增），零不可解码件")
    void mainJavaCountRecomputed() {
        List<File> skipped = new ArrayList<>();
        List<File> files = GuardSourceScanner.javaFilesUnder(MAIN_ROOT, skipped);
        assertTrue(skipped.isEmpty(), "存在不可解码件被跳过，计数结论无效: " + skipped);
        assertEquals(403, files.size(),
                "D58 主码计数现算（D56 基线 399 + D57 两件 + D58 两件 = 403）");
    }

    @Test
    @DisplayName("G-6：Controller 文件数现算=21（本代零 web 面，KP112 尺）")
    void controllerCountStillTwentyOne() {
        List<File> files = GuardSourceScanner.javaFilesUnder(MAIN_ROOT, new ArrayList<>());
        long controllers = files.stream().filter(f -> f.getName().endsWith("Controller.java")).count();
        assertEquals(21, controllers, "Controller 数偏离 D56 基线=本代误加 web 面");
    }

    @Test
    @DisplayName("G-7：logback-spring.xml 逐字节不变（2190B/46 行）——stdout 纯净性尺")
    void logbackFileByteIdentical() throws Exception {
        File logback = new File(GuardSourceScanner.moduleSrcDir("src/main/resources"),
                "logback-spring.xml");
        byte[] bytes = Files.readAllBytes(logback.toPath());
        assertEquals(2190, bytes.length, "logback 字节数漂移（KP108：stdout 会被文件日志污染）");
        String text = new String(bytes, StandardCharsets.UTF_8);
        assertEquals(46, text.split("\n", -1).length - (text.endsWith("\n") ? 1 : 0),
                "logback 行数漂移（LF 口径）");
        assertFalse(text.endsWith("\r\n"), "logback 不得引入 CRLF");
    }

    @Test
    @DisplayName("G-7：spring.ai.mcp 键零出现 + 顶级 app: 唯一 + 既有 10 键不动（只新增）")
    void ymlNamespaceGovernanceUnchanged() throws Exception {
        String yml = Files.readString(
                new File(GuardSourceScanner.moduleSrcDir("src/main/resources"), "application.yml").toPath());
        assertFalse(yml.contains("spring:\n  ai:\n    mcp:"), "spring.ai.mcp 键出现（命名空间治理违例）");
        // 行段尺：spring: 顶级块内出现任何 mcp: 子键即违例（防 ai: 与 mcp: 之间夹其他键绕过 contains）
        String[] ymlLines = yml.split("\n", -1);
        int springStart = -1;
        for (int i = 0; i < ymlLines.length; i++) {
            if (ymlLines[i].equals("spring:")) {
                springStart = i;
            } else if (springStart >= 0 && !ymlLines[i].startsWith(" ") && !ymlLines[i].isBlank()) {
                for (int j = springStart + 1; j < i; j++) {
                    assertFalse(ymlLines[j].trim().equals("mcp:"),
                            "spring 块内出现 mcp 子键（YAML 第 " + (j + 1) + " 行，命名空间治理违例）");
                }
                springStart = -1;
            }
        }
        assertFalse(yml.contains("org.springframework.ai"), "org.springframework.ai 键出现（§5.1 禁令）");
        assertEquals(1L, java.util.regex.Pattern.compile("(?m)^app:")
                .matcher(yml).results().count(), "顶级 app: 必须恰 1 处");
        // D56 既有键位逐在册（yml 为嵌套结构，尺取"缩进行键名"而非扁平键名，只新增不改动）
        for (String leaf : List.of("transport:", "name:", "version:", "instructions:",
                "request-timeout-ms:", "strict-tool-name-validation:", "launch:",
                "java-executable:", "command:", "args:")) {
            assertTrue(yml.contains("\n      " + leaf) || yml.contains("\n    " + leaf)
                    || yml.contains("\n   " + leaf), "既有键位缺失: " + leaf);
        }
        assertTrue(yml.contains("\n  mcp:"), "app 下 mcp 段缺失");
    }

    @Test
    @DisplayName("G-8（新增尺）：device-tool 四键在册且默认关；键-码互核（环境变量名同源）")
    void deviceToolKeysConsistentBetweenYmlAndCode() throws Exception {
        String yml = Files.readString(
                new File(GuardSourceScanner.moduleSrcDir("src/main/resources"), "application.yml").toPath());
        assertTrue(yml.contains("device-tool:"), "device-tool 段缺失");
        // G-6 双键等值形态（收工返工）：主形态短键嵌于长键默认位，末位默认 false
        assertTrue(yml.contains("enabled: ${D58_MCP_DEVICE_TOOL_ENABLED:${D58_MCP_DEVICE_ENABLED:false}}"),
                "开关默认必须 false（§7.2 约束①），且按 G-6 双 env 形态嵌套占位");
        String propsCode = Files.readString(new File(MAIN_ROOT,
                "com/zl/d58/mcp/McpLocalProperties.java").toPath());
        for (String env : List.of("D58_MCP_DEVICE_ENABLED", "D58_MCP_BIND_USER_ID",
                "D58_MCP_BIND_TENANT_ID", "D58_MCP_BIND_SESSION_ID")) {
            assertTrue(yml.contains(env), "yml 未引用环境变量: " + env);
            assertTrue(propsCode.contains(env), "fromSystemProperties 未读同名环境变量（键-码分叉）: " + env);
        }
    }

    @Test
    @DisplayName("fromSystemProperties 默认形态：deviceTool 缺 env 时 enabled=false 且 bind 键全空")
    void systemPropertyDefaultsKeepToolOff() {
        McpLocalProperties props = McpLocalProperties.fromSystemProperties();
        assertFalse(props.getDeviceTool().isEnabled());
        assertEquals("", props.getDeviceTool().getBindUserId());
        assertEquals("", props.getDeviceTool().getBindTenantId());
        assertEquals("", props.getDeviceTool().getBindSessionId());
    }

    @Test
    @DisplayName("非 stdio 传输 fail-fast 语义不被 D58 接线破坏（既有守卫恒在）")
    void nonStdioTransportStillFailsFast() {
        McpLocalProperties props = new McpLocalProperties();
        props.setTransport("streamable-http");
        IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> McpLocalServer.start(props, new java.io.ByteArrayInputStream(new byte[0]),
                        new java.io.ByteArrayOutputStream()));
        assertTrue(e.getMessage().contains("本代仅支持"));
    }
}
