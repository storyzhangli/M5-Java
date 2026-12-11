// [D58-R01] 新增测试类（任务书 §9.2-10，本代最高级门禁 G-1 的机检本体）。
package com.zl.d58.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：<b>G-1 文件系统原语零引入（失败即整代 FAIL）</b>——"不把整个文件系统开放给模型"
 * 写成可机检硬尺。口径=§1.14 表：{@code src/main/java} 全树递归 {@code .java} <b>未剥注释的整行匹配</b>
 * （注释含 FS 词也计，从严）。
 * 判据来源：任务书 §9.2-10（5 例，总数位=60-其余9类55）／§9.5 G-1／§1.14 七模式基线全 0。
 */
class McpPathPrimitiveGuardTest {

    /** §1.14 七模式逐字（未剥注释整行）。 */
    private static final List<String> FS_PATTERNS = List.of(
            "Files.readString", "Path.of", "Paths.get", "new FileInputStream",
            "FileSystemResource", "new File(", "java.nio.file");

    /** §9.5 G-1 mcp 包禁词清单（七模式之外再补三路）。 */
    private static final List<String> MCP_BANNED = List.of(
            "Files.", "File.separator", "RandomAccessFile", "FileSystems", "FileWriter",
            "FileReader", "FileSystem", "java.io.File");

    private static final List<String> NEW_MAIN_FILES = List.of(
            "FaultManualResourceProvider.java", "EquipmentPromptProvider.java");

    private static List<File> mainJavaFiles() throws Exception {
        try (var s = Files.walk(new File("src/main/java").toPath())) {
            return s.filter(p -> p.toString().endsWith(".java")).map(java.nio.file.Path::toFile).toList();
        }
    }

    @Test
    @DisplayName("①全主源码 FS 七模式现算命中=0 次/0 件（基线 401→403 件仍零，禁引用本件数字）")
    void fsPatternsZeroTreeWide() throws Exception {
        List<File> files = mainJavaFiles();
        assertEquals(403, files.size(), "尺 M1 现算（D56 399+D57 2+D58 2）");
        for (String pattern : FS_PATTERNS) {
            int hits = 0;
            List<String> at = new ArrayList<>();
            for (File f : files) {
                for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (line.contains(pattern)) {
                        hits++;
                        at.add(f.getName());
                    }
                }
            }
            assertEquals(0, hits, "FS 原语命中=" + pattern + " -> " + at);
        }
    }

    @Test
    @DisplayName("②mcp 包新增两件禁词零命中（provider 代码区+注释区全量，从严口径）")
    void newProvidersBannedWordsZero() throws Exception {
        for (String name : NEW_MAIN_FILES) {
            File f = new File("src/main/java/com/zl/d58/mcp/" + name);
            assertTrue(f.isFile(), "本代新增件缺席: " + name);
            String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            for (String banned : MCP_BANNED) {
                assertTrue(!text.contains(banned), name + " 命中禁词 " + banned);
            }
            for (String pattern : FS_PATTERNS) {
                assertTrue(!text.contains(pattern), name + " 命中 FS 模式 " + pattern);
            }
        }
    }

    @Test
    @DisplayName("③ClassPathResource/getResourceAsStream：mcp 包新增件 0 命中（装载唯一入口=KnowledgeCorpus）")
    void corpusLoadingStaysSingleSource() throws Exception {
        for (String name : NEW_MAIN_FILES) {
            String text = Files.readString(
                    new File("src/main/java/com/zl/d58/mcp/" + name).toPath(), StandardCharsets.UTF_8);
            assertTrue(!text.contains("ClassPathResource") && !text.contains("getResourceAsStream"),
                    name + " 直触装载原语=重复装载越界（D195）");
        }
        // 全树基线不劣化：getResourceAsStream 仍 1 件（DeviceStatusMcpTool，D57 在册）、
        // ClassPathResource 仍 4 件（§1.14 出件期值；mcp 包新增必须 0，全树件数不变）。
        int cpFiles = 0;
        for (File f : mainJavaFiles()) {
            if (Files.readString(f.toPath(), StandardCharsets.UTF_8).contains("ClassPathResource")) {
                cpFiles++;
            }
        }
        assertEquals(4, cpFiles, "ClassPathResource 全树件数增量必须为 0（尺 M9）");
    }

    @Test
    @DisplayName("④扫描完整性自证：主源码 UTF-8 严格解码零跳过（被跳件类型与数量断言）")
    void scanCoverageDecodeSkipZero() throws Exception {
        List<String> skipped = new ArrayList<>();
        for (File f : mainJavaFiles()) {
            byte[] bytes = Files.readAllBytes(f.toPath());
            try {
                StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes));
            } catch (CharacterCodingException e) {
                skipped.add(f.getName());
            }
        }
        assertEquals(List.of(), skipped,
                "存在不可 UTF-8 解码主源码件——扫描结论对其不成立，须单列处理（§9.2-10 要求）");
    }

    @Test
    @DisplayName("⑤协议面零 FS 依赖反证：三支资源正文全部来自内存快照且互不相同")
    void contentComesFromCorpusNotFileSystem() {
        var provider = ResourcePromptAssemblyFixture.resourceProvider(6000);
        var bodies = provider.resourceDefinitions().stream()
                .map(r -> provider.read(new io.modelcontextprotocol.spec.McpSchema
                        .ReadResourceRequest(r.uri())).toString())
                .toList();
        assertEquals(3, bodies.stream().distinct().count(), "三支正文互异=真实按文档切分而非占位串");
        assertTrue(bodies.get(0).length() > 100, "正文来自语料快照（长度旁证）");
    }
}
