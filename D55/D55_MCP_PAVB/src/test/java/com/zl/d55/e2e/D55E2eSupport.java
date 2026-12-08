package com.zl.d55.e2e;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 端到端测试支撑件（非测试件，不计入 @Test 配额）。
 *
 * <p>与 {@code com.zl.d55.tool.ToolTestSupport} 的差别：那个支撑件的方法是多代单测共用的
 * 包内私有 API，跨包不可见；本代端到端类统一落在 {@code com.zl.d55.e2e}，因此自带一份
 * 取证目录定位与留痕工具，不复用、不改动前代支撑件（§8.4 不动 D53 及更早资产）。</p>
 *
 * <p>夹具策略（KP68 处置口径）：本代端到端类<b>自建自清</b>——主体凭据缺失才补插（幂等），
 * 草稿一律用 {@code D55E2ET} 前缀的独占 draft_id，测试结束按前缀删除自己造的行，
 * 不触碰演示夹具 {@code D55E2EDRAFT0001..0003}（那三行是真 HTTP 取证 pass-1 的产物，保留）。</p>
 */
final class D55E2eSupport {

    /** 演示夹具令牌（与 docs/temp_docs/D55/auth/fixture-tokens.json 同一组固定值）。 */
    static final String TOK_ADMIN = "d55-e2e-token-admin-0001";
    static final String TOK_USER = "d55-e2e-token-user-0002";
    static final String TOK_EXPIRED = "d55-e2e-token-expired-0003";
    static final String TOK_DISABLED = "d55-e2e-token-disabled-0004";

    /** 本代端到端专用 draft_id 前缀（自清依据）。 */
    static final String OWN_PREFIX = "D55E2ET";

    static final String FAR_FUTURE = "2099-12-31 23:59:59";
    static final String LONG_PAST = "2020-01-01 00:00:00";

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static volatile Path evidenceRootCache;

    private D55E2eSupport() {
    }

    /** 从模块目录上溯定位 docs/evidence，找不到即抛（禁静默跳过留证）。 */
    static Path evidenceRoot() {
        Path cached = evidenceRootCache;
        if (cached != null) {
            return cached;
        }
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int up = 0; up < 8 && dir != null; up++, dir = dir.getParent()) {
            Path cand = dir.resolve("docs").resolve("evidence");
            if (Files.isDirectory(cand)) {
                evidenceRootCache = cand;
                return cand;
            }
        }
        throw new IllegalStateException("EVIDENCE_ROOT_NOT_FOUND from " + System.getProperty("user.dir"));
    }

    /** D55 证据目录下的相对路径（自动建父目录）。 */
    static Path d55Evidence(String relative) {
        Path p = evidenceRoot().resolve("D55").resolve(relative);
        try {
            Files.createDirectories(p.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p;
    }

    /** 追加一行 JSONL 留痕（原始请求/响应/SQL 结果都走这里）。 */
    static void appendJsonl(Path file, Map<String, Object> record) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : record.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(e.getKey()).append("\":").append(jsonValue(String.valueOf(e.getValue())));
        }
        sb.append('}');
        try {
            Files.writeString(file, sb.append('\n').toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String jsonValue(String raw) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /** 与 AccessTokenHasher 同源的 SHA-256 小写 hex（用于交叉校验，非替代实现）。 */
    static String sha256Hex(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 缺失才补插主体凭据，返回该表当前行数（幂等，可反复执行）。 */
    static int ensurePrincipals(JdbcTemplate jdbc) {
        insertPrincipalIfAbsent(jdbc, TOK_ADMIN, "d55e2eAdmin", "[\"*\"]", "ADMIN", 1, FAR_FUTURE);
        insertPrincipalIfAbsent(jdbc, TOK_USER, "d55e2eUser", "[\"DEV-A1\"]", "USER", 1, FAR_FUTURE);
        insertPrincipalIfAbsent(jdbc, TOK_EXPIRED, "d55e2eExp", "[\"DEV-A1\"]", "USER", 1, LONG_PAST);
        insertPrincipalIfAbsent(jdbc, TOK_DISABLED, "d55e2eDis", "[\"DEV-A1\"]", "USER", 0, FAR_FUTURE);
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM one_auth_principal", Integer.class);
        return n == null ? -1 : n;
    }

    private static void insertPrincipalIfAbsent(JdbcTemplate jdbc, String token, String userId,
                                                String scopes, String role, int enabled, String expiresAt) {
        String hash = sha256Hex(token);
        Integer hit = jdbc.queryForObject(
                "SELECT COUNT(*) FROM one_auth_principal WHERE token_sha256 = ?", Integer.class, hash);
        if (hit != null && hit > 0) {
            return;
        }
        jdbc.update("INSERT INTO one_auth_principal (token_sha256,user_id,tenant_id,dept_id,"
                        + "device_scopes,role,enabled,expires_at) VALUES (?,?,?,?,?,?,?,?)",
                hash, userId, "D55E2E", "D55-DEPT-A", scopes, role, enabled,
                LocalDateTime.parse(expiresAt, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
    }

    /** 造一条本代独占草稿，返回 draft_id。 */
    static String ownDraft(JdbcTemplate jdbc, String tag, String status) {
        String id = OWN_PREFIX + "-" + tag + "-" + System.nanoTime();
        jdbc.update("INSERT INTO one_ticket_draft (draft_id,draft_key,user_id,session_id,fault_code,"
                        + "window_bucket,device_model,symptom_summary,ticket_category,draft_status,key_source)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, "key-" + id, "d55e2eUser", "d55e2e-session-ut", "E-CANBUS", 1700000000L,
                "MODEL-A1", "端到端单测夹具-" + tag, "MAINTENANCE", status, "UT");
        return id;
    }

    /** 按本代前缀清理自己造的草稿及其审计行，返回删除的草稿行数。 */
    static int cleanupOwnDrafts(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM one_ticket_approval_audit WHERE draft_id LIKE ?", OWN_PREFIX + "-%");
        return jdbc.update("DELETE FROM one_ticket_draft WHERE draft_id LIKE ?", OWN_PREFIX + "-%");
    }

    static String draftStatus(JdbcTemplate jdbc, String draftId) {
        List<String> got = jdbc.queryForList(
                "SELECT draft_status FROM one_ticket_draft WHERE draft_id = ?", String.class, draftId);
        return got.isEmpty() ? null : got.get(0);
    }

    static int draftRowCount(JdbcTemplate jdbc, String draftId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_draft WHERE draft_id = ?",
                Integer.class, draftId);
        return n == null ? 0 : n;
    }

    static int auditRows(JdbcTemplate jdbc, String draftId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_approval_audit WHERE draft_id = ?",
                Integer.class, draftId);
        return n == null ? 0 : n;
    }

    static String nowStamp() {
        return LocalDateTime.now().format(TS);
    }

    /** 取 DataSource 的实际库名与服务端版本，作为「真库」四要素之一。 */
    static String dbTruth(DataSource ds) {
        try (java.sql.Connection c = ds.getConnection()) {
            return c.getCatalog() + "@" + c.getMetaData().getDatabaseProductVersion()
                    + "/" + c.getMetaData().getURL();
        } catch (Exception e) {
            return "UNAVAILABLE:" + e.getClass().getSimpleName();
        }
    }

    // ==================== 静态扫描面（目录定位与文件读取） ====================

    /** 本模块根（含 pom.xml 且目录名以 D55 开头），从 user.dir 上溯定位。 */
    static Path moduleRoot() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int up = 0; up < 6 && dir != null; up++, dir = dir.getParent()) {
            if (dir.getFileName().toString().startsWith("D55")
                    && Files.exists(dir.resolve("pom.xml"))) {
                return dir;
            }
        }
        throw new IllegalStateException("MODULE_ROOT_NOT_FOUND from " + System.getProperty("user.dir"));
    }

    static Path mainJava() {
        return moduleRoot().resolve("src").resolve("main").resolve("java");
    }

    static Path mainResources() {
        return moduleRoot().resolve("src").resolve("main").resolve("resources");
    }

    static Path testJava() {
        return moduleRoot().resolve("src").resolve("test").resolve("java");
    }

    /** 仓库根（docs 的父目录）。 */
    static Path repoRoot() {
        return evidenceRoot().getParent().getParent();
    }

    /** 目录树下按后缀收集文件（稳定排序，便于逐字对账）。 */
    static List<Path> filesWithSuffix(Path root, String suffix) {
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(suffix))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String readText(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 逐行扫描，返回命中行（含文件相对名与行号），供口径对账留档。 */
    static List<String> grepLines(List<Path> files, String regex) {
        java.util.regex.Pattern pt = java.util.regex.Pattern.compile(regex);
        List<String> hits = new ArrayList<>();
        for (Path f : files) {
            for (String raw : readText(f).split("\n", -1)) {
                if (pt.matcher(raw).find()) {
                    hits.add(f.getFileName() + ": " + raw.trim());
                }
            }
        }
        return hits;
    }

    static String sha256(Path p) {
        try {
            return sha256Hex(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
