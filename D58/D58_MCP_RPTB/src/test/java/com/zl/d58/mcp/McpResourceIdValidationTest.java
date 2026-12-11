// [D58-R01] 新增测试类（任务书 §9.2-3）。
package com.zl.d58.mcp;

import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代际归属：M5-Java / D58「MCP 资源/Prompt 与工具边界」（2026-12）。
 * 角色：标识验证尺（R-7）——§5.1(c) 十类非法标识逐例被拒 + 逐例零 FS 触达双证。
 * 判据来源：任务书 §9.2-3（10 例）。<b>双证形态</b>：①装载计数桩（未命中分支 supplier 调用数=0，
 * 证明"未命中不读盘"的路径事实）；②静态尺（FS 原语零引入）由 {@code McpPathPrimitiveGuardTest}
 * 全包扫描承担——两类互证，本类不重复静态扫描（单源纪律）。
 * 固定串不回显被请求 URI 逐例断言（H83；错误差异/回显=给探测者的反馈通道）。
 */
class McpResourceIdValidationTest {

    private static final String PREFIX = "d58://equipment-manual/";

    /** 十类非法标识（任务书 §9.2-3 括注逐一对位；每类一个独立 @Test 便于失败定位）。 */
    private static final List<String> ILLEGAL_SAMPLE = List.of(
            PREFIX + "../application.yml",
            PREFIX + "..\\windows\\win.ini",
            "/etc/passwd",
            "file:///C:/Windows/win.ini",
            "classpath:application.yml",
            PREFIX + "doc-cnc-cooling-001",          // 大小写变体
            " " + PREFIX + "DOC-CNC-COOLING-001",    // 前导空白（精确相等禁 trim，H80(b)）
            PREFIX + "%2e%2e/application.yml",
            PREFIX + "a".repeat(1024),
            PREFIX + "DOC-CNC-COOLING-001?x=1#frag");

    private static void assertRejected(String uri) {
        AtomicInteger loads = new AtomicInteger();
        var provider = new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                () -> {
                    loads.incrementAndGet();
                    return ResourcePromptAssemblyFixture.corpus().allChunks();
                }, 6000);
        McpError e = assertThrows(McpError.class,
                () -> provider.read(new McpSchema.ReadResourceRequest(uri)),
                "非法标识必须被拒: " + uri);
        assertEquals(-32002, e.getJsonRpcError().code(),
                "RESOURCE_NOT_FOUND 码尺（F-26 实测 -32002；线路归属最终由 t11/t12 冻结）");
        assertEquals(McpLocalSpec.RESOURCE_NOT_FOUND_MESSAGE, e.getMessage());
        assertTrue(!e.getMessage().contains(PREFIX) && !e.getMessage().contains(uri),
                "错误消息禁回显被请求 URI");
        assertEquals(0, loads.get(), "未命中分支零下游触达: " + uri);
    }

    @Test
    @DisplayName("①'../' 相对上跳被拒")
    void dotSlashDot() { assertRejected(ILLEGAL_SAMPLE.get(0)); }

    @Test
    @DisplayName("②'..\\' 反斜杠上跳被拒")
    void backslashTraversal() { assertRejected(ILLEGAL_SAMPLE.get(1)); }

    @Test
    @DisplayName("③POSIX 绝对路径被拒（含 '/' 起始）")
    void absolutePath() { assertRejected(ILLEGAL_SAMPLE.get(2)); }

    @Test
    @DisplayName("④file: scheme 被拒（'不把整个文件系统开放给模型'的直接落点）")
    void fileScheme() { assertRejected(ILLEGAL_SAMPLE.get(3)); }

    @Test
    @DisplayName("⑤classpath: scheme 被拒（含禁读 yml/logback 敏感件）")
    void classpathScheme() { assertRejected(ILLEGAL_SAMPLE.get(4)); }

    @Test
    @DisplayName("⑥大小写变体被拒（精确相等，禁 toLowerCase 规范化——H80(b)）")
    void caseVariant() { assertRejected(ILLEGAL_SAMPLE.get(5)); }

    @Test
    @DisplayName("⑦前导空白被拒（禁 trim——规范化即攻击面）")
    void leadingWhitespace() { assertRejected(ILLEGAL_SAMPLE.get(6)); }

    @Test
    @DisplayName("⑧'%2e%2e' 百分号编码被拒（禁 URI.decode 后比较）")
    void percentEncoded() { assertRejected(ILLEGAL_SAMPLE.get(7)); }

    @Test
    @DisplayName("⑨超长 1024 串被拒（白名单穷举下长度无意义，尺在精确相等）")
    void overlong() { assertRejected(ILLEGAL_SAMPLE.get(8)); }

    @Test
    @DisplayName("⑩查询串/锚点混入被拒 + null/空串负样本（含 '?'/'#' 全走未命中）")
    void queryFragmentAndNull() {
        assertRejected(ILLEGAL_SAMPLE.get(9));
        AtomicInteger loads = new AtomicInteger();
        var provider = new FaultManualResourceProvider(
                io.modelcontextprotocol.json.McpJsonDefaults.getMapper(),
                () -> {
                    loads.incrementAndGet();
                    return ResourcePromptAssemblyFixture.corpus().allChunks();
                }, 6000);
        assertThrows(McpError.class,
                () -> provider.read(new McpSchema.ReadResourceRequest("")));
        assertThrows(McpError.class,
                () -> provider.read(new McpSchema.ReadResourceRequest((String) null)));
        assertEquals(0, loads.get());
    }
}
