package com.zl.d56.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §9.1 L3、§10 命名新规、KP91；用户 2026-12-08 裁决
 * （后续新增测试类一律不使用代际前缀，代际归属改由文件头注记与状态件偏差册承载；
 * 历史 D55 前缀类不做原名回填）。
 * 分层：§9.1 <b>L3 静态守卫</b>。
 *
 * <p><b>为什么把命名规矩做成断言</b>：新规是"口径"而不是"某人的习惯"。
 * 只写在任务书里，下一代仍会按旧惯性命名；钉成断言后，违规命名会让
 * {@code mvn test} 直接变红，规矩才有执行体。</p>
 *
 * <p><b>尺的边界必须讲清</b>：本类只作用<b>本模块</b> test 树。
 * D55 模块里带代际前缀的历史类按裁决保持原名，不做回填——
 * 若把尺扩到全仓，会得出"新规未落实"的假结论；反之若不记录豁免来源，
 * 后来者会以为前缀类是漏网之鱼而去改名，反而破坏前代冻结件。</p>
 */
class TestClassNamingGuardTest {

    /** 代际前缀形态：D + 两位及以上数字开头，例如 D55XxxTest。 */
    private static final Pattern GENERATION_PREFIX = Pattern.compile("^D\\d{2,}");

    /** 文件头代际注记的标识串。 */
    private static final String PROVENANCE_MARKER = "代际归属";

    private static List<File> testSources() {
        File dir = new File("src/test/java");
        assertTrue(dir.isDirectory(), "src/test/java 必须存在，路径基准应为模块 basedir");
        List<File> out = new ArrayList<>();
        collect(dir, out);
        assertFalse(out.isEmpty(), "本模块 test 树为空——D56 是测试首建代，为空即说明装配失败");
        return out;
    }

    private static void collect(File dir, List<File> sink) {
        File[] kids = dir.listFiles();
        assertNotNull(kids);
        for (File f : kids) {
            if (f.isDirectory()) {
                collect(f, sink);
            } else if (f.getName().endsWith(".java")) {
                sink.add(f);
            }
        }
    }

    @Test
    @DisplayName("KP91 本模块测试类文件名零代际前缀（新规执行体）")
    void noGenerationPrefixInTestNames() {
        List<String> offenders = new ArrayList<>();
        for (File f : testSources()) {
            if (GENERATION_PREFIX.matcher(f.getName()).find()) {
                offenders.add(f.getName());
            }
        }
        assertTrue(offenders.isEmpty(),
                "本代起新增测试类不得使用代际前缀，代际归属写在文件头注记里；违规件: " + offenders);
    }

    @Test
    @DisplayName("KP91 每件测试类文件头必须写代际注记（命名新规的另一半：归属靠注记承载）")
    void everyTestClassCarriesProvenanceHeader() throws Exception {
        List<String> missing = new ArrayList<>();
        for (File f : testSources()) {
            List<String> lines = Files.readAllLines(f.toPath());
            // 只看类声明之前的头部区段：注记写在正文里不算（正文注释会随重构漂移）。
            int headerEnd = Math.min(lines.size(), 45);
            boolean found = false;
            for (int i = 0; i < headerEnd; i++) {
                if (lines.get(i).contains(PROVENANCE_MARKER)) {
                    found = true;
                    break;
                }
                if (lines.get(i).startsWith("class ") || lines.get(i).startsWith("public class ")
                        || lines.get(i).startsWith("@")) {
                    // 注解块结束后即视为进入类体；仍在注解区内时继续扫。
                    if (lines.get(i).startsWith("class ")) {
                        break;
                    }
                }
            }
            if (!found) {
                missing.add(f.getName());
            }
        }
        assertTrue(missing.isEmpty(),
                "无代际注记的测试类（新规要求归属由注记承载）: " + missing);
    }

    @Test
    @DisplayName("类名与文件名一致，且测试类一律包私有（避免无谓的 public API 面）")
    void fileNameMatchesTypeDeclaration() throws Exception {
        for (File f : testSources()) {
            String src = Files.readString(f.toPath());
            String stem = f.getName().substring(0, f.getName().length() - ".java".length());
            Matcher m = Pattern.compile("(?:^|\\s)(?:public\\s+)?(?:final\\s+|abstract\\s+)?class\\s+(\\w+)")
                    .matcher(src);
            List<String> declared = new ArrayList<>();
            while (m.find()) {
                declared.add(m.group(1));
            }
            assertTrue(declared.contains(stem),
                    f.getName() + " 内未找到同名类声明，实际类名: " + declared);
        }
        // 本代 mcp 测试类应全部落在同一个包下，便于按包择跑与统计口径统一。
        File mcpDir = new File("src/test/java/com/zl/d56/mcp");
        assertTrue(mcpDir.isDirectory(), "本代测试类应集中在 com.zl.d56.mcp 包");
        File[] kids = mcpDir.listFiles((d, n) -> n.endsWith(".java"));
        assertNotNull(kids);
        List<String> all = new ArrayList<>();
        List<String> testClasses = new ArrayList<>();
        List<String> supportClasses = new ArrayList<>();
        for (File f : kids) {
            all.add(f.getName());
            if (f.getName().endsWith("Test.java")) {
                testClasses.add(f.getName());
            } else {
                supportClasses.add(f.getName());
            }
        }
        // 口径分列（禁把"文件数"与"测试类数"混用）：
        // 9 个测试类 = 五场景 5 + L3 守卫 3 + 命名守卫 1；支撑类 1 = 共享剥离尺。
        // D57-R02/A-61（D172 修）：新增验证类 McpSubprocessLeakReclaimTest → 9→10 / 10→11。
        assertEquals(10, testClasses.size(), "本代 mcp 测试类应恰为 10 件，实际: " + testClasses);
        assertEquals(List.of("GuardSourceScanner.java"), supportClasses,
                "支撑类应仅 1 件（共享尺），多出的非 Test 件须说明用途");
        assertEquals(11, all.size(), "包内 .java 总数 = 10 测试类 + 1 支撑类");
        assertTrue(all.contains("McpSubprocessLeakReclaimTest.java"), "D172 修复臂应在册: " + all);
        assertTrue(all.contains("McpTransportExposureGuardTest.java"), "T-F 守卫件应在册: " + all);
        assertTrue(all.contains("McpConfigNamespaceGuardTest.java"), "KP85 守卫件应在册: " + all);
        assertTrue(all.contains("McpJsonMapperEntryGuardTest.java"), "KP86 守卫件应在册: " + all);
    }

    @Test
    @DisplayName("尺边界留痕：本模块不得出现任何前代测试类（D56 test 树是从 0 建起的）")
    void noForeignGenerationTestTreeLeaksIn() throws Exception {
        // 被检串一律拼接构造：本类自身也在扫描范围内，
        // 写成字面量会让守卫命中自己（这正是本代已登记的同族教训形态）。
        String pkgDecl = "package com.zl.d5" + "5";
        String pkgRef = "com.zl.d5" + "5.";
        for (File f : testSources()) {
            List<String> codeLines = GuardSourceScanner.codeOnlyLines(Files.readString(f.toPath()));
            String code = String.join("\n", codeLines);
            assertFalse(code.contains(pkgDecl),
                    f.getName() + " 携带前代包声明，测试树归属混乱");
            assertFalse(code.contains(pkgRef),
                    f.getName() + " 在代码区引用前代包内类型，违跨代隔离（前代为冻结件，只读不复用）");
        }
    }
}
