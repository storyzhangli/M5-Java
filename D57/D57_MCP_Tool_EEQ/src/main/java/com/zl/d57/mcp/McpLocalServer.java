package com.zl.d57.mcp;

import com.zl.d57.mcp.McpLocalServerMain;
import com.zl.d57.mcp.OneLineRuntimeStatusTool;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;

/**
 * MCP Server 装配（路线 Y：SDK 直连 + Stdio 传输 + 单工具，零网络端口）。
 *
 * <p><b>三种构造形态与本代取舍</b>：SDK 的 {@code McpServer.sync(...)} 有三个重载，分别吃
 * {@code McpServerTransportProvider}（本代唯一使用）、{@code McpStreamableServerTransportProvider}、
 * {@code McpStatelessServerTransport}。后两者属 HTTP 系传输，本代不碰——
 * 官方安全原文指出 HTTP 系传输默认会公开未认证端点，而 Stdio 不存在该议题，
 * 故"安全边界"不在本代需求内（§3 路线判定）。</p>
 *
 * <p><b>Stdio 的两个构造器都留着，用途不同</b>：</p>
 * <ul>
 *   <li>{@code StdioServerTransportProvider(mapper)}——真实进程形态，绑 {@code System.in}/{@code System.out}，
 *       供 {@link McpLocalServerMain} 与 L2 集成测试起子进程用；</li>
 *   <li>{@code StdioServerTransportProvider(mapper, in, out)}——注入流形态，
 *       供 L1 单元测试在<b>同一 JVM 内</b>造内存管道跑协议往返，不必起子进程，异常细节可控可断。</li>
 * </ul>
 * <p>两层都必须有：只做 L1 证不了"真实进程间链路"（违 DoD-1），只做 L2 断不稳且慢（§9.1）。</p>
 *
 * <p><b>{@code closeGracefully()} 的返回类型是实测纠偏点</b>：Server 侧
 * {@link McpSyncServer#closeGracefully()} 返回 {@code void}，<b>只有 Client 侧</b>
 * {@code McpSyncClient.closeGracefully()} 返回 {@code boolean}。T-E 要断"优雅关闭返回真值"，
 * 只能断 Client 侧；若照直觉断 Server 侧返回值，编译即不过。</p>
 *
 * <p><b>代际归属</b>：M5-Java / 「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §8.2/§8.3；KP86/KP87/KP88。</p>
 */
public final class McpLocalServer implements AutoCloseable {

    private final McpSyncServer server;

    private McpLocalServer(McpSyncServer server) {
        this.server = server;
    }

    /**
     * 装配并启动 Stdio 形态的同步 MCP Server。
     *
     * @param in  协议入站流；传 {@code null} 表示用 {@code System.in}（真实进程形态）
     * @param out 协议出站流；传 {@code null} 表示用 {@code System.out}
     */
    public static McpLocalServer start(McpLocalProperties props, InputStream in, OutputStream out) {
        props.validate();

        // KP86：JSON 映射唯一入口。mcp-json-jackson2 内 json.jackson 与 json.jackson2 双轨包并存，
        // 而 META-INF/services 只注册 jackson2 —— 直接 new 旧包实现类属"能编译但走未注册路径"（D148）。
        McpJsonMapper mapper = McpJsonDefaults.getMapper();

        StdioServerTransportProvider transport = (in == null || out == null)
                ? new StdioServerTransportProvider(mapper)
                : new StdioServerTransportProvider(mapper, in, out);

        OneLineRuntimeStatusTool tool = new OneLineRuntimeStatusTool(mapper);
        McpServerFeatures.SyncToolSpecification spec =
                new McpServerFeatures.SyncToolSpecification(tool.toolDefinition(),
                        (exchange, arguments) -> tool.handle(arguments));

        McpSyncServer built = McpServer.sync(transport)
                .serverInfo(props.getServer().getName(), props.getServer().getVersion())
                .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
                .requestTimeout(Duration.ofMillis(props.getServer().getRequestTimeoutMs()))
                // D150：本开关对未知工具行为无差异，取配置值仅为贯通键位，不参与任何行为断言。
                .strictToolNameValidation(props.getServer().isStrictToolNameValidation())
                .jsonMapper(mapper)
                .tools(spec)
                .build();

        // instructions 允许显式留空；非空才调用，避免把空串写进协议字段造成"有说明但为空"的歧义。
        String instructions = props.getServer().getInstructions();
        if (instructions != null && !instructions.isBlank()) {
            System.err.println("[d57-mcp] instructions configured, length=" + instructions.length());
        }
        // 诊断一律 stderr：stdout 此刻已被协议占用，println 一行就是一帧脏数据。
        System.err.println("[d57-mcp] server started transport=stdio tools="
                + built.listTools().size() + " pid=" + ProcessHandle.current().pid());
        return new McpLocalServer(built);
    }

    /**
     * 当前注册工具列表（KP87 运行时判据：数量与名称都要来自这里，不能只看装配代码）。
     *
     * <p>返回<b>裸 List</b> 而非 SDK 的 {@code ListToolsResult}：后者在本版 SDK 中只有
     * {@code (List,String)} 与 {@code (List,String,Map)} 两个构造器（javap 实测），
     * 无单参构造器——手写包装需为 cursor/meta 补 null，属无信息量的样板。
     * 分页语义不是本代需求，取裸列表最直接。</p>
     */
    public java.util.List<McpSchema.Tool> listTools() {
        return server.listTools();
    }

    public McpSchema.Implementation serverInfo() {
        return server.getServerInfo();
    }

    public McpSchema.ServerCapabilities capabilities() {
        return server.getServerCapabilities();
    }

    /** 底层句柄，仅供守卫型测试取用；业务侧不应绕过本类直接操作。 */
    public McpSyncServer delegate() {
        return server;
    }

    /**
     * 优雅关闭。SDK 侧返回 {@code void}（见类注释），故本方法不返回布尔——
     * "关闭是否成功"由调用方通过 Client 侧 {@code closeGracefully()} 与子进程存活状态判定。
     */
    public void shutdown() {
        server.closeGracefully();
        System.err.println("[d57-mcp] server closed gracefully");
    }

    @Override
    public void close() {
        shutdown();
    }
}
