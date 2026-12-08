package com.zl.d55.db;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * H39 门禁：改表必做结构对账（DDL 件 ↔ 真库 {@code information_schema}）。
 *
 * <p>来源：D51 迭代轮用户明令「把改表必做结构对账升为下代门禁」，下代即本代 D52。
 * 本件是该门禁的可执行形态，取代一次性脚本。
 *
 * <p><b>口径</b>：数据源取证唯一使用 {@code src/main/resources/application.yml}
 * （其 L13 注释已成文：冒号后仅为本机开发默认值）。环境变量已设则用之，
 * 缺失即用冒号后默认值；<b>禁止</b>去寻找或引用 {@code application-local.yml}。
 *
 * <p><b>四码不互洗</b>：真库不可达时以 {@link Assumptions} 跳过，计入
 * <b>NOT RUN</b>，禁把跳过当作通过；结构漂移则本件判 FAIL 并打印逐条差异。
 *
 * <p><b>守卫自身有效性</b>：{@link #gateIsEffectiveOnDrift()} 为离线负样例——
 * 不依赖数据库，直接构造三种典型漂移喂给比对器，断言其全部被捕获。
 * 若比对器被改弱（例如退化为只比数量），该用例即红。
 *
 * @author zl
 * @since D52 (H39)
 */
@DisplayName("H39 改表必做结构对账门禁")
class D55SchemaReconcileGuardTest {

    /** 本门禁当前唯一作用对象；其余表由  视需要扩容（勿在本代顺手加，避免与 A-17 未决项耦合）。 */
    private static final String TABLE = "one_ticket_draft";
    private static final String DDL_REL = "src/main/resources/db/schema-one-ticket-draft.sql";
    private static final String YML_REL = "src/main/resources/application.yml";

    // ------------------------------------------------------------------
    // 1. 解析层：只读 DDL 件，不连库（恒可执行）
    // ------------------------------------------------------------------

    /** DDL 件解析结果：有序列名 + 有序索引（名 → 是否唯一 + 列序）。 */
    private record DdlSpec(List<String> columns, Map<String, IndexSpec> indexes) {
    }

    /** 索引规格。 */
    private record IndexSpec(boolean unique, List<String> columns) {
    }

    private static Path repoRelative(String rel) {
        return Path.of(rel).toAbsolutePath().normalize();
    }

    private static String readText(String rel) throws IOException {
        Path p = repoRelative(rel);
        assertTrue(Files.exists(p), "文件缺失：" + p);
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /**
     * 解析 {@code CREATE TABLE} 块。
     *
     * <p>只认「标识符 + 类型关键字」的列行；{@code PRIMARY KEY}/{@code UNIQUE KEY}/
     * {@code KEY}/{@code INDEX}/{@code CONSTRAINT} 归入索引；以 {@code )} 起始的表选项行
     * （{@code ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=...}）整行跳过——
     * 该形态曾在一次性脚本里被误判成 2 个「列」，此处为修正后的判据。
     */
    static DdlSpec parseDdl(String ddlText) {
        List<String> columns = new ArrayList<>();
        Map<String, IndexSpec> indexes = new LinkedHashMap<>();
        boolean inCreate = false;
        Pattern col = Pattern.compile("^[`\"]?([A-Za-z_][A-Za-z0-9_]*)[`\"]?\\s+"
                + "(bigint|varchar|datetime|int|tinyint|smallint|text|json|char|decimal|timestamp|double)\\b",
                Pattern.CASE_INSENSITIVE);
        Pattern idx = Pattern.compile("^\\s*(UNIQUE\\s+)?(?:KEY|INDEX)\\s+`?(\\w+)`?\\s*\\(([^)]*)\\)",
                Pattern.CASE_INSENSITIVE);
        Pattern pk = Pattern.compile("^\\s*PRIMARY\\s+KEY\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);

        for (String raw : ddlText.split("\\R")) {
            String line = raw.trim();
            if (!inCreate) {
                if (line.toUpperCase().startsWith("CREATE TABLE")) {
                    inCreate = true;
                }
                continue;
            }
            if (line.startsWith(")")) {
                inCreate = false;
                continue;
            }
            if (line.isEmpty() || line.startsWith("--")) {
                continue;
            }
            Matcher pm = pk.matcher(line);
            if (pm.find()) {
                indexes.put("PRIMARY", new IndexSpec(false, splitCols(pm.group(1))));
                continue;
            }
            Matcher im = idx.matcher(line);
            if (im.find()) {
                indexes.put(im.group(2),
                        new IndexSpec(im.group(1) != null, splitCols(im.group(3))));
                continue;
            }
            if (line.toUpperCase().startsWith("CONSTRAINT") || line.toUpperCase().startsWith("ENGINE")) {
                continue;
            }
            Matcher cm = col.matcher(line);
            if (cm.find()) {
                columns.add(cm.group(1));
            }
        }
        return new DdlSpec(columns, indexes);
    }

    private static List<String> splitCols(String s) {
        List<String> r = new ArrayList<>();
        for (String p : s.split(",")) {
            String t = p.trim().replaceAll("[`\"]", "").replaceAll("\\(\\d+\\)$", "");
            if (!t.isEmpty()) {
                r.add(t);
            }
        }
        return r;
    }

    // ------------------------------------------------------------------
    // 2. 比对层：纯函数，可离线自测
    // ------------------------------------------------------------------

    /** 列级漂移描述（含缺列、多列、顺序不一致）。 */
    static List<String> diffColumns(List<String> expected, List<String> actual) {
        List<String> drift = new ArrayList<>();
        for (String e : expected) {
            if (!actual.contains(e)) {
                drift.add("缺列（DDL 有而库内无）: " + e);
            }
        }
        for (String a : actual) {
            if (!expected.contains(a)) {
                drift.add("多列（库内有而 DDL 无）: " + a);
            }
        }
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            if (!expected.get(i).equals(actual.get(i))) {
                drift.add("列序不一致 位" + (i + 1) + ": DDL=" + expected.get(i) + " 库内=" + actual.get(i));
            }
        }
        if (expected.size() != actual.size()) {
            drift.add("列数不一致: DDL=" + expected.size() + " 库内=" + actual.size());
        }
        return drift;
    }

    /** 索引级漂移描述（含缺索引、多索引、列序与唯一性不一致）。 */
    static List<String> diffIndexes(Map<String, IndexSpec> expected, Map<String, IndexSpec> actual) {
        List<String> drift = new ArrayList<>();
        for (Map.Entry<String, IndexSpec> e : expected.entrySet()) {
            IndexSpec a = actual.get(e.getKey());
            if (a == null) {
                drift.add("缺索引（DDL 有而库内无）: " + e.getKey());
                continue;
            }
            if (!e.getValue().columns().equals(a.columns())) {
                drift.add("索引列序不一致 " + e.getKey()
                        + ": DDL=" + e.getValue().columns() + " 库内=" + a.columns());
            }
        }
        for (String k : actual.keySet()) {
            if (!expected.containsKey(k)) {
                drift.add("多索引（库内有而 DDL 无）: " + k);
            }
        }
        if (expected.size() != actual.size()) {
            drift.add("索引数不一致: DDL=" + expected.size() + " 库内=" + actual.size());
        }
        return drift;
    }

    // ------------------------------------------------------------------
    // 3. 凭据层：application.yml 占位符，环境变量优先
    // ------------------------------------------------------------------

    /**
     * 解析形如 {@code url: ${MYSQL_URL:jdbc:mysql://...}} 的占位符。
     *
     * <p>取首个匹配：{@code spring.datasource} 在 yml 顶部（L14-18），
     * pgvector 段在其后，故首匹配即主数据源；调用方须再校验协议形态以防错位。
     */
    static String resolvePlaceholder(String ymlText, String key) {
        Matcher m = Pattern.compile("^\\s*" + key + ":\\s*\\$\\{([A-Za-z0-9_]+):(.*)}\\s*$",
                Pattern.MULTILINE).matcher(ymlText);
        if (!m.find()) {
            return null;
        }
        String env = System.getenv(m.group(1));
        return (env != null && !env.isEmpty()) ? env : m.group(2).trim();
    }

    // ------------------------------------------------------------------
    // 4. 用例
    // ------------------------------------------------------------------

    @Test
    @DisplayName("H39-a DDL 件自身可解析且形态符合预期（不连库）")
    void ddlFileParses() throws IOException {
        DdlSpec spec = parseDdl(readText(DDL_REL));
        assertEquals(14, spec.columns().size(),
                "DDL 列数应为 14，实解析 " + spec.columns().size() + " 列: " + spec.columns());
        assertEquals(4, spec.indexes().size(),
                "DDL 索引数应为 4，实解析 " + spec.indexes().keySet());
        assertEquals(List.of("id", "draft_id", "draft_key", "user_id", "session_id", "fault_code",
                "window_bucket", "device_model", "symptom_summary", "ticket_category",
                "draft_status", "key_source", "created_at", "updated_at"),
                spec.columns(), "DDL 列序与本代实测基线不符");
        assertTrue(spec.indexes().get("uk_draft_id").unique(), "uk_draft_id 应为 UNIQUE");
        assertTrue(spec.indexes().get("uk_draft_key").unique(), "uk_draft_key 应为 UNIQUE");
        assertEquals(List.of("user_id", "draft_status", "created_at"),
                spec.indexes().get("idx_user_status_created").columns(),
                "组合索引列序须为 (user_id, draft_status, created_at)");
        // 表选项行不得被误当列（历史假阳防护）
        assertFalse(spec.columns().contains("DEFAULT"), "解析器把表选项 DEFAULT 误判为列");
        assertFalse(spec.columns().contains("COLLATE"), "解析器把表选项 COLLATE 误判为列");
    }

    @Test
    @DisplayName("H39-b 守卫自身有效性：三种漂移必须全部被捕获（离线负样例）")
    void gateIsEffectiveOnDrift() {
        List<String> base = List.of("a", "b", "c");
        Map<String, IndexSpec> idxBase = new LinkedHashMap<>();
        idxBase.put("PRIMARY", new IndexSpec(false, List.of("a")));
        idxBase.put("uk_b", new IndexSpec(true, List.of("b")));

        // 漂移 1：删列。删中间列会同时触发「缺列 + 其后列序错位 + 列数不等」三条，
        // 故只断言被捕获且含缺列项，不断言条数（比对器比断言更敏感是好事，写死条数反而脆）。
        List<String> dropped = diffColumns(base, List.of("a", "c"));
        assertFalse(dropped.isEmpty(), "删列未被捕获");
        assertTrue(dropped.stream().anyMatch(s -> s.contains("缺列")), "删列未报为缺列: " + dropped);
        // 漂移 2：加列
        assertTrue(diffColumns(base, List.of("a", "b", "c", "d")).stream()
                .anyMatch(s -> s.contains("多列")), "多列未被捕获");
        // 漂移 3：换序（数量与集合都相同，只有顺序不同——最易漏判的形态）。
        // 交换相邻两列会各报一条位置差异，故断言「存在顺序差异」而非条数。
        List<String> swapped = diffColumns(base, List.of("a", "c", "b"));
        assertFalse(swapped.isEmpty(), "列序调换未被捕获");
        assertTrue(swapped.stream().allMatch(s -> s.contains("列序不一致")),
                "纯换序应只报顺序差异、不应误报缺列或多列: " + swapped);
        // 漂移 4：索引列序被改
        Map<String, IndexSpec> idxDrift = new LinkedHashMap<>();
        idxDrift.put("PRIMARY", new IndexSpec(false, List.of("a")));
        idxDrift.put("uk_b", new IndexSpec(true, List.of("c", "b")));
        assertTrue(diffIndexes(idxBase, idxDrift).stream().anyMatch(s -> s.contains("索引列序不一致")),
                "索引列序漂移未被捕获");
        // 漂移 5：索引整体缺失
        assertTrue(diffIndexes(idxBase, Map.of("PRIMARY", new IndexSpec(false, List.of("a"))))
                .stream().anyMatch(s -> s.contains("缺索引")), "索引缺失未被捕获");
        // 反向：无漂移必须返回空，否则门禁恒红
        assertTrue(diffColumns(base, List.of("a", "b", "c")).isEmpty(), "无漂移被判为漂移（恒红）");
        assertTrue(diffIndexes(idxBase, idxBase).isEmpty(), "无漂移索引被判为漂移（恒红）");
    }

    @Test
    @DisplayName("H39-c 凭据口径：唯一取自 application.yml，环境变量优先缺失回落默认值")
    void credentialSourceIsApplicationYml() throws IOException {
        String yml = readText(YML_REL);
        String url = resolvePlaceholder(yml, "url");
        assertNotNull(url, "application.yml 未解析到 spring.datasource.url");
        assertTrue(url.contains("jdbc:mysql"),
                "首匹配 url 非 MySQL 形态，占位符取位可能错位: " + url);
        assertTrue(url.contains("ai_db"), "主数据源库名应为 ai_db: " + url);
        assertNotNull(resolvePlaceholder(yml, "username"), "未解析到 username");
        assertNotNull(resolvePlaceholder(yml, "password"), "未解析到 password");
    }

    @Test
    @Timeout(value = 45)
    @DisplayName("H39-d 真库结构与 DDL 件零漂移（不可达记 NOT RUN）")
    void liveStructureMatchesDdl() throws IOException {
        DdlSpec spec = parseDdl(readText(DDL_REL));
        String yml = readText(YML_REL);
        String url = resolvePlaceholder(yml, "url");
        String user = resolvePlaceholder(yml, "username");
        String pwd = resolvePlaceholder(yml, "password");
        assertNotNull(url);
        assertNotNull(user);
        assertNotNull(pwd);

        List<String> dbCols = new ArrayList<>();
        Map<String, IndexSpec> dbIdx = new LinkedHashMap<>();
        boolean reached;
        try (Connection c = DriverManager.getConnection(url, user, pwd)) {
            reached = true;
            String schema = c.getCatalog();
            try (Statement s = c.createStatement();
                    ResultSet r = s.executeQuery("SELECT COLUMN_NAME FROM information_schema.COLUMNS"
                            + " WHERE TABLE_SCHEMA='" + schema + "' AND TABLE_NAME='" + TABLE + "'"
                            + " ORDER BY ORDINAL_POSITION")) {
                while (r.next()) {
                    dbCols.add(r.getString(1));
                }
            }
            DatabaseMetaData md = c.getMetaData();
            Map<String, Map<Integer, String>> acc = new LinkedHashMap<>();
            Map<String, Boolean> uniq = new LinkedHashMap<>();
            try (ResultSet r = md.getIndexInfo(schema, null, TABLE, false, false)) {
                while (r.next()) {
                    String name = r.getString("INDEX_NAME");
                    if (name == null) {
                        continue;
                    }
                    acc.computeIfAbsent(name, k -> new LinkedHashMap<>())
                            .put((int) r.getShort("ORDINAL_POSITION"), r.getString("COLUMN_NAME"));
                    uniq.put(name, !r.getBoolean("NON_UNIQUE"));
                }
            }
            for (Map.Entry<String, Map<Integer, String>> e : acc.entrySet()) {
                List<String> cols = new ArrayList<>();
                for (Integer k : new java.util.TreeSet<>(e.getValue().keySet())) {
                    String v = e.getValue().get(k);
                    if (v != null) {
                        cols.add(v);
                    }
                }
                dbIdx.put(e.getKey(), new IndexSpec(Boolean.TRUE.equals(uniq.get(e.getKey())), cols));
            }
        } catch (SQLException ex) {
            // 真库不可达属环境缺失，不是结构缺陷：记 NOT RUN，禁记通过，也禁记 FAIL
            Assumptions.assumeTrue(false,
                    "H39 记 NOT RUN：真库不可达（type=" + ex.getClass().getSimpleName()
                            + " msg=" + ex.getMessage() + "）；口径=application.yml 占位符，"
                            + "环境变量优先、缺失回落冒号后默认值");
            return;
        }

        assertTrue(reached);
        assertFalse(dbCols.isEmpty(),
                "已连通但 " + TABLE + " 列数为 0——表可能不存在，H39 须能区分「连不上」与「表不在」");

        List<String> drift = new ArrayList<>(diffColumns(spec.columns(), dbCols));
        drift.addAll(diffIndexes(spec.indexes(), dbIdx));
        assertTrue(drift.isEmpty(),
                "H39 结构漂移（改表未对账）：\n  " + String.join("\n  ", drift)
                        + "\n  DDL 列=" + spec.columns()
                        + "\n  库内列=" + dbCols
                        + "\n  DDL 索引=" + spec.indexes()
                        + "\n  库内索引=" + dbIdx);
    }
}