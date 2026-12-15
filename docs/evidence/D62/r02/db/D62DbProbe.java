// 代际归属：M5-Java / D62 R2 ③（用户授权实连 DB 做只读对账）。
// 本件只做 SELECT，零 DDL、零写入；密码仅从环境变量 MYSQL_PASSWORD 读取，不打印、不落盘。
import java.sql.*;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

public class D62DbProbe {

    private static final String URL = "jdbc:mysql://127.0.0.1:3306/ai_db"
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
            + "&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=5000&socketTimeout=20000";

    public static void main(String[] args) throws Exception {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        String user = System.getenv("MYSQL_USER") == null ? "root" : System.getenv("MYSQL_USER");
        String pass = System.getenv("MYSQL_PASSWORD");
        out.println("PROBE_START user=" + user + " passFromEnv=" + (pass == null ? "ABSENT" : "PRESENT"));
        try (Connection c = DriverManager.getConnection(URL, user, pass)) {
            out.println("LEVEL1_CONNECT=OK catalog=" + c.getCatalog() + " product="
                    + c.getMetaData().getDatabaseProductVersion() + " readonlyTxSupported="
                    + c.getMetaData().supportsTransactions());

            count(c, out, "one_spare_stock");
            count(c, out, "one_ticket_draft");
            count(c, out, "one_ticket_approval_audit");
            count(c, out, "knowledge_document");
            count(c, out, "one_auth_principal");

            cols(c, out, "one_spare_stock");
            cols(c, out, "one_ticket_draft");

            // ② 的关键事实：三支 classpath 语料 documentId 在 knowledge_document 是否有权限标签行
            String[] docs = {"DOC-CNC-COOLING-001", "DOC-SERVO-TROUBLE-002", "DOC-WORKORDER-SPEC-003"};
            for (String d : docs) {
                q(c, out, "SELECT document_id, tenant_id, dept_id, device_id FROM knowledge_document"
                        + " WHERE document_id='" + d + "' LIMIT 2");
            }
            // ① 的关键事实：生产装配位身份解析需要 one_auth_principal 有可用行（enabled 且未过期）
            q(c, out, "SELECT COUNT(*) AS total,"
                    + " SUM(CASE WHEN enabled=1 THEN 1 ELSE 0 END) AS enabled_rows,"
                    + " SUM(CASE WHEN enabled=1 AND (expires_at IS NULL OR expires_at>NOW()) THEN 1 ELSE 0 END) AS usable_rows"
                    + " FROM one_auth_principal");
            q(c, out, "SELECT user_id, tenant_id, dept_id, device_scopes, role FROM one_auth_principal"
                    + " WHERE enabled=1 AND (expires_at IS NULL OR expires_at>NOW()) ORDER BY user_id LIMIT 5");
            // T5/T6 数据面事实（只读，取真实分布供对账表使用）
            q(c, out, "SELECT COUNT(*) AS rows_total FROM one_spare_stock");
            q(c, out, "SELECT draft_status, COUNT(*) AS n FROM one_ticket_draft GROUP BY draft_status");
            out.println("PROBE_END=OK");
        } catch (SQLException e) {
            out.println("PROBE_FAIL sqlState=" + e.getSQLState() + " code=" + e.getErrorCode()
                    + " msg=" + e.getMessage());
            throw e;
        }
    }

    private static void count(Connection c, PrintStream out, String t) {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT COUNT(*) FROM " + t)) {
            r.next();
            out.println("TABLE " + t + " exists=TRUE rows=" + r.getLong(1));
        } catch (SQLException e) {
            out.println("TABLE " + t + " exists=FALSE sqlState=" + e.getSQLState() + " msg=" + e.getMessage());
        }
    }

    private static void cols(Connection c, PrintStream out, String t) throws SQLException {
        DatabaseMetaData md = c.getMetaData();
        StringBuilder sb = new StringBuilder("COLUMNS " + t + " =");
        try (ResultSet rs = md.getColumns(null, null, t, null)) {
            while (rs.next()) {
                sb.append(' ').append(rs.getString("COLUMN_NAME")).append(':').append(rs.getString("TYPE_NAME"));
            }
        }
        out.println(sb);
    }

    private static void q(Connection c, PrintStream out, String sql) {
        out.println("SQL> " + sql);
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            int n = 0;
            ResultSetMetaData md = r.getMetaData();
            while (r.next() && n < 8) {
                StringBuilder row = new StringBuilder("   |");
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    row.append(' ').append(md.getColumnLabel(i)).append('=').append(r.getString(i));
                }
                out.println(row);
                n++;
            }
            out.println("   rows_returned<=" + n);
        } catch (SQLException e) {
            out.println("   ERR sqlState=" + e.getSQLState() + " msg=" + e.getMessage());
        }
    }
}
