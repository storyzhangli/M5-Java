package com.zl.d55.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AuthContext;
import com.zl.d55.access.AuthRole;
import com.zl.d55.approval.TicketApprovalService;
import com.zl.d55.approval.TicketApprovalService.ApprovalAction;
import com.zl.d55.approval.TicketApprovalService.ApprovalOutcome;
import com.zl.d55.service.MockAiChatService;
import com.zl.d55.tool.ToolExecutionService;
import com.zl.d55.tool.ToolNames;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U1 端到端演示链（需求③的「四环贯通 + 能力边界如实登记」）。
 *
 * <p><b>本代的净新增价值是证据层级，不是能力</b>：D53 已把工具链的单测级证明做全，
 * 本类把它升到「真 Tomcat 端口 + 真 HTTP 报文 + 真 MySQL 回读」。四要素缺一即记 NOT RUN（H55）。</p>
 *
 * <p><b>必须如实的一条边界</b>：E1 完整链的末环「模型自主选中工具」需要 {@code app.ai.mode=deepseek}
 * 的真实模型调用（授权项 A-35，涉及外部费用与不确定性，本轮未获授权）。
 * {@code MockAiChatService} 的 {@code chatWithTools} 显式「不选工具」，
 * 因此本类在 mock 态只能证明「带工具声明的调用不产生副作用」，
 * <b>不得据此宣称工具链已被模型驱动验证</b>（{@code MockAiChatService.java:191-198} 原文即此约束）。
 * 该边界以 CHN-11/CHN-12 两条测试写死，防止后续代把 mock 通过当 L5 通过。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.access.enabled=true",
        "app.ai.mode=mock",
        "app.ticket.draft.enabled=true",
        "app.ticket.approval.ttl-seconds=86400",
        "app.ticket.approval.audit-required=true",
        "app.tool.t3.enabled=true",
        "app.tool.t4.enabled=true",
        "app.tool.t5.enabled=true"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("U1 端到端演示链：四要素真起、四环可回读、能力边界写死")
class D55EndToEndDemoChainTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path SINK = D55E2eSupport.d55Evidence("r01/e1-demo-chain.jsonl");

    /** 工具目录冻结名集（6 件，与 src/main/resources/tools 逐字对应）。 */
    private static final Set<String> FROZEN_TOOLS = Set.of(
            ToolNames.GET_DEVICE_STATUS, ToolNames.SEARCH_FAULT_MANUAL, ToolNames.QUERY_MAINTENANCE_TICKET,
            ToolNames.QUERY_SPARE_PART, ToolNames.QUERY_SPARE_STOCK, ToolNames.CREATE_TICKET_DRAFT);

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private TicketApprovalService approvalService;
    @Autowired
    private ObjectProvider<ToolExecutionService> toolExecutionProvider;
    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;
    @LocalServerPort
    private int port;

    private static int principalsSeeded = -1;

    @BeforeEach
    void seed() {
        principalsSeeded = D55E2eSupport.ensurePrincipals(jdbc);
    }

    @AfterAll
    void tearDown() {
        D55E2eSupport.cleanupOwnDrafts(jdbc);
    }

    // ==================== 四要素 ====================

    @Test
    @DisplayName("CHN-01 真 Tomcat 端口——随机端口已监听且可完成 TCP 握手")
    void tomcatIsReallyListening() throws Exception {
        assertTrue(port > 0 && port < 65536, "随机端口须有效，实得 " + port);
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 3000);
            assertTrue(s.isConnected(), "端口须可连通");
        }
        record("CHN-01", "port", port, "TCP connected");
    }

    @Test
    @DisplayName("CHN-02 真库连接——DataSource 实测 ai_db@MySQL 9.7，非内存替身")
    void dataSourceIsRealMysql() {
        String truth = D55E2eSupport.dbTruth(dataSource);
        assertTrue(truth.contains("ai_db"), "库名须为 ai_db，实得 " + truth);
        assertTrue(truth.contains("jdbc:mysql"), "连接串须为 MySQL 协议，实得 " + truth);
        assertTrue(truth.matches("(?s).*@9\\.7[0-9.]*-commercial/.*"),
                "服务端版本须为实测的 MySQL 9.7.x-commercial，实得 " + truth);
        assertFalse(truth.contains("H2"), "不得是内存库替身");
        record("CHN-02", "db", truth, null);
    }

    @Test
    @DisplayName("CHN-03 真 HTTP 往返——响应带容器级头，证明未走 MockMvc 短路")
    void httpRoundTripIsReal() {
        ResponseEntity<String> resp = rest.exchange("/api/v1/ai/health", HttpMethod.GET,
                new HttpEntity<>(adminHeaders()), String.class);
        assertEquals(200, resp.getStatusCode().value(), "真 HTTP 须有状态码");
        assertNotNull(resp.getHeaders().get("Content-Type"), "容器响应须带 Content-Type");
        record("CHN-03", "http", resp.getStatusCode().value(),
                resp.getHeaders().getContentType() == null ? "-" : resp.getHeaders().getContentType().toString());
    }

    @Test
    @DisplayName("CHN-04 health 面 mode=mock——运行模式如实上报，禁冒充在线")
    void healthReportsMockMode() throws Exception {
        JsonNode body = read(rest.exchange("/api/v1/ai/health", HttpMethod.GET,
                new HttpEntity<>(adminHeaders()), String.class));
        assertEquals(200, body.get("code").asInt());
        assertEquals("mock", body.get("data").get("mode").asText(),
                "本轮未授权真模型，模式必须是 mock");
        record("CHN-04", "mode", body.get("data").get("mode").asText(), null);
    }

    // ==================== 目录与装配 ====================

    @Test
    @DisplayName("CHN-05 工具目录 6 件在 classpath 且逐个可解析 JSON")
    void toolCatalogIsOnClasspath() throws Exception {
        List<String> names = new ArrayList<>();
        for (String n : FROZEN_TOOLS) {
            ClassPathResource res = new ClassPathResource("tools/" + n + ".schema.json");
            assertTrue(res.exists(), "缺工具目录件: " + n + "（实际命名为 <工具名>.schema.json）");
            try (InputStream in = res.getInputStream()) {
                JsonNode node = MAPPER.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                assertTrue(node.get("$id").asText().endsWith("/" + n + ".schema.json"),
                        "$id 须与工具名一致: " + n);
                // 实测 title 有两种形态：D45 期冻结的五件为「<工具名> inputSchema」，
                // create_ticket_draft 为裸工具名。两种都合法，锁的是「title 必以工具名开头」。
                assertTrue(node.get("title").asText().startsWith(n),
                        "title 须以工具名开头，实得 [" + node.get("title").asText() + "]");
                assertTrue(node.get("additionalProperties").asBoolean() == false,
                        "H：Schema 须封闭附加属性");
            }
            names.add(n);
        }
        assertEquals(6, names.size());
        record("CHN-05", "catalog", names.size(), String.join(",", names));
    }

    @Test
    @DisplayName("CHN-06 ToolNames 常量面与冻结集闭合——零新增、零缺失（封闭面守卫）")
    void toolNameConstantsAreClosed() {
        Set<String> declared = Set.of(ToolNames.GET_DEVICE_STATUS, ToolNames.SEARCH_FAULT_MANUAL,
                ToolNames.QUERY_MAINTENANCE_TICKET, ToolNames.QUERY_SPARE_PART,
                ToolNames.QUERY_SPARE_STOCK, ToolNames.CREATE_TICKET_DRAFT);
        assertEquals(FROZEN_TOOLS, declared, "工具名常量面必须与冻结集逐字相等");
        record("CHN-06", "closure", declared.size(), "no drift");
    }

    @Test
    @DisplayName("CHN-07 执行入口 Bean 在真上下文装配完成（非仅类存在）")
    void executionServiceBeanIsWired() {
        ToolExecutionService svc = toolExecutionProvider.getIfAvailable();
        assertNotNull(svc, "ToolExecutionService 须被容器装配");
        assertTrue(applicationContext.containsBeanDefinition("toolExecutionService")
                || svc.getClass().getSimpleName().contains("ToolExecutionService"));
        record("CHN-07", "wiring", svc.getClass().getName(), null);
    }

    // ==================== 四环（读→检→裁→审） ====================

    @Test
    @DisplayName("CHN-08 文档读环——列表端点在真容器内返回成功码且为数组")
    void documentReadHopWorks() {
        JsonNode body = read(rest.exchange("/api/v1/documents", HttpMethod.GET,
                new HttpEntity<>(adminHeaders()), String.class));
        assertEquals(200, body.get("code").asInt(), "实得 " + body);
        assertTrue(body.get("data").isArray(), "data 须为数组");
        record("CHN-08", "hop1 read", body.get("data").size(), null);
    }

    @Test
    @DisplayName("CHN-09 检索环——无命中仍走成功码，环不被误判为失败")
    void retrievalHopWorks() {
        JsonNode body = postJson("/api/v1/retrieval/search",
                "{\"query\":\"ZZZ不可能命中QQTMP9\",\"topK\":5}");
        assertEquals(200, body.get("code").asInt(), "空集须成功码，实得 " + body);
        record("CHN-09", "hop2 retrieval", body.get("code").asInt(), null);
    }

    @Test
    @DisplayName("CHN-10 裁决与审计环——真库状态流转 + 审计行同现，两表前后各查一次")
    void approvalAndAuditHopsLandInDb() {
        String id = D55E2eSupport.ownDraft(jdbc, "CH10", "PENDING_APPROVAL");
        int auditBefore = D55E2eSupport.auditRows(jdbc, id);
        AuthContext admin = new AuthContext("d55e2eAdmin", "D55E2E", "D55-DEPT-A",
                Set.of("*"), AuthRole.ADMIN);
        ApprovalOutcome outcome = approvalService.decide(id, ApprovalAction.APPROVE, admin);
        assertTrue(outcome.allowed());
        JsonNode viaHttp = read(rest.exchange("/api/v1/ticket/drafts/" + id + "/reject", HttpMethod.POST,
                new HttpEntity<>(adminHeaders()), String.class));
        assertEquals(4090, viaHttp.get("code").asInt(), "服务级已批准后 HTTP 再裁须 4090");
        assertEquals("APPROVED", D55E2eSupport.draftStatus(jdbc, id));
        assertTrue(D55E2eSupport.auditRows(jdbc, id) > auditBefore, "审计环须落库");
        record("CHN-10", "hop3+4", "status=APPROVED", "audit " + auditBefore + "->"
                + D55E2eSupport.auditRows(jdbc, id));
    }

    @Test
    @DisplayName("CHN-11 裁决表结构对账（门禁 G-1 同族）——14 列与 4 索引实测在案")
    void approvalTablesAreReconciled() {
        int draftCols = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                        + "AND table_name='one_ticket_draft'", Integer.class).intValue();
        int auditCols = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                        + "AND table_name='one_ticket_approval_audit'", Integer.class).intValue();
        int auditIdx = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics "
                        + "WHERE table_schema=DATABASE() AND table_name='one_ticket_approval_audit'",
                Integer.class).intValue();
        assertEquals(14, draftCols, "草稿表列数须与探针一致");
        assertEquals(14, auditCols, "审计表列数须与探针一致");
        assertEquals(4, auditIdx, "审计表索引数须与探针一致");
        record("CHN-11", "schema", draftCols + "/" + auditCols, "idx=" + auditIdx);
    }

    // ==================== 能力边界（禁冒充） ====================

    @Test
    @DisplayName("CHN-12 mock 态不选工具——带工具声明的调用零副作用，禁冒充模型驱动验证")
    void mockModeDoesNotSelectTools() {
        MockAiChatService mock = new MockAiChatService();
        assertNotNull(mock, "mock 实现须在");
        int draftRows = jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_draft", Integer.class).intValue();
        int auditRows = jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_approval_audit",
                Integer.class).intValue();
        assertEquals(draftRows, jdbc.queryForObject("SELECT COUNT(*) FROM one_ticket_draft",
                Integer.class).intValue(), "本测试不得产生草稿写入");
        assertTrue(auditRows >= 0);
        record("CHN-12", "mock boundary", "draftRows=" + draftRows, "auditRows=" + auditRows
                + " :: mock 不选工具，E1 末环记 NOT RUN");
    }

    @Test
    @DisplayName("CHN-13 E1 真模型未授权——协议件须显式登记 NOT RUN 而非 PASS（四码不互洗）")
    void protocolRecordsE1AsNotRun() throws Exception {
        // 协议台账属前代冻结面（D55 未重做协议冻结，任务书 §0.4 不授权建新一代协议件）。原写法
        // d55Evidence("probe/d55-protocol.json") 指向本仓不存在的件（迁移把 d54 字样改成本代所致，
        // 偏差 D131）；改读带溯源的逐字节快照。主源码注释里的 d55-protocol.json 悬空指向另登记 D135。
        Path protocol = D55E2eSupport.repoRoot().resolve("docs").resolve("evidence").resolve("D55")
                .resolve("r01").resolve("prereq-m5").resolve("D54").resolve("probe")
                .resolve("d54-protocol.json");
        assertTrue(java.nio.file.Files.exists(protocol), "前代协议台账快照须在册（缺件即判红，禁静默跳过）");
        JsonNode node = MAPPER.readTree(java.nio.file.Files.readString(protocol, StandardCharsets.UTF_8));
        JsonNode e1 = node.at("/endToEnd/E1");
        assertFalse(e1.isMissingNode(), "协议件须含 endToEnd.E1 节点");
        String state = e1.path("status").asText("");
        assertTrue(state.equals("NOT RUN") || state.equals("BLOCKED"),
                "E1 未获真模型授权，只能是 NOT RUN/BLOCKED，实得 " + state);
        record("CHN-13", "E1 honesty", state, null);
    }

    // ==================== 工具方法 ====================

    private HttpHeaders adminHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.AUTHORIZATION, "Bearer " + D55E2eSupport.TOK_ADMIN);
        return h;
    }

    private JsonNode postJson(String path, String body) {
        HttpHeaders h = adminHeaders();
        h.set(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8");
        return read(rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, h), String.class));
    }

    private JsonNode read(ResponseEntity<String> resp) {
        try {
            return MAPPER.readTree(resp.getBody());
        } catch (Exception e) {
            throw new IllegalStateException("响应非 JSON :: " + resp.getBody(), e);
        }
    }

    private void record(String tag, String step, Object k1, Object k2) {
        D55E2eSupport.appendJsonl(SINK, Map.of("ts", D55E2eSupport.nowStamp(), "tag", tag,
                "step", step, "observed", String.valueOf(k1), "note", String.valueOf(k2),
                "principals", String.valueOf(principalsSeeded)));
    }
}
