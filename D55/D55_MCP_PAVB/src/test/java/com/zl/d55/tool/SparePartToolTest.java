package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.document.mapper.DocumentChunkIndexMapper;
import com.zl.d55.document.mapper.KnowledgeDocumentMapper;
import com.zl.d55.document.po.DocumentChunkIndexPO;
import com.zl.d55.document.po.KnowledgeDocumentPO;
import com.zl.d55.knowledge.KnowledgeCorpus;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * T4 SparePartTool 执行体（D49 P2/P4：A 系边界 + NEG 负向门禁主承载）。
 *
 * <p>覆盖：DISABLED 位序（A-01）、身份 fail-closed（H3）、corpus 路 EMPTY/SUCCESS 与
 * 出参零库存词（NEG-01/02/03/04）、源异常禁折叠（NEG-06）、时效三元组 DB 真值与
 * UNKNOWN 缺省（C-08）、6000B 裁尾（Y-04）。</p>
 */
class SparePartToolTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private SparePartTool corpusTool(boolean enabled) {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        KnowledgeRetrievalService krs = new KnowledgeRetrievalService(corpus, props);
        AccessProperties access = new AccessProperties();
        access.setEnabled(false); // dev 态：工具级门禁跳过，身份用例另行开启
        return new SparePartTool(krs, mock(com.zl.d55.rag.retrieval.RagRetrievalService.class),
                props, access,
                mock(DocumentChunkIndexMapper.class), mock(KnowledgeDocumentMapper.class), enabled);
    }

    @Test
    @DisplayName("A-01 DISABLED 先于一切：禁用态显式回断，禁静默 EMPTY（NEG-05）")
    void disabledPrecedesEverything() throws Exception {
        SparePartTool tool = corpusTool(false);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("密封圈", null, null), new ToolContext(Map.of()));
        assertEquals(ToolOutcome.DISABLED, r.outcome());
        JsonNode j = mapper.readTree(r.payloadJson());
        assertEquals("TOOL_DISABLED", j.path("error").asText());
        assertFalse(r.payloadJson().contains("EMPTY"), "禁用态禁伪装空结果");
    }

    @Test
    @DisplayName("H3 身份 fail-closed：enabled 门禁下缺受控上下文=DENIED 4030，禁匿名放行")
    void missingIdentityDenied() {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        SparePartTool tool = new SparePartTool(
                new KnowledgeRetrievalService(corpus, props),
                mock(com.zl.d55.rag.retrieval.RagRetrievalService.class), props,
                ToolTestSupport.enabledProps(),
                mock(DocumentChunkIndexMapper.class), mock(KnowledgeDocumentMapper.class), true);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("密封圈", null, null), new ToolContext(Map.of()));
        assertEquals(ToolOutcome.DENIED, r.outcome());
        assertEquals("4030", r.errorCode());
        assertTrue(r.contextFailure());
    }

    @Test
    @DisplayName("NEG-01/03/04 corpus 命中出参零库存词：十禁词全扫描（H2/C-6/KP4 运行面）")
    void corpusHitsCarryZeroStockSemantics() throws Exception {
        SparePartTool tool = corpusTool(true);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("备件", null, "E-102"), new ToolContext(Map.of()));
        assertTrue(r.outcome() == ToolOutcome.SUCCESS || r.outcome() == ToolOutcome.EMPTY,
                "命中/空均为正常终态，实得=" + r.outcome());
        // 结构化键位：递归收集全部 JSON key，英文禁词零出现（字段面=契约违例的唯一载体）
        JsonNode payload = mapper.readTree(r.payloadJson());
        List<String> allKeys = new java.util.ArrayList<>();
        collectKeys(payload, allKeys);
        for (String key : allKeys) {
            for (String forbidden : List.of("stockQuantity", "stockStatus", "stockUnit",
                    "stockUpdatedAt", "availableStatus", "price", "quantity", "unit",
                    "freshnessTtl", "isStale")) {
                assertFalse(key.equalsIgnoreCase(forbidden),
                        "T4 出参键面命中库存字段: " + key);
            }
        }
        // 结论词面：现货类表述在任何位置（含 note/excerpt）零出现
        for (String conclusion : List.of("库存", "现货", "有货", "缺货")) {
            assertFalse(r.payloadJson().contains(conclusion),
                    "T4 出参命中结论性词面: " + conclusion);
        }
        JsonNode j = mapper.readTree(r.payloadJson());
        assertEquals("MANUAL_EXCERPT", j.path("origin").asText());
        for (JsonNode row : j.path("results")) {
            // 键集=9 位白名单（原 6 + 时效 3），逐行断言无越权键
            List<String> keys = new java.util.ArrayList<>();
            row.fieldNames().forEachRemaining(keys::add);
            assertEquals(List.of("chunkId", "documentId", "section", "page", "excerpt",
                    "origin", "docVersion", "docUpdatedAt", "excerptStaleness"), keys,
                    "T4 行键序=catalog allowedFields 原序+扩展键");
            assertEquals("UNKNOWN", row.path("excerptStaleness").asText(),
                    "corpus classpath 路无 DB 行=时效如实 UNKNOWN（C-08 禁伪造 ACTIVE）");
        }
    }

    @Test
    @DisplayName("NEG-02 EMPTY=「手册未记载」语义位：note 存在且不含库存结论词")
    void emptyMeansManualSilenceNotStockConclusion() throws Exception {
        SparePartTool tool = corpusTool(true);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("绝不存在的关键词XYZQ", null, null),
                new ToolContext(Map.of()));
        assertEquals(ToolOutcome.EMPTY, r.outcome());
        JsonNode j = mapper.readTree(r.payloadJson());
        assertTrue(j.path("note").asText().contains("手册摘录")
                        && j.path("note").asText().contains("不构成"),
                "EMPTY 信封必须携带语义护栏 note（手册摘录身份+负向锚点）");
    }

    @Test
    @DisplayName("NEG-06 源异常=BACKEND_FAIL 5000，禁折叠 EMPTY（笔记 §三 反模式门禁）")
    void backendFailureNeverFoldsToEmpty() {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("corpus");
        KnowledgeRetrievalService failing = mock(KnowledgeRetrievalService.class);
        when(failing.search(any())).thenThrow(new IllegalStateException("corpus broken"));
        SparePartTool tool = new SparePartTool(failing,
                mock(com.zl.d55.rag.retrieval.RagRetrievalService.class), props,
                new AccessProperties(), mock(DocumentChunkIndexMapper.class),
                mock(KnowledgeDocumentMapper.class), true);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("密封圈", null, null), new ToolContext(Map.of()));
        assertEquals(ToolOutcome.BACKEND_FAIL, r.outcome());
        assertEquals("5000", r.errorCode());
    }

    @Test
    @DisplayName("C-08 时效三元组真值：mapper 行值原样入出参，禁写入时刻顶替、DEPRECATED 映射")
    void stalenessTripleFromDbRows() throws Exception {
        // rag 路+回填链：mock 检索返回 view，mapper 返回 2020 旧行+DEPRECATED 文档
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource("rag_vector_store");
        com.zl.d55.rag.retrieval.RagRetrievalService rrs =
                mock(com.zl.d55.rag.retrieval.RagRetrievalService.class);
        com.zl.d55.document.retrieval.dto.SimilarityMatchView v =
                mock(com.zl.d55.document.retrieval.dto.SimilarityMatchView.class);
        when(v.getChunkId()).thenReturn("C-01");
        when(v.getDocumentId()).thenReturn("DOC-CNC-COOLING-001");
        when(v.getPage()).thenReturn(12);
        when(v.getContent()).thenReturn("冷却液管路密封圈老化检查");
        when(v.getMetadata()).thenReturn(Map.of("section", "第3章 冷却系统"));
        when(rrs.retrieve(any(com.zl.d55.rag.retrieval.RagRetrievalQuery.class)))
                .thenReturn(new com.zl.d55.rag.retrieval.RagRetrievalResult(
                        com.zl.d55.rag.model.RetrievalStatus.SUCCESS, List.of(v), null));
        DocumentChunkIndexMapper cim = mock(DocumentChunkIndexMapper.class);
        DocumentChunkIndexPO po = new DocumentChunkIndexPO();
        po.setChunkId("C-01");
        po.setVersion(3);
        po.setUpdatedAt(LocalDateTime.of(2020, 1, 2, 3, 4, 5));
        when(cim.selectOne(any())).thenReturn(po);
        KnowledgeDocumentMapper kdm = mock(KnowledgeDocumentMapper.class);
        KnowledgeDocumentPO doc = new KnowledgeDocumentPO();
        doc.setDocumentId("DOC-CNC-COOLING-001");
        doc.setLifecycleStatus("DEPRECATED");
        when(kdm.selectOne(any())).thenReturn(doc);
        SparePartTool tool = new SparePartTool(
                mock(KnowledgeRetrievalService.class), rrs, props, new AccessProperties(),
                cim, kdm, true);
        SparePartTool.SearchOutcome r = tool.search(
                new SparePartTool.SparePartArgs("密封圈", null, null), new ToolContext(Map.of()));
        assertEquals(ToolOutcome.SUCCESS, r.outcome());
        JsonNode j = mapper.readTree(r.payloadJson());
        JsonNode row = j.path("results").get(0);
        assertEquals(3, row.path("docVersion").asInt());
        assertTrue(row.path("docUpdatedAt").asText().startsWith("2020-01-02"),
                "写入时刻顶替=D49 违规；必须为 DB 真值 2020");
        assertEquals("DEPRECATED", row.path("excerptStaleness").asText());
        assertTrue(r.payloadJson().getBytes(StandardCharsets.UTF_8).length <= 6000 + 64);
    }

    /** 递归收集 JSON 全部键名（对象键逐层，数组取元素）。 */
    private static void collectKeys(JsonNode node, List<String> out) {
        if (node.isObject()) {
            node.fieldNames().forEachRemaining(f -> {
                out.add(f);
                collectKeys(node.get(f), out);
            });
        } else if (node.isArray()) {
            node.forEach(child -> collectKeys(child, out));
        }
    }
}
