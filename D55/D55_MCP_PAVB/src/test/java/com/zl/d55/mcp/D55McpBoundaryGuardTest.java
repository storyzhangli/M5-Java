package com.zl.d55.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * D55 R01 §6 文档判据 / §2 H66–H75 / KP71 的<b>防回退锁</b>（MCP 协议与版本边界收）。
 *
 * <p>本代定性为「边界核验轮」：不写 MCP 业务代码，但把四条边界钉成可机检的断言，
 * 使任何"顺手接一下 MCP""照抄 2.x 示例""把配置塞进 app.mcp"的回退在编译期/测试期即红。</p>
 *
 * <p>覆盖的边界（编号对齐任务书）：</p>
 * <ol>
 *   <li>版本边界（H66）：Spring AI 1.1.8 + Boot 3.5.16 + SDK 0.18.3，禁把 2.x 结论写入本仓事实；</li>
 *   <li>依赖边界（H67/A-40）：本代零 MCP 依赖，pom 无 mcp 构件，14 构件可得性只作时点快照；</li>
 *   <li>命名空间边界（H68）：MCP 键只允许 {@code spring.ai.mcp.*}，禁 {@code app.mcp.*}；
 *       模型侧键留在自创 {@code app.ai.*}；</li>
 *   <li>接线边界（H75/DoD-9）：交付件须带 BLOCKED/NOT RUN 标注，且不得出现 2.x 类名整串（KP71）。</li>
 * </ol>
 *
 * <p>本类共 6 个测试方法，满足任务书 §5「新增 {@code @Test} ≤ 6」配额，不得再加。</p>
 */
class D55McpBoundaryGuardTest {

    /**
     * KP71 黑名单：1.x/2.x 线才存在（或 2.x 页址/SDK 代际）的整串。
     *
     * <p>逐串以拼接形态书写 —— 若写成字面量，本文件自身就会在交付件扫描口径下自指命中
     * （扫描留痕件 F-07/H66 同源问题）。断言目标仅为 docs 下的 md 交付件，不含 java。</p>
     */
    private static final String[] BLACKLIST = {
            "WebMvc" + "StreamableServerTransportProvider",
            "WebMvc" + "SseServerTransportProvider",
            "WebFlux" + "SseServerTransportProvider",
            "mcp-json-jackson" + "3",
            "mcp-spring-" + "webmvc",
            "mcp-spring-" + "webflux",
            "org.springframework.ai.mcp.server." + "webmvc",
            "org.springframework.ai.mcp.server." + "webflux",
            "org.springframework.ai.mcp.server." + "common",
            "spring.ai.starter." + "modelcontextprotocol",
            "SDK 1." + "0.x",
            "sdk/1." + "0.",
            "reference/" + "2.0",
            "reference/" + "latest",
    };

    /** 交付件内出现即视为越界的绝对化运行时主张（H75）。 */
    private static final String[] RUNTIME_OVERCLAIM = {
            "已验证的 MCP 运行时", "握手已成功", "连通已验证", "运行时已落地",
    };

    // ==================== 锁1：版本边界（H66）====================

    @Test
    @DisplayName("D55 锁1：两 pom 版本锚钉死 1.1.8 / 3.5.16，且模块 pom 零 MCP 构件（H66/H67）")
    void springAiAndBootVersionsStayPinned() {
        String aggregate = read(repoRoot().resolve("D55").resolve("pom.xml"));
        String module = read(moduleRoot().resolve("pom.xml"));

        assertTrue(aggregate.contains("<spring-ai.version>1.1.8</spring-ai.version>"),
                "Spring AI 版本锚漂移：本代全部结论以 1.1.8 为基准（H66），改动须另立任务书");
        assertTrue(aggregate.contains("<version>3.5.16</version>"),
                "Boot parent 须保持 3.5.16（官方 1.1.8 公告为 3.5.15，本仓高一个补丁版，ADR §4 已记该依据）");
        assertFalse(aggregate.contains("<spring-ai.version>1.1.9") || aggregate.contains("<spring-ai.version>2."),
                "禁顺手升级 Spring AI 大版本：1.1.x 与 2.x 的 MCP 坐标/包名不同族，混用即 H66 违例");

        // 尺口径：只在 <dependency>/<plugin> 块内取 mcp，不用全文 artifactId 子串——
        // 本模块自身坐标即含 MCP 字样（D55_MCP_PAVB），全文子串尺会自指命中（本代自纠）。
        List<String> hits = new ArrayList<>();
        for (String src : List.of(aggregate, module)) {
            Matcher blocks = Pattern.compile("(?s)<(dependency|plugin)>.*?</\\1>").matcher(src);
            while (blocks.find()) {
                if (Pattern.compile("(?i)mcp").matcher(blocks.group()).find()) {
                    hits.add(blocks.group().replaceAll("\\s+", " ").trim());
                }
            }
        }
        assertEquals(List.of(), hits,
                "本代已裁 A-40=C（不引入 MCP 依赖）；依赖块出现 mcp 即越 L1 熔断，须先获用户授权");
        assertEquals(21, count(module, "<dependency>"),
                "模块 pom 依赖块数须与 D55 现算基线一致（21 个 <dependency>；聚合 pom 7 个）");

        // 变更检测器：pom property 双拼写由 A-45 处理，本代明确不修（A-40=C → 不触 pom）。
        // 若下轮修复拼写，此断言先红，强制两处（pom 与本文档）同步。
        assertTrue(module.contains("opanai.java.verison"),
                "A-45 未批：拼写异常属性仍在原位。修它须随真实依赖变更一并申请，并同步更新本锁");
    }

    // ==================== 锁2：源码接线边界（H67/需求①）====================

    @Test
    @DisplayName("D55 锁2：main 源码零 MCP 引用，路A 汇合层 ToolCallback 在场（H67）")
    void mainSourcesCarryNoMcpWiring() {
        Path root = moduleRoot().resolve("src").resolve("main").resolve("java");
        List<Path> javaFiles = walkJava(root);
        assertFalse(javaFiles.isEmpty(), "main 源码树不可为空");

        int mcpRef = 0;
        int toolCallback = 0;
        for (Path f : javaFiles) {
            String text = read(f);
            mcpRef += count(text, "io\\.modelcontextprotocol");
            mcpRef += count(text, "spring\\.ai\\.mcp");
            toolCallback += count(text, "\\bToolCallback\\b");
        }
        assertEquals(0, mcpRef,
                "main 侧出现 MCP 引用即与 ADR『本代零实现』结论矛盾（结论真实性 L0），须回改文档或另立任务书");
        assertTrue(toolCallback >= 1,
                "路A 汇合层锚点丢失：ToolCallback 是两条路的公共抽象，其消失会使架构图汇合节点失效");
        assertTrue(Files.exists(moduleRoot().resolve("src/main/java/com/zl/d55/tool/ToolRegistry.java")),
                "唯一工具注册表 ToolRegistry 不可改名或删除（D54 治理链挂点）");
    }

    // ==================== 锁3：配置命名空间边界（H68）====================

    @Test
    @DisplayName("D55 锁3：yml 零 mcp 键；模型键留 app.ai.*；禁 app.mcp.*（H68 双命名空间分界）")
    void configNamespaceBoundaryHolds() {
        Path yml = moduleRoot().resolve("src").resolve("main").resolve("resources").resolve("application.yml");
        String text = read(yml);

        assertEquals(0, count(text, "(?i)mcp"),
                "本代 application.yml 内 mcp 应为 0 处（实测基线）；新增 MCP 键只允许落在 spring.ai.mcp.* "
                        + "且须先获 A-40 授权，否则自动配置读不到、开关形同虚设");
        assertTrue(Pattern.compile("(?m)^app:").matcher(text).find(),
                "模型接入面根键 app: 不可迁移（yml L3 注释已成文：模型连接统一收敛到 app.ai.*，环境变量统一 AI_*）");
        assertTrue(Pattern.compile("(?m)^\\s{2}ai:").matcher(text).find(),
                "app.ai 段是超时/限次/恢复等既有治理阈值的载体，不可删除");
        assertFalse(text.contains("app:\n  mcp:") || text.contains("  mcp:"),
                "禁在自创 app.* 下挂 mcp 子段：MCP 自动配置真值源是 spring.ai.mcp.*，"
                        + "放错命名空间的开关不会生效（H68 反证条款的静态面）");
    }

    // ==================== 锁4：classpath 与协议常量的运行时反射证明 ====================

    /**
     * 本锁的结论来自实测反转：MCP SDK 并非"不在 classpath"，而是经
     * {@code spring-ai-starter-model-deepseek → spring-ai-autoconfigure-model-chat-client →
     * spring-ai-client-chat → mcp-json-jackson2 → mcp-core} 传递进入 compile 作用域
     * （原文见 {@code docs\evidence\D55\r01\dependency-tree-mcp.txt}，本代偏差 D130）。
     *
     * <p>因此缺的是 <b>Spring AI 侧的 MCP 装配层</b>（14 构件），不是 MCP 类型系统。
     * 本锁用反射把「协议只有 4 个修订、LATEST=2025-11-25」钉成可执行断言，
     * 与 javap 留痕互证（DoD-4/KP72）。注意：反射读常量属类加载事实，
     * <b>不构成任何 MCP 运行时行为验证</b>（无握手、无 transport 收发 → H75 仍记 BLOCKED/NOT RUN）。</p>
     */
    @Test
    @DisplayName("D55 锁4：SDK 传递在场且协议常量恰为 4 个（LATEST=2025-11-25），装配层键位仍零（D130/DoD-4）")
    void sdkIsTransitivelyPresentAndProtocolSetIsExactlyFour() throws Exception {
        Class<?> pv = Class.forName("io.modelcontextprotocol.spec.ProtocolVersions");
        List<String> revisions = new ArrayList<>();
        for (java.lang.reflect.Field f : pv.getFields()) {
            if (f.getType() == String.class) {
                Object v = f.get(null);
                if (v instanceof String s && s.matches("\\d{4}-\\d{2}-\\d{2}")) {
                    revisions.add(s);
                }
            }
        }
        java.util.Collections.sort(revisions);
        assertEquals(List.of("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25"), revisions,
                "协议修订集必须恰为这 4 项：多出一个即 SDK 代际漂移（H66/H69），少一个即版本降级");

        Class<?> schema = Class.forName("io.modelcontextprotocol.spec.McpSchema");
        assertEquals("2025-11-25", schema.getField("LATEST_PROTOCOL_VERSION").get(null),
                "LATEST 须为 2025-11-25（Legacy 上界）；若漂到 2026-07-28 即 Modern 代际，本代不适用（H69）");
        assertEquals("2.0", schema.getField("JSONRPC_VERSION").get(null), "JSON-RPC 版本锚");

        // 版本来源机械证明：类必须来自 mcp-core-0.18.3.jar，而非同名副本
        String jar = Class.forName("io.modelcontextprotocol.spec.McpTransport")
                .getProtectionDomain().getCodeSource().getLocation().toString();
        assertTrue(jar.endsWith("mcp-core-0.18.3.jar"), "McpTransport 来源构件须为 mcp-core-0.18.3，实得 " + jar);

        // 传输类可加载（属类型系统在场，非运行时连通）：路B 下轮可零新构件做 SDK 直连实验
        assertDoesNotThrow(() -> Class.forName("io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport"));
        assertDoesNotThrow(() -> Class.forName("io.modelcontextprotocol.client.transport.StdioClientTransport"));

        // 装配层缺失的机械面：pom 零 mcp 依赖（锁1）+ 配置零 mcp 键（锁3）+ 本代无 MCP 自动配置类被加载
        assertDoesNotThrow(() -> Class.forName("org.springframework.ai.tool.ToolCallback"),
                "路A/路B 的汇合抽象必须在库，否则架构图汇合节点与既有治理链同时失效");
    }

    // ==================== 锁5：交付件版本越界自查（KP71/H66/DoD-8）====================

    @Test
    @DisplayName("D55 锁5：D55 交付 md 黑名单 0 命中 + 带 BLOCKED/NOT RUN + 纯 LF + 无绝对化运行时主张")
    void d55DeliverablesStayFreeOfForeignVersionClaims() {
        List<Path> mds = deliverableMarkdown();
        assertTrue(mds.size() >= 3,
                "交付件不齐（现 " + mds.size() + " 件）：术语卡/ADR/架构图为 DoD-9 硬三件");

        List<String> violations = new ArrayList<>();
        for (Path f : mds) {
            String name = repoRoot().relativize(f).toString().replace('\\', '/');
            String text = read(f);
            for (String b : BLACKLIST) {
                int n = text.split(java.util.regex.Pattern.quote(b), -1).length - 1;
                if (n != 0) {
                    violations.add(name + " 含 2.x/1.x 越界整串 [" + b + "] x " + n);
                }
            }
            for (String p : RUNTIME_OVERCLAIM) {
                if (text.contains(p)) {
                    violations.add(name + " 含绝对化运行时主张 [" + p + "]，违反 H75");
                }
            }
            if (!text.contains("BLOCKED") && !text.contains("NOT RUN")) {
                violations.add(name + " 缺 BLOCKED/NOT RUN 标注，违反 H75/DoD-12");
            }
            byte[] bytes = readBytes(f);
            int cr = 0;
            for (byte x : bytes) {
                if (x == 13) {
                    cr++;
                }
            }
            if (cr != 0) {
                violations.add(name + " 非纯 LF（CR=" + cr + "），违反 §9 EOL 口径");
            }
            if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB) {
                violations.add(name + " 含 UTF-8 BOM，违反 §9 EOL 口径");
            }
        }
        assertEquals(List.of(), violations, "交付件机械门禁未过（逐条见上）");
    }

    // ==================== 锁6：架构图 Mermaid 形态（§6 文档3）====================

    @Test
    @DisplayName("D55 锁6：架构图仅 graph TD、围栏闭合、无 HTML 标签、无其他方向声明（§6 判据①）")
    void architectureDiagramStaysMermaidClean() {
        Path arch = repoRoot().resolve("docs").resolve("evidence").resolve("D55")
                .resolve("r01").resolve("mcp-architecture.md");
        assertTrue(Files.exists(arch), "架构图缺失：DoD-9 硬三件之一");
        String text = read(arch);

        Matcher block = Pattern.compile("(?s)```mermaid\\R(.*?)\\R```").matcher(text);
        assertTrue(block.find(), "mermaid 代码块未闭合或缺失");
        String body = block.group(1);
        assertFalse(block.find(), "本代只允许 1 个 mermaid 块（多块会使机检口径分叉）");

        assertTrue(Pattern.compile("(?m)^graph\\s+TD\\s*$").matcher(body).find(),
                "任务书 §6 判据①：只允许 graph TD 单一方向");
        assertEquals(0, count(body, "(?m)^graph\\s+(?:LR|TB|RL|BT)"),
                "出现其他方向声明即违判据①");
        assertEquals(0, count(body, "(?m)^flowchart"), "禁 flowchart 形态（与判据①的 graph TD 口径不一致）");
        assertEquals(0, count(body, "(?i)<\\s*(?:br|div|span|i|b|p)\\b"),
                "节点文本禁 HTML 标签（判据①；任务书 §1.3 基准图自身含换行标签，本代采可机检口径，见 S-92）");
        assertEquals(0, count(body, "\"") % 2, "双引号数须为偶数，否则节点文本未闭合");
        for (String b : BLACKLIST) {
            assertFalse(body.contains(b), "架构图出现 2.x 才有的件 [" + b + "]，违 H69/KP71");
        }
    }

    // ==================== 支撑件（非测试方法）====================

    /**
     * 锁5 作用域 = 本代具名交付件，而非「evidence/D55 与 proj_docs/D55 下全部 md」。
     * 自适应口径必假红（自纠 S-93）：e2e 用例运行期会往 evidence/D55/r01 写运行产物 md
     * （concurrency-approval.md、kp33-audit-failure-injection.md 等），prereq-m5/ 下还有前代只读
     * 快照 md；二者都不是本代交付件，不背负 BLOCKED/NOT RUN 标注义务。具名清单=DoD-9 三件+文档2，
     * 缺件由锁5 开头的 size 断言兜住，不会因文件缺失而静默少判。
     */
    private static List<Path> deliverableMarkdown() {
        List<Path> out = new ArrayList<>();
        for (String rel : List.of(
                "docs/evidence/D55/r01/mcp-glossary.md",
                "docs/evidence/D55/r01/adr-mcp-dependency-transport.md",
                "docs/evidence/D55/r01/mcp-architecture.md",
                "docs/proj_docs/D55/D55-MCP协议与版本边界核验.md",
                "docs/proj_docs/D55/D55-MCP职责边界与路B接入前置.md")) {
            Path p = repoRoot().resolve(rel.replace('/', java.io.File.separatorChar));
            if (Files.isRegularFile(p)) {
                out.add(p);
            }
        }
        return out;
    }

    private static List<Path> walkJava(Path root) {
        try (Stream<Path> s = Files.walk(root)) {
            List<Path> all = s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
            // 守卫类扫描须断言不可解码件数为 0，防 GBK/二进制静默漏扫（本代教训见状态件自纠）
            List<String> undecodable = new ArrayList<>();
            for (Path p : all) {
                try {
                    StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(readBytes(p)));
                } catch (CharacterCodingException e) {
                    undecodable.add(p.getFileName().toString());
                }
            }
            assertEquals(List.of(), undecodable, "main java 树存在不可 UTF-8 解码件，扫描面不完整");
            return all;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int count(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    private static byte[] readBytes(Path p) {
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new UncheckedIOException("读取失败: " + p, e);
        }
    }

    private static String read(Path p) {
        assertTrue(Files.exists(p), "文件缺失: " + p);
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 仓库根（同时含 docs 与 D55 的目录），从 surefire 的 user.dir 上溯定位。 */
    private static Path repoRoot() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int up = 0; up < 6 && dir != null; up++, dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("docs")) && Files.isDirectory(dir.resolve("D55"))) {
                return dir;
            }
        }
        throw new IllegalStateException("REPO_ROOT_NOT_FOUND from " + System.getProperty("user.dir"));
    }

    /** 模块根（含 pom.xml 且目录名以 D55 开头）。 */
    private static Path moduleRoot() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int up = 0; up < 6 && dir != null; up++, dir = dir.getParent()) {
            if (dir.getFileName().toString().startsWith("D55")
                    && Files.exists(dir.resolve("pom.xml"))) {
                return dir;
            }
        }
        throw new IllegalStateException("MODULE_ROOT_NOT_FOUND from " + System.getProperty("user.dir"));
    }
}
