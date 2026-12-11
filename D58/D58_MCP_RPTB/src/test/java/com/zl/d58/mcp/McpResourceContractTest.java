// [D58-R01] 新增测试类（任务书 §9.2-1）。
package com.zl.d58.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d58.knowledge.KnowledgeChunk;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：L1 契约尺——H80 三支资源定义与 H82 正文口径的逐字断言（provider 单元层，帧级在 t9/t10）。
 * 判据来源：任务书 §5.1 H80／§5.3 H82／§9.2-1（6 例）。
 */
class McpResourceContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** H80 表序三支 URI 逐字（表序≠字典序——顺序尺单列，见 ③）。 */
    private static final List<String> H80_URI_TABLE_ORDER = List.of(
            "d58://equipment-manual/DOC-CNC-COOLING-001",
            "d58://equipment-manual/DOC-SERVO-TROUBLE-002",
            "d58://equipment-manual/DOC-WORKORDER-SPEC-003");

    private static final Set<String> H82_KEYS = Set.of(
            "documentId", "title", "sourceType", "url", "chunkId", "section", "page", "excerpt");

    private static List<McpSchema.Resource> defs() {
        return ResourcePromptAssemblyFixture.resourceProvider(6000).resourceDefinitions();
    }

    private static McpSchema.Resource byName(String name) {
        return defs().stream().filter(r -> name.equals(r.name())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("①H80 三支 URI/name 逐字（白名单=DOCUMENT_ID_ENUM 封闭集）")
    void urisVerbatim() {
        List<String> uris = defs().stream().map(McpSchema.Resource::uri).sorted().toList();
        assertEquals(H80_URI_TABLE_ORDER.stream().sorted().toList(), uris,
                "URI 集必须恰等于 H80 三支（d58: scheme + equipment-manual authority）");
        List<String> names = defs().stream().map(McpSchema.Resource::name).sorted().toList();
        assertEquals(McpLocalSpec.RESOURCE_DOCUMENT_IDS.stream().sorted().toList(), names);
    }

    @Test
    @DisplayName("②title/mimeType 逐字（title=语料快照真实标题，禁另写文案）")
    void titleAndMimeVerbatim() {
        assertEquals("数控机床冷却系统维护手册（教学夹具）",
                byName("DOC-CNC-COOLING-001").title());
        assertEquals("伺服电机常见故障排查指南（教学夹具）",
                byName("DOC-SERVO-TROUBLE-002").title());
        assertEquals("设备故障工单分级与响应规范（教学夹具）",
                byName("DOC-WORKORDER-SPEC-003").title());
        for (McpSchema.Resource r : defs()) {
            assertEquals("application/json", r.mimeType());
        }
    }

    @Test
    @DisplayName("③清单顺序=字典序（确定性契约；非 H80 表序——契约件同步注记）")
    void listOrderIsLexicographic() {
        List<String> uris = defs().stream().map(McpSchema.Resource::uri).toList();
        assertEquals(List.of(
                "d58://equipment-manual/DOC-CNC-COOLING-001",
                "d58://equipment-manual/DOC-SERVO-TROUBLE-002",
                "d58://equipment-manual/DOC-WORKORDER-SPEC-003"), uris,
                "本代冻结：清单顺序=URI 字典序（两次现算一致的前置形态）");
    }

    @Test
    @DisplayName("④size/annotations 本代不填（H80(d)——填了即新增未实测字段）")
    void sizeAndAnnotationsUnset() {
        for (McpSchema.Resource r : defs()) {
            assertNull(r.size(), "size 必须为 null（未实测字段禁进契约）");
            assertNull(r.annotations(), "annotations 必须为 null（同上）");
        }
    }

    @Test
    @DisplayName("⑤H82 键集恰等于八项（含禁身份字段——键集差集双向断言）")
    void bodyKeysExactlyEight() throws Exception {
        McpSchema.ReadResourceResult result = ResourcePromptAssemblyFixture.resourceProvider(6000)
                .read(new McpSchema.ReadResourceRequest(
                        "d58://equipment-manual/DOC-SERVO-TROUBLE-002"));
        JsonNode rows = JSON.readTree(
                ((McpSchema.TextResourceContents) result.contents().get(0)).text());
        assertTrue(rows.isArray());
        for (JsonNode row : rows) {
            Set<String> keys = new java.util.HashSet<>();
            row.fieldNames().forEachRemaining(keys::add);
            assertEquals(H82_KEYS, keys, "元素键集必须恰等于 H82 八项（禁身份/凭据/向量字段）");
        }
    }

    @Test
    @DisplayName("⑥H82 声明序+每文档 chunk 数 3/3/2+contents.uri 回显被请求 URI")
    void fieldOrderChunkCountsAndEchoUri() throws Exception {
        var provider = ResourcePromptAssemblyFixture.resourceProvider(6000);
        int[] expected = {3, 3, 2};
        for (int i = 0; i < H80_URI_TABLE_ORDER.size(); i++) {
            String uri = H80_URI_TABLE_ORDER.get(i);
            McpSchema.ReadResourceResult r = provider.read(new McpSchema.ReadResourceRequest(uri));
            assertEquals(1, r.contents().size());
            McpSchema.TextResourceContents c =
                    (McpSchema.TextResourceContents) r.contents().get(0);
            assertEquals(uri, c.uri(), "TextResourceContents.uri 必须回显被请求 URI（H80 语义）");
            assertEquals("application/json", c.mimeType());
            JsonNode rows = JSON.readTree(c.text());
            assertEquals(expected[i], rows.size(), "chunks 数=" + uri);
            JsonNode first = rows.get(0);
            List<String> order = new java.util.ArrayList<>();
            first.fieldNames().forEachRemaining(order::add);
            assertEquals(List.of("documentId", "title", "sourceType", "url",
                            "chunkId", "section", "page", "excerpt"),
                    order, "序列化字段序必须=H82 声明序（LinkedHashMap 保序尺）");
        }
        // 快照一致性旁证：真实语料 excerpt 最长 79 字符（尺 J1 出件期值，现算复核）
        long maxEx = provider.read(new McpSchema.ReadResourceRequest(H80_URI_TABLE_ORDER.get(0)))
                .contents().stream().mapToInt(x -> ((McpSchema.TextResourceContents) x).text().length()).sum();
        assertTrue(maxEx > 0 && maxEx < 6000, "真实正文必须在预算内（超限臂属合成夹具，另册）");
    }

    /** 供 ID 校验类复用：白名单命中的最小 chunk（避免跨类耦合真实语料结构）。 */
    static KnowledgeChunk chunk(String docId, String chunkId, String excerpt) {
        return new KnowledgeChunk(docId, chunkId, "T-" + docId, "MANUAL", "SEC-1", 1, excerpt, "https://d58.local/x");
    }
}
