package com.zl.d55.tool;

import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U5 守卫一致性与零漂移静态锁（需求③的「可复核面」）。
 *
 * <p>本类不验运行行为（运行面由 U1–U4 承担），只锁四件事：
 * ①H43 的<b>接线形态</b>——判据必须集中在裁决点，禁散落成六个各写一遍的 if；
 * ②<b>封闭面未被扩大</b>——ToolOutcome 仍七值、错误码仍四族、未新增枚举常量；
 * ③<b>基线零漂移</b>——端点数、权限守卫数、冻结哈希与本代开工实测值一致（DoD-11）；
 * ④<b>跨线禁令未被违反</b>——SQL/DDL/夹具面禁表字面量恒 0。</p>
 *
 * <p>凡"扫源码得 0 命中"的断言，本类一律附<b>第二把尺</b>（同一事实的另一种数法）互证：
 * L0 铁律规定命中 0 与命令报错同属可疑结果，单尺零命中不得作为通过结论。</p>
 */
class D55ResilienceGuardTest {

    private static final Pattern GUARD_IMPORT =
            Pattern.compile("(?m)^\\s*import\\s+[^;]*wai" + "tility[^;]*;");

    private static final List<String> D55_NEW_CLASSES = List.of(
            "D55DeadlineGovernanceTest", "D55RetryPolicyTest", "D55LoopBoundTest",
            "D55FaultInjectionTest", "D55ResilienceGuardTest", "D55ResilienceContextSliceTest");

    private static Path moduleRoot() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && p != null; i++, p = p.getParent()) {
            Path candidate = p.resolve("D55/D55_MCP_PAVB");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("模块根定位失败");
    }

    private static String tes() throws IOException {
        return Files.readString(moduleRoot().resolve("src/main/java/com/zl/d55/tool/ToolExecutionService.java"),
                StandardCharsets.UTF_8);
    }

    private static List<Path> javaFiles(String relativeDir) throws IOException {
        try (Stream<Path> stream = Files.walk(moduleRoot().resolve(relativeDir))) {
            return stream.filter(Files::isRegularFile).filter(f -> f.toString().endsWith(".java")).toList();
        }
    }

    /**
     * 计数前一律按字节读取再解码。
     *
     * <p>此处刻意不用 Files.readString(.., UTF_8)：夹具目录里混有 PDF 二进制件，
     * 严格 UTF-8 解码会抛 MalformedInputException——把「尺子撑不住」写成红、或写成跳过都是错的。
     * 改按 ISO-8859-1 单字节映射：该解码对任意字节序列都不会失败，
     * 而本断言要找的是纯 ASCII 表名，任何编码下其字节形态都不变，故不产生漏判。</p>
     */
    private static int countMatches(Path file, Pattern pattern) throws IOException {
        String src = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        var matcher = pattern.matcher(src);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static String sha256(Path file) throws Exception {
        return toHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    private static String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    // ==================== ①H43 接线形态 ====================

    @Test
    @DisplayName("RG-01 裁决点唯一：runGuarded 定义一处、六工具调用点全部下传 meta.sideEffect()")
    void sideEffectIsPlumbedAtEveryCallSite() throws Exception {
        String src = tes();
        assertEquals(1, occurrences(src, "private <X> GuardedRun<X> runGuarded("),
                "重试裁决点若被复制成两个，副作用闸会出现两套语义");
        assertEquals(6, occurrences(src, "runGuarded(call"),
                "在册六工具应各一处调用，多或少都说明注册表与闸不同步");
        for (String tool : List.of("toolName, meta.sideEffect()",
                "ToolNames.SEARCH_FAULT_MANUAL, meta.sideEffect()",
                "ToolNames.QUERY_MAINTENANCE_TICKET,",
                "ToolNames.QUERY_SPARE_PART, meta.sideEffect()",
                "ToolNames.QUERY_SPARE_STOCK, meta.sideEffect()",
                "ToolNames.CREATE_TICKET_DRAFT, meta.sideEffect()")) {
            assertTrue(src.contains(tool), "调用点缺 meta.sideEffect() 下传：" + tool);
        }
        assertEquals(6, occurrences(src, "meta.sideEffect(),"), "六处下传计数与调用点必须相等");
    }

    @Test
    @DisplayName("RG-02 闸形配合取：重试判据是合取式，禁退化为单条件或散落 if")
    void retryConditionIsSingleConjunction() throws Exception {
        String src = tes();
        int start = src.indexOf("private <X> GuardedRun<X> runGuarded(");
        int end = src.indexOf("private record GuardedRun", start);
        assertTrue(start > 0 && end > start, "runGuarded 方法体边界定位失败，本用例结论不可用");
        String body = src.substring(start, end);
        assertEquals(1, occurrences(body, "&& retrySafe(sideEffect)"),
                "判据须为 outcome==BACKEND_FAIL && retrySafe(...) 的单一合取式");
        assertEquals(0, occurrences(body, "sideEffect.equals("),
                "出现 equals 分支即散落判断，违 H43②");
        assertTrue(body.contains("== ToolOutcome.BACKEND_FAIL &&"),
                "结果码条件不得被摘除——白名单不是重试的充分条件");
    }

    @Test
    @DisplayName("RG-03 白名单为显式常量集合且缺省拒绝方向正确")
    void whitelistShapeIsFailClosed() throws Exception {
        String src = tes();
        assertTrue(src.contains("Set<String> RETRY_SAFE_SIDE_EFFECTS = Set.of("),
                "白名单必须是显式常量集合");
        assertTrue(src.contains("sideEffect != null && RETRY_SAFE_SIDE_EFFECTS.contains(sideEffect)"),
                "缺省拒绝形态：null 与未知值同判不可重试");
        assertEquals(2, ToolExecutionService.RETRY_SAFE_SIDE_EFFECTS.size());
    }

    @Test
    @DisplayName("RG-04 口头契约已升级为代码判定（D74 收尾核验：裁决点留 H43 锚）")
    void formerVerbalContractIsNowEnforced() throws Exception {
        String src = tes();
        int start = src.indexOf("private <X> GuardedRun<X> runGuarded(");
        String body = src.substring(start, src.indexOf("private record GuardedRun", start));
        assertTrue(body.contains("H43"), "裁决点须留 H43 锚，便于下代定位判据来源");
        assertTrue(body.contains("D74"), "偏差编号同处留痕，禁只留结论不留出处");
    }

    @Test
    @DisplayName("RG-05 两处口头契约注释已回填实际判据，禁注释与代码各说一套")
    void commentsPointAtRealGate() throws Exception {
        String src = tes();
        assertTrue(src.contains("retrySafe(String)"),
                "T3/T4 支路注释须指向真实判定入口");
        long mentions = Pattern.compile("sideEffect=NONE").matcher(src).results().count();
        assertTrue(mentions >= 2, "注释保留 sideEffect=NONE 归因的同时须标注已代码化，实测=" + mentions);
    }

    // ==================== ②封闭面未被扩大 ====================

    @Test
    @DisplayName("RG-06 ToolOutcome 仍封闭七值（H43 未借机扩枚举，L1 熔断项）")
    void outcomeEnumStillSevenValues() {
        ToolOutcome[] values = ToolOutcome.values();
        assertEquals(7, values.length, "扩 ToolOutcome 属 L1 硬熔断，须显式授权");
        List<String> names = new ArrayList<>();
        for (ToolOutcome value : values) {
            names.add(value.name());
        }
        assertEquals(List.of("SUCCESS", "EMPTY", "DENIED", "TIMEOUT", "INVALID_ARGS",
                "BACKEND_FAIL", "DISABLED"), names, "枚举顺序与取值不得改动");
    }

    @Test
    @DisplayName("RG-07 错误码族未新增：TES 内码字面量仅 4001/4030/5000/5002 四族")
    void noNewErrorCodeIntroduced() throws Exception {
        String src = tes();
        List<String> codes = new ArrayList<>();
        var matcher = Pattern.compile("\"(4\\d{3}|5\\d{3})\"").matcher(src);
        while (matcher.find()) {
            if (!codes.contains(matcher.group(1))) {
                codes.add(matcher.group(1));
            }
        }
        assertTrue(List.of("4001", "4030", "5000", "5002").containsAll(codes),
                "出现第五族码即未授权变更，实测=" + codes);
        assertTrue(src.contains("TIMEOUT_CODE = \"5002\""),
                "超时码仍走 5002 族（H19 禁造新码；常量为 private，故以源码文本取证）");
    }

    @Test
    @DisplayName("RG-08 副作用取值域未被扩大（仍是 ToolRiskMetadata 的在册字符串）")
    void sideEffectDomainUnchanged() {
        Map<String, Integer> distinct = new LinkedHashMap<>();
        for (ToolRiskMetadata meta : List.of(ToolRiskMetadata.T1_DEVICE_STATUS,
                ToolRiskMetadata.T2_FAULT_MANUAL, ToolRiskMetadata.T3_MAINTENANCE_TICKET,
                ToolRiskMetadata.T4_SPARE_PART, ToolRiskMetadata.T5_SPARE_STOCK,
                ToolRiskMetadata.T6_TICKET_DRAFT, ToolRiskMetadata.UNKNOWN_METADATA)) {
            distinct.merge(meta.sideEffect(), 1, Integer::sum);
        }
        assertEquals(Map.of("NONE", 5, "DRAFT_ONLY", 1, "UNKNOWN", 1), distinct,
                "取值分布须与七个实例逐一对应；sideEffect 是 String 字段而非枚举（偏差登记 D76）");
    }

    // ==================== ③基线零漂移（DoD-11） ====================

    @Test
    @DisplayName("RG-09 端点基线仍 59（方法级五类映射计数，类级 @RequestMapping 前缀不计入）")
    void endpointBaselineHolds() throws Exception {
        Pattern methodLevel =
                Pattern.compile("@(Get|Post|Put|Delete|Patch)Mapping");
        int total = 0;
        for (Path file : javaFiles("src/main/java")) {
            total += countMatches(file, methodLevel);
        }
        assertEquals(59, total, "端点数漂移即本代动了公共接口面，须回退或另行授权");
        Pattern classLevel = Pattern.compile("@RequestMapping");
        int prefixes = 0;
        for (Path file : javaFiles("src/main/java")) {
            prefixes += countMatches(file, classLevel);
        }
        assertEquals(21, prefixes, "控制器类数即前缀数，两把尺须同时成立");
        assertEquals(80, total + prefixes, "本代早期误用 80 作端点数（把类级前缀计入），此处固化正确口径");
    }

    @Test
    @DisplayName("RG-10 权限守卫基线：调用点 15 次/9 文件，含定义处 16 次/10 文件")
    void adminGuardBaselineHolds() throws Exception {
        Pattern usage = Pattern.compile("requireAdmin");
        int occurrencesTotal = 0;
        int filesTotal = 0;
        int definitionSites = 0;
        for (Path file : javaFiles("src/main/java")) {
            int hits = countMatches(file, usage);
            if (hits > 0) {
                filesTotal++;
                occurrencesTotal += hits;
            }
            String src = Files.readString(file, StandardCharsets.UTF_8);
            if (src.contains("public void requireAdmin(")) {
                definitionSites++;
            }
        }
        assertEquals(16, occurrencesTotal);
        assertEquals(10, filesTotal);
        assertEquals(1, definitionSites, "定义处唯一，其余为调用点");
        assertEquals(15, occurrencesTotal - definitionSites,
                "调用点计数须单列（任务书 D80 的 9 文件口径即「仅调用点文件」，属混口径）");
    }

    @Test
    @DisplayName("RG-11 冻结面哈希逐字节不变（六 schema + 工具定义工厂）")
    void frozenHashesUnchanged() throws Exception {
        // D132：b644bb0 骨架迁移把三件的代际字样 d54→d55 等长改写，语义面未动、字节面已变，故重锚：
        // 两 schema 各仅 1 行 $id 变化（create_ticket_draft / query_spare_stock），逐行核对 properties、
        // required、type、enum 零差异；工厂件仅 package/import/注释 9 行变化、行数 204 不变。
        // 其余四件哈希与源逐位相同，锚未动。
        // D135 二次重锚（2026-12-08 用户裁决破例改注释面）：工厂件仅注释文本变化、代码语义零改动，
        // 逐处 diff 与字节增量见 docs\evidence\D55\r01\comment-fix-d135.txt；六 schema 锚未受牵连。
        Map<String, String> baseline = new LinkedHashMap<>();
        baseline.put("src/main/resources/tools/create_ticket_draft.schema.json",
                "bb91d697a53e344f3c8a9974206fd9fd038b6adb8a455e037224cf8b9df707d7");
        baseline.put("src/main/resources/tools/get_device_status.schema.json",
                "06d3024fe1b6ce43233e6f770bd5da31fa5e9ff86cce4ee4a80f53d7c1004e28");
        baseline.put("src/main/resources/tools/query_maintenance_ticket.schema.json",
                "82eac28fbb2243656ecf4aacf869b8bba9cfcae42cdb8d5e28be3b65d7d9e8ff");
        baseline.put("src/main/resources/tools/query_spare_part.schema.json",
                "ab7ae9f37c497cc1c9b6e29ceb6375be282c0458e1b74b493a1e7966f4364ea2");
        baseline.put("src/main/resources/tools/query_spare_stock.schema.json",
                "27a0d063788f9d9786aaf339fcd19cd32d6107873d5d53c3e37ff61465811bdd");
        baseline.put("src/main/resources/tools/search_fault_manual.schema.json",
                "fd51cb5a84afce85f4734d822f74e300032974bebad567acac40d1c086246c27");
        baseline.put("src/main/java/com/zl/d55/tool/ToolDefinitionFactory.java",
                "32f1595d6f240fdd33cc036f9d9cede1618903626b39264becd709ba09dbeac0");
        for (Map.Entry<String, String> entry : baseline.entrySet()) {
            assertEquals(entry.getValue(), sha256(moduleRoot().resolve(entry.getKey())),
                    entry.getKey() + " 冻结件被改动（H51 硬熔断面）");
        }
        assertEquals(7, baseline.size(), "冻结面清单须为六 schema + 一工厂件");
    }

    @Test
    @DisplayName("RG-12 跨线禁表在 SQL/DDL/夹具面恒 0，且另附两把尺互证")
    void crossLineTablesAbsentFromSqlAndFixtures() throws Exception {
        List<Path> scoped = new ArrayList<>();
        Path db = moduleRoot().resolve("src/main/resources/db");
        try (Stream<Path> stream = Files.walk(db)) {
            stream.filter(f -> f.toString().endsWith(".sql")).forEach(scoped::add);
        }
        Path fixtures = moduleRoot().resolve("src/test/resources/d55-table-fixtures");
        try (Stream<Path> stream = Files.walk(fixtures)) {
            stream.filter(Files::isRegularFile).forEach(scoped::add);
        }
        assertTrue(scoped.size() >= 11, "SQL 面作用域过小说明定位失败，实测=" + scoped.size());
        for (String forbidden : List.of("two_ticket_draft", "order_info", "maintenance_ticket",
                "ai_m1_stock")) {
            int hits = 0;
            for (Path file : scoped) {
                hits += countMatches(file, Pattern.compile(Pattern.quote(forbidden)));
            }
            assertEquals(0, hits, forbidden + " 在本代 SQL/DDL/夹具面出现（H52 违例）");
        }
        // 第二把尺：夹具目录名与内容同时核，防「文件在但正则没读到」的假 0
        try (Stream<Path> stream = Files.walk(fixtures)) {
            long pdfs = stream.filter(f -> f.toString().endsWith(".pdf")).count();
            assertTrue(pdfs >= 7, "夹具 PDF 数异常，计数尺失效风险，实测=" + pdfs);
        }
    }

    @Test
    @DisplayName("RG-13 全测试树无等待库 import（本代六类与迁移件同尺，扫 import 行而非散文）")
    void noWaitingLibraryImportedAnywhere() throws Exception {
        int imports = 0;
        for (Path file : javaFiles("src/test/java")) {
            String src = Files.readString(file, StandardCharsets.UTF_8);
            if (GUARD_IMPORT.matcher(src).find()) {
                imports++;
            }
        }
        assertEquals(0, imports,
                "§5.2 硬约束：同步一律 JDK 原语三件套（散文里出现的「禁 awaitility」字样不计入本尺）");
        long latchUsers = 0;
        for (Path file : javaFiles("src/test/java")) {
            if (Files.readString(file, StandardCharsets.UTF_8).contains("CountDownLatch")) {
                latchUsers++;
            }
        }
        assertTrue(latchUsers >= 5, "JDK 原语确有在用（否则上一条 0 命中可能只是尺子失效）：" + latchUsers);
    }

    @Test
    @DisplayName("RG-14 本代六类在册且用例总数达下限 84（类名逐字对齐任务书 §5.1）")
    void newSixClassesMeetFloor() throws Exception {
        int tests = 0;
        for (String name : D55_NEW_CLASSES) {
            Path file = moduleRoot().resolve("src/test/java/com/zl/d55/tool/" + name + ".java");
            assertTrue(Files.isRegularFile(file), "六类缺一：" + name);
            int hits = countMatches(file, Pattern.compile("@Test"));
            assertTrue(hits > 0, name + " 无 @Test");
            tests += hits;
        }
        assertTrue(tests >= 84, "本代新写用例下限 84，实测=" + tests);
    }

    @Test
    @DisplayName("RG-15 本代不改 pom、不增依赖：两 pom 字节数与本代开工实测一致")
    void pomsUnchanged() throws Exception {
        Path modulePom = moduleRoot().resolve("pom.xml");
        // D55 重锚（本代开工现算值，RG-15 语义不变：本代未触任何依赖）：模块 pom 8,851B、根 pom 6,240B，
        // 与开工扫描件 D55-taskbook-scan-facts.md 的 F-18 逐字相同；依赖面 21 条、plugin 2 条对账差集 0
        // （对账件见 evidence/D55/r01/dependency-availability.txt）。
        // 注：前代由 D53 串长推算 8,852B/6,244B 的算式已失效——b644bb0 骨架把模块目录写成
        // D55_MCP_PAVB（12 字符），而推算前提是 D55_ToolCalling_SA（18 字符）（偏差 D131）。
        assertEquals(8851L, Files.size(modulePom),
                "模块 pom 字节数漂移即依赖被改动（本代需求未触依赖，A-24 属纯源码守卫）");
        Path parentPom = moduleRoot().getParent().resolve("pom.xml");
        assertEquals(6240L, Files.size(parentPom), "根 pom 字节数漂移同上");
        String src = Files.readString(modulePom, StandardCharsets.UTF_8);
        assertFalse(src.contains("awaitility"), "禁借本代需求新增等待库依赖");
    }

    @Test
    @DisplayName("RG-16 治理闸三分支终态互不互洗（次数/并发/链级各归其位）")
    void threeGuardsKeepDistinctTerminalStates() throws Exception {
        String src = tes();
        assertTrue(src.contains("RESOURCE_GUARD tool=") && src.contains("CONCURRENCY_GUARD tool="),
                "两闸日志锚在位");
        // 主源码里该标识只以「Java 字符串字面量内的转义引号」形态出现（"\"CHAIN_BUDGET\""），
        // 直接用 "\"CHAIN_BUDGET\"" 作 needle 会因转义层级错配而恒 false（本轮真实踩过）。
        assertTrue(src.contains("CHAIN_BUDGET"), "链级闸标识在位");
        assertTrue(src.contains("\\\"CHAIN_BUDGET\\\""),
                "链级 payload 须保持转义 JSON 串形态，改成裸串即模型侧解析破口");
        int resourceIndex = src.indexOf("RESOURCE_GUARD tool=");
        String resourceBranch = src.substring(resourceIndex, src.indexOf("CONCURRENCY_GUARD tool=", resourceIndex));
        assertTrue(resourceBranch.contains("ToolOutcome.BACKEND_FAIL")
                        && !resourceBranch.contains("ToolOutcome.DENIED"),
                "次数闸终态被改成 DENIED 即改既有契约（H21 基线禁改）");
        int concurrencyIndex = src.indexOf("CONCURRENCY_GUARD tool=", resourceIndex);
        assertTrue(concurrencyIndex > resourceIndex, "并发闸裁决块须排在次数闸之后，边界定位依赖该顺序");
        String concurrencyBranch = src.substring(concurrencyIndex,
                Math.min(concurrencyIndex + 900, src.length()));
        assertTrue(concurrencyBranch.contains("ToolOutcome.DENIED"),
                "并发闸须落 DENIED+denyCode（H19，禁落 5000 族）");
    }

    @Test
    @DisplayName("RG-17 占位符无默认值处仍为 3（fail-fast 面未被擅自补默认值）")
    void failFastPlaceholdersUnchanged() throws Exception {
        // 字符类必须含连字符：键名 max-wall-ms / window-seconds / reconcile-cron 皆带 '-'，
        // 漏写会让本尺恒 0 命中而把「fail-fast 面」判空（本轮真实踩过，属尺子失效非代码失效）。
        Pattern noDefault = Pattern.compile("\\$\\{[A-Za-z0-9_.\\-]+\\}");
        List<String> hits = new ArrayList<>();
        for (Path file : javaFiles("src/main/java")) {
            String src = Files.readString(file, StandardCharsets.UTF_8);
            var matcher = noDefault.matcher(src);
            while (matcher.find()) {
                hits.add(file.getFileName() + " :: " + matcher.group());
            }
        }
        assertTrue(hits.stream().anyMatch(h -> h.contains("ToolGuardConfigurer.java")
                        && h.contains("app.tool.chain.max-wall-ms")),
                "链级预算键须保持无默认值（DEF-B 裁定），实测命中=" + hits);
        assertEquals(3, hits.size(), "无默认值占位符数与本代开工实测须一致：" + hits);
    }

    @Test
    @DisplayName("RG-18 空洞类排版缺陷只登记不擅改（H51 命中面未被触碰；工厂件仅按 D135 改注释并重锚）")
    void blankTokenDefectsAreRegisteredNotEdited() throws Exception {
        String meta = Files.readString(
                moduleRoot().resolve("src/main/java/com/zl/d55/tool/meta/ToolRiskMetadata.java"),
                StandardCharsets.UTF_8);
        assertTrue(meta.contains("T5 实例： 授权②新增") || meta.contains("T5 实例：授权②新增"),
                "ToolRiskMetadata 属 H51 冻结面，本代不得改写其注释文本");
        assertEquals("32f1595d6f240fdd33cc036f9d9cede1618903626b39264becd709ba09dbeac0",
                sha256(moduleRoot().resolve("src/main/java/com/zl/d55/tool/ToolDefinitionFactory.java")),
                "工厂件冻结哈希不变=空洞回填未被擅自动手（回填词非唯一，自动回填必写错）；本值系 D135 注释面修正后重锚（2026-12-08 用户裁决破例，仅改注释文本，代码语义零改动）");
    }

    @Test
    @DisplayName("RG-19 主源码改动面白名单：TES + D135 注释面 5 件（禁无关注入）")
    void mainSourceChangeSetIsWhitelisted() throws Exception {
        Path source = moduleRoot().resolve("src/main/java/com/zl/d55/tool/ToolExecutionService.java");
        assertTrue(Files.isRegularFile(source));
        long bytes = Files.size(source);
        long baseline = 61827L;
        assertTrue(bytes > baseline,
                "TES 须含 H43 增量（改前 61,827B，现=" + bytes + "B）");
        assertTrue(bytes - baseline < 6000L,
                "单守卫增量超 6KB 说明夹带了无关改动，现增量=" + (bytes - baseline) + "B");
        assertNotNull(ToolOutcome.valueOf("BACKEND_FAIL"));
        // D135 闭合尺（2026-12-08 用户裁决改注释面后加装）：主源码不得再残留「指向从未存在的台账件」的旧指针形态。
        // 尺形采指针形态而非裸文件名——更正说明文字本身合法提及该文件名，用裸串会误伤（S-101 同族教训）。
        Path mainDir = moduleRoot().resolve("src/main/java/com/zl/d55");
        for (String form : new String[] {"{@code probe\\d55-protocol.json}", "登记于 d55-protocol.json",
                "见 d55-protocol.json", "与双文档登记"}) {
            try (Stream<Path> walk = Files.walk(mainDir)) {
                for (Path p : walk.filter(x -> x.toString().endsWith(".java")).toList()) {
                    assertFalse(Files.readString(p).contains(form),
                            "主源码残留虚假台账指针形态「" + form + "」 @ " + p.getFileName());
                }
            }
        }
        // 仅三件注释登记 SHA，故只这三件须指向真实台账；ToolContextKeys / ToolDescriptor 的注释登记的是
        // 键形态与文档面（不含 SHA），强加同一尺会造成假红——尺与语义须一一对应。
        for (String name : new String[] {"tool/ToolDefinitionFactory.java", "tool/ToolRegistry.java",
                "tool/ToolExecutionService.java"}) {
            assertTrue(Files.readString(mainDir.resolve(name)).contains("schema-sha256-r01.txt"),
                    name + " 未指向真实 SHA 台账 schema-sha256-r01.txt");
        }
    }

    @Test
    @DisplayName("RG-20 交付件行尾纪律：本代新增六类须为纯 LF（对齐同目录前代件）")
    void newTestClassesUseLfOnly() throws Exception {
        for (String name : D55_NEW_CLASSES) {
            Path file = moduleRoot().resolve("src/test/java/com/zl/d55/tool/" + name + ".java");
            String raw = Files.readString(file);
            assertFalse(raw.contains("\r"), name + " 含 CR，须按 LF 口径重写");
        }
    }

    private static int occurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
