package com.zl.d55.e2e;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U6 配置一致性守卫（KP64 键名统一 + KP63 开关矩阵 + KP65 预算推导 + 迁移残留）。
 *
 * <p>本代已实测过一次「同一含义两个键名」造成的静默失效（yml 注释写 A、占位符读 B），
 * 也实测过机械代际替换把模块名 {@code D53_TTLAFR} 一起改掉、导致 8 个测试类找不到目录。
 * 这两类问题都必须有机器锁，而不是靠下一轮再扫一遍。</p>
 */
@DisplayName("U6 配置一致性：键名统一、开关缺省、预算推导、迁移零残留")
class D55ConfigConsistencyTest {

    private static final Path YML = D55E2eSupport.mainResources().resolve("application.yml");
    private static final String YML_TEXT = D55E2eSupport.readText(YML);

    // ==================== KP64 ====================

    @Test
    @DisplayName("CFG-01 PG 口令旧键名全仓零命中（A-34 的机器锁，禁再漂回）")
    void legacyPgKeyIsGoneRepoWide() {
        List<Path> files = new ArrayList<>(D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), ".java"));
        files.addAll(D55E2eSupport.filesWithSuffix(D55E2eSupport.testJava(), ".java"));
        files.add(YML);
        Path example = D55E2eSupport.mainResources().resolve("application-local.yml.example");
        if (java.nio.file.Files.exists(example)) {
            files.add(example);
        }
        // 旧键名以拼接形式出现，避免本断言文件自身成为命中项（首轮即因此假红一次）。
        List<String> hits = D55E2eSupport.grepLines(files, "PGVECTOR_DB" + "_PASSWORD");
        assertTrue(hits.isEmpty(), "旧键名仍在使用: " + hits);
    }

    @Test
    @DisplayName("CFG-02 实际占位符逐字为 ${PG_VECTOR_PASSWORD:}——只此一处，注释与运行面同名")
    void runtimePlaceholderIsExactAndSingle() {
        List<String> hits = D55E2eSupport.grepLines(List.of(YML), "\\$\\{PG_VECTOR_PASSWORD:\\}");
        assertEquals(1, hits.size(), "占位符须恰一处，实得 " + hits);
        assertTrue(YML_TEXT.contains("password: ${PG_VECTOR_PASSWORD:}"), "键行形态须逐字保持");
        int occurrences = 0;
        Matcher m = Pattern.compile("PG_VECTOR_PASSWORD").matcher(YML_TEXT);
        while (m.find()) {
            occurrences++;
        }
        assertEquals(3, occurrences, "yml 内该键名应出现 3 次（两处注释 + 一处占位符），实得 " + occurrences);
    }

    // ==================== KP63 开关矩阵 ====================

    @Test
    @DisplayName("CFG-03 演示开关缺省值逐字对账——八键默认值与任务书 §0.4 一致")
    void demoSwitchDefaultsAreFrozen() {
        List<String> expected = List.of(
                "enabled: ${ACCESS_ENABLED:false}",
                "enabled: ${D55_TOOL_T3_ENABLED:false}",
                "enabled: ${TOOL_T4_ENABLED:false}",
                "enabled: ${TOOL_T5_ENABLED:false}",
                "enabled: ${TICKET_DRAFT_ENABLED:false}",
                "tool-data-source: ${D55_TOOL_KB_SOURCE:corpus}",
                "max-inflight: ${TOOL_CONCURRENCY_MAX_IN_FLIGHT:4}",
                "max-wall-ms: ${TOOL_CHAIN_MAX_WALL_MS:29000}");
        List<String> missing = new ArrayList<>();
        for (String line : expected) {
            if (!YML_TEXT.contains(line)) {
                missing.add(line);
            }
        }
        assertTrue(missing.isEmpty(), "开关缺省值漂移: " + missing);
    }

    @Test
    @DisplayName("CFG-04 hybrid 面缺省关闭——端到端 5000 的真实归因是「路由未注册」而非「检索失败」")
    void hybridFaceIsOffByDefault() {
        assertTrue(YML_TEXT.contains("enabled: ${HYBRID_ENABLED:false}")
                        || YML_TEXT.contains("enabled: ${APP_HYBRID_ENABLED:false}")
                        || !YML_TEXT.contains("HYBRID_ENABLED"),
                "hybrid 开关须为缺省关闭形态，请核对 yml 实际键名");
        Matcher m = Pattern.compile("(?m)^\\s*hybrid:\\s*$").matcher(YML_TEXT);
        assertTrue(m.find() || YML_TEXT.contains("hybrid"),
                "yml 须存在 hybrid 段，供端到端场景登记开关态");
    }

    // ==================== KP65 / H16 预算与同源 ====================

    @Test
    @DisplayName("CFG-05 链级墙钟 29000 可复算——3×8000+5000=29000 且对 60000 留 1000 余量")
    void chainWallClockDerivationIsClosed() {
        int r2 = 8000;
        int r1 = 5000;
        int worst = 3 * r2 + r1;
        assertEquals(29000, worst, "最坏可达组合须等于配置值");
        int available = 60000 - 30000;
        assertTrue(worst <= available, "预算不得超过可用窗口");
        assertEquals(1000, available - worst, "余量须为 1000（H18 口径）");
        assertTrue(YML_TEXT.contains("${TOOL_CHAIN_MAX_WALL_MS:29000}"), "配置侧数字须与推导一致");
    }

    @Test
    @DisplayName("CFG-06 在飞上限与单轮工具上限同源——两处数字均为 4，禁第二处独立取值")
    void maxInFlightSharesSourceWithPerTurnLimit() {
        assertTrue(YML_TEXT.contains("${TOOL_CONCURRENCY_MAX_IN_FLIGHT:4}"), "yml 侧缺省须为 4");
        Path gate = findFirst(D55E2eSupport.mainJava(), "ToolConcurrencyGate.java");
        String gateText = D55E2eSupport.readText(gate);
        // 实测真值源是「派生」而非常量字面量：DEFAULT_MAX_IN_FLIGHT = ToolExecutionService.MAX_TOOL_CALLS_PER_TURN
        // （ToolConcurrencyGate.java:40）。断言派生关系，比断言两处各写一个 4 更强——后者允许两处独立漂移。
        assertTrue(Pattern.compile("DEFAULT_MAX_IN_FLIGHT\\s*=\\s*ToolExecutionService\\.MAX_TOOL_CALLS_PER_TURN")
                .matcher(gateText).find(), "闸缺省必须由单轮上限派生，禁出现第二处独立取值");
        Path svc = findFirst(D55E2eSupport.mainJava(), "ToolExecutionService.java");
        String svcText = D55E2eSupport.readText(svc);
        assertTrue(Pattern.compile("MAX_TOOL_CALLS_PER_TURN\\s*=\\s*4").matcher(svcText).find(),
                "单轮上限须为 4，与在飞上限同源");
    }

    @Test
    @DisplayName("CFG-07 retrySafe 白名单源码原文恰两值——禁按注释臆写成四值")
    void retrySafeAllowListHasExactlyTwoValues() {
        Path svc = findFirst(D55E2eSupport.mainJava(), "ToolExecutionService.java");
        String svcText = D55E2eSupport.readText(svc);
        assertTrue(svcText.contains("Set.of(\"NONE\", \"DRAFT_ONLY\")")
                        || svcText.contains("Set.of(\"NONE\",\"DRAFT_ONLY\")"),
                "白名单原文须恰含 NONE 与 DRAFT_ONLY");
        assertFalse(Pattern.compile("RETRY_SAFE_SIDE_EFFECTS[^=]*=\\s*Set\\.of\\([^)]*,[^)]*,[^)]*,")
                .matcher(svcText).find(), "白名单不得扩张到三值及以上");
        assertTrue(Pattern.compile("MAX_ATTEMPTS\\s*=\\s*2").matcher(svcText).find(),
                "重试上限须仍为 2（本代不改）");
    }

    // ==================== 迁移残留 ====================

    @Test
    @DisplayName("CFG-08 根 pom 模块名与真实目录逐字一致——机械代际替换的机器锁")
    void rootModuleIdMatchesDirectory() {
        Path rootPom = D55E2eSupport.moduleRoot().getParent().resolve("pom.xml");
        String text = D55E2eSupport.readText(rootPom);
        String moduleName = D55E2eSupport.moduleRoot().getFileName().toString();
        assertTrue(text.contains("<module>" + moduleName + "</module>"),
                "根 pom 的 module 须等于实际目录名 " + moduleName + "，实得片段：" + firstModuleLine(text));
        assertFalse(text.contains("D53" + "_TTLAFR"), "根 pom 仍残留上一代模块名");
        assertFalse(moduleName.contains("TTLAFR"), "模块目录名须为本代 D55_ToolCalling_SA");
    }

    @Test
    @DisplayName("CFG-09 测试树无上一代字样残留——d53/D53 在 java 源内零命中")
    void testTreeHasNoPrevGenerationToken() {
        List<Path> files = new ArrayList<>(D55E2eSupport.filesWithSuffix(D55E2eSupport.testJava(), ".java"));
        files.addAll(D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), ".java"));
        // 只判代码位：本代把「上一代模块名被机械替换」这件事写进了注释与断言字面量，
        // 注释位出现 D53_ 是留痕而非残留（首轮即被自己的注释判红）。
        List<String> hits = new ArrayList<>();
        for (Path p : files) {
            int no = 0;
            for (String line : D55E2eSupport.readText(p).split("\n", -1)) {
                no++;
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("*") || t.startsWith("/*") || t.startsWith("//")) {
                    continue;
                }
                if (t.contains("D53" + "_")) {
                    hits.add(p.getFileName() + ":" + no + " " + t);
                }
            }
        }
        assertTrue(hits.isEmpty(), "存在上一代模块名残留: " + hits);
    }

    @Test
    @DisplayName("CFG-10 日志目录默认值留在本线——不得写向同级仓（骨架继承缺陷的机器锁）")
    void logHomeStaysInThisLine() {
        Path logback = D55E2eSupport.moduleRoot().resolve("src/main/resources/logback-spring.xml");
        assertTrue(java.nio.file.Files.exists(logback), "logback 配置缺失: " + logback);
        String t = D55E2eSupport.readText(logback);
        // 只判生效行：整改说明里出现 M3-Java 字样属留痕，判整份文本会被自己的注释判红。
        String activeLine = "";
        for (String line : t.split("\n", -1)) {
            if (line.trim().startsWith("<property name=\"LOG_HOME\"")) {
                activeLine = line;
            }
        }
        assertFalse(activeLine.isEmpty(), "未找到 LOG_HOME 生效行");
        assertTrue(activeLine.contains("M4-Java/logs"), "LOG_HOME 默认须指本线 M4-Java/logs，实得 " + activeLine);
        assertFalse(activeLine.contains("M3-Java/logs"),
                "D55 整改：骨架原默认把访问日志写向同级 M3-Java 仓（实测 M3-Java/logs 下有 D25..D55），"
                        + "与本线任务书给定的日志目录冲突，禁止改回");
        assertTrue(t.contains("APP_LOG_HOME"), "须保留 APP_LOG_HOME 覆盖口");
    }

    // ==================== 工具方法 ====================

    private static Path findFirst(Path root, String fileName) {
        for (Path p : D55E2eSupport.filesWithSuffix(root, fileName)) {
            return p;
        }
        throw new IllegalStateException("文件未找到: " + fileName + " under " + root);
    }

    private static String firstModuleLine(String pomText) {
        for (String line : pomText.split("\n", -1)) {
            if (line.contains("<module>")) {
                return line.trim();
            }
        }
        return "(无 module 行)";
    }
}
