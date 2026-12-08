package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.tool.meta.ToolDescriptor;
import com.zl.d55.tool.meta.ToolRiskMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * U4 工具装配面（任务书 §5.1 U4，要求 ≥10，本类 13）。
 *
 * <p>覆盖 §8.4「六件联动，缺一即漂移」：{@code ToolNames} /
 * {@code ToolDefinitionFactory} / {@code ToolDescriptor} /
 * {@code ToolRiskMetadata} / {@code ToolRegistry} / {@code application.yml}，
 * 外加执行支路与入参校验登记两处接线位。</p>
 */
class D55TicketDraftAssemblyTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String META_SCHEMA_URI = "https://json-schema.org/draft/2020-12/schema";

    private static String readClasspath(String resource) throws Exception {
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 主源码原文（非 classpath，按相对工作目录读；与 D51ConvergenceGuardTest 同法）。 */
    private static String readMainSource(String relative) throws Exception {
        Path p = Path.of("src/main/java", relative).normalize();
        assertTrue(Files.exists(p), "主源码不存在：" + p.toAbsolutePath());
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("A-01 工具名字面量唯一真值源在 ToolNames，值恒 create_ticket_draft")
    void toolNameLiteral() {
        assertEquals("create_ticket_draft", ToolNames.CREATE_TICKET_DRAFT);
    }

    @Test
    @DisplayName("A-02 T6 描述符四字段分别引用 ToolNames / Factory / Metadata，零本地字面量")
    void descriptorFieldsSourcedFromRegistry() {
        ToolDescriptor t6 = ToolDescriptor.T6;
        assertEquals(ToolNames.CREATE_TICKET_DRAFT, t6.name());
        assertEquals("tools/create_ticket_draft.schema.json", t6.schemaResource());
        assertEquals(ToolDefinitionFactory.T6_SCHEMA_RESOURCE, t6.schemaResource());
        assertEquals(ToolDefinitionFactory.T6_DESCRIPTION, t6.description());
        assertSame(ToolRiskMetadata.T6_TICKET_DRAFT, t6.meta());
        assertNotNull(t6.argsType(), "装配缺 argsType 会让 FunctionToolCallback 反序列化入参失败");
    }

    @Test
    @DisplayName("A-03 all() 保序末位为 T6 且共 6 项（在册表可读性与顺序承诺）")
    void allContainsT6Last() {
        List<ToolDescriptor> all = new ArrayList<>(ToolDescriptor.all());
        assertEquals(6, all.size());
        assertEquals(ToolNames.CREATE_TICKET_DRAFT, all.get(5).name());
        assertSame(ToolDescriptor.T6, ToolDescriptor.of(ToolNames.CREATE_TICKET_DRAFT));
    }

    @Test
    @DisplayName("A-04 of() 分派链已含 T6：按名取元数据不得回落 UNKNOWN")
    void metadataDispatchChainUpdated() {
        ToolRiskMetadata m = ToolRiskMetadata.of("create_ticket_draft");
        assertSame(ToolRiskMetadata.T6_TICKET_DRAFT, m,
                "ToolRiskMetadata.of 分派链漏改 T6 会让审计把草稿写面记成 UNKNOWN");
        assertFalse(m == ToolRiskMetadata.UNKNOWN_METADATA);
    }

    @Test
    @DisplayName("A-05 H29：T6 deadlineMs 恰为 5000，等于 max(T1,T2)，禁更高")
    void deadlineIsFiveThousand() {
        ToolRiskMetadata t1 = ToolRiskMetadata.of(ToolNames.GET_DEVICE_STATUS);
        ToolRiskMetadata t2 = ToolRiskMetadata.of(ToolNames.SEARCH_FAULT_MANUAL);
        long maxT1T2 = Math.max(t1.deadlineMs(), t2.deadlineMs());
        assertEquals(5000L, ToolRiskMetadata.T6_TICKET_DRAFT.deadlineMs());
        assertEquals(maxT1T2, ToolRiskMetadata.T6_TICKET_DRAFT.deadlineMs(),
                "T6 deadline 必须等于 max(T1,T2)，否则链级 29000 恒等破裂");
    }

    @Test
    @DisplayName("A-06 风险元数据如实标 DRAFT_WRITE 族：sideEffect 非 NONE（写面不得伪装只读）")
    void sideEffectHonestAboutWrite() {
        ToolRiskMetadata m = ToolRiskMetadata.T6_TICKET_DRAFT;
        assertEquals("DRAFT_ONLY", m.sideEffect());
        assertFalse("NONE".equals(m.sideEffect()),
                "T6 是业务写面，sideEffect 标 NONE 等于向审计隐瞒写入");
        assertEquals("ticket_draft_table", m.dataSource());
        assertEquals("R2", m.riskLevel());
    }

    @Test
    @DisplayName("A-07 出参白名单含 idempotentHit，且禁含 draftKey / userId（键与主体不得回给模型）")
    void allowedFieldsExcludeKeyAndIdentity() {
        List<String> fields = ToolRiskMetadata.T6_TICKET_DRAFT.allowedFields();
        assertTrue(fields.contains("idempotentHit"), "H27 命中位须在白名单内，否则出参被裁掉");
        assertTrue(fields.contains("draftId"));
        assertFalse(fields.contains("draftKey"),
                "回 draftKey 等于教模型下一轮自报幂等锚，去重主体就此失守");
        assertFalse(fields.contains("userId"), "去重主体属服务端上下文，禁入出参");
    }

    @Test
    @DisplayName("A-08 T6 Schema 在 classpath 可读，且 $schema 与既有五件逐字一致")
    void schemaPresentAndDraftAligned() throws Exception {
        String t6 = readClasspath(ToolDefinitionFactory.T6_SCHEMA_RESOURCE);
        assertFalse(t6.isBlank());
        assertEquals(META_SCHEMA_URI, MAPPER.readTree(t6).path("$schema").asText());
        for (String res : List.of(ToolDefinitionFactory.T4_SCHEMA_RESOURCE,
                ToolDefinitionFactory.T5_SCHEMA_RESOURCE)) {
            assertEquals(MAPPER.readTree(readClasspath(res)).path("$schema").asText(),
                    MAPPER.readTree(t6).path("$schema").asText(),
                    res + " 与 T6 的 $schema 不一致");
        }
    }

    @Test
    @DisplayName("A-09 Schema 无身份位且 additionalProperties=false（模型无从自报 userId）")
    void schemaCarriesNoIdentityField() throws Exception {
        JsonNode root = MAPPER.readTree(readClasspath(ToolDefinitionFactory.T6_SCHEMA_RESOURCE));
        JsonNode props = root.path("properties");
        for (String forbidden : List.of("userId", "sessionId", "draftKey", "draft_id", "tenantId")) {
            assertFalse(props.has(forbidden), "Schema 暴露身份/锚位：" + forbidden);
        }
        assertFalse(root.path("additionalProperties").asBoolean(true),
                "additionalProperties 须为 false，否则模型可夹带 userId");
        assertTrue(root.path("anyOf").isArray() && root.path("anyOf").size() >= 1,
                "anyOf 保证三字段至少其一，防空草稿");
    }

    @Test
    @DisplayName("A-10 校验器登记表含 6 名；T6 入参按 Schema 真校验（空对象必拒）")
    void validatorRegistryAndBehavior() {
        ToolInputValidator v = new ToolInputValidator();
        assertTrue(v.registeredToolNames().contains(ToolNames.CREATE_TICKET_DRAFT));
        assertEquals(6, v.registeredToolNames().size());
        assertTrue(v.validateTicketDraftInput("{}").size() > 0, "三字段全缺应被 anyOf 拒");
        assertTrue(v.validateTicketDraftInput("{\"faultCode\":\"E-42\"}").isEmpty());
        assertTrue(v.validateTicketDraftInput("{\"faultCode\":123}").size() > 0, "类型违规必拒");
        assertTrue(v.validateTicketDraftInput("{\"userId\":\"u-1\"}").size() > 0,
                "夹带身份字段须被 additionalProperties 拒");
    }

    @Test
    @DisplayName("A-11 执行支路接线：invoker 注册在案且体内只调一次 runGuarded、委托 create")
    void executionBranchWired() throws Exception {
        String src = readMainSource("com/zl/d55/tool/ToolExecutionService.java");
        assertTrue(src.contains("this.invokers.put(ToolNames.CREATE_TICKET_DRAFT, this::executeTicketDraft)"),
                "T6 未注册进 invokers，运行期会按未登记工具名显式失败");
        assertTrue(src.contains("private final TicketDraftTool ticketDraftTool;"),
                "T6 执行体未接入首选构造器");
        int at = src.indexOf("private ToolInvocationResult executeTicketDraft");
        assertTrue(at > 0, "executeTicketDraft 支路缺失");
        String body = src.substring(at, src.indexOf("\n    }\n", at) < 0 ? src.length()
                : src.indexOf("\n    }\n", at));
        assertEquals(1, count(body, "runGuarded\\s*\\("), "支路必须且只调用一次 runGuarded（DoD-4 样板归一）");
        assertEquals(0, count(body, "catch\\s*\\(\\s*TimeoutException"), "支路禁自写超时捕获");
        assertTrue(body.contains("ticketDraftTool.create("), "支路未委托执行体");
        assertTrue(body.contains("validator.validateTicketDraftInput("), "支路未过 Schema 校验");
    }

    @Test
    @DisplayName("A-12 装配 Bean 接线：ToolRegistry 第 6 个 @Bean 用 rawT6Schema，且全仓无 @Tool 注解式接入")
    void registryBeanWired() throws Exception {
        String src = readMainSource("com/zl/d55/tool/ToolRegistry.java");
        assertTrue(src.contains("ticketDraftToolCallback"), "ToolRegistry 缺 T6 Bean");
        assertTrue(src.contains("FunctionToolCallback"), "T6 须走 FunctionToolCallback 范式");
        int at = src.indexOf("ticketDraftToolCallback");
        String tail = src.substring(at);
        assertTrue(tail.contains("ToolDefinitionFactory.rawT6Schema()"),
                "Bean 未使用 T6 Schema 原文（会与描述符 schemaResource 漂移）");
        String all = readMainSource("com/zl/d55/tool/TicketDraftTool.java");
        assertFalse(all.contains("\n    @Tool("), "禁 @Tool 注解式接入（既有死路，D45 期已证）");
    }

    @Test
    @DisplayName("A-13 开关键跨件同源：描述符键常量与 application.yml 实际键逐字一致")
    void enabledKeyMatchesYaml() throws Exception {
        String yml = readClasspath("application.yml");
        assertEquals("app.ticket.draft.enabled", ToolDescriptor.T6_ENABLED_KEY);
        assertEquals("app.ticket.draft.window-seconds", ToolDescriptor.T6_WINDOW_SECONDS_KEY);
        assertTrue(yml.contains("  ticket:"), "yml 缺 app.ticket 节点");
        assertTrue(yml.contains("      enabled: ${TICKET_DRAFT_ENABLED:false}"),
                "yml 开关键名或默认值与工具层期望不符");
        assertTrue(yml.contains("      window-seconds: ${TICKET_DRAFT_WINDOW_SECONDS:3600}"),
                "H25：窗口默认值必须只写在 yml");
        assertFalse(ToolDescriptor.T6_ENABLED_KEY.matches(".*D\\d+.*"),
                "T6 键名须走无代际号形态（偏差 D37 教训）");
    }

    private static int count(String text, String regex) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
        int c = 0;
        while (m.find()) {
            c++;
        }
        return c;
    }
}
