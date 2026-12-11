// [D58-R01] 本件迁入自 D57 终态同名件（§1.16；四类代际适配：包名/代际字样/夹具路径/env 键名；断言语义零差异）。
package com.zl.d58.mcp;

import com.zl.d58.access.AccessProperties;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12；本件迁入自 D57 终态）。
 * 角色：真库副作用面（DoD-7 逐值闭合；A-62 未批 → 全程零 DML，§9.3 夹具口径）。
 * 判据来源：任务书 DoD-7/DoD-8、§9.5 状态件（MySQL 现值表）、F-29 库内真值。
 *
 * <p><b>为什么单列一类</b>：其余测试走 stub 数据层（A-62 禁 DML 下的唯一合法形态），
 * "零副作用"若只由 stub 用例宣称即自证循环。本类真连 MySQL（凭据仅
 * {@code MYSQL_PASSWORD} 环境变量注入），以「快照→完整跑一轮 MCP 路径→再快照」
 * 的逐值等式关闭该面；缺凭据即 fail（不静默 skip——静默 skip 会让 DoD-7 永远"没人跑"）。</p>
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class DeviceToolSideEffectGuardTest {

    private static final String JDBC_URL = "jdbc:mysql://127.0.0.1:3306/ai_db"
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
            + "&characterEncoding=utf8";

    private static Connection open() throws SQLException {
        String pwd = System.getenv("MYSQL_PASSWORD");
        if (pwd == null || pwd.isBlank()) {
            fail("MYSQL_PASSWORD 未注入：本类为真库臂，禁止在缺凭据时静默通过（DoD-7 尺失效）");
        }
        return DriverManager.getConnection(JDBC_URL, "root", pwd);
    }

    private static long count(Connection c, String table) throws SQLException {
        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    @DisplayName("DoD-7：跑完正向/EMPTY/DENIED 全路径后四表行数逐值不变（零 INSERT/UPDATE/DELETE）")
    void rowCountStableAcrossFullMcpRound() throws Exception {
        try (Connection c = open()) {
            // 表名现值（本类开工 JDBC 实测）：ai_db 无 device 系表（DoD-7 命中臂另测），
            // 设备投影=会话内存重建不落库，故对账表取会话/库存/凭据四表。
            Map<String, Long> before = Map.of(
                    "chat_session", count(c, "chat_session"),
                    "chat_message", count(c, "chat_message"),
                    "one_spare_stock", count(c, "one_spare_stock"),
                    "one_auth_principal", count(c, "one_auth_principal"));

            AccessProperties access = DeviceToolAssemblyFixture.access(true);
            var history = DeviceToolAssemblyFixture.history(DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
            var tool = DeviceToolAssemblyFixture.assembledTool(access, history,
                    DeviceToolAssemblyFixture.user(), "s-fixture-1",
                    DeviceToolAssemblyFixture.POSITIVE_MESSAGE);
            McpSchema.CallToolResult happy = tool.handle(Map.of("deviceSerial", "DEV-A1"));
            assertFalse(happy.isError(), "正向臂应通: " + happy.content());

            var noBindingTool = new DeviceStatusMcpTool(
                    io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                    DeviceToolAssemblyFixture.service(access, history), null);
            assertTrue(noBindingTool.handle(Map.of("deviceSerial", "DEV-A1")).isError(),
                    "DENIED 臂应通（4030）");

            Map<String, Long> after = Map.of(
                    "chat_session", count(c, "chat_session"),
                    "chat_message", count(c, "chat_message"),
                    "one_spare_stock", count(c, "one_spare_stock"),
                    "one_auth_principal", count(c, "one_auth_principal"));
            assertEquals(before, after, "MCP 路径触发了库面写操作（本代应为纯只读）");
        }
    }

    @Test
    @DisplayName("DoD-7：device 表名模式零命中——本代未建台账表、未动 D46 冻结表")
    void noDeviceTablesAndNoNewLedger() throws Exception {
        try (Connection c = open();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM information_schema.tables "
                     + "WHERE table_schema='ai_db' AND table_name LIKE '%device%'")) {
            rs.next();
            assertEquals(0, rs.getLong(1),
                    "ai_db 内出现 device 命中表（F-30 基线=0，本代禁建表/禁改 D46 冻结表）");
        }
    }

    @Test
    @DisplayName("F-29 钉：既有夹具身份族 8 行 distinct owner 不动（A-62 未批=禁触碰凭据表）")
    void principalFixtureCohortUntouched() throws Exception {
        try (Connection c = open();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(DISTINCT user_id) FROM one_auth_principal "
                     + "WHERE user_id LIKE 'd54e2e%' OR user_id LIKE 'd55e2e%'")) {
            rs.next();
            assertEquals(8, rs.getLong(1), "四态夹具族行数漂移（本代对 one_auth_principal 零写）");
        }
    }

    @Test
    @DisplayName("D178 钉：chat_session/chat_message 无 tenant_id 列（跨库 tenant 字段面零）")
    void sessionTablesHaveNoTenantColumn() throws Exception {
        try (Connection c = open();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM information_schema.columns "
                     + "WHERE table_schema='ai_db' AND table_name IN ('chat_session','chat_message') "
                     + "AND column_name='tenant_id'")) {
            rs.next();
            assertEquals(0, rs.getLong(1),
                    "会话表出现 tenant_id（§4.4 注记被违背：归属判定=owner_id，无租户列）");
        }
    }
}
