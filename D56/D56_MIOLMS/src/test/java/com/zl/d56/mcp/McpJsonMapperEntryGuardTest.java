package com.zl.d56.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §8.3（JSON 入口唯一）、§8.5（信道纯净）、KP86、KP88；偏差 D148 / D160。
 * 分层：§9.1 <b>L3 静态守卫</b> + 一次 SDK 接口面实测复核。
 *
 * <p><b>为什么钉"入口唯一"</b>（D148）：{@code mcp-json-jackson2:0.18.3} 的 jar 内
 * {@code json.jackson} 与 {@code json.jackson2} 两套包并存，而 META-INF/services
 * 只注册了 {@code jackson2} 那套。绕过 {@code McpJsonDefaults} 直接 new 旧包实现类
 * 不会编译报错，只会在运行期得到一个"没被 ServiceLoader 认领"的实例——
 * 这类缺陷不会立刻炸，因此只能靠静态零出现拦住。</p>
 *
 * <p><b>D160 同步留痕</b>：SDK 的 {@code McpJsonMapper} 接口只有
 * readValue / writeValueAsString / writeValueAsBytes / convertValue 四个方法，
 * <b>没有</b> 任务书 §8.4 示例调用的 {@code readTree} / {@code valueToTree}。
 * 本类把"我们的源码不得对 mapper 调用这两个不存在的方法"钉成断言，
 * 使照抄示例导致的编译失败不可能重新流回主线。</p>
 *
 * <p><b>自触发防护</b>：所有被禁串在本文件里均为拼接构造，本类自身也在扫描范围内。</p>
 */
class McpJsonMapperEntryGuardTest {

    /** 旧包名（非 jackson2）——注意 {@code json.jackson2.} 不含本子串，故无需排除式写法。 */
    private static final String LEGACY_MAPPER_PKG = "io.modelcontextprotocol.json.jack" + "son.";
    /** stdout 汇——Stdio 传输下它就是协议信道。 */
    private static final String STDOUT_SINK = "System" + "." + "out";
    /** 具体实现类直连构造。 */
    private static final String DIRECT_MAPPER_NEW = "new Jackson" + "McpJsonMapper";
    private static final String DIRECT_VALIDATOR_NEW = "new Jackson" + "JsonSchemaValidator";
    /** 接口上不存在的两个方法名（D160）。 */
    private static final String ABSENT_READ_TREE = "read" + "Tree(";
    private static final String ABSENT_VALUE_TO_TREE = "valueTo" + "Tree(";

    /** 扫描范围：本代 main mcp 包源码件。 */
    private static List<File> mainSources() {
        File dir = new File("src/main/java/com/zl/d56/mcp");
        assertTrue(dir.isDirectory(), "main mcp 包目录必须存在: " + dir.getPath());
        List<File> out = new ArrayList<>();
        File[] kids = dir.listFiles((d, n) -> n.endsWith(".java"));
        assertNotNull(kids);
        for (File f : kids) {
            out.add(f);
        }
        assertEquals(8, out.size(),
                "本代 main mcp 包应恰为 8 件（含信道守卫件），实际: " + names(out));
        return out;
    }

    private static List<String> names(List<File> fs) {
        List<String> n = new ArrayList<>();
        for (File f : fs) {
            n.add(f.getName());
        }
        return n;
    }

    @Test
    @DisplayName("KP86 源码零出现旧包名（双轨包并存但 ServiceLoader 只认 jackson2，D148）")
    void legacyJsonPackageNeverAppears() throws Exception {
        List<String> hits = new ArrayList<>();
        for (File f : mainSources()) {
            // 与 T-F 守卫共用同一把剥离尺：只判代码区，注释里的说明性提及不算违规。
            List<String> codeLines = GuardSourceScanner.codeOnlyLines(Files.readString(f.toPath()));
            for (int i = 0; i < codeLines.size(); i++) {
                if (codeLines.get(i).contains(LEGACY_MAPPER_PKG)) {
                    hits.add(f.getName() + ":" + (i + 1) + " " + codeLines.get(i).trim());
                }
            }
        }
        assertTrue(hits.isEmpty(), "出现旧包名即绕过了 ServiceLoader 唯一入口（D148）:\n"
                + String.join("\n", hits));
        // 反向证明尺有效性。注意不能用"源码里是否出现 jackson2 包名"做反向尺——
        // 走 ServiceLoader 的正当写法本来就不该出现任何具体实现包名，那样断必然假红。
        // 正确反向尺是运行期的：取到的实例确实来自 jackson2 那套实现。
        // javap 实测 McpJsonDefaults 只暴露 getMapper() 与 getSchemaValidator()
        // （<b>没有</b> getValidator()，凭记忆写会直接编译不过）；
        // jackson2 jar 的 META-INF/services 注册的是
        //   io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapperSupplier
        //   io.modelcontextprotocol.json.schema.jackson2.JacksonJsonSchemaValidatorSupplier
        // 即 mapper 与 validator 分属两个不同 jackson2 子包——D148 的完整形态。
        Class<?> loadedMapper = io.modelcontextprotocol.json.McpJsonDefaults.getMapper().getClass();
        assertTrue(loadedMapper.getName().contains("jack" + "son2"),
                "McpJsonDefaults 应装载 jackson2 侧 mapper 实现，实测: " + loadedMapper.getName());
        String loadedValidator = io.modelcontextprotocol.json.McpJsonDefaults
                .getSchemaValidator().getClass().getName();
        assertTrue(loadedValidator.contains("jack" + "son2"),
                "schema 校验器同样应来自 jackson2 侧实现，实测: " + loadedValidator);
    }

    @Test
    @DisplayName("KP86 禁直连 new 具体实现类，必须经 McpJsonDefaults 唯一入口")
    void onlyDefaultsEntryPointIsUsed() throws Exception {
        int viaDefaults = 0;
        for (File f : mainSources()) {
            String src = Files.readString(f.toPath());
            assertFalse(src.contains(DIRECT_MAPPER_NEW),
                    f.getName() + " 直接构造了 mapper 实现类，绕过 ServiceLoader（D148）");
            assertFalse(src.contains(DIRECT_VALIDATOR_NEW),
                    f.getName() + " 直接构造了 schema 校验器实现类");
            if (src.contains("McpJsonDefaults")) {
                viaDefaults++;
            }
        }
        assertTrue(viaDefaults >= 1,
                "至少应有一处经 McpJsonDefaults 取 JSON 入口，否则'唯一入口'只是纸面说法");
    }

    @Test
    @DisplayName("KP88 main 侧 mcp 包零 stdout 写入（Stdio 传输下 stdout 即协议信道）")
    void mainSideNeverWritesToStdout() throws Exception {
        List<String> hits = new ArrayList<>();
        for (File f : mainSources()) {
            List<String> codeLines = GuardSourceScanner.codeOnlyLines(Files.readString(f.toPath()));
            for (int i = 0; i < codeLines.size(); i++) {
                // 剥离后不需要再判"是不是注释行"——注释根本不会出现在这里。
                // 而字符串字面量里的 "System.out" 同样被剥掉，这是刻意的：
                // 把 stdout 这个名字写进日志文本不构成对协议信道的写入。
                if (codeLines.get(i).contains(STDOUT_SINK)) {
                    hits.add(f.getName() + ":" + (i + 1) + " " + codeLines.get(i).trim());
                }
            }
        }
        assertTrue(hits.isEmpty(), "main 侧向 stdout 写入会打断 JSON-RPC 帧流（§8.5），诊断必须走 stderr:\n"
                + String.join("\n", hits));

        // 诊断确实走 stderr：进程入口第一句就重绑 root appender。
        String entry = Files.readString(new File("src/main/java/com/zl/d56/mcp/McpLocalServerMain.java").toPath());
        assertTrue(entry.contains("McpStdioChannelGuard"),
                "进程入口必须先做信道守卫，否则 logback 默认 ConsoleAppender 会把日志写进 stdout");
        String guard = Files.readString(new File("src/main/java/com/zl/d56/mcp/McpStdioChannelGuard.java").toPath());
        assertTrue(guard.contains("\"System" + "." + "err\""),
                "信道守卫必须把 root appender 目标设为 stderr");
    }

    @Test
    @DisplayName("D160 源码不得对 McpJsonMapper 调用接口上不存在的 readTree / valueToTree")
    void noCallToMethodsAbsentFromMapperInterface() throws Exception {
        for (File f : mainSources()) {
            String src = Files.readString(f.toPath());
            // 我们的自有 Jackson ObjectMapper 允许 valueToTree；被禁的是"对 SDK mapper 变量"调用。
            // 因此尺限定在 mapper 变量名上，避免把自有 mapper 的合法调用误判为违规。
            Pattern bad = Pattern.compile(
                    "\\bmapper\\s*\\.\\s*(?:" + Pattern.quote(ABSENT_READ_TREE)
                            + "|" + Pattern.quote(ABSENT_VALUE_TO_TREE) + ")");
            assertFalse(bad.matcher(src).find(),
                    f.getName() + " 对 SDK 的 McpJsonMapper 调用了接口上不存在的"
                            + " readTree/valueToTree（D160：照抄任务书 §8.4 示例会直接编译失败）");
        }
        // 接口面实测复核（不凭记忆）：取 SDK 接口声明方法集，确认这两个名字确实不在其中。
        java.lang.reflect.Method[] ms = io.modelcontextprotocol.json.McpJsonMapper.class.getDeclaredMethods();
        List<String> declared = new ArrayList<>();
        for (java.lang.reflect.Method m : ms) {
            declared.add(m.getName());
        }
        assertFalse(declared.contains("read" + "Tree"),
                "前提变了须同步文档：McpJsonMapper 实测已含 readTree，D160 可撤销。实测方法集: " + declared);
        assertFalse(declared.contains("valueTo" + "Tree"),
                "前提变了须同步文档：McpJsonMapper 实测已含 valueToTree，D160 可撤销。实测方法集: " + declared);
        assertTrue(declared.contains("readValue") && declared.contains("convertValue"),
                "接口应有方法集缺失，说明取到的是另一个类: " + declared);
    }
}
