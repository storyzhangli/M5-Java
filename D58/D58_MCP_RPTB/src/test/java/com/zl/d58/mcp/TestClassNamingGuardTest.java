// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：L3 命名/代际归属尺守卫（§9.4 继承断言 + D173/D175 教训落地）。
 * 判据来源：任务书 §9.4（类名无代际前缀；每类头部含代际归属行）、
 * D56 同名件重建（"形似而尺新"，禁原样搬迁冒充继承）。
 *
 * <p>本代测试族现算尺：20 测试类（10 迁入 + 10 新增）+ 3 支撑件（GuardSourceScanner /
 * DeviceToolAssemblyFixture / ResourcePromptAssemblyFixture）=23 件（§9.4 尺 M4 终态）。
 * 名单逐字断言，新增未登记件即红。</p>
 */
class TestClassNamingGuardTest {

    private static final List<String> TEST_CLASSES = List.of(
            // —— 迁入 10 类（D57 继承基线）——
            "McpToolRegistryConsistencyTest",
            "DeviceToolContractTest",
            "DeviceToolSchemaSingleSourceTest",
            "DeviceToolNegativePathTest",
            "DeviceToolAuthContextTest",
            "DeviceToolDelegationPurityTest",
            "DeviceToolTransportExposureGuardTest",
            "DeviceToolSideEffectGuardTest",
            "DeviceToolInProcessRoundTripTest",
            "TestClassNamingGuardTest",
            // —— D58 新增 10 类（§9.2 表逐字）——
            "McpResourceContractTest",
            "McpResourceAccessScopeTest",
            "McpResourceIdValidationTest",
            "McpPromptContractTest",
            "McpPromptRenderTest",
            "McpPromptRoleTest",
            "McpResourcePermissionTest",
            "McpExposureCapabilityTest",
            "McpSpecSingleSourceTest",
            "McpPathPrimitiveGuardTest");

    private static final List<String> SUPPORT_CLASSES = List.of(
            "GuardSourceScanner", "DeviceToolAssemblyFixture", "ResourcePromptAssemblyFixture");

    private File testDir() {
        return new File(GuardSourceScanner.moduleSrcDir("src/test/java"), "com/zl/d58/mcp");
    }

    @Test
    @DisplayName("测试族名单逐字：20 测试类 + 3 支撑件=23 件，无代际前缀命名（尺 M4 终态）")
    void testFamilyRosterIsExact() {
        File[] files = testDir().listFiles((d, n) -> n.endsWith(".java"));
        assertTrue(files != null && files.length == 23, "测试目录应恰 23 件: "
                + (files == null ? "null" : List.of(files).stream().map(File::getName).toList()));
        TreeSet<String> names = new TreeSet<>();
        for (File f : files) {
            names.add(f.getName().replace(".java", ""));
        }
        for (String expected : TEST_CLASSES) {
            assertTrue(names.contains(expected), "缺失测试类: " + expected);
        }
        for (String expected : SUPPORT_CLASSES) {
            assertTrue(names.contains(expected), "缺失支撑件: " + expected);
        }
    }

    @Test
    @DisplayName("类名无 D4x/D5x 代际前缀（命名规范令）")
    void noGenerationPrefixInClassNames() {
        File[] files = testDir().listFiles((d, n) -> n.endsWith(".java"));
        for (File f : files) {
            assertTrue(!f.getName().matches("^D\\d+.*"),
                    "测试类名携带代际编号前缀（应语义命名）: " + f.getName());
        }
    }

    @Test
    @DisplayName("每类（含支撑件）头部 45 行内含『代际归属：M5-Java / D58』声明行")
    void everyFileCarriesProvenanceHeader() throws Exception {
        File[] files = testDir().listFiles((d, n) -> n.endsWith(".java"));
        for (File f : files) {
            List<String> head = new ArrayList<>();
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                head.add(line);
                if (head.size() >= 45) {
                    break;
                }
            }
            boolean found = head.stream().anyMatch(l -> l.contains("代际归属：M5-Java / D58"));
            assertTrue(found, "头部缺少代际归属行: " + f.getName());
        }
    }

    @Test
    @DisplayName("测试代码零跨代包引用：d55/d56 包名字面 0 命中（尺用拼接防自命中，教训②）")
    void noForeignGenerationPackageReferences() throws Exception {
        String pkgA = "com" + ".zl.d55";
        String pkgB = "com" + ".zl.d56";
        File[] files = testDir().listFiles((d, n) -> n.endsWith(".java"));
        for (File f : files) {
            String code = GuardSourceScanner.codeArea(f);
            assertNull(code.contains(pkgA) ? f.getName() : null, "测试引用 D55 包: " + f.getName());
            assertNull(code.contains(pkgB) ? f.getName() : null, "测试引用 D56 包: " + f.getName());
        }
    }

    @Test
    @DisplayName("测试件 LF 无 BOM 齐（§14 落盘纪律）")
    void testFilesUseLfWithoutBom() throws Exception {
        for (File f : java.util.Objects.requireNonNull(testDir().listFiles())) {
            byte[] bytes = Files.readAllBytes(f.toPath());
            assertTrue(bytes.length >= 3 && (bytes[0] & 0xFF) != 0xEF && (bytes[1] & 0xFF) != 0xBB,
                    "BOM 混入: " + f.getName());
            String text = new String(bytes, StandardCharsets.UTF_8);
            assertTrue(!text.contains("\r"), "CRLF 混入: " + f.getName());
        }
    }
}
