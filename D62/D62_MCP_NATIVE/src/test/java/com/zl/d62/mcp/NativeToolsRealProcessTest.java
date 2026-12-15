/* D62 本代新写（非迁入）：需求 R1 的 <b>L2 真进程</b>证据件（裁决 E：真进程起停各 1 次留证据）。
   与 L1（NativeToolsRegistrationTest，进程内注册表）分工不同：本件走<b>跨 stdio 进程的协议帧</b>，
   证明"tools/list 真的把六支业务工具带过进程边界、callTool 真的回包"，而非只在本 JVM 里可见。
   子进程入口=McpTestServerMain（按 d62.mcp.native-tools.enabled 在子进程内装配门面集合）。 */
package com.zl.d62.mcp;

import com.zl.d62.tool.meta.ToolDescriptor;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeToolsRealProcessTest {

    private static final Duration REQ = Duration.ofSeconds(8);
    private static final Duration INIT = Duration.ofSeconds(25);

    private static McpLocalClient.Session open(List<String> props, CopyOnWriteArrayList<String> err) {
        return McpLocalClient.newSession(props, err::add, REQ, INIT, null,
                McpTestServerMain.class.getName());
    }

    private static Set<String> toolNames(McpSchema.ListToolsResult r) {
        assertNotNull(r, "listTools 必须回结果对象");
        return r.tools().stream().map(McpSchema.Tool::name).collect(Collectors.toSet());
    }

    /** p1 跨进程正向：开启态客户端经协议帧看到既有面＋六支。 */
    @Test
    @DisplayName("p1 真子进程 tools/list＝7 支（1 既有＋6 原生门面）")
    void childProcessExposesAllSixNativeTools() {
        var err = new CopyOnWriteArrayList<String>();
        McpLocalClient.Session s = open(List.of(
                "-Dd62.mcp.enabled=true",
                "-Dd62.mcp.native-tools.enabled=true"), err);
        try {
            s.client().initialize();
            Set<String> names = toolNames(s.client().listTools());
            assertEquals(7, names.size(),
                    "口径：跨进程 listTools 返回条目数（子进程 stderr 见 appendices）; err=" + tail(err));
            assertTrue(names.containsAll(ToolDescriptor.names()),
                    "六支业务工具必须全部越过进程边界可见: " + names);
            assertTrue(names.contains(McpLocalSpec.TOOL_NAME), "既有工具不得消失");
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD62Children("p1");
        }
    }

    /** p2 跨进程恒等：关闭态（默认）客户端只见既有面。 */
    @Test
    @DisplayName("p2 真子进程关闭态 tools/list＝1 支（与 D61 恒等）")
    void childProcessKeepsLegacySurfaceWhenDisabled() {
        var err = new CopyOnWriteArrayList<String>();
        McpLocalClient.Session s = open(List.of("-Dd62.mcp.enabled=true"), err);
        try {
            s.client().initialize();
            Set<String> names = toolNames(s.client().listTools());
            assertEquals(Set.of(McpLocalSpec.TOOL_NAME), names,
                    "默认关闭态不得经进程边界多暴露任何工具: " + names);
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD62Children("p2");
        }
    }

    /** p3 跨进程调用回包：门面对未装配的 T5 仍必须回结构化错误而非协议异常。 */
    @Test
    @DisplayName("p3 跨进程 callTool 回 isError 结构化载荷（禁协议异常击穿会话）")
    void crossProcessCallToolReturnsStructuredError() {
        var err = new CopyOnWriteArrayList<String>();
        McpLocalClient.Session s = open(List.of(
                "-Dd62.mcp.enabled=true",
                "-Dd62.mcp.native-tools.enabled=true",
                "-Dd62.mcp.native-tools.allowlist=query_spare_stock"), err);
        try {
            s.client().initialize();
            Set<String> names = toolNames(s.client().listTools());
            assertEquals(Set.of(McpLocalSpec.TOOL_NAME, "query_spare_stock"), names,
                    "allowlist 必须经进程边界生效: " + names);
            McpSchema.CallToolResult r = s.client().callTool(
                    new McpSchema.CallToolRequest("query_spare_stock",
                            Map.of("sparePartCode", "SP-DEMO-1")));
            assertNotNull(r, "callTool 必须回包（不得挂起或空返回）");
            assertTrue(Boolean.TRUE.equals(r.isError()),
                    "子进程治理面为 T1-only 装配，未装配支必须显式回断而非伪造成功");
            String text = String.valueOf(r.content());
            assertTrue(text.contains("error") || text.contains("BACKEND_FAIL") || text.contains("DISABLED"),
                    "错误语义必须可跨进程判读: " + text);
        } finally {
            s.client().closeGracefully();
            s.transport().awaitForExit();
            McpClientAssemblyFixture.reapStrayD62Children("p3");
        }
    }

    private static String tail(CopyOnWriteArrayList<String> err) {
        int n = err.size();
        return n == 0 ? "<empty>" : String.join(" | ", err.subList(Math.max(0, n - 3), n));
    }
}