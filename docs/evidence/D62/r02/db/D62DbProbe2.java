import java.sql.*; import java.io.PrintStream; import java.nio.charset.StandardCharsets;
public class D62DbProbe2 {
  public static void main(String[] a) throws Exception {
    PrintStream out = new PrintStream(System.out,true,StandardCharsets.UTF_8);
    String url = "jdbc:mysql://127.0.0.1:3306/ai_db?useUnicode=true&characterEncoding=utf8"
        + "&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=5000";
    try (Connection c = DriverManager.getConnection(url, "root", System.getenv("MYSQL_PASSWORD"))) {
      q(c,out,"SELECT COUNT(*) AS n FROM chat_session");
      q(c,out,"SELECT COUNT(*) AS n FROM chat_message");
      // 是否存在含设备号的既存会话投影（T1 真链前提），只读探查，不写
      q(c,out,"SELECT s.session_id, COUNT(m.id) AS msgs FROM chat_session s LEFT JOIN chat_message m"
            + " ON m.session_id=s.session_id GROUP BY s.session_id ORDER BY msgs DESC LIMIT 6");
      q(c,out,"SELECT COUNT(*) AS with_device_marker FROM chat_message WHERE content LIKE '%DEV-A1%'");
      q(c,out,"SELECT part_code, availability, quantity, quantity_unit FROM one_spare_stock LIMIT 3");
      q(c,out,"SELECT draft_id, draft_status, user_id, fault_code FROM one_ticket_draft ORDER BY id DESC LIMIT 4");
      out.println("END=OK");
    } catch (SQLException e) { out.println("FAIL sqlState=" + e.getSQLState() + " msg=" + e.getMessage()); }
  }
  static void q(Connection c, PrintStream o, String sql) {
    o.println("SQL> " + sql);
    try (Statement s=c.createStatement(); ResultSet r=s.executeQuery(sql)) {
      ResultSetMetaData md=r.getMetaData(); int n=0;
      while (r.next() && n<8) { StringBuilder b=new StringBuilder("   |");
        for (int i=1;i<=md.getColumnCount();i++) b.append(' ').append(md.getColumnLabel(i)).append('=').append(r.getString(i));
        o.println(b); n++; }
      o.println("   rows<=" + n);
    } catch (SQLException e) { o.println("   ERR " + e.getMessage()); }
  }
}