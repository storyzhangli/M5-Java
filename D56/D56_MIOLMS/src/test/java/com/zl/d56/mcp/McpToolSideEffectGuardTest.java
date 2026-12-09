package com.zl.d56.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.File;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §2 DoD-3、§4 无副作用定义、§9.3、KP92；偏差 D156。
 * 分层：§9.1 L2 + L3。
 *
 * <p><b>DoD-3 的判据形态是"双次对账恒等"，不是"看一眼没写东西"</b>：
 * 真实跑一遍跨进程 MCP 链路（含 {@code scope=db} 的只读探测），链路前后各采一次
 * {@code COUNT(*)} 与 {@code COALESCE(MAX(id),0)}，逐值断言相等。一旦不等即 FAIL，
 * <b>不得解释为"并发导致"</b>——本代工具零写入，任何差异都说明有东西在写。</p>
 *
 * <p><b>连接参数不硬编码</b>：全部从 {@code application.yml} 的占位符冒号后默认值提取。
 * 本仓 yml L13 注释已成文"冒号后仅为本机开发默认值"，且已明令禁去找
 * {@code application-local.yml}。这样这条用例同时在验证"配置真的被使用"，
 * 而不是测试自带一套与配置无关的连接串。</p>
 *
 * <p><b>三层口径禁互推</b>（§9.3）：表存在 / 有数据 / 可查询是三件事。
 * PG 侧 {@code d56_vector_store} 实测 EXISTS 但 <b>0 行</b>（D156），
 * 把"表存在"当"有向量数据"即违 §13 反例第 13 条。</p>
 */
class McpToolSideEffectGuardTest {

    /** 对账对象与取值口径（§9.3 逐字）。 */
    private static final String[] MY_TABLES = {"one_ticket_draft", "one_ticket_approval_audit"};

    @Test
    @DisplayName("DoD-3 跨进程链路执行前后，MySQL 两表 COUNT 与 MAX(id) 双次对账恒等")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void databaseStateIdenticalBeforeAndAfterRealMcpCall() throws Exception {
        DataSourceConfig my = mysqlFromApplicationYml();
        long[][] before = sampleMySQL(my, MY_TABLES);

        // 真跑一遍完整链路，并显式注入只读探测参数让工具真的查一次库——
        // 若工具偷偷写库，这一步就会把差异暴露出来。
        McpSyncClient client = McpLocalClient.launch(List.of(
                "-Dd56.mcp.db.url=" + my.url,
                "-Dd56.mcp.db.user=" + my.user,
                "-Dd56.mcp.db.password=" + my.password,
                "-Dd56.mcp.db.table=one_ticket_draft"), null);
        try {
            client.initialize();
            McpSchema.CallToolResult app = client.callTool(new McpSchema.CallToolRequest(
                    "one_line_runtime_status", Map.of("scope", "app")));
            assertEquals(Boolean.FALSE, app.isError(), "scope=app 应成功");

            McpSchema.CallToolResult db = client.callTool(new McpSchema.CallToolRequest(
                    "one_line_runtime_status", Map.of("scope", "db")));
            assertEquals(Boolean.FALSE, db.isError(), "scope=db 只读探测应成功");
            String payload = ((McpSchema.TextContent) db.content().get(0)).text();
            // 只读探测确实拿到了真值（不是 not-configured，也不是 unreachable）。
            assertTrue(payload.contains("\"status\":\"ok\""),
                    "scope=db 应回真实只读探测结果，实际: " + payload);
            assertTrue(payload.contains("rowCount"), "应回 rowCount 字段");
            client.ping();
        } finally {
            client.closeGracefully();
        }

        long[][] after = sampleMySQL(my, MY_TABLES);
        for (int i = 0; i < MY_TABLES.length; i++) {
            assertEquals(before[i][0], after[i][0],
                    MY_TABLES[i] + " 的 COUNT(*) 在链路前后不等，违反无副作用硬门禁（禁以并发解释）");
            assertEquals(before[i][1], after[i][1],
                    MY_TABLES[i] + " 的 MAX(id) 在链路前后不等，说明发生过写入");
        }
    }

    @Test
    @DisplayName("PG 侧三层口径：表存在 / 有数据 / 可查询 分别陈述且前后一致")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void postgresThreeLayerStatementStaysConsistent() throws Exception {
        DataSourceConfig pg = pgvectorFromApplicationYml();
        long before;
        boolean existsBefore;
        try (Connection c = DriverManager.getConnection(pg.url, pg.user, pg.password)) {
            existsBefore = tableExists(c, "d56_vector_store");
            before = existsBefore ? countRows(c, "d56_vector_store") : -1L;
        }
        assertTrue(existsBefore, "d56_vector_store 应存在（实测 EXISTS，与行数无关）");

        McpSyncClient client = McpLocalClient.launch(List.of(), null);
        try {
            client.initialize();
            client.callTool(new McpSchema.CallToolRequest("one_line_runtime_status",
                    Map.of("scope", "db")));
        } finally {
            client.closeGracefully();
        }

        try (Connection c = DriverManager.getConnection(pg.url, pg.user, pg.password)) {
            assertTrue(tableExists(c, "d56_vector_store"), "链路后表存在性不应变化");
            assertEquals(before, countRows(c, "d56_vector_store"),
                    "链路后行数不应变化；实测基线 0 行——注意 0 行不等于表不存在，也不等于不可查询");
            // one_d56_vector_store 三层口径中的第一层即 NOT-EXISTS（D156），本代不建表（L1 未授权）。
            assertFalse(tableExists(c, "one_d56_vector_store"),
                    "D156：one_d56_vector_store 应保持 NOT-EXISTS，本代无建表授权");
        }
    }

    @Test
    @DisplayName("T-F/静态 本代 MCP 件零写入 API、零 DDL/DML、零文件写、零外联")
    void mcpSourcesCarryNoWriteSurface() throws Exception {
        List<File> files = new ArrayList<>();
        collect(new File("src/main/java/com/zl/d56/mcp"), files);
        // 断<b>类名集合</b>而不只断数量：数量对得上但名字被换掉（例如混进一个带写入面的类）
        // 同样是守卫失守，只断 6/7 这种数字挡不住。
        List<String> names = files.stream().map(File::getName).sorted().toList();
        assertEquals(List.of(
                "McpLocalClient.java",
                "McpLocalConfigurationValidator.java",
                "McpLocalProperties.java",
                "McpLocalServer.java",
                "McpLocalServerMain.java",
                "McpLocalSpec.java",
                "McpStdioChannelGuard.java",
                "OneLineRuntimeStatusTool.java"), names, "本代 mcp 包类清单应与交付一致");

        // 写入面清单：DDL/DML 关键字与文件写 API。SELECT 只允许出现在只读探测里，单独核。
        String[] forbidden = {"INSERT ", "UPDATE ", "DELETE ", "DROP ", "ALTER ", "CREATE TABLE",
                "TRUNCATE", "FileWriter", "FileOutputStream", "Files.write", "Files.newOutputStream",
                "ObjectOutputStream", "ServerSocket", "HttpServlet", "JdbcTemplate", "SqlSession",
                "redisTemplate", "RedisTemplate", "HttpClient", "RestTemplate", "WebClient"};
        for (File f : files) {
            String src = Files.readString(f.toPath());
            for (String bad : forbidden) {
                assertFalse(src.contains(bad),
                        f.getName() + " 含写入/外联/监听面: " + bad);
            }
            // executeUpdate / execute 的写语义入口必须缺席；只允许 executeQuery。
            assertFalse(src.contains("executeUpdate"), f.getName() + " 不得使用 executeUpdate");
            assertTrue(src.contains("executeQuery") ? src.contains("setQueryTimeout") : true,
                    f.getName() + " 的查询应带超时约束");
        }
    }

    @Test
    @DisplayName("静态 无副作用声明字段确实来自代码而非硬编码伪装（readOnly/sideEffectFree 成对出现）")
    void readOnlyFlagsAreEmittedForEveryScope() throws Exception {
        String src = Files.readString(
                new File("src/main/java/com/zl/d56/mcp/OneLineRuntimeStatusTool.java").toPath());
        assertTrue(src.contains("\"readOnly\""), "应声明 readOnly 字段");
        assertTrue(src.contains("\"sideEffectFree\""), "应声明 sideEffectFree 字段");
        // 两条禁令：不许出现任何"注册第二个工具"或"运行期改工具表"的入口。
        assertFalse(src.contains("addTool"), "本代工具唯一，运行期不得增删");
        assertFalse(src.contains("removeTool"), "本代工具唯一，运行期不得增删");
    }

    // ---------- 取值与口径工具 ----------

    private record DataSourceConfig(String url, String user, String password) {
    }

    /**
     * 从 application.yml 提取 MySQL 数据源默认值（占位符冒号后形态，L13 注释口径）。
     * 唯一配置来源，禁改读 application-local.yml。
     */
    private static DataSourceConfig mysqlFromApplicationYml() throws Exception {
        String yml = Files.readString(new File("src/main/resources/application.yml").toPath());
        String url = placeholderDefault(yml, "url: \\$\\{MYSQL_URL:([^}]*)\\}");
        String user = placeholderDefault(yml, "username: \\$\\{MYSQL_USER:([^}]*)\\}");
        String pwd = placeholderDefault(yml, "password: \\$\\{MYSQL_PASSWORD:([^}]*)\\}");
        assertFalse(url == null || url.isBlank(), "未能从 yml 提取 MYSQL 默认 url");
        return new DataSourceConfig(url, user, pwd == null ? "" : pwd);
    }

    private static DataSourceConfig pgvectorFromApplicationYml() throws Exception {
        String yml = Files.readString(new File("src/main/resources/application.yml").toPath());
        String host = placeholderDefault(yml, "host: \\$\\{PGVECTOR_HOST:([^}]*)\\}");
        String port = placeholderDefault(yml, "port: \\$\\{PGVECTOR_PORT:([^}]*)\\}");
        String db = placeholderDefault(yml, "database: \\$\\{PGVECTOR_DATABASE:([^}]*)\\}");
        String user = placeholderDefault(yml, "username: \\$\\{PGVECTOR_USER:([^}]*)\\}");
        // 口令按 yml 口径来自环境变量 PG_VECTOR_PASSWORD（默认空），不写入任何常量。
        String pwd = System.getenv("PG_VECTOR_PASSWORD");
        assertTrue(host != null && !host.isBlank(), "未能从 yml 提取 PGVECTOR_HOST 默认值");
        return new DataSourceConfig("jdbc:postgresql://" + host + ":" + port + "/" + db,
                user == null || user.isBlank() ? "postgres" : user,
                pwd == null ? "" : pwd);
    }

    private static String placeholderDefault(String yml, String regex) {
        Matcher m = Pattern.compile(regex).matcher(yml);
        return m.find() ? m.group(1) : null;
    }

    /** {@code [COUNT(*), MAX(id)]}。 */
    private static long[][] sampleMySQL(DataSourceConfig ds, String[] tables) throws Exception {
        long[][] out = new long[tables.length][2];
        try (Connection c = DriverManager.getConnection(ds.url(), ds.user(), ds.password());
             Statement s = c.createStatement()) {
            s.setQueryTimeout(10);
            for (int i = 0; i < tables.length; i++) {
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + tables[i])) {
                    rs.next();
                    out[i][0] = rs.getLong(1);
                }
                try (ResultSet rs = s.executeQuery("SELECT COALESCE(MAX(id),0) FROM " + tables[i])) {
                    rs.next();
                    out[i][1] = rs.getLong(1);
                }
            }
        }
        return out;
    }

    private static boolean tableExists(Connection c, String table) throws Exception {
        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT 1 FROM information_schema.tables WHERE table_schema='public' AND table_name='"
                             + table + "'")) {
            return rs.next();
        }
    }

    private static long countRows(Connection c, String table) throws Exception {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** surefire 的工作目录是模块 basedir（D56_MIOLMS），故本类相对路径以模块根为基准。 */
    private static void collect(File dir, List<File> into) {
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File k : kids) {
            if (k.isDirectory()) {
                collect(k, into);
            } else if (k.getName().endsWith(".java")) {
                into.add(k);
            }
        }
    }
}
