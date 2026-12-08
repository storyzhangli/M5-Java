package com.zl.d55.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d55.access.AccessProperties;
import com.zl.d55.document.retrieval.dto.SimilarityMatchView;
import com.zl.d55.knowledge.KnowledgeChunk;
import com.zl.d55.knowledge.KnowledgeCorpus;
import com.zl.d55.knowledge.KnowledgeProperties;
import com.zl.d55.knowledge.KnowledgeRetrievalService;
import com.zl.d55.rag.model.RetrievalStatus;
import com.zl.d55.rag.retrieval.RagRetrievalQuery;
import com.zl.d55.rag.retrieval.RagRetrievalResult;
import com.zl.d55.rag.retrieval.RagRetrievalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Z1（C03/H2 复用红线 + C12 双入口等价）：T2 必须是既有检索核心的<b>入口</b>而非第二套 RAG。
 *
 * <p>结构证明：tool 包全部源文件 import 面禁现 EmbeddingModel/VectorStore/SearchRequest/
 * Rerank*（注释词不计——按 {@code ^import} 行断言）；行为证明：同一 query 直调
 * {@link KnowledgeRetrievalService} 与经工具入口所得 (documentId, chunkId) 序对<b>一致</b>；
 * 向量路 spy 证<b>同一服务实例被调用恰一次且未新建</b>。</p>
 */
class Z1FaultManualReuseTest {

    private static final List<String> FORBIDDEN_IMPORT_FRAGMENTS =
            List.of("EmbeddingModel", "VectorStore", "SearchRequest", "Rerank");

    private KnowledgeRetrievalService realCorpusService() {
        KnowledgeProperties props = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), props);
        corpus.load();
        return new KnowledgeRetrievalService(corpus, props);
    }

    private FaultManualSearchTool toolWith(KnowledgeRetrievalService krs, RagRetrievalService rrs,
                                           String route) {
        KnowledgeProperties props = new KnowledgeProperties();
        props.setToolDataSource(route);
        AccessProperties access = new AccessProperties(); // enabled=false：A5 语义，工具级门禁跳过
        return new FaultManualSearchTool(krs, rrs, props, access);
    }

    @Test
    @DisplayName("C03 结构证明：tool 包 import 面零 EmbeddingModel/VectorStore/SearchRequest/Rerank")
    void toolPackageHasZeroNewInfraImports() throws Exception {
        Path toolDir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (toolDir != null && !Files.isDirectory(toolDir.resolve("D55"))) {
            toolDir = toolDir.getParent();
        }
        assertTrue(toolDir != null, "未定位到仓库根（含 D49 目录）");
        Path pkg = toolDir.resolve("D55/D55_ToolCalling_SA/src/main/java/com/zl/d55/tool");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(pkg)) {
            for (Path f : files.toList()) {
                if (!f.toString().endsWith(".java")) {
                    continue;
                }
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    String t = line.trim();
                    if (t.startsWith("import ")
                            && FORBIDDEN_IMPORT_FRAGMENTS.stream().anyMatch(t::contains)) {
                        violations.add(f.getFileName() + " :: " + t);
                    }
                }
            }
        }
        assertEquals(List.of(), violations, "H2 复用红线违例（工具包禁注入检索基础设施）");
    }

    @Test
    @DisplayName("C12 corpus 路双入口等价：直调服务与工具入口命中 (documentId,chunkId) 序对一致")
    void corpusToolEntryEqualsDirectEntry() {
        KnowledgeRetrievalService krs = realCorpusService();
        RagRetrievalService rrs = mock(RagRetrievalService.class);
        FaultManualSearchTool tool = toolWith(krs, rrs, "corpus");
        String query = "加工中心冷却液不足报警怎么处理";

        List<KnowledgeChunk> direct = krs.search(query);
        FaultManualSearchTool.SearchOutcome viaTool = tool.search(
                new FaultManualSearchTool.FaultManualArgs(query, 5, null, null),
                new ToolContext(Map.of()));

        assertFalse(direct.isEmpty(), "KP2 前提：corpus 路必须真命中");
        JsonNode results;
        try {
            results = new ObjectMapper().readTree(viaTool.payloadJson()).path("results");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        List<String> directPairs = direct.stream()
                .limit(5)
                .map(c -> c.documentId() + "#" + c.chunkId())
                .toList();
        List<String> toolPairs = new ArrayList<>();
        results.forEach(row -> toolPairs.add(row.path("documentId").asText() + "#" + row.path("chunkId").asText()));
        assertEquals(directPairs, toolPairs, "双入口命中序对必须一致（同一核心，无重排重写）");
        verify(rrs, times(0)).retrieve(any()); // corpus 路禁碰向量服务
    }

    @Test
    @DisplayName("C12 向量路委托：同一 RagRetrievalService 实例恰调一次，topK 封顶与 documentId 透传如实")
    void ragBranchDelegatesToSameInstanceOnce() {
        KnowledgeRetrievalService krs = mock(KnowledgeRetrievalService.class);
        RagRetrievalService rrs = mock(RagRetrievalService.class);
        SimilarityMatchView v = new SimilarityMatchView();
        v.setChunkId("CH-9");
        v.setDocumentId("DOC-CNC-COOLING-001");
        v.setContent("冷却液液位低于下限时，先检查补充再复位报警。\n含换行与\"引号\"的向量路内容");
        v.setPage(7);
        v.setSimilarity(0.87);
        when(rrs.retrieve(any(RagRetrievalQuery.class))).thenReturn(
                new RagRetrievalResult(RetrievalStatus.SUCCESS, List.of(v), null));
        FaultManualSearchTool tool = toolWith(krs, rrs, "rag_vector_store");

        FaultManualSearchTool.SearchOutcome out = tool.search(
                new FaultManualSearchTool.FaultManualArgs("伺服驱动器过载", 99,
                        "DOC-CNC-COOLING-001", null),
                new ToolContext(Map.of()));

        assertEquals(ToolOutcome.SUCCESS, out.outcome());
        assertEquals("rag_vector_store", out.dataSource());
        ArgumentCaptor<RagRetrievalQuery> q = ArgumentCaptor.forClass(RagRetrievalQuery.class);
        verify(rrs, times(1)).retrieve(q.capture());
        verify(krs, times(0)).search(any()); // 向量路禁碰 corpus 服务
        assertEquals(5, q.getValue().topK(), "topK=99 必须被服务端 min(topK,5) 封顶（LLM06）");
        assertEquals("DOC-CNC-COOLING-001", q.getValue().documentId());
        // similarity=真实分数透传；控制字符内容经 Jackson 后仍是合法 JSON（C11 向量路侧）
        try {
            JsonNode row = new ObjectMapper().readTree(out.payloadJson()).path("results").get(0);
            assertEquals(0.87, row.path("similarity").asDouble(), 1e-9);
            assertTrue(row.path("excerpt").asText().contains("\n"), "换行在 JSON 值内合法往返（转义由 Jackson 承载）");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}


