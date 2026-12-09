package com.zl.d56.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §7 键位分界表、§9.1 L3、KP85、§0.5 第 3 条、§13 反例第 5 条。
 * 分层：§9.1 <b>L3 静态守卫</b>。
 *
 * <p><b>本代锁3 断言集要防的两件事</b>：
 * 一是 {@code app.mcp.*} 侵占 starter 命名空间（官方 Spring AI 2.x 有
 * {@code spring.ai.mcp.server.*} 一族键，写进本仓 yml 会让人误判"MCP 已由 starter 装配"，
 * 而本仓离线仓 0/14 根本没有 starter——这正是 §13 反例第 5 条的崩法）；
 * 二是本仓顶级 {@code app:} 重复（YAML 重复键会让后出现的整块覆盖前一块，
 * yml 内 L293-301 事故注释记载过同一形态，故顶级 app 唯一性必须先钉住）。</p>
 *
 * <p><b>自触发防护</b>：被禁的 starter 键串在本文件里是拼接出来的，
 * 因为本守卫扫描范围包含整个 yml；写成本体会让守卫命中自己。</p>
 */
class McpConfigNamespaceGuardTest {

    /** starter 侧键位前缀（拼接构造，避免字面量命中自身扫描尺）。 */
    private static final String STARTER_KEY_PREFIX = "spring" + "." + "ai" + "." + "mcp" + ".";

    private static List<String> ymlLines() throws Exception {
        File f = new File("src/main/resources/application.yml");
        assertTrue(f.isFile(), "application.yml 必须存在，路径基准应为模块 basedir");
        return Files.readAllLines(f.toPath());
    }

    /** 顶级键（第 1 列非空白且含冒号，排除注释与空行）。 */
    private static List<String> topLevelKeys(List<String> lines) {
        List<String> keys = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            Matcher m = Pattern.compile("^(\\S[\\w.-]*):").matcher(line);
            if (m.find()) {
                keys.add(m.group(1));
            }
        }
        return keys;
    }

    /** 取某个顶级键块的行区间 [start, end)。 */
    private static int[] blockOf(List<String> lines, String topLevelKey) {
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).matches("^" + Pattern.quote(topLevelKey) + ":.*")) {
                start = i;
                break;
            }
        }
        assertTrue(start >= 0, "顶级键不存在: " + topLevelKey);
        int end = lines.size();
        for (int i = start + 1; i < lines.size(); i++) {
            if (lines.get(i).matches("^\\S[\\w.-]*:.*")) {
                end = i;
                break;
            }
        }
        return new int[]{start, end};
    }

    @Test
    @DisplayName("KP85 yml 内 starter 键位命中数必须为 0（app.mcp 不得侵占 spring.ai.mcp 命名空间）")
    void starterNamespaceIsNotOccupied() throws Exception {
        String yml = String.join("\n", ymlLines());
        int hits = countOccurrences(yml, STARTER_KEY_PREFIX);
        assertEquals(0, hits,
                "yml 内 starter 键位命中必须为 0（本代走 SDK 直连，出现该键位即冒充 starter 已装配）");
        // 反向钉子：块归属正确——app 块内出现 mcp，spring 块内不得出现 mcp。
        List<String> lines = ymlLines();
        int[] springBlock = blockOf(lines, "spring");
        int[] appBlock = blockOf(lines, "app");
        String springText = String.join("\n", lines.subList(springBlock[0], springBlock[1])).toLowerCase();
        assertFalse(springText.contains("mcp"),
                "spring 顶级块内不得出现任何 mcp 键位（本代 MCP 全部归属 app.mcp）");
        String appText = String.join("\n", lines.subList(appBlock[0], appBlock[1])).toLowerCase();
        assertTrue(appText.contains("mcp:"), "app 顶级块内应存在 mcp 子键");
    }

    @Test
    @DisplayName("顶级键集合与 app 唯一性：本仓 app: 出现恰 1 次，防 YAML 重复键覆盖")
    void topLevelAppKeyIsUnique() throws Exception {
        List<String> lines = ymlLines();
        List<String> keys = topLevelKeys(lines);
        Set<String> distinct = new LinkedHashSet<>(keys);
        assertEquals(Set.of("server", "spring", "mybatis-plus", "app"), distinct,
                "D56 yml 顶级键集合应恰为既有 4 个；新增顶级键属越界改动，须先获授权");
        long appCount = keys.stream().filter("app"::equals).count();
        assertEquals(1L, appCount,
                "顶级 app: 必须唯一——重复会让后块整体覆盖前块（yml 内事故注释记载过同一崩法）");
    }

    @Test
    @DisplayName("app.mcp 子键集合冻结：仅 {enabled, transport, server, client}，且嵌在 app 下")
    void appMcpSubKeysAreFrozen() throws Exception {
        List<String> lines = ymlLines();
        int[] appBlock = blockOf(lines, "app");
        int mcpLine = -1;
        for (int i = appBlock[0] + 1; i < appBlock[1]; i++) {
            if (lines.get(i).matches("^  mcp:\\s*$")) {
                mcpLine = i;
                break;
            }
        }
        assertTrue(mcpLine > 0, "mcp: 必须作为 app 的二级键（缩进恰 2 空格）存在；"
                + "若它落在 app.ai 之下，则键位分界表与 @ConfigurationProperties 前缀不再同源");

        int end = appBlock[1];
        for (int i = mcpLine + 1; i < appBlock[1]; i++) {
            if (lines.get(i).matches("^  [\\w.-]+:.*")) {
                end = i;
                break;
            }
        }
        Set<String> sub = new LinkedHashSet<>();
        for (int i = mcpLine + 1; i < end; i++) {
            Matcher m = Pattern.compile("^    ([\\w.-]+):").matcher(lines.get(i));
            if (m.find()) {
                sub.add(m.group(1));
            }
        }
        assertEquals(Set.of("enabled", "transport", "server", "client"), sub,
                "app.mcp 直接子键集合须与 §7 键位分界表全等");
    }

    @Test
    @DisplayName("键位与代码同源：@ConfigurationProperties 前缀、冻结默认值在 yml 与 Java 两侧一致")
    void keysAndDefaultsMatchCode() throws Exception {
        String yml = String.join("\n", ymlLines());
        String props = Files.readString(new File("src/main/java/com/zl/d56/mcp/McpLocalProperties.java").toPath());
        // 前缀字符串在两侧都必须以完整形态存在。
        assertTrue(props.contains("\"app.mcp\""),
                "McpLocalProperties 的绑定前缀必须是 app.mcp，否则 yml 段与代码脱钩");
        assertTrue(yml.contains("name: ${D56_MCP_SERVER_NAME:d56-local-server}"),
                "server.name 默认值须与 McpLocalSpec.SERVER_NAME 全等");
        assertTrue(yml.contains("version: ${D56_MCP_SERVER_VERSION:1.0.0}"),
                "server.version 默认值须与 McpLocalSpec.SERVER_VERSION 全等");
        assertTrue(yml.contains("request-timeout-ms: ${D56_MCP_TIMEOUT_MS:20000}"),
                "request-timeout 默认值须与 McpLocalSpec.DEFAULT_REQUEST_TIMEOUT_MS 全等");
        assertEquals("d56-local-server", McpLocalSpec.SERVER_NAME);
        assertEquals("1.0.0", McpLocalSpec.SERVER_VERSION);
        assertEquals(20000L, McpLocalSpec.DEFAULT_REQUEST_TIMEOUT_MS);
        // 实测纠偏：本仓写的是 @ConfigurationProperties(prefix = "app.mcp")，
        // value() 与 prefix() 是互为别名但<b>各自独立返回</b>——反射取 value() 得空串。
        // 因此必须读 prefix()，否则会得出"注解没写前缀"的假结论。
        org.springframework.boot.context.properties.ConfigurationProperties ann = McpLocalProperties.class
                .getAnnotation(org.springframework.boot.context.properties.ConfigurationProperties.class);
        assertNotNull(ann, "McpLocalProperties 必须带 @ConfigurationProperties，否则 yml 段根本不会被绑定");
        assertEquals("app.mcp", ann.prefix(),
                "注解 prefix 与键位分界表登记值必须逐字相同");
        assertEquals("", ann.value(),
                "留痕：value() 未被显式赋值（本代用 prefix 形态），二者不可混用口径");
        assertFalse(yml.contains("D56_MCP_DB_PASSWORD"),
                "数据库口令不得以 yml 默认值形态出现（禁明文密钥，走环境变量注入）");
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0;
        int i = text.indexOf(needle);
        while (i >= 0) {
            n++;
            i = text.indexOf(needle, i + needle.length());
        }
        return n;
    }
}
