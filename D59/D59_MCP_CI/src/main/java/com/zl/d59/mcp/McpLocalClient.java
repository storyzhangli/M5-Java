package com.zl.d59.mcp;

import com.zl.d59.mcp.McpLocalServerMain;
import com.zl.d59.mcp.McpLocalSpec;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * MCP Client 装配（Stdio 拉起侧）——本代 DoD-1 的另一半：<b>由本进程真的起一个 OS 子进程</b>。
 *
 * <p><b>DoD-1 的硬判据是"两个 OS 进程"</b>。在同一 JVM 里 new 一个 Server 再直接调它的方法
 * （所谓 direct 调用）确实能跑通业务逻辑，但那只是函数调用，没有 JSON-RPC 帧、没有管道、
 * 没有进程边界，任务书明令<b>直接判 FAIL</b>。本类的价值就是把这个边界做实：
 * 父进程持有 {@link McpSyncClient}，子进程是另一个 {@code java} 进程跑的
 * {@link McpLocalServerMain}，二者之间只有 stdin/stdout 管道。</p>
 *
 * <p><b>参数顺序有硬性要求</b>：{@code -D} 系统属性与 {@code -cp} 必须排在主类名<b>之前</b>，
 * 排在之后的部分会被当作程序参数传给 main，JVM 不会解析。这是本代最容易写错且症状最诡异的一处
 * （表现通常是"找不到主类"）。</p>
 *
 * <p><b>编码硬令（§8.5）</b>：子进程必须带 {@code -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8}，
 * 否则 {@link McpLocalSpec#TOOL_DESCRIPTION} 等中文字段在 transcript 里乱码——本代首轮实跑已踩过。</p>
 *
 * 判据来源：任务书 §8.5；DoD-1/KP88/KP90。</p>
 */
public final class McpLocalClient {

    /** 握手与单次请求超时：取 12s，短于 Server 侧 20s，使"子进程起不来"能快速暴露而不是拖满。 */
    public static final Duration CLIENT_TIMEOUT = Duration.ofSeconds(12);

    private McpLocalClient() {
    }

    /** 当前 JVM 的可执行文件路径（不依赖 PATH，避免命中另一个 java）。 */
    public static String currentJavaExecutable() {
        String home = System.getProperty("java.home", "");
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win")
                ? home + java.io.File.separator + "bin" + java.io.File.separator + "java.exe"
                : home + java.io.File.separator + "bin" + java.io.File.separator + "java";
        return new java.io.File(exe).isFile() ? exe : "java";
    }

    /**
     * 子进程 classpath：直接复用本进程的 {@code java.class.path}。
     *
     * <p>这条取值是自洽的：能让<b>当前</b> JVM 加载到 {@link McpLocalServerMain} 的那份
     * classpath，必然也能让子 JVM 加载到它——无需去猜 {@code target/classes} 的真实位置，
     * 也不必关心 surefire 是用完整列表还是 booter jar 形态（后者靠 MANIFEST Class-Path 同样可解析）。</p>
     */
    public static String currentClasspath() {
        return System.getProperty("java.class.path", "");
    }

    /**
     * 组装子进程启动参数（不启动），供守卫断言与实际拉起共用同一份构造逻辑。
     *
     * @param extraSystemProperties 追加注入的 {@code -D} 属性（如只读探测的库连接参数），可为空
     */
    public static ServerParameters serverParameters(String javaExe, String classpath,
                                                   List<String> extraSystemProperties) {
        List<String> argv = new ArrayList<>();
        argv.add("-cp");
        argv.add(classpath);
        argv.add("-Dfile.encoding=UTF-8");
        argv.add("-Dstdout.encoding=UTF-8");
        argv.add("-Dstderr.encoding=UTF-8");
        // KP88 信道纯净：本代不在此注入 logback 配置文件——实测 -Dlogback.configurationFile=classpath:...
        // 会被静默忽略并回落 logback 默认配置（其 ConsoleAppender 目标是 System.out，正是污染源）。
        // 真正的修复在子进程入口由 McpStdioChannelGuard 重绑 appender 到 System.err，
        // 那里才是确定生效的位置（详见该类的实测说明）。
        // 阻塞开关 1：子进程侧必须显式开 enabled，否则 McpLocalServerMain 会拒启（exit=2）。
        argv.add("-Dd59.mcp.enabled=true");
        argv.add("-Dd59.mcp.transport=" + McpLocalSpec.TRANSPORT_STDIO);
        if (extraSystemProperties != null) {
            for (String p : extraSystemProperties) {
                if (p != null && !p.isBlank()) {
                    argv.add(p);
                }
            }
        }
        // 主类名必须最后：其后的 token 一律视为程序参数。
        argv.add(McpLocalServerMain.class.getName());
        return ServerParameters.builder(javaExe).args(argv).build();
    }

    /**
     * 起子进程并返回已完成装配的 Client。重载形态，供 KP88 取证收集子进程 stderr。
     *
     * <p>不做 {@code initialize()}：是否握手成功、协商到哪个协议版本，属于测试与演示需要
     * 分别断言的事实，藏在工厂方法里就没法取证（D151 的协商值靠返回值取）。
     * 调用方负责 {@code closeGracefully()}。</p>
     *
     * @param stdErrorHandler 子进程 stderr 行的回调；{@code null} 表示不收集。
     *                        Stdio 模式下 stdout 是协议信道，诊断只出现在 stderr，
     *                        故本回调是"确有诊断走对了信道"的直接取证入口。
     */
    public static McpSyncClient launch(List<String> extraSystemProperties,
                                       java.util.function.Consumer<String> stdErrorHandler) {
        McpJsonMapper mapper = McpJsonDefaults.getMapper();
        ServerParameters params = serverParameters(currentJavaExecutable(), currentClasspath(),
                extraSystemProperties);
        StdioClientTransport transport = new StdioClientTransport(params, mapper);
        if (stdErrorHandler != null) {
            transport.setStdErrorHandler(stdErrorHandler);
        }
        return McpClient.sync(transport)
                .requestTimeout(CLIENT_TIMEOUT)
                .initializationTimeout(CLIENT_TIMEOUT)
                .clientInfo(new McpSchema.Implementation(McpLocalSpec.CLIENT_NAME, McpLocalSpec.CLIENT_VERSION))
                .capabilities(McpSchema.ClientCapabilities.builder().build())
                .build();
    }

    /** 便捷入口：无附加属性、不收集 stderr。 */
    public static McpSyncClient launch() {
        return launch(List.of(), null);
    }

    /**
     * 取子进程传输句柄，用于 {@code awaitForExit()}（T-E 需要"进程真的退了"的硬证据）。
     *
     * <p>SDK 的 {@code McpSyncClient} 不暴露底层 transport，故这里以工厂形态把 transport 一并返回，
     * 而不是让调用方反射去掏私有字段。</p>
     */
    public static Session newSession(List<String> extraSystemProperties,
                                     java.util.function.Consumer<String> stdErrorHandler) {
        McpJsonMapper mapper = McpJsonDefaults.getMapper();
        ServerParameters params = serverParameters(currentJavaExecutable(), currentClasspath(),
                extraSystemProperties);
        StdioClientTransport transport = new StdioClientTransport(params, mapper);
        if (stdErrorHandler != null) {
            transport.setStdErrorHandler(stdErrorHandler);
        }
        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(CLIENT_TIMEOUT)
                .initializationTimeout(CLIENT_TIMEOUT)
                .clientInfo(new McpSchema.Implementation(McpLocalSpec.CLIENT_NAME, McpLocalSpec.CLIENT_VERSION))
                .capabilities(McpSchema.ClientCapabilities.builder().build())
                .build();
        return new Session(client, transport);
    }

    /** Client 与其底层 Stdio 传输的成对句柄（传输侧提供 {@code awaitForExit()}）。 */
    public record Session(McpSyncClient client, StdioClientTransport transport) {
    }
}
