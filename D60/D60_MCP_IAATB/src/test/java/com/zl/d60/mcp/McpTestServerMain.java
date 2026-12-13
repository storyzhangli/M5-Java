/* D60 迁入注记（A-90）：本件复制自上一代（MCP Client 集成代，模块 D59_MCP_CI）src\test\java 的同名件，仅做代际字面替换，
   测试语义、用例数与断言均未改动；作用是给 D60 权限矩阵与越权测试提供 132 @Test 回归分母。
   注意：因字面替换，下文「代际归属」行已指向 D60，但本件原始出处与判据仍属上一代，特此留痕不冒充本代新写。 */
// [D60-R01] 测试支撑件：真子进程 P2 入口（非 main 源码树，生产入口 McpLocalServerMain 零改动）。
package com.zl.d60.mcp;

import com.zl.d60.access.AccessProperties;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.spec.McpSchema;

import java.util.concurrent.locks.LockSupport;

/**
 * 代际归属：M5-Java / D60「Spring AI MCP Client 集成」（2026-12）。
 * 角色：<b>测试态独立进程入口</b>——生产 {@link McpLocalServerMain} 走三参 start（device-tool
 * 开启态按其铁律拒启，D183 装配外移），而需求①端到端与 DoD-8 必须跑"真子进程 + device-tool
 * 开启态"（D58 NOT RUN 承接项）。本件即该缺口的新臂：与生产入口同样的 guard/props/start 链，
 * 只是委派件在此装配（数据访问类型仅出现在 test 树，G-2 尺不破）。
 *
 * <p><b>注入键（主进程经 {@code extraSystemProperties} 传入）</b>：</p>
 * <ul>
 *   <li>{@code -Dd60.test.bind=admin|user|none}：P2 侧身份臂选择。none=不绑定（既有
 *       fail-closed 自然产出 DENIED，C7-1 禁在 MCP 侧自写拒绝分支——本件也不写）；</li>
 *   <li>{@code -Dd60.test.slowms=N}：投影读前 sleep N（超时臂，配合 P1 短 requestTimeout）；</li>
 *   <li>{@code -Dd60.test.change-delay-ms=N}：C6 演示线程——就绪 N ms 后 addTool+notify、
 *       再 N ms 后 removeTool+notify；-1=不演示；</li>
 *   <li>{@code -Dd60.test.extra-tool=NAME}：演示临时工具名（默认取夹具常量）。</li>
 * </ul>
 *
 * <p>信道纪律与生产入口一致：guard 先行、零 {@code System.out}、诊断全 stderr、main 挂住、
 * 进程退出交由 Client 侧 {@code closeGracefully()} 销毁。</p>
 */
public final class McpTestServerMain {

    private McpTestServerMain() {
    }

    public static void main(String[] args) {
        var detached = McpStdioChannelGuard.redirectRootLoggingToStderr();
        System.err.println("[d60-mcp-test] channel guard bound, detached=" + detached);

        McpLocalProperties props = McpLocalProperties.fromSystemProperties();
        String bindMode = System.getProperty("d60.test.bind", "none");
        long slowMs = longProp("d60.test.slowms", 0L);
        long changeDelayMs = longProp("d60.test.change-delay-ms", -1L);
        String extraTool = System.getProperty("d60.test.extra-tool", McpClientAssemblyFixture.EXTRA_TOOL_NAME);

        if (!props.isEnabled()) {
            System.err.println("[d60-mcp-test] refusing to start: app.mcp.enabled=false");
            System.exit(2);
            return;
        }

        AccessProperties access = new AccessProperties();
        access.setEnabled(true);
        DeviceStatusMcpTool deviceTool = null;
        if (props.getDeviceTool().isEnabled()) {
            var auth = switch (bindMode) {
                case "admin" -> McpClientAssemblyFixture.admin();
                case "user" -> McpClientAssemblyFixture.user();
                default -> null;
            };
            deviceTool = McpClientAssemblyFixture.assembledTool(access,
                    McpClientAssemblyFixture.history(McpClientAssemblyFixture.POSITIVE_MESSAGE, slowMs),
                    auth, "s-d60-child-1", McpClientAssemblyFixture.POSITIVE_MESSAGE);
        }

        McpLocalServer server = McpLocalServer.start(props, null, null, deviceTool);
        System.err.println("[d60-mcp-test] ready pid=" + ProcessHandle.current().pid()
                + " bind=" + bindMode + " slowMs=" + slowMs
                + " changeDelayMs=" + changeDelayMs + " extra=" + extraTool);

        if (changeDelayMs > 0) {
            startToolsChangeDemo(server.delegate(), McpJsonDefaults.getMapper(), extraTool, changeDelayMs);
        }

        Thread self = Thread.currentThread();
        while (!self.isInterrupted()) {
            LockSupport.park();
        }
        System.err.println("[d60-mcp-test] main interrupted, shutting down");
        server.shutdown();
    }

    /**
     * C6 演示线程：注册→通知→删除→通知 两次（任务书 C6 明文形态）。
     * 命名线程（非裸虚拟线程）保证 stderr 诊断行可与帧序对账。
     */
    private static void startToolsChangeDemo(McpSyncServer raw, McpJsonMapper mapper,
                                             String toolName, long delayMs) {
        Thread demo = new Thread(() -> {
            try {
                Thread.sleep(delayMs);
                McpSchema.Tool extra = McpSchema.Tool.builder()
                        .name(toolName)
                        .description("D60 演示临时工具（仅列表变化用例）")
                        .inputSchema(mapper, "{\"type\":\"object\",\"properties\":{}}")
                        .build();
                raw.addTool(new McpServerFeatures.SyncToolSpecification(extra,
                        (exchange, arguments) -> new McpSchema.CallToolResult("{}", Boolean.FALSE)));
                raw.notifyToolsListChanged();
                System.err.println("[d60-mcp-test] toolschange demo: add notified name=" + toolName);
                Thread.sleep(delayMs);
                raw.removeTool(toolName);
                raw.notifyToolsListChanged();
                System.err.println("[d60-mcp-test] toolschange demo: remove notified name=" + toolName);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException demoFailure) {
                System.err.println("[d60-mcp-test] toolschange demo failed: "
                        + demoFailure.getClass().getName() + " " + demoFailure.getMessage());
            }
        }, "d60-toolschange-demo");
        demo.setDaemon(true);
        demo.start();
    }

    private static long longProp(String key, long fallback) {
        try {
            return Long.parseLong(System.getProperty(key, String.valueOf(fallback)));
        } catch (NumberFormatException malformed) {
            return fallback;
        }
    }
}
