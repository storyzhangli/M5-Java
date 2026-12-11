// [D58-R01] 新增测试类（任务书 §9.2-2）。
package com.zl.d58.mcp;

import com.zl.d58.knowledge.KnowledgeChunk;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：L1 访问范围尺——"资源访问范围"可验证条款（R-6/C6）的单元层落点。
 * 判据来源：任务书 §9.2-2（6 例）。<b>协议层的"关闭态不声明能力+调用得预期错误"由 L2 帧承担</b>
 * （t9 开启态清单/t15 关闭态恒等；{@code McpSyncServer.listResources()} 不经本代授权的新公共面，
 * 单元层不模仿协议语义——分层声明同步进契约件）。
 */
class McpResourceAccessScopeTest {

    private static final String HIT = "d58://equipment-manual/DOC-CNC-COOLING-001";

    private static FaultManualResourceProvider countingProvider(AtomicInteger loads) {
        return new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                () -> {
                    loads.incrementAndGet();
                    return ResourcePromptAssemblyFixture.corpus().allChunks();
                }, 6000);
    }

    @Test
    @DisplayName("①清单恰 3 支（=白名单集，无第 4 支）")
    void listExactlyThreeWhitelisted() {
        List<McpSchema.Resource> defs = ResourcePromptAssemblyFixture.resourceProvider(6000)
                .resourceDefinitions();
        assertEquals(3, defs.size());
        assertEquals(McpLocalSpec.RESOURCE_DOCUMENT_IDS.stream().sorted().toList(),
                defs.stream().map(McpSchema.Resource::name).toList());
    }

    @Test
    @DisplayName("②顺序确定：两次现算逐字相等（禁随机散序）")
    void orderDeterministic() {
        var p = ResourcePromptAssemblyFixture.resourceProvider(6000);
        assertEquals(p.resourceDefinitions().stream().map(McpSchema.Resource::uri).toList(),
                p.resourceDefinitions().stream().map(McpSchema.Resource::uri).toList());
    }

    @Test
    @DisplayName("③白名单外大小写变体零命中且零下游触达")
    void caseVariantZeroTouch() {
        AtomicInteger loads = new AtomicInteger();
        McpError e = assertThrows(McpError.class, () -> countingProvider(loads)
                .read(new McpSchema.ReadResourceRequest("D58://equipment-manual/DOC-CNC-COOLING-001")));
        assertEquals(McpLocalSpec.RESOURCE_NOT_FOUND_MESSAGE, e.getMessage());
        assertEquals(0, loads.get(), "未命中分支必须零触达快照装载链（§4 硬约束 1）");
    }

    @Test
    @DisplayName("④白名单外尾部附加串零命中（精确相等尺，非前缀匹配）")
    void suffixVariantZeroTouch() {
        AtomicInteger loads = new AtomicInteger();
        assertThrows(McpError.class, () -> countingProvider(loads)
                .read(new McpSchema.ReadResourceRequest(HIT + "-extra")));
        assertEquals(0, loads.get());
    }

    @Test
    @DisplayName("⑤命中态正常触达装载链（反向对照：零触达尺不是永不触达）")
    void hitDoesTouchSnapshotOnce() {
        AtomicInteger loads = new AtomicInteger();
        var result = countingProvider(loads).read(new McpSchema.ReadResourceRequest(HIT));
        assertEquals(1, result.contents().size());
        assertEquals(1, loads.get(), "定义期 titleOf 与 read 各 1 次——definitions 未调用故恰 1");
    }

    @Test
    @DisplayName("⑥数据漂移（白名单内但快照无此 documentId）同固定串，禁回落空内容（H83-2）")
    void whitelistButDriftSameError() {
        var synthetic = new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                () -> List.of(McpResourceContractTest.chunk("DOC-OTHER", "C1", "x")), 6000);
        McpError e = assertThrows(McpError.class, () -> synthetic
                .read(new McpSchema.ReadResourceRequest(HIT)));
        assertEquals(McpLocalSpec.RESOURCE_NOT_FOUND_MESSAGE, e.getMessage(),
                "漂移与未命中同串（不通过错误差异泄漏白名单边界）");
    }
}
