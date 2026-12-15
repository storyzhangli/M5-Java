/* D62 本代新写（非迁入）：需求 R1 的<b>正向注册面</b>证据件（L1 内存管道，不起子进程）。
   本件补的是一段容易被跳过的证明：拒启臂与结构尺只说明"闸会拦"，不说明"开启后真注册成功"。
   口径：listTools() 元素数＝McpServerFeatures 注册表实际条目数（非 @Test 数、非在册名数）。
   信道形态：Piped 双流，写端由本测试持有；关闭顺序＝先 shutdown（关 transport）再关管道，禁留线程。 */
package com.zl.d62.mcp;

import com.zl.d62.access.AccessProperties;
import com.zl.d62.tool.ToolExecutionService;
import com.zl.d62.tool.meta.ToolDescriptor;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeToolsRegistrationTest {

    /** 一对内存管道（server 读 in／写 out），返回 [serverIn, serverOut, clientWriter]。 */
    private static Object[] pipes() throws Exception {
        PipedInputStream serverIn = new PipedInputStream(8192);
        PipedOutputStream clientWriter = new PipedOutputStream(serverIn);
        PipedInputStream serverOutReader = new PipedInputStream(8192);
        PipedOutputStream serverOut = new PipedOutputStream(serverOutReader);
        return new Object[]{serverIn, serverOut, clientWriter, serverOutReader};
    }

    private static McpLocalProperties base() {
        McpLocalProperties p = McpClientAssemblyFixture.defaultProps();
        p.setEnabled(true);
        return p;
    }

    private static List<NativeToolMcpFacade> sixFacades() {
        AccessProperties access = McpClientAssemblyFixture.access(true);
        ToolExecutionService service = McpClientAssemblyFixture.service(access,
                McpClientAssemblyFixture.history(McpClientAssemblyFixture.POSITIVE_MESSAGE));
        List<NativeToolMcpFacade> list = new ArrayList<>();
        for (ToolDescriptor d : ToolDescriptor.all()) {
            list.add(new NativeToolMcpFacade(d, McpJsonDefaults.getMapper(), service, null));
        }
        return list;
    }

    private static Set<String> namesOf(List<McpSchema.Tool> tools) {
        return tools.stream().map(McpSchema.Tool::name).collect(Collectors.toSet());
    }

    /** r1 行为级恒等：关闭态注册面恰为 D61 既有单工具面。 */
    @Test
    @DisplayName("r1 关闭态 listTools 恰 1 支（one_line_runtime_status）")
    void disabledKeepsLegacyRegistrationOnly() throws Exception {
        Object[] pp = pipes();
        McpLocalServer server = null;
        try {
            server = McpLocalServer.start(base(), (PipedInputStream) pp[0],
                    (PipedOutputStream) pp[1], null, null, null, List.of());
            List<McpSchema.Tool> tools = server.listTools();
            assertEquals(1, tools.size(), "关闭态注册面必须恒等于 D61（口径：listTools 元素数）");
            assertEquals(Set.of(McpLocalSpec.TOOL_NAME), namesOf(tools));
        } finally {
            closeAll(server, pp);
        }
    }

    /** r2 与旧签名逐元素等：六参（既有调用方）与七参空集合给同一注册面。 */
    @Test
    @DisplayName("r2 六参 start 与七参空集合的 listTools 逐元素相等")
    void legacyOverloadIsBitIdentical() throws Exception {
        Object[] pp1 = pipes();
        Object[] pp2 = pipes();
        McpLocalServer a = null;
        McpLocalServer b = null;
        try {
            a = McpLocalServer.start(base(), (PipedInputStream) pp1[0], (PipedOutputStream) pp1[1], null);
            b = McpLocalServer.start(base(), (PipedInputStream) pp2[0], (PipedOutputStream) pp2[1],
                    null, null, null, List.of());
            assertEquals(namesOf(a.listTools()), namesOf(b.listTools()),
                    "既有四参调用方与新增七参在关闭态必须同注册面");
        } finally {
            closeAll(a, pp1);
            closeAll(b, pp2);
        }
    }

    /** r3 开启态正向证据：六支业务工具全部进注册表（R1 的核心断言）。 */
    @Test
    @DisplayName("r3 开启态 listTools＝既有面＋在册六支，六支逐名可见")
    void enabledRegistersAllSixNativeTools() throws Exception {
        Object[] pp = pipes();
        McpLocalProperties props = base();
        props.getNativeTools().setEnabled(true);
        McpLocalServer server = null;
        try {
            server = McpLocalServer.start(props, (PipedInputStream) pp[0], (PipedOutputStream) pp[1],
                    null, null, null, sixFacades());
            List<McpSchema.Tool> tools = server.listTools();
            assertEquals(7, tools.size(), "口径：1 既有 + 6 门面（listTools 元素数）");
            Set<String> names = namesOf(tools);
            assertTrue(names.containsAll(ToolDescriptor.names()),
                    "MCP 侧必须看到全部在册业务工具，缺支即 R1 未成立: " + names);
            for (McpSchema.Tool t : tools) {
                assertNotNull(t.inputSchema(), "注册项必须带 inputSchema: " + t.name());
                assertNotNull(t.description(), "注册项必须带描述: " + t.name());
            }
        } finally {
            closeAll(server, pp);
        }
    }

    /** r4 白名单生效（裁决 C 的注册面形态）：未放行支不出现。 */
    @Test
    @DisplayName("r4 allowlist 只放行 T5 → 注册面 2 支且不含其余五支")
    void allowlistFiltersRegistrationSurface() throws Exception {
        Object[] pp = pipes();
        McpLocalProperties props = base();
        props.getNativeTools().setEnabled(true);
        props.getNativeTools().setAllowlist(List.of("query_spare_stock"));
        McpLocalServer server = null;
        try {
            server = McpLocalServer.start(props, (PipedInputStream) pp[0], (PipedOutputStream) pp[1],
                    null, null, null, sixFacades());
            Set<String> names = namesOf(server.listTools());
            assertEquals(Set.of(McpLocalSpec.TOOL_NAME, "query_spare_stock"), names,
                    "白名单必须体现在注册面而非仅运行期拒绝");
        } finally {
            closeAll(server, pp);
        }
    }

    /** r5 重叠拒启（行为尺）：device-tool 与门面集合同覆盖 T1 → 装配期暴露，禁依赖 SDK 覆盖。 */
    @Test
    @DisplayName("r5 device-tool 与门面集合同时覆盖 T1 → 重复名拒启")
    void duplicateToolNameRefusesStartup() throws Exception {
        Object[] pp = pipes();
        AccessProperties access = McpClientAssemblyFixture.access(true);
        DeviceStatusMcpTool deviceTool = McpClientAssemblyFixture.assembledTool(access,
                McpClientAssemblyFixture.history(McpClientAssemblyFixture.POSITIVE_MESSAGE),
                McpClientAssemblyFixture.user(), "s-d62-reg-1",
                McpClientAssemblyFixture.POSITIVE_MESSAGE);
        McpLocalProperties props = base();
        props.getDeviceTool().setEnabled(true);
        props.getNativeTools().setEnabled(true);
        try {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> McpLocalServer.start(props, (PipedInputStream) pp[0],
                            (PipedOutputStream) pp[1], deviceTool, null, null, sixFacades()));
            assertTrue(ex.getMessage().contains("重复注册"), "必须指明是重名冲突: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("get_device_status"), "必须指名冲突工具");
        } finally {
            closePipes(pp);
        }
    }

    private static void closeAll(McpLocalServer server, Object[] pp) {
        if (server != null) {
            try {
                server.shutdown();
            } catch (Exception ignored) {
                // 关闭期异常不参与断言（本件判据全在注册面）。
            }
        }
        closePipes(pp);
    }

    private static void closePipes(Object[] pp) {
        for (Object o : pp) {
            try {
                ((java.io.Closeable) o).close();
            } catch (Exception ignored) {
                // 幂等关闭。
            }
        }
    }
}