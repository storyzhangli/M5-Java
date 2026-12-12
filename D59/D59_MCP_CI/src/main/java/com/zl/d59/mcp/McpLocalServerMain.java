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
 * <p><b>容器形态的分代演进（R01→R2）</b>：R01 本类是<b>纯 main</b>——零 Spring、零端口、
 * 零 DB 依赖，只装载 SDK、只注册一件工具、只绑 stdin/stdout。R2 需求①引入唯一例外分支：
 * {@code app.mcp.device-tool.enabled=true} 时经 {@code config.McpServerProductionAssembly}
 * 拉起<b>最小非 Web 容器</b>（WebApplicationType.NONE 保零端口；logging.config 钉死 stderr
 * 保信道纯净），取既有容器单例组装真实委派件——<b>关闭态整条例外不存在，R01 行为恒等</b>。
 * 该例外刻意不放在 mcp 包内完成（D183 装配外移铁律），本类只做"拒绝分档"：
 * exit(2)=总开关、exit(3)=transport 非法、exit(4)=装配拒绝（无绑定/无可用身份行）、
 * exit(5)=装配故障（存储/容器不可达）——四档语义互斥，排障可从退出码直接判型。</p>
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

        // ===== D59-R2 需求①：device-tool 开启态走生产装配，获得真实委派件 =====
        // 旧行为（R01）：本入口只有三参 start，device-tool.enabled=true 直接撞
        // McpLocalServer:72-79 的无实例拒启闸（异常 exit=1，配置性失败与代码性失败不分档）。
        // 新行为：开态经 config 包生产装配位（D183 预留落点）取容器单例 ToolExecutionService +
        // one_auth_principal 权威身份 → 构造真实委派件 → 四参 start（执行链复用，零第二通道）。
        // 关闭态整段旁路，R01 行为逐行恒等（DoD-10）。
        McpLocalServer server;
        com.zl.d59.config.McpServerProductionAssembly assembly = null;
        if (props.getDeviceTool().isEnabled()) {
            try {
                assembly = com.zl.d59.config.McpServerProductionAssembly.assemble(props);
            } catch (com.zl.d59.config.McpServerProductionAssembly.AssemblyRefusal refusal) {
                System.err.println("[d59-mcp] production assembly refused: " + refusal.getMessage());
                System.exit(4);
                return;
            } catch (RuntimeException | Error storeFailure) {
                // 存储不可达/容器异常族：fail-fast 退出（禁降级为无委派装配——假通比拒启更坏）。
                System.err.println("[d59-mcp] production assembly failed: "
                        + storeFailure.getClass().getName() + ": " + storeFailure.getMessage());
                System.exit(5);
                return;
            }
            server = McpLocalServer.start(props, null, null, assembly.deviceTool());
            System.err.println("[d59-mcp] production-assembled pid=" + ProcessHandle.current().pid()
                    + " bindTrace=" + com.zl.d59.config.McpServerProductionAssembly
                            .sanitize(assembly.binding().traceId()));
        } else {
            server = McpLocalServer.start(props, null, null);
        }
        final var productionAssembly = assembly;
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
        // 关停顺序（装配件 javadoc 互证）：先协议面（server），再容器（DB/Redis 连接池）。
        if (productionAssembly != null) {
            productionAssembly.close();
        }
    }
}
