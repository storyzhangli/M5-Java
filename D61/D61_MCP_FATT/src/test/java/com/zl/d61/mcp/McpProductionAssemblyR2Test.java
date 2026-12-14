/* D61 迁入注记（A-103 · §6.5）：本件复制自上一代（MCP 身份、权限和信任边界代，模块 D60_MCP_IAATB）
   src\test\java 的同名件，仅做代际字面替换（d60/D60→d61/D61）与归属行保护，测试语义、用例数
   与断言均未改动；作用是给 D61「MCP 故障与传输测试」提供 168 @Test 回归分母。
   lineage：D59 原始新写 → D60 迁入（A-90）→ D61 迁入（A-103）
   注：下文「代际归属／新增（非迁入）／[D60-R0x]」等行按真实出处保留 D60，不冒充本代新写；
       其余 D61/d61 字面为代际键位、类名与路径，属必要替换。 */
// [D60-R2] 测试类 #2：生产装配身份闸与键位消费（需求①⑤装配面 + D234 兑现，无 Spring 无进程）。
package com.zl.d61.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d61.access.AuthPrincipal;
import com.zl.d61.access.AuthPrincipalRepository;
import com.zl.d61.access.AuthRole;
import com.zl.d61.config.McpServerProductionAssembly;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D60 R2。
 * 判据：任务书①（装配入口与身份闸的静态形态）、⑤（带外绑定 fail-closed 的解析层）。
 * 手法：容器启动成本高的面走源级断言（{@link GuardSourceScanner} 同族纪律）；
 * 纯逻辑面（bind 键闸/sanitize/repo 映射/args 切分）直测。
 */
class McpProductionAssemblyR2Test {

    // ===== 身份闸（assemble 前置分支：Spring 启动之前，快速可直测） =====

    @Test
    @DisplayName("p1 bind-user-id 空 → AssemblyRefusal，且发生在任何容器动作之前")
    void blankBindUserRefuses() {
        McpLocalProperties p = McpClientAssemblyFixture.props(true, true, 12000, 12000, false, false);
        McpServerProductionAssembly.AssemblyRefusal refusal = assertThrows(
                McpServerProductionAssembly.AssemblyRefusal.class,
                () -> McpServerProductionAssembly.assemble(p));
        assertTrue(refusal.getMessage().contains("bind-user-id"));
    }

    @Test
    @DisplayName("p2 只给 user 不给 tenant → 同闸拒绝（两键必须成对，禁半绑定）")
    void halfBindRefuses() {
        McpLocalProperties p = McpClientAssemblyFixture.props(true, true, 12000, 12000, false, false);
        p.getDeviceTool().setBindUserId("d55e2eUser");
        assertThrows(McpServerProductionAssembly.AssemblyRefusal.class,
                () -> McpServerProductionAssembly.assemble(p));
    }

    // ===== sanitize（stderr 注入防线） =====

    @Test
    @DisplayName("p3 sanitize 矩阵：安全集透传 / 控制符与换行剥除 / null 定型 / 64 字符截断")
    void sanitizeMatrix() {
        assertEquals("d55e2eUser", McpServerProductionAssembly.sanitize("d55e2eUser"));
        assertEquals("aB3._-", McpServerProductionAssembly.sanitize("aB3._-"));
        assertEquals("ab", McpServerProductionAssembly.sanitize("a\nb\r"));
        assertEquals("", McpServerProductionAssembly.sanitize("中文😀"));
        assertEquals("null", McpServerProductionAssembly.sanitize(null));
        assertEquals(64, McpServerProductionAssembly.sanitize("x".repeat(200)).length());
    }

    // ===== repo 权威表解析（mock JdbcTemplate，逐字段映射 + 空白入参零查询） =====

    private static Map<String, Object> row(String user, String tenant, String role, String scopes,
                                           int enabled, LocalDateTime expires) {
        return Map.of(
                "token_sha256", "a".repeat(64),
                "user_id", user,
                "tenant_id", tenant,
                "dept_id", "D55-DEPT-A",
                "device_scopes", scopes,
                "role", role,
                "enabled", enabled,
                "expires_at", expires);
    }

    @Test
    @DisplayName("p4 可用行 → AuthPrincipal 逐字段映射（scopes JSON 解析、AuthRole 封闭值域）")
    void usableRowMaps() {
        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        LocalDateTime far = LocalDateTime.of(2099, 12, 31, 23, 59, 59);
        Mockito.when(jdbc.queryForList(Mockito.anyString(), Mockito.eq("d55e2eUser"), Mockito.eq("D55E2E")))
                .thenReturn(List.of(row("d55e2eUser", "D55E2E", "USER", "[\"DEV-A1\"]", 1, far)));
        AuthPrincipalRepository repo = new AuthPrincipalRepository(jdbc, new ObjectMapper());
        Optional<AuthPrincipal> got = repo.findUsableByUserIdAndTenantId("d55e2eUser", "D55E2E");
        assertTrue(got.isPresent());
        AuthPrincipal p = got.get();
        assertEquals("d55e2eUser", p.userId());
        assertEquals("D55E2E", p.tenantId());
        assertEquals("D55-DEPT-A", p.deptId());
        assertEquals(java.util.Set.of("DEV-A1"), p.deviceScopes());
        assertEquals(AuthRole.USER, p.role());
        assertTrue(p.enabled());
        assertEquals(far, p.expiresAt());
    }

    @Test
    @DisplayName("p5 查询空集（停用/过期/不存在三态归一）→ empty，映射层不猜测")
    void emptyResultSet() {
        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        Mockito.when(jdbc.queryForList(Mockito.anyString(),
                Mockito.eq("d55e2eDis"), Mockito.eq("D55E2E"))).thenReturn(List.of());
        AuthPrincipalRepository repo = new AuthPrincipalRepository(jdbc, new ObjectMapper());
        assertTrue(repo.findUsableByUserIdAndTenantId("d55e2eDis", "D55E2E").isEmpty());
    }

    @Test
    @DisplayName("p6 入参空白 → empty 且不触库（禁把空键送查询，缺配与查无归一 fail-closed）")
    void blankInputsNeverQuery() {
        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        AuthPrincipalRepository repo = new AuthPrincipalRepository(jdbc, new ObjectMapper());
        assertTrue(repo.findUsableByUserIdAndTenantId(" ", "D55E2E").isEmpty());
        assertTrue(repo.findUsableByUserIdAndTenantId("d55e2eUser", null).isEmpty());
        Mockito.verifyNoInteractions(jdbc);
    }

    // ===== 源级断言（容器/进程形态的高成本面，静态可机检） =====

    private static String sourceOf(String rel) throws Exception {
        return Files.readString(Path.of("src/main/java/com/zl/d61", rel));
    }

    @Test
    @DisplayName("p7 ServerMain 生产分支四档齐备：exit2/3 原样 + exit4 装配拒绝 + exit5 装配故障")
    void serverMainExitTiers() throws Exception {
        String main = sourceOf("mcp/McpLocalServerMain.java");
        assertTrue(main.contains("System.exit(4)"), "装配拒绝档缺失");
        assertTrue(main.contains("System.exit(5)"), "装配故障档缺失");
        assertTrue(main.contains("McpServerProductionAssembly.assemble(props)"), "生产装配接线缺失");
        assertTrue(main.contains("McpLocalServer.start(props, null, null, assembly.deviceTool())"),
                "四参装配 start 缺失（禁另开执行通道）");
        // 关闭态恒等：else 分支仍走三参 start。
        assertTrue(main.contains("server = McpLocalServer.start(props, null, null);"));
    }

    @Test
    @DisplayName("p8 装配件 Stdio 纯净与最小容器钉项齐备（logback-mcp-stdio/NONE-web/access 开闸）")
    void assemblyPropertyPins() throws Exception {
        String asm = sourceOf("config/McpServerProductionAssembly.java");
        assertTrue(asm.contains("logging.config=classpath:logback-mcp-stdio.xml"));
        assertTrue(asm.contains("WebApplicationType.NONE"), "DoD-2 零端口前提");
        assertTrue(asm.contains("app.access.enabled=true"), "身份解析条件件必须开闸");
        assertTrue(asm.contains("app.mcp.client.dialog-bridge-enabled=false"), "子进程禁再向下游 spawn");
        assertTrue(asm.contains("findUsableByUserIdAndTenantId"), "权威表消费点");
        assertTrue(asm.contains("ctx.close()"), "拒绝/故障路径必须释放容器");
        // Stdio 专用日志件存在且零 stdout appender——剥 XML 注释后再断（说明性注释里
        // 出现 "System.out" 字样是文档事实，不得参与尺判，S136 同族）。
        String logbackRaw = Files.readString(Path.of("src/main/resources/logback-mcp-stdio.xml"));
        String logback = logbackRaw.replaceAll("(?s)<!--.*?-->", "");
        assertTrue(logback.contains("<target>System.err</target>"));
        assertTrue(!logback.contains("System.out"));
    }

    @Test
    @DisplayName("p9 治理面复用断言：装配件取容器单例 ToolExecutionService，零第二执行通道符号")
    void reusesExistingExecutionChannel() throws Exception {
        String asm = sourceOf("config/McpServerProductionAssembly.java");
        assertTrue(asm.contains("ctx.getBean(ToolExecutionService.class)"), "复用容器单例");
        assertTrue(asm.contains("new DeviceStatusMcpTool("), "委派件唯一构造点");
        // 反证：装配件代码区（剥注释/字符串外由 codeArea 保证）不经任何数据访问类型
        // ——D183 边界在 config 件同样自律（本件只经 Repository 接口消费，Repository 本身
        // 属 access 包授权面，不在禁用符号表内）。
        // moduleSrcRoot() 实为 mcp 包目录（p9 首跑 NoSuchFile 教训）——统一走 surefire
        // basedir 相对形（与 sourceOf 同尺，模块根=工程目录实测稳定）。
        String code = GuardSourceScanner.codeArea(new java.io.File(
                "src/main/java/com/zl/d61/config/McpServerProductionAssembly.java"));
        // 词界尺（p9 二跑教训：子串尺把 McpJsonDefaults.getMapper() 误报成 Mapper——
        // S136 同族"尺误报也是尺缺陷"）。
        for (String banned : List.of("Mapper", "DataSource", "JdbcTemplate", "ResultSet", "DriverManager")) {
            assertTrue(!java.util.regex.Pattern.compile("\\b" + banned + "\\b")
                            .matcher(code).find(),
                    "装配件代码区禁现数据访问符号: " + banned);
        }
    }

    // ===== D234：args 键消费切分（工厂侧单元） =====

    @Test
    @DisplayName("p10 splitArgs 矩阵：空恒等 R01 形 / 多 token / 连续空白 / null")
    void splitArgsMatrix() {
        assertTrue(McpClientSessionFactory.splitArgs(null).isEmpty());
        assertTrue(McpClientSessionFactory.splitArgs("   ").isEmpty());
        assertEquals(List.of("-Dd61.mcp.device-tool.enabled=true"),
                McpClientSessionFactory.splitArgs("-Dd61.mcp.device-tool.enabled=true"));
        assertEquals(List.of("-Da=1", "-Db=2"),
                McpClientSessionFactory.splitArgs("  -Da=1   -Db=2 "));
    }

    @Test
    @DisplayName("p11 properties() 键位快照单源（工厂与桥共用同一 props 实例，禁第二份读点）")
    void propertiesSnapshotSingleSource() {
        McpLocalProperties p = McpClientAssemblyFixture.props(true, true, 12000, 12000, false, true);
        McpClientSessionFactory f = new McpClientSessionFactory(p);
        assertSame2(p, f.properties());
    }

    private static void assertSame2(McpLocalProperties expected, McpLocalProperties actual) {
        org.junit.jupiter.api.Assertions.assertSame(expected, actual);
    }
}
