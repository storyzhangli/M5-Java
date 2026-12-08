package com.zl.d55.tool;

import com.zl.d55.one.draft.po.OneTicketDraftPO;
import com.zl.d55.tool.draft.TicketDraftStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U5 硬契约守卫面（任务书 §5.1 U5，要求 ≥8，本类 12）。
 *
 * <p><b>作用域先定（避免恒真/假阳性）</b>：每条计数断言都在消息里写死判据作用域；
 * 禁词一律用「代码形态」而非「裸词」匹配——本代注释里出现了被禁概念的名字，
 * 若按裸词计数会自我假阳性（DEF-K 同族教训）。</p>
 */
class D55DraftGuardTest {

    /**
     * 本代允许裸写的编号。
     *
     * <p>H23..H31 与 D47..D51 为更早代在本树内的既有作用域（迁移件仍要能引用，
     * 否则迁移即制造违例）；H32..H42 与 D52..D70 为 D52 代作用域；
     * H43..H53 与 D71..D83 为本代（D55）新开的编号作用域。
     * 推进本集合属前代守卫同步义务：不推进则本代新件里任何合法编号都算裸写。</p>
     */
    private static final Set<String> CURRENT_GEN_TOKENS = Set.of(
            "H23", "H24", "H25", "H26", "H27", "H28", "H29", "H30", "H31",
            "H32", "H33", "H34", "H35", "H36", "H37", "H38", "H39", "H40", "H41", "H42",
            "H43", "H44", "H45", "H46", "H47", "H48", "H49", "H50", "H51", "H52", "H53",
            "D47", "D48", "D49", "D50", "D51", "D52",
            "D60", "D61", "D62", "D63", "D64", "D65", "D66", "D67", "D68", "D69", "D70",
            "D71", "D72", "D73", "D74", "D75", "D76", "D77", "D78", "D79", "D80",
            "D81", "D82", "D83");

    private static Path mainRoot() {
        Path p = Path.of("src/main/java").toAbsolutePath().normalize();
        assertTrue(Files.isDirectory(p), "主源码根不存在：" + p);
        return p;
    }

    private static List<Path> javaFilesUnder(Path root) throws Exception {
        try (var s = Files.walk(root)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    @Test
    @DisplayName("G-01 H25：src/main/java 全树内窗口默认数字副本命中 0（含注释）")
    void noWindowLiteralCopiesInMainTree() throws Exception {
        List<String> hits = new ArrayList<>();
        int total = 0;
        for (Path p : javaFilesUnder(mainRoot())) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("3600").matcher(text);
            while (m.find()) {
                total++;
                hits.add(p.getFileName() + ":" + m.start());
            }
        }
        assertEquals(0, total, "H25 违例：主源码出现第二处窗口默认值副本 " + hits);
    }

    @Test
    @DisplayName("G-02 H25：窗口参数在 main 树内只有 1 个 @Value 读取位（单一来源）")
    void singleInjectionSite() throws Exception {
        int sites = 0;
        for (Path p : javaFilesUnder(mainRoot())) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile(
                    Pattern.quote("@Value(\"${" ) + ".*?" + Pattern.quote("window-seconds}"),
                    Pattern.DOTALL).matcher(text);
            while (m.find()) {
                sites++;
            }
        }
        assertEquals(1, sites, "H25：窗口注入位必须恰为 1 处（ToolDraftService 构造器）");
    }

    @Test
    @DisplayName("G-03 H26：resources/db 下所有 SQL 对正式工单台账表零插入语句")
    void sqlNeverInsertsFormalTicket() throws Exception {
        Path dbRoot = Path.of("src/main/resources/db").toAbsolutePath().normalize();
        if (!Files.isDirectory(dbRoot)) {
            dbRoot = Path.of("target/classes/db").toAbsolutePath().normalize();
            assertTrue(Files.isDirectory(dbRoot), "DDL 目录不可达：" + dbRoot);
        }
        List<String> files;
        try (var s = Files.walk(dbRoot)) {
            files = s.filter(p -> p.toString().endsWith(".sql")).map(Path::toString).toList();
        }
        assertFalse(files.isEmpty(), "SQL 目录为空，本断言失去作用域");
        String forbidden = "insert" + " into maintenance_ticket";
        for (String f : files) {
            String text = Files.readString(Path.of(f), StandardCharsets.UTF_8).toLowerCase();
            assertFalse(text.contains(forbidden), "H26 违例：" + f + " 含正式工单台账插入");
        }
    }

    @Test
    @DisplayName("G-04 值封闭性：状态枚举以运行时 values() 为权威恒 3（本代演进，前代恒 1 已失效）")
    void draftStatusClosedEnum() {
        // 前代本条断言恒 1（单值封闭）。本代补齐人工裁决这一步，值集扩为三值，
        // 属经授权的契约演进；改这里而不声明就是伪装违例为通过，故同步留痕。
        assertEquals(3, TicketDraftStatus.values().length,
                "以运行时 values() 为权威（文本正则仅辅证）");
        assertArrayEquals(new TicketDraftStatus[]{
                        TicketDraftStatus.PENDING_APPROVAL,
                        TicketDraftStatus.APPROVED,
                        TicketDraftStatus.REJECTED},
                TicketDraftStatus.values(), "值序敏感，禁重排");
        assertEquals(TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.fromValue("PENDING_APPROVAL"));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue(null));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue(""));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("pending_approval"),
                "大小写不得被静默吞掉");
        // 前代此处断言 APPROVED 必须抛错（那时它是未许诺的值）。本代它已是合法终态，
        // 保留原断言会让守卫与契约同时「对」——这是最坏的一种绿。
        assertEquals(TicketDraftStatus.APPROVED, TicketDraftStatus.fromValue("APPROVED"));
        assertEquals(TicketDraftStatus.REJECTED, TicketDraftStatus.fromValue("REJECTED"));
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("FORMAL"));
        // 过期必须是读时派生态：若有人把它加成第四个枚举常量，本条即红
        assertThrows(IllegalArgumentException.class, () -> TicketDraftStatus.fromValue("EXPIRED"),
                "过期禁成为入库态");
    }

    @Test
    @DisplayName("G-05 H27：ToolOutcome 仍恰 7 值（幂等命中不得新增终态码表达）")
    void toolOutcomeStaysSevenValues() {
        ToolOutcome[] vs = ToolOutcome.values();
        assertEquals(7, vs.length, "H27：本代未扩封闭枚举，实测=" + List.of(vs));
        List<String> names = new ArrayList<>();
        for (ToolOutcome o : vs) {
            names.add(o.name());
        }
        assertTrue(names.containsAll(List.of("SUCCESS", "EMPTY", "DENIED", "TIMEOUT",
                "INVALID_ARGS", "BACKEND_FAIL", "DISABLED")), "7 值集合不符：" + names);
    }

    @Test
    @DisplayName("G-06 H23：正式建单端口的实现类恒 1（草稿面不得成为第 2 个实现）")
    void formalTicketPortImplementationCount() throws Exception {
        int impl = 0;
        for (Path p : javaFilesUnder(mainRoot())) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("implements\\s+FormalTicketPort").matcher(text);
            while (m.find()) {
                impl++;
            }
        }
        assertEquals(1, impl, "H23 违例：正式建单口实现类数应恒 1（仅 Disabled 实现）");
    }

    @Test
    @DisplayName("G-07 §5.2：本代并发测试未引入 awaitility（按 import/调用形态判，非裸词）")
    void noAwaitilityInCurrentGenConcurrencyTest() throws Exception {
        // b644bb0 骨架迁移把前代测试类统一改成本代前缀（原 D51DraftConcurrencyTest.java，偏差 D132），
        // 此处按盘上实存件名定位；作用域仍为该并发件本体。
        Path self = Path.of("src/test/java/com/zl/d55/tool/D55DraftConcurrencyTest.java")
                .toAbsolutePath().normalize();
        assertTrue(Files.exists(self), "本类作用域文件不存在：" + self);
        String text = Files.readString(self, StandardCharsets.UTF_8);
        assertEquals(0, count(text, "import\\s+org\\.awaitility"), "§5.2 禁 awaitility（import 形态）");
        assertEquals(0, count(text, "Awaitility\\s*\\."), "§5.2 禁 awaitility（调用形态）");
        assertTrue(text.contains("CountDownLatch") && text.contains("ExecutorService")
                        && text.contains("AtomicInteger"),
                "起跑同步必须用 JDK 原语三件套");
    }

    @Test
    @DisplayName("G-08 H31：本代新增主源码件内跨代编号必带代前缀（裸引用命中 0）")
    void noBareCrossGenerationReferences() throws Exception {
        List<String> violations = new ArrayList<>();
        Pattern token = Pattern.compile("\\b([DH]\\d{1,2})\\b");
        Pattern genPrefix = Pattern.compile("D\\d{1,2}\\s*期");
        for (Path p : javaFilesUnder(mainRoot())) {
            if (!isCurrentGenFile(p.getFileName().toString())) {
                continue;
            }
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                Matcher m = token.matcher(line);
                while (m.find()) {
                    String tk = m.group(1);
                    if (CURRENT_GEN_TOKENS.contains(tk)) {
                        continue;
                    }
                    // 合法形态两类：① 该 token 自身就是代前缀（后跟「 期」，如 D45 期 H16 的 D45）；
                    // ② 同一 token 前已出现「D4x 期」或「偏差」限定（如 D45 期 H16 的 H16、偏差 D47）。
                    String before = line.substring(0, m.start());
                    boolean isGenerationPrefixItself = tk.charAt(0) == 'D' && line.startsWith(" 期", m.end());
                    if (isGenerationPrefixItself
                            || genPrefix.matcher(before).find()
                            || before.contains("偏差")) {
                        continue;
                    }
                    violations.add(p.getFileName() + " :: " + tk + " :: " + line.trim());
                }
            }
        }
        assertTrue(violations.isEmpty(), "H31 违例（裸跨代编号）：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("G-09 D45 冻结副本未被本代改写：4 件 SHA 与台账锚逐字恒等")
    void frozenD45CopiesIntact() throws Exception {
        var expected = java.util.Map.of(
                "get_device_status", "06d3024fe1b6ce43233e6f770bd5da31fa5e9ff86cce4ee4a80f53d7c1004e28",
                "search_fault_manual", "fd51cb5a84afce85f4734d822f74e300032974bebad567acac40d1c086246c27",
                "query_maintenance_ticket", "82eac28fbb2243656ecf4aacf869b8bba9cfcae42cdb8d5e28be3b65d7d9e8ff",
                "query_spare_part", "ab7ae9f37c497cc1c9b6e29ceb6375be282c0458e1b74b493a1e7966f4364ea2");
        for (var e : expected.entrySet()) {
            Path f = ToolTestSupport.d45Asset("schemas/" + e.getKey() + ".schema.json");
            assertTrue(Files.exists(f), "D45 冻结副本缺失：" + f);
            byte[] bytes = Files.readAllBytes(f);
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            assertEquals(e.getValue(), sha, "D45 期冻结件被改动：" + e.getKey());
        }
    }

    @Test
    @DisplayName("G-10 DDL 与 PO 列同源：本代 DDL 含两把唯一键，且每列在 PO 有对应字段")
    void ddlMatchesPersistenceObject() throws Exception {
        String ddl;
        try (InputStream in = new ClassPathResource("db/schema-one-ticket-draft.sql").getInputStream()) {
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(ddl.contains("UNIQUE KEY uk_draft_key"), "H28 终裁约束缺失：uk_draft_key");
        assertTrue(ddl.contains("UNIQUE KEY uk_draft_id"));
        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS one_ticket_draft"), "须幂等建表");
        assertTrue(ddl.contains("draft_key       VARCHAR(128)")
                        || Pattern.compile("draft_key\\s+VARCHAR\\(128\\)").matcher(ddl).find(),
                "列宽须 128 以容 L1 显式键（CHAR(64) 会截断显式键）");
        assertFalse(ddl.toLowerCase().contains("null fault_code"), "fault_code 须 NOT NULL（NA 折叠前提）");
        assertTrue(Pattern.compile("fault_code\\s+VARCHAR\\(128\\)\\s+NOT NULL").matcher(ddl).find());

        Set<String> columns = Set.of("id", "draft_id", "draft_key", "user_id", "session_id",
                "fault_code", "window_bucket", "device_model", "symptom_summary", "ticket_category",
                "draft_status", "key_source", "created_at", "updated_at");
        for (String col : columns) {
            assertTrue(ddl.contains(col), "DDL 缺列：" + col);
        }
        int declared = 0;
        for (Field f : OneTicketDraftPO.class.getDeclaredFields()) {
            if (!f.isSynthetic() && !"serialVersionUID".equals(f.getName())) {
                declared++;
            }
        }
        assertEquals(columns.size(), declared,
                "PO 字段数与 DDL 列数须同源（实测 PO=" + declared + " 列=" + columns.size() + "）");
    }

    @Test
    @DisplayName("G-11 H23：正式建单口引用面恒 9 行（不含接口声明自身），本代新件净贡献 0")
    void formalPortReferenceFaceStaysNine() throws Exception {
        int total = 0;
        int declaration = 0;
        List<String> currentGenHits = new ArrayList<>();
        for (Path p : javaFilesUnder(mainRoot())) {
            String fileName = p.getFileName().toString();
            boolean isPortFile = fileName.equals("FormalTicketPort.java");
            int lineNo = 0;
            for (String line : Files.readString(p, StandardCharsets.UTF_8).split("\n", -1)) {
                lineNo++;
                if (!line.contains("FormalTicketPort")) {
                    continue;
                }
                total++;
                if (isPortFile && line.matches(".*\\bpublic\\s+interface\\s+FormalTicketPort\\b.*")) {
                    declaration++;
                }
                if (isCurrentGenFile(fileName)) {
                    currentGenHits.add(fileName + ":" + lineNo);
                }
            }
        }
        // 口径（任务书 §2 H23 判定方法栏两处记载同时复现）：
        //   含接口声明自身 = 10 行；引用面 = 10 - 1 = 9 行。
        //   本代新件即使在注释里写出该标识符也会使引用面 +1，故本代对该符号零字面提及。
        assertEquals(1, declaration, "接口声明行须恰 1 处，否则本口径推导失效");
        assertEquals(10, total, "H23：main 树含声明自身的引用行数须为骨架基线 10");
        assertEquals(9, total - declaration, "H23：引用面（不含接口声明自身）恒 9");
        assertEquals(0, currentGenHits.size(), "本代新件不得为引用面增加任何行（含注释提及）：" + currentGenHits);
    }

    @Test
    @DisplayName("G-12 H25/H29：application.yml 内 3600 与 29000 各只有 1 个生效位（注释推导位分列）")
    void ymlKeepsSingleEffectiveSite() throws Exception {
        Path yml = Path.of("src/main/resources/application.yml").toAbsolutePath().normalize();
        assertTrue(Files.exists(yml), "yml 不存在：" + yml);
        List<String> eff3600 = new ArrayList<>();
        List<String> cmt3600 = new ArrayList<>();
        List<String> eff29000 = new ArrayList<>();
        List<String> cmt29000 = new ArrayList<>();
        int lineNo = 0;
        for (String raw : Files.readString(yml, StandardCharsets.UTF_8).split("\n", -1)) {
            lineNo++;
            String t = raw.trim();
            boolean wholeLineComment = t.startsWith("#");
            if (t.contains("3600")) {
                (wholeLineComment ? cmt3600 : eff3600).add("L" + lineNo + ": " + t);
            }
            if (t.contains("29000")) {
                (wholeLineComment ? cmt29000 : eff29000).add("L" + lineNo + ": " + t);
            }
        }
        // 判据作用域（§9.3-2 要求先定口径）：本条锁「生效配置位」唯一性；
        // 整行注释里的推导式数字（如 29000 的算式说明）属证据文字，不计副本。
        assertEquals(1, eff3600.size(), "H25：yml 内 3600 生效位须恰 1 处，实测=" + eff3600);
        assertEquals(0, cmt3600.size(), "H25：3600 不得另存注释副本，实测=" + cmt3600);
        assertEquals(1, eff29000.size(), "H29：yml 内 29000 生效位须恰 1 处，实测=" + eff29000);
        assertTrue(eff29000.get(0).contains("max-wall-ms"), "29000 生效位必须落在链级墙钟键上：" + eff29000);
    }

    /**
     * 本代作用域文件识别（守卫只管这些文件里的编号裸写与禁符号提及）。
     *
     * <p>本代新增审批域件必须显式纳入，否则它们游离在编号作用域守卫之外——
     * 门禁出现「新代码不受管」的空洞，比误报更危险。</p>
     */
    private static boolean isCurrentGenFile(String name) {
        return name.equals("TicketDraftTool.java")
                || name.startsWith("TicketDraft")
                || name.startsWith("TicketApproval")
                || name.startsWith("OneTicketApprovalAudit")
                || name.startsWith("IdempotencyKey")
                || name.startsWith("OneTicketDraft")
                || name.startsWith("MybatisTicketDraft");
    }

    private static int count(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        int c = 0;
        while (m.find()) {
            c++;
        }
        return c;
    }
}
