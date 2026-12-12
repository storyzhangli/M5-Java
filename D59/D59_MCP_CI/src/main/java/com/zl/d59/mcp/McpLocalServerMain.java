package com.zl.d59.mcp;

import com.zl.d59.mcp.McpLocalProperties;
import com.zl.d59.mcp.McpLocalServer;
import com.zl.d59.mcp.McpLocalSpec;
import com.zl.d59.mcp.McpStdioChannelGuard;

import java.io.IOException;
import java.util.concurrent.locks.LockSupport;

/**
 * MCP Server 的<b>独立进程入口</b>——本代 DoD-1 的执行体（真实两 OS 进程链路的被拉起侧）。
 *
 * <p><b>为什么刻意不启动 Spring 容器</b>：DoD-2 要求零端口、无新 HTTP 端点。
 * 若用 {@code SpringApplication.run} 拉起本进程，会连带启动 Web 容器（8080）与全部数据源，
 * 一个"状态查询用 MCP Server"就变成了"再跑一遍整个应用"——既违零端口，
 * 也让本代工具背上了它并不需要的启动依赖（DB 不可达即起不来）。
 * 本类因此是一个<b>纯 main</b>：只装载 SDK、只注册一个工具、只绑 stdin/stdout。</p>
 *
 * <p><b>三重阻塞开关</b>（§7，本代把"误启动"的门槛显式化）：</p>
 * <ol>
 *   <li>{@code app.mcp.enabled} 必须为 true（默认 false）；</li>
 *   <li>{@code app.mcp.transport} 必须为 stdio，否则 fail-fast；</li>
 *   <li>必须由调用方<b>显式</b>拉起本类——项目里没有任何自动装配会带它启动
 *       （{@code client.launch} 默认 manual，本代禁自动拉起）。</li>
 * </ol>
 *
 * <p><b>main 线程为什么要停住</b>：装配完成后若 main 直接返回，本进程是否存活就取决于
 * SDK 内部线程是否为守护线程——这是上游实现细节，不该作为本代的运行前提。
 * 故显式挂住 main 线程（无裸线程创建、无监听），进程退出交由 Client 侧销毁：
 * {@code StdioClientTransport} 关闭时销毁子进程，实测见 T-E。</p>
 *
 * <p><b>信道纪律（KP88）</b>：本类及本包零 {@code System.out}。stdout 从第一帧起就是
 * JSON-RPC 协议信道，任何打印都会让 Client 侧解析失败——这是 Stdio 路线最贵的一个坑。</p>
 *
 * <p><b>代际归属</b>：M5-Java / 「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §2 需求① DoD-1/DoD-2、§7、§8.2；KP88/KP90。</p>
 */
public final class McpLocalServerMain {

    private McpLocalServerMain() {
    }

    public static void main(String[] args) throws IOException {
        // 第一件事必须是重绑日志出口（KP88）。此时尚未有任何 MCP 类打日志，
        // 若等到装配完再处理，默认 stdout appender 已经可能把首帧挤乱。
        var detached = McpStdioChannelGuard.redirectRootLoggingToStderr();
        System.err.println("[d59-mcp] channel guard bound, detached appenders=" + detached);

        McpLocalProperties props = McpLocalProperties.fromSystemProperties();

        // 阻塞开关 1：enabled 未开即拒启。给 stderr 明确原因，不静默退出——
        // 静默退出让排障的人以为是链路坏了，实际只是没开开关。
        if (!props.isEnabled()) {
            System.err.println("[d59-mcp] refusing to start: app.mcp.enabled=false"
                    + "（注入 -Dd59.mcp.enabled=true 或设 D59_MCP_ENABLED=true 后再拉起）");
            System.exit(2);
            return;
        }
        // 阻塞开关 2：transport 白名单（非 stdio 即抛，fail-fast）。
        try {
            props.validate();
        } catch (IllegalStateException bad) {
            System.err.println("[d59-mcp] configuration rejected: " + bad.getMessage());
            System.exit(3);
            return;
        }

        McpLocalServer server = McpLocalServer.start(props, null, null);
        System.err.println("[d59-mcp] main thread holding; pid=" + ProcessHandle.current().pid()
                + " tool=" + McpLocalSpec.TOOL_NAME
                + " args=" + (args == null ? 0 : args.length)
                + " timeoutMs=" + props.getServer().getRequestTimeoutMs());

        // 挂住主线程：不用 new Thread、不开端口、不建定时器。
        // 中断即退出，使外层仍保有正常的终止路径（而非不可中断的死等）。
        Thread self = Thread.currentThread();
        while (!self.isInterrupted()) {
            LockSupport.park();
        }
        System.err.println("[d59-mcp] main thread interrupted, shutting down");
        server.shutdown();
    }
}
