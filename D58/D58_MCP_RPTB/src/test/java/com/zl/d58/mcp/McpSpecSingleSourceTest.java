// [D58-R01] 新增测试类（任务书 §9.2-9）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：G-3 封闭清单单源尺（承 D57 DeviceToolSchemaSingleSourceTest 体例）——
 * URI 前缀/三支 documentId/两支 name/两条固定错误串只允许出现在 {@code McpLocalSpec}；
 * {@code McpLocalProperties} 默认值与 yml 冒号后默认值互证（键-码-册三向一致）。
 * 判据来源：任务书 §9.2-9（4 例）／§9.5 G-3。
 * <b>本类自身出现字面量是尺的输入</b>（扫描目标=src/main/java，test 区天然不在口径内）。
 */
class McpSpecSingleSourceTest {

    /** 扫描范围=主源码 mcp 包（12 件）。 */
    private static List<File> mainMcpFiles() throws Exception {
        File dir = new File("src/main/java/com/zl/d58/mcp");
        assertTrue(dir.isDirectory(), "mcp 包目录缺失（工作目录应为模块根）: " + dir.getAbsolutePath());
        try (var s = Files.walk(dir.toPath())) {
            return s.filter(p -> p.toString().endsWith(".java")).map(java.nio.file.Path::toFile).toList();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> filesContaining(String needle) throws Exception {
        List<String> hits = new ArrayList<>();
        for (File f : mainMcpFiles()) {
            String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            for (String line : text.split("\n")) {
                if (line.contains(needle)) {
                    hits.add(f.getName());
                    break;
                }
            }
        }
        return hits;
    }

    @Test
    @DisplayName("①URI 前缀字面量仅出现在 McpLocalSpec")
    void uriPrefixSingleSource() throws Exception {
        assertEquals(List.of("McpLocalSpec.java"), filesContaining("d58://equipment-manual/").stream()
                .distinct().sorted().toList());
    }

    @Test
    @DisplayName("②三支 documentId 字面量仅出现在 McpLocalSpec")
    void documentIdsSingleSource() throws Exception {
        for (String id : List.of("DOC-CNC-COOLING-001", "DOC-SERVO-TROUBLE-002", "DOC-WORKORDER-SPEC-003")) {
            List<String> hits = filesContaining("\"" + id + "\"");
            assertEquals(List.of("McpLocalSpec.java"), hits.stream().distinct().toList(),
                    "documentId 字面量散落: " + id + " -> " + hits);
        }
    }

    @Test
    @DisplayName("③两支 name 与两条固定错误串仅出现在 McpLocalSpec")
    void namesAndFixedMessagesSingleSource() throws Exception {
        for (String s : List.of("\"technical_engineer\"", "\"device_customer_service\"",
                "\"Resource not found\"", "\"Prompt not found\"")) {
            assertTrue(filesContaining(s).stream().distinct().allMatch(f -> f.equals("McpLocalSpec.java")),
                    "字面量散落: " + s + " -> " + filesContaining(s));
        }
    }

    @Test
    @DisplayName("④Properties 默认值与 yml 冒号后默认互证（G-5 键-码一致性在册形态）")
    void propertiesDefaultsMatchYml() throws Exception {
        String yml = Files.readString(new File("src/main/resources/application.yml").toPath(),
                StandardCharsets.UTF_8);
        var props = new McpLocalProperties();
        assertTrue(yml.contains("${D58_MCP_RESOURCE_ENABLED:${D58_MCP_RES_ENABLED:false}}"),
                "resource.enabled 双形态键名与 yml 不一致");
        assertTrue(yml.contains("${D58_MCP_RESOURCE_MAX_CHARS:${D58_MCP_RES_MAX_CHARS:6000}}"));
        assertTrue(yml.contains("${D58_MCP_PROMPT_ENABLED:${D58_MCP_PRMT_ENABLED:false}}"));
        assertEquals(false, props.getResource().isEnabled());
        assertEquals(6000, props.getResource().getMaxChars(), "与 yml 默认 6000=RESULT_BYTES_CAP 同源");
        assertEquals(false, props.getPrompt().isEnabled());
        // 短 env 主形态键名与 fromSystemProperties 三键臂互证（G-5 第二向）
        String java = Files.readString(
                new File("src/main/java/com/zl/d58/mcp/McpLocalProperties.java").toPath(),
                StandardCharsets.UTF_8);
        assertTrue(java.contains("D58_MCP_RES_ENABLED") && java.contains("D58_MCP_RES_MAX_CHARS")
                && java.contains("D58_MCP_PRMT_ENABLED"), "fromSystemProperties 短键臂缺失");
    }
}
