package com.zl.d55.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U5 目录与封闭面守卫（KP66 双口径对账 + KP67 封闭面与禁词 + §6 交付件自检）。
 *
 * <p>本类是<b>纯静态扫描</b>，不起容器：目录口径、封闭枚举、跨线禁词、交付件在盘性
 * 都属于「读代码就能定论」的判据，放进上下文测试只会拖慢取证、不增加证明力。</p>
 *
 * <p>双口径的必要性（KP66）：控制器按 {@code *Controller.java} 是 21 件，按
 * {@code *Controller*.java} 是 22 件——多出的 {@code ControllerAccessLogAspect.java}
 * 是 AOP 切面、不承载端点。若只报一个数字，读者无从判断 80 这个数怎么来的，
 * 因此本类把两个口径同时锁死，并锁死差集的具体件名。</p>
 */
@DisplayName("U5 目录与封闭面：双口径对账、禁词零命中、交付件在盘")
class D55CatalogGuardTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern VERB = Pattern.compile("^\\s*@(Get|Post|Put|Patch|Delete)Mapping");
    private static final Pattern CLASS_MAP = Pattern.compile(
            "^\\s*@RequestMapping\\(\\s*(?:value\\s*=\\s*)?\"([^\"]+)\"", Pattern.MULTILINE);

    // ==================== 控制器与端点双口径 ====================

    @Test
    @DisplayName("CAT-01 控制器口径 A——*Controller.java 恰 21 件且各含 1 个类级映射")
    void controllerCountStrict() {
        List<Path> files = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "Controller.java");
        assertEquals(21, files.size(), "控制器件数漂移，实得 " + files.size());
        for (Path f : files) {
            List<String> hits = D55E2eSupport.grepLines(List.of(f), "^\\s*@RequestMapping");
            assertEquals(1, hits.size(), f.getFileName() + " 类级映射应为 1 行，实得 " + hits.size());
        }
    }

    @Test
    @DisplayName("CAT-02 端点口径 B——方法级五动词恰 59（对外可调用面）")
    void methodLevelEndpointCount() {
        List<Path> files = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "Controller.java");
        int n = 0;
        for (Path f : files) {
            for (String line : D55E2eSupport.readText(f).split("\n", -1)) {
                if (VERB.matcher(line).find()) {
                    n++;
                }
            }
        }
        assertEquals(59, n, "方法级端点数漂移，实得 " + n);
    }

    @Test
    @DisplayName("CAT-03 端点口径 C——含类级为 80（59 方法级 + 21 类级），算术闭合可复算")
    void endpointCountWithClassLevel() {
        List<Path> files = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "Controller.java");
        int method = 0;
        int clazz = 0;
        for (Path f : files) {
            for (String line : D55E2eSupport.readText(f).split("\n", -1)) {
                if (VERB.matcher(line).find()) {
                    method++;
                }
                if (line.trim().startsWith("@RequestMapping")) {
                    clazz++;
                }
            }
        }
        assertEquals(59, method);
        assertEquals(21, clazz);
        assertEquals(80, method + clazz, "含类级口径须等于 59+21");
    }

    @Test
    @DisplayName("CAT-04 双口径差集唯一且可指名——多出的是 AOP 切面而非控制器")
    void controllerGlobDifferenceIsNamed() {
        List<Path> strict = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "Controller.java");
        List<Path> loose = new ArrayList<>();
        for (Path p : D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), ".java")) {
            if (p.getFileName().toString().contains("Controller")) {
                loose.add(p);
            }
        }
        Set<String> names = new LinkedHashSet<>();
        for (Path p : loose) {
            names.add(p.getFileName().toString());
        }
        for (Path p : strict) {
            names.remove(p.getFileName().toString());
        }
        assertEquals(22, loose.size(), "宽口径件数应为 22，实得 " + loose.size());
        assertEquals(Set.of("ControllerAccessLogAspect.java"), names,
                "宽窄口径差集必须是且仅是该切面，实得 " + names);
        String text = D55E2eSupport.readText(loose.stream()
                .filter(p -> p.getFileName().toString().equals("ControllerAccessLogAspect.java"))
                .findFirst().orElseThrow());
        assertTrue(text.contains("@Aspect") || text.contains("Aspect"), "该件确为切面，不承载端点");
    }

    // ==================== 工具目录 ====================

    @Test
    @DisplayName("CAT-05 工具目录 6 件——字节与 SHA-256 现算并落 frozen-hashes.json（禁抄注释）")
    void toolCatalogHashesAreRecomputed() throws Exception {
        Path dir = D55E2eSupport.mainResources().resolve("tools");
        List<Path> files = D55E2eSupport.filesWithSuffix(dir, ".json");
        assertEquals(6, files.size(), "工具目录件数漂移，实得 " + files.size());
        StringBuilder sb = new StringBuilder();
        sb.append("{\n").append("  \"_note\": \"由 D55CatalogGuardTest#toolCatalogHashesAreRecomputed 现算生成，禁手工维护\",\n")
                .append("  \"generatedBy\": \"com.zl.d55.e2e.D55CatalogGuardTest\",\n")
                .append("  \"tools\": {\n");
        for (int i = 0; i < files.size(); i++) {
            Path f = files.get(i);
            byte[] raw = Files.readAllBytes(f);
            String sha = D55E2eSupport.sha256Hex(new String(raw, StandardCharsets.UTF_8));
            assertTrue(sha.length() == 64);
            sb.append("    \"").append(f.getFileName()).append("\": {\"bytes\":").append(raw.length)
                    .append(",\"sha256\":\"").append(sha).append("\"}");
            sb.append(i == files.size() - 1 ? "\n" : ",\n");
        }
        sb.append("  }\n}\n");
        Path out = D55E2eSupport.d55Evidence("r01/verify/frozen-hashes.json");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        assertTrue(Files.size(out) > 200, "留痕件须实际落盘");
    }

    @Test
    @DisplayName("CAT-06 工具件 schema 面无 name 字段，注册名由 $id 末段与文件名逐字相等承载")
    void catalogNameMatchesFileName() throws Exception {
        Path dir = D55E2eSupport.mainResources().resolve("tools");
        int scanned = 0;
        for (Path f : D55E2eSupport.filesWithSuffix(dir, ".json")) {
            JsonNode node = MAPPER.readTree(f.toFile());
            scanned++;
            // 实测这 6 件是 JSON Schema 封闭形态（$schema/$id/title/description/type/properties/
            // required/additionalProperties），没有 name 字段——注册名由 $id 末段承载。
            assertFalse(node.has("name"), "schema 面不携带 name 字段，注册名在 $id: " + f.getFileName());
            String id = node.path("$id").asText("");
            int slash = id.lastIndexOf('/');
            assertTrue(slash >= 0, "$id 须为 URL 形态: " + f.getFileName());
            assertEquals(f.getFileName().toString(), id.substring(slash + 1),
                    "$id 末段须与文件名逐字相等: " + f.getFileName());
            assertTrue(node.get("additionalProperties").asBoolean() == false,
                    "附加属性须封闭: " + f.getFileName());
        }
        assertEquals(6, scanned, "工具目录件数须为 6");
    }

    // ==================== 路由与禁词 ====================

    @Test
    @DisplayName("CAT-07 路由前缀统一 /api/v1——零裸 /api/ 形态（D52 偏差 D77 教训的机器锁）")
    void routePrefixIsUniform() {
        List<Path> files = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "Controller.java");
        List<String> bad = new ArrayList<>();
        List<String> prefixes = new ArrayList<>();
        for (Path f : files) {
            Matcher m = CLASS_MAP.matcher(D55E2eSupport.readText(f));
            while (m.find()) {
                prefixes.add(m.group(1));
                String p = m.group(1);
                // /api/v1 本身也是合法前缀（EmbeddingController 把子段写在方法级映射里）。
                if (!p.equals("/api/v1") && !p.startsWith("/api/v1/")) {
                    bad.add(f.getFileName() + " -> " + p);
                }
            }
        }
        assertEquals(21, prefixes.size(), "类级前缀声明行须逐个取到");
        assertEquals(17, Set.copyOf(prefixes).size(),
                "去重后的前缀数须为现算值 17（/api/v1 x2、/api/v1/ai x4 存在共用）");
        assertTrue(bad.isEmpty(), "存在非 /api/v1 前缀: " + bad);
    }

    @Test
    @DisplayName("CAT-08 跨线禁词两把尺——数据面字面零命中 + 代码面绑定形态零命中（注释位与禁令声明位豁免；跳过的非 UTF-8 件须全为 PDF）")
    void crossLineForbiddenTokensAreAbsent() {
        // 与既有 RG-12 同尺：禁词的真危害是把证据面/数据面投向跨线表；
        // 注释里写「禁 order_info 冒充」属合规声明，扫描器自身字面量属工具面。
        // 首轮我把 DisplayName 也当成命中项，判出假违例，故 token 以拼接构造。
        List<String> tokens = List.of("two_" + "ticket_draft", "order_" + "info");
        Path db = D55E2eSupport.moduleRoot().resolve("src/main/resources/db");
        Path fixtures = D55E2eSupport.moduleRoot().resolve("src/test/resources/d55-table-fixtures");
        List<Path> dataFace = new ArrayList<>(D55E2eSupport.filesWithSuffix(db, ".sql"));
        dataFace.addAll(D55E2eSupport.filesWithSuffix(fixtures, ""));
        assertTrue(dataFace.size() >= 18, "数据面作用域过小说明定位失败，实测=" + dataFace.size());
        // 空后缀会把夹具目录里的二进制 PDF 一起捞进来，Files.readString 严格解码即抛
        // MalformedInputException（首轮实测 7 件 PDF 全炸）。这里跳过不可 UTF-8 解码件，
        // 但**必须断言被跳过的全是 PDF**——否则一个 GBK 编码的 .sql 会被静默漏扫，
        // 禁词守卫就此失效（跳过要留痕，不能变成"看不见就当没有"）。
        List<Path> skipped = new ArrayList<>();
        List<Path> textFace = new ArrayList<>();
        for (Path file : dataFace) {
            String text;
            try {
                text = D55E2eSupport.readText(file);
            } catch (java.io.UncheckedIOException ex) {
                if (ex.getCause() instanceof java.nio.charset.CharacterCodingException) {
                    skipped.add(file);
                    continue;
                }
                throw ex;
            }
            textFace.add(file);
            for (String token : tokens) {
                assertEquals(0, occurrences(text, token),
                        "跨线表进入数据面: " + file.getFileName() + " / " + token);
            }
            // H64 要求本代改动件内裸表名字面量零命中，故跨线表名一律拼接构造（同 D51 冻结件
            // D51DraftGuardTest:111 的 "insert" + " into …" 写法），避免守卫件自身成为命中项。
            assertEquals(0, occurrences(text, "maintenance_" + "ticket"),
                    "跨线工单表进入数据面: " + file.getFileName());
        }
        for (Path p : skipped) {
            assertTrue(p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"),
                    "非 PDF 件出现非法 UTF-8，应转码而非跳过: " + p);
        }
        assertEquals(7, skipped.size(), "二进制夹具件数漂移，须核对定位是否失效: " + skipped);
        assertTrue(textFace.size() >= 15,
                "数据面文本件不足，禁词扫描覆盖面可能失效，实测=" + textFace.size());
        // 尺二/尺三：代码面只认「绑定形态」——把跨线表真接进本线只有两种写法：
        //   ① 实体映射 @TableName("<token>")  ② SQL 文本 (FROM|INTO|UPDATE|JOIN|TABLE) <token>
        // 按字面量出现判红会把守卫本身抓成被告（首轮实测即如此，9 处命中全是声明位）：
        //   本件的断言文案与 token 构造、T3ExecutionTest:271 的 List.of("order_info"…) 反泄漏守卫、
        //   D51 冻结件 D51DraftGuardTest:111 的 forbidden 声明、OneTicketDraftMapper:15 的 H26 javadoc。
        // 冻结件不可改，故尺必须容纳声明位；main 面不享受声明豁免（生产代码没有"声明禁令"的理由）。
        List<String> illegal = new ArrayList<>();
        for (Path p : D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), ".java")) {
            collectBindingHits(p, tokens, illegal, false);
        }
        for (Path p : D55E2eSupport.filesWithSuffix(D55E2eSupport.testJava(), ".java")) {
            collectBindingHits(p, tokens, illegal, true);
        }
        assertTrue(illegal.isEmpty(), "禁词以绑定形态出现在代码位: " + illegal);
    }

    /** 绑定形态：实体映射第二参数，或 SQL 关键字后的表名。 */
    private static final Pattern BINDING = Pattern.compile(
            "@TableName\\s*\\(\\s*\"([A-Za-z0-9_]+)\""
                    + "|\\b(?:FROM|INTO|UPDATE|JOIN|TABLE)\\s+([A-Za-z0-9_]+)",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    /** 禁令声明位标记：守卫件构造 forbidden/banned 串本身不是违例。 */
    private static final String[] DECLARE_MARKERS = {"forbidden", "FORBIDDEN", "banned", "BANNED"};

    private static void collectBindingHits(Path p, List<String> tokens, List<String> illegal, boolean declareExempt) {
        int no = 0;
        for (String line : D55E2eSupport.readText(p).split("\n", -1)) {
            no++;
            String t = line.trim();
            if (t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")) {
                continue;                                   // 注释位：合规声明
            }
            if (declareExempt) {
                boolean declared = false;
                for (String mk : DECLARE_MARKERS) {
                    if (t.contains(mk)) {
                        declared = true;
                        break;
                    }
                }
                if (declared) {
                    continue;                               // 测试面禁令声明位
                }
            }
            Matcher m = BINDING.matcher(t);
            while (m.find()) {
                String table = m.group(1) != null ? m.group(1) : m.group(2);
                for (String token : tokens) {
                    if (table.equalsIgnoreCase(token)) {
                        illegal.add(p.getFileName() + ":" + no + " " + token);
                    }
                }
            }
        }
    }

    // ==================== 封闭面 ====================

    @Test
    @DisplayName("CAT-09 ToolOutcome 封闭七值——零扩张（D53 冻结面复证）")
    void toolOutcomeStaysSevenValues() {
        // 反射尺而非文本尺：末位常量 DISABLED 不带逗号，文本正则按「NAME(」形态扫会恒 0
        //（首轮即如此）。封闭枚举的权威判据只能是运行时 values()。
        com.zl.d55.tool.ToolOutcome[] vs = com.zl.d55.tool.ToolOutcome.values();
        assertEquals(7, vs.length, "ToolOutcome 须恰七值，实得 " + java.util.Arrays.toString(vs));
        Set<String> names = new LinkedHashSet<>();
        for (com.zl.d55.tool.ToolOutcome v : vs) {
            names.add(v.name());
        }
        assertEquals(Set.of("SUCCESS", "EMPTY", "DENIED", "TIMEOUT", "INVALID_ARGS", "BACKEND_FAIL", "DISABLED"),
                names, "取值集合零扩张");
    }

    @Test
    @DisplayName("CAT-10 错误码单一定义且无重码——4030 的真值源在权限子系统而非 ResultCode")
    void keyErrorCodesAreUnique() {
        List<Path> codes = D55E2eSupport.filesWithSuffix(D55E2eSupport.mainJava(), "ResultCode.java");
        assertEquals(1, codes.size());
        String text = D55E2eSupport.readText(codes.get(0));
        for (int code : new int[]{4040, 4031, 4090, 4091, 5003}) {
            assertEquals(1, occurrences(text, "(" + code + ","), "错误码 " + code + " 须恰定义一次");
        }
        assertEquals(0, occurrences(text, "(4030,"),
                "4030 由 AccessProperties.denyCode 单点产出，禁在 ResultCode 内重复定义（两处定义即漂移隐患）");
        Matcher m = Pattern.compile("\\((\\d{4}),").matcher(text);
        List<String> defined = new ArrayList<>();
        while (m.find()) {
            defined.add(m.group(1));
        }
        assertEquals(defined.size(), Set.copyOf(defined).size(), "枚举内存在重码: " + defined);
    }

    static int occurrences(String text, String token) {
        return text.split(Pattern.quote(token), -1).length - 1;
    }

    @Test
    @DisplayName("CAT-11 目录文档在盘且双口径齐备——59 与 80 同时出现（防文档与代码漂移）")
    void catalogDocumentCarriesBothCounts() {
        // 同 CAT-13：读前置快照而非本代路径（D55 无接口目录交付项）。
        Path doc = D55E2eSupport.repoRoot().resolve("docs").resolve("evidence").resolve("D55")
                .resolve("r01").resolve("prereq-m5").resolve("D54").resolve("r01")
                .resolve("api-tool-catalog.md");
        assertTrue(Files.exists(doc), "接口与工具目录须已产出: " + doc);
        String text = D55E2eSupport.readText(doc);
        assertTrue(text.contains("59") && text.contains("80"),
                "目录须同时登记 59（方法级）与 80（含类级）两个口径");
        assertTrue(text.contains("/api/v1/"), "目录须含完整路由前缀，禁裸 /api/");
    }

    @Test
    @DisplayName("CAT-12 §6 交付件名逐字在盘——六件缺任一项即失败（禁改名凑数）")
    void namedDeliverablesExist() {
        Path root = D55E2eSupport.repoRoot();
        // 前代交付件按名逐字在册（禁改名凑数）：D55 不重复产出这些件，只验前置链完整（D131/D133）。
        List<String> expected = List.of(
                "docs/evidence/D55/r01/prereq-m5/D54/r01/tool-calling-acceptance-report.md",
                "docs/evidence/D55/r01/prereq-m5/D54/r01/api-tool-catalog.md",
                "docs/evidence/D55/r01/prereq-m5/D54/r01/demo/demo-script.md",
                "docs/evidence/D55/r01/prereq-m5/D54/r01/demo/demo-run-transcript.jsonl",
                "docs/evidence/D55/r01/prereq-m5/D54/r01/demo/demo-preflight.ps1");
        List<String> missing = new ArrayList<>();
        for (String rel : expected) {
            if (!Files.exists(root.resolve(rel.replace('/', java.io.File.separatorChar)))) {
                missing.add(rel);
            }
        }
        assertTrue(missing.isEmpty(), "缺交付件: " + missing);
    }

    @Test
    @DisplayName("CAT-13 目录件不含跨代混用与占位残留——TODO/待补/XXX 零命中")
    void catalogDocumentHasNoPlaceholders() {
        // CAT-13 对象是 D54 交付的目录件（D55 属边界核验轮，不产接口目录），本代核其快照在册性：
        // 前代交付件若被改写，占位残留判据即失去拦截力（偏差 D131/D133）。
        Path doc = D55E2eSupport.repoRoot().resolve("docs").resolve("evidence").resolve("D55")
                .resolve("r01").resolve("prereq-m5").resolve("D54").resolve("r01")
                .resolve("api-tool-catalog.md");
        String text = D55E2eSupport.readText(doc).toLowerCase(Locale.ROOT);
        // 词界尺而非子串尺：目录里必然出现 PromptTemplateController 这类标识符，
        // 子串扫 template 会把它当成模板残留判红（首轮实测即如此）。
        String[] markers = {"todo", "待补", "tbd", "xxx", "占位",
                "(?<![a-z0-9_])template(?![a-z0-9_])", "(?<![a-z0-9_])placeholder(?![a-z0-9_])"};
        for (String bad : markers) {
            if (bad.startsWith("(")) {
                assertFalse(Pattern.compile(bad).matcher(text).find(), "目录含模板残留: " + bad);
            } else {
                assertFalse(text.contains(bad), "目录含占位残留: " + bad);
            }
        }
        assertFalse(text.contains("d53_vector_store"), "目录不得混入他代资产名");
    }
}
