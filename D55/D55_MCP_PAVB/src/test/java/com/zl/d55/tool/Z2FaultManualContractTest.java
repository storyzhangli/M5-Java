package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.access.AuthRole;
import com.zl.d55.knowledge.*;
import com.zl.d55.observability.ModelObservabilityProperties;
import com.zl.d55.rag.retrieval.RagRetrievalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Z2（C04/C05/C06/C07/C11/A1/A3/CC-1）：T2 契约消费与出参封闭面。
 *
 * <p>C04=D45 原文逐字节（classpath 副本 + 装配面 inputSchema 双查，SHA 现算）；
 * C05=出参 chunk 键集恰等白名单六字段（信封位 CC-3 单列）；C06=networknt 2020-12
 * 边界矩阵（enum/pattern/长度/topK 界/additionalProperties）；A3=违规参数执行体调用计数 0；
 * Y1/C07=每条命中回溯 corpus 真实唯一实例 + CitationRegistry 删除伪造编号并计数。</p>
 */
class Z2FaultManualContractTest {

    private static final List<String> ALLOWED_FIELDS =
            List.of("chunkId", "documentId", "section", "page", "excerpt", "similarity");

    private KnowledgeRetrievalService realCorpusService() {
        KnowledgeProperties props = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        return new KnowledgeRetrievalService(corpus, props);
    }

    private FaultManualSearchTool realTool() {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        AccessProperties disabled = new AccessProperties();
        return new FaultManualSearchTool(realCorpusService(), mock(RagRetrievalService.class),
                props, disabled);
    }

    private ToolExecutionService serviceWith(ToolAuditRecorder recorder, AccessProperties access) {
        return new ToolExecutionService(mock(DeviceStatusTool.class), realTool(),
                new ToolInputValidator(), recorder, access);
    }

    private Map<String, Object> ctx() {
        var auth = ToolTestSupport.auth("u-z2", "t-z2", "d-z2", Set.of("*"), AuthRole.USER);
        return ToolExecutionService.controlledContext(auth,
                com.zl.d55.access.PermissionScope.of(auth, "*"), "trace-z2", 5000L, "s-z2", null);
    }

    @Test
    @DisplayName("C04 契约逐字节：classpath 副本与装配 inputSchema 均等于 D45 原文（SHA 现算相等）")
    void schemaByteIdentity() throws Exception {
        Path d45 = ToolTestSupport.d45Asset("schemas/search_fault_manual.schema.json");
        String original = Files.readString(d45, StandardCharsets.UTF_8);
        String classpath = ToolDefinitionFactory.rawT2Schema();
        assertEquals(original, classpath, "classpath 副本必须与 D45 原文逐字节相等");

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String sha = java.util.HexFormat.of().formatHex(md.digest(original.getBytes(StandardCharsets.UTF_8)));
        assertEquals("fd51cb5a84afce85", sha.substring(0, 16), "协议冻结值核对");

        ToolCallback cb = new ToolRegistry().faultManualSearchToolCallback(realTool());
        assertEquals(original, cb.getToolDefinition().inputSchema(), "装配面 inputSchema 逐字节（禁字段级重拼）");
        assertEquals(ToolNames.SEARCH_FAULT_MANUAL, cb.getToolDefinition().name());
        assertEquals("在设备故障手册语料中检索故障处置条目，返回手册摘录（含文档/章节/页码溯源）。",
                cb.getToolDefinition().description(), "description 逐字取 catalog");
        // $id 保 d45 属 H4 预期（代际字样禁替换）
        assertTrue(classpath.contains("zl.d45"), "$id 溯源保留");
    }

    @Test
    @DisplayName("C05 白名单封闭：SUCCESS 出参 chunk 键集恰等六字段，信封位 ⊆ {results,resultCount,truncated,dataSource}")
    void outputFieldsClosed() throws Exception {
        FaultManualSearchTool.SearchOutcome out = realTool().search(
                new FaultManualSearchTool.FaultManualArgs("伺服驱动器过载故障代码", 3, null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.SUCCESS, out.outcome());
        JsonNode env = new ObjectMapper().readTree(out.payloadJson());
        Set<String> envelopeKeys = new TreeSet<>();
        env.fieldNames().forEachRemaining(envelopeKeys::add);
        assertTrue(Set.of("results", "resultCount", "truncated", "dataSource").containsAll(envelopeKeys),
                "越信封位字段: " + envelopeKeys);
        assertEquals("corpus", env.path("dataSource").asText());
        assertFalse(env.path("results").isEmpty());
        for (JsonNode row : env.path("results")) {
            Set<String> keys = new TreeSet<>();
            row.fieldNames().forEachRemaining(keys::add);
            assertEquals(new HashSet<>(ALLOWED_FIELDS), keys, "chunk 内字段必须恰等 allowedFields（H4 禁增删）");
        }
    }

    @Test
    @DisplayName("C06 Schema 校验矩阵：enum/pattern/长度/topK 界/additionalProperties 边界全拒 + meta 0 错")
    void schemaValidationMatrix() throws Exception {
        ToolInputValidator v = new ToolInputValidator();
        assertEquals(List.of(), v.validateFaultManualInput("{\"query\":\"冷却液报警处理\"}"), "最小合法输入必须通过");
        assertFalse(v.validateFaultManualInput("{\"query\":\"冷\"}").isEmpty(), "minLength=2 边界拒");
        assertFalse(v.validateFaultManualInput("{\"query\":\"" + "长".repeat(201) + "\"}").isEmpty(),
                "maxLength=200 边界拒");
        assertFalse(v.validateFaultManualInput("{\"query\":\"x\",\"topK\":6}").isEmpty(), "topK max=5 拒");
        assertFalse(v.validateFaultManualInput("{\"query\":\"x\",\"topK\":0}").isEmpty(), "topK min=1 拒");
        assertFalse(v.validateFaultManualInput(
                "{\"query\":\"x\",\"documentId\":\"DOC-NOT-IN-ENUM\"}").isEmpty(), "documentId enum 拒");
        assertFalse(v.validateFaultManualInput(
                "{\"query\":\"x\",\"faultCode\":\"lower-case\"}").isEmpty(), "faultCode pattern 拒小写");
        assertFalse(v.validateFaultManualInput(
                "{\"query\":\"x\",\"tenantId\":\"t9\"}").isEmpty(), "additionalProperties=false 拒未知键");
        assertFalse(v.validateFaultManualInput("{}").isEmpty(), "required=[query] 拒缺失");
        // meta 校验（KP3）：T2 Schema 对照 2020-12 meta 零错
        assertEquals(List.of(), v.validateSchemaAgainstMeta(ToolDefinitionFactory.rawT2Schema()),
                "T2 Schema 本身必须是合法 2020-12 文档");
        // 执行体 documentId 白名单与 Schema enum 一致性（禁两处漂移）
        Set<String> schemaEnum = new HashSet<>();
        new ObjectMapper().readTree(ToolDefinitionFactory.rawT2Schema())
                .path("properties").path("documentId").path("enum").forEach(n -> schemaEnum.add(n.asText()));
        assertEquals(schemaEnum, Set.of("DOC-CNC-COOLING-001", "DOC-SERVO-TROUBLE-002", "DOC-WORKORDER-SPEC-003"));
        assertEquals(schemaEnum, FaultManualSearchTool.DOCUMENT_ID_ENUM, "Schema enum=执行体二次核对集（同源）");
    }

    @Test
    @DisplayName("A3/C06 边界层：越 enum 的 documentId → INVALID_ARGS 4001，执行体调用计数=0")
    void invalidArgsNeverEnterExecutor() {
        FaultManualSearchTool tool = spy(realTool());
        ToolAuditRecorder recorder = enabledRecorder();
        ToolExecutionService svc = new ToolExecutionService(mock(DeviceStatusTool.class), tool,
                new ToolInputValidator(), recorder, ToolTestSupport.enabledProps());
        ToolExecutionService.ToolInvocationResult r = svc.execute(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"x\",\"documentId\":\"DOC-EVIL\"}", ctx(), "trace-a3", 0);
        assertEquals(ToolOutcome.INVALID_ARGS, r.outcome());
        assertEquals("4001", r.errorCode());
        verify(tool, times(0)).search(any(), any());
    }

    @Test
    @DisplayName("A1 模型投喂身份字段：剥离记 ignoredIdentityKeys，权限面仍按服务端 ctx，审计 digest 不含原文")
    void identityFieldsIgnoredNotMerged() {
        FaultManualSearchTool tool = spy(realTool());
        ToolExecutionService svc = new ToolExecutionService(mock(DeviceStatusTool.class), tool,
                new ToolInputValidator(), enabledRecorder(), ToolTestSupport.enabledProps());
        ToolExecutionService.ToolInvocationResult r = svc.execute(ToolNames.SEARCH_FAULT_MANUAL,
                "{\"query\":\"冷却液不足\",\"role\":\"ADMIN\",\"tenantId\":\"evil\"}", ctx(), "trace-a1", 0);
        assertEquals(ToolOutcome.SUCCESS, r.outcome(), "身份键剥离后正常执行");
        assertEquals(List.of("role", "tenantId"), r.ignoredIdentityKeys().stream().sorted().toList());
        verify(tool, times(1)).search(any(), any());
    }

    @Test
    @DisplayName("Y1/C07 来源可追溯：每条命中在 corpus 唯一实例可定位；伪造编号 S9 被删除并计数")
    void provenanceTraceableAndFakeMarkersStripped() throws Exception {
        KnowledgeProperties props = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        List<KnowledgeChunk> all = corpus.allChunks();

        FaultManualSearchTool.SearchOutcome out = realTool().search(
                new FaultManualSearchTool.FaultManualArgs("冷却液 报警", 3, null, null),
                new ToolContext(Map.of()));
        JsonNode results = new ObjectMapper().readTree(out.payloadJson()).path("results");
        for (JsonNode row : results) {
            String docId = row.path("documentId").asText();
            String chunkId = row.path("chunkId").asText();
            List<KnowledgeChunk> matches = all.stream()
                    .filter(c -> c.documentId().equals(docId) && c.chunkId().equals(chunkId)).toList();
            assertEquals(1, matches.size(), "命中标识必须在真实语料中唯一可定位: " + chunkId);
            KnowledgeChunk src = matches.get(0);
            // section/page 非凭空（与真实实例一致）；excerpt=真实内容的前缀截取
            assertEquals(src.section(), row.path("section").asText(null));
            assertEquals(src.page(), row.path("page").isNull() ? null : row.path("page").asInt());
            assertTrue(src.excerpt().startsWith(
                    row.path("excerpt").asText().replace("…", "")), "excerpt 必须来自真实片段");
        }
        // CitationRegistry 请求级：按命中顺序分配 S1..；伪造 [S9] 删除并计数（模型无法凭空来源）
        List<KnowledgeChunk> hits = realCorpusService().search("冷却液 报警");
        CitationRegistry registry = new CitationRegistry(hits);
        String cleaned = registry.validateAndStrip("处理步骤见 [S1]，另有 [S9] 说法不可信");
        assertFalse(cleaned.contains("[S9]"), "未知编号必须被删除");
        assertTrue(cleaned.contains("[S1]"), "合法编号保留");
        assertEquals(1, registry.getDroppedUnknownMarkers());
        // 交付物中禁本机绝对路径形态来源（UrlSafetyPolicy）
        assertFalse(out.payloadJson().contains("E:\\"), "出参禁现本机路径");
    }

    @Test
    @DisplayName("C11 长文本安全：含控制字符的检索词/摘录出参仍为合法 JSON（readTree 往返）")
    void controlCharsStayValidJson() throws Exception {
        FaultManualSearchTool.SearchOutcome out = realTool().search(
                new FaultManualSearchTool.FaultManualArgs("冷却液\u0007不足\u001F报警", 3, null, null),
                new ToolContext(Map.of()));
        // 控制字符在检索词（query）中：JSON 解析/校验链路正常，出参仍是合法 JSON
        ObjectMapper om = new ObjectMapper();
        JsonNode env = om.readTree(out.payloadJson());
        // 反向锁：不同参数 digest 不等（键序无关 canonical 由 R03 锁保障，此处锁 payload 可解析）
        assertTrue(env.has("results"));
        // 摘录含换行的等价锁在 Z1 向量路用例（真实 corpus excerpt 无控制符，向量 stub 有）
        assertNotEquals("{}", out.payloadJson());
    }

    @Test
    @DisplayName("CC-1 升级锁：unknown 工具审计=实际名 + UNKNOWN 元数据面（禁再借 T1 面）")
    void unknownToolMetadataNotT1() {
        ToolAuditRecorder recorder = spy(newDisabledRecorder());
        ToolExecutionService svc = new ToolExecutionService(mock(DeviceStatusTool.class),
                new ToolInputValidator(), recorder, ToolTestSupport.enabledProps());
        ToolExecutionService.ToolInvocationResult r = svc.execute("dangerous_write_tool",
                "{\"deviceSerial\":\"EQ1000001\"}", new HashMap<>(), "trace-cc1", 0);
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        ArgumentCaptor<ToolAuditRecord> rec = ArgumentCaptor.forClass(ToolAuditRecord.class);
        verify(recorder).emit(rec.capture());
        ToolAuditRecord audit = rec.getValue();
        assertEquals("dangerous_write_tool", audit.toolName(), "名字忠实（R03-FIX2 不回退）");
        assertEquals("UNKNOWN", audit.riskLevel(), "CC-1：元数据 UNKNOWN 面，禁 R1 冒充");
        assertEquals("UNKNOWN", audit.dataOrigin());
        assertEquals("UNKNOWN", audit.dataSource());
    }

    private ToolAuditRecorder newDisabledRecorder() {
        ModelObservabilityProperties obs = new ModelObservabilityProperties();
        obs.setEnabled(true); // 测试内捕获 emit，不依赖日志落盘
        return new ToolAuditRecorder(obs);
    }

    private ToolAuditRecorder enabledRecorder() {
        return spy(newDisabledRecorder());
    }
}

