package com.zl.d56.mcp;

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
 * <p><b>代际归属</b>：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：任务书 §8.5；DoD-1/KP88/KP90。</p>
 *
 * <p><b>D57-R02 追加（A-61 裁决：D172 本代修）</b>：{@link #reclaimStrays(Duration)} 与
 * {@link Session#closeAndReclaim(Duration)}。D172 定性=「正常 closeGracefully 路径 T-E 已证可回收，
 * 泄漏发生于测试中断/@AfterAll 未跑等异常路径下无人收尾」。本方法给出一条<b>不依赖协议层
 * 正确性</b>的 OS 级兜底：按子进程命令行双特征（主类名 + enabled 属性，与 {@link #serverParameters}
 * 同源常量）匹配，先宽限等待、再 destroyForcibly、终态以「残留 pid 列表为空」交付。
 * 不改 T-E 已钉的关闭语义（方案 C 留代）。</p>
 */
public final class McpLocalClient {

    /** 握手与单次请求超时：取 12s，短于 Server 侧 20s，使"子进程起不来"能快速暴露而不是拖满。 */
    public static final Duration CLIENT_TIMEOUT = Duration.ofSeconds(12);

    /** D57-R02/A-61：子进程命令行特征①（与 serverParameters 的 argv 同源，防键-码分叉）。 */
    public static final String CHILD_MAIN_CLASS = "com.zl.d56.mcp.McpLocalServerMain";
    /** D57-R02/A-61：子进程命令行特征②（同上，argv 逐字面一致）。 */
    public static final String CHILD_ENABLED_ARG = "-Dd56.mcp.enabled=true";

    /**
     * D57-R02/A-61（D172 修复主臂）：OS 级回收本仓库形态的 MCP Server 孤儿子进程。
     *
     * <p><b>平台事实（JDK-812988，Windows 永不修复）</b>：{@code ProcessHandle.Info#commandLine()}
     * 在 Windows 恒为 {@code Optional.empty}（D57-R02 探针实测三态：of/children 可用、exe 名可得、
     * 命令行必空）。故"按命令行特征筛孤儿"只能走 WMI——本机 {@code Get-CimInstance Win32_Process}
     * 实测可得 CommandLine（D56 R02 探针件同源方法）。这也是"纯 Java 全进程扫描"方案被否决的原因：
     * 它在 Windows 上静默失配（返回空表≠真没有孤儿），属最危险的假阴形态。</p>
     *
     * <p>匹配特征：命令行含 {@link #CHILD_MAIN_CLASS}（本仓库主类全名，外部进程无法无意命中）。
     * 流程=WMI 扫 pid → 宽限轮询存活 → 仍活着者 destroyForcibly → 再轮询 → 终态重扫，
     * 返回<b>残留 pid 列表</b>（空=收干净；调用方以断言空表交付证据）。</p>
     *
     * <p>与 T-E 的关系：T-E 验证的是"协议层正常收尾时进程确实退出"（不动其语义）；
     * 本方法覆盖"没人来得及走协议收尾"的异常路径（@AfterAll 缺席、surefire fork 中断——
     * D56 R02 实测 11:15 三个驻留进程的形态），且对<b>上一轮 mvn 留下的跨 JVM 孤儿</b>同样有效。</p>
     *
     * @param grace 强杀前的宽限等待上限（≤0 表示跳过宽限直接强杀）
     * @return 终态仍存活的残留 pid（理想值=空表）
     */
    public static List<Long> reclaimStrays(Duration grace) throws InterruptedException, java.io.IOException {
        List<Long> strays = scanStrayPids();
        if (strays.isEmpty()) {
            return List.of();
        }
        long deadline = System.currentTimeMillis() + Math.max(0L, grace.toMillis());
        while (System.currentTimeMillis() < deadline && anyAlive(strays)) {
            Thread.sleep(100L);
        }
        for (long pid : strays) {
            ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
        }
        long hardDeadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < hardDeadline && anyAlive(strays)) {
            Thread.sleep(100L);
        }
        return scanStrayPids();
    }

    /**
     * WMI 宿主解析：surefire fork 的 PATH 不含 System32\WindowsPowerShell\v1.0（实测
     * CreateProcess error=2），必须按绝对路径取 Windows PowerShell；退化序=绝对路径→
     * 裸名（交互 shell 场景）→ pwsh（PS7 安装态）。全不可用时让 IOException 上抛——
     * <b>宁可测试炸红，不许假清白</b>（扫不到进程≠没有孤儿，D172 的教训正是静默失配）。
     */
    private static String resolveShell() throws java.io.IOException {
        String root = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
        java.io.File classic = new java.io.File(root + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe");
        if (classic.isFile()) {
            return classic.getAbsolutePath();
        }
        String path = System.getenv("PATH") == null ? "" : System.getenv("PATH");
        for (String fallback : new String[]{"powershell.exe", "pwsh.exe", "pwsh"}) {
            boolean onPath = java.util.Arrays.stream(path.split(java.io.File.pathSeparator))
                    .map(dir -> new java.io.File(dir, fallback))
                    .anyMatch(java.io.File::isFile);
            if (onPath) {
                return fallback;
            }
        }
        throw new java.io.IOException("无可用 WMI 宿主（powershell.exe/pwsh 均不可解析），拒绝返回未经验证的空表");
    }

    /** WMI 扫存活的本仓库 MCP Server 子进程 pid（CommandLine 唯一可靠通道见 {@link #reclaimStrays} 注）。 */
    public static List<Long> scanStrayPids() throws InterruptedException, java.io.IOException {
        String query = "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object "
                + "{ $_.CommandLine -match '" + CHILD_MAIN_CLASS.replace(".", "\\.") + "' } "
                + "| ForEach-Object { $_.ProcessId }";
        // -EncodedCommand（base64 UTF-16LE）：绕开 CreateProcess 拼串时嵌套双引号被吃的
        // 解析事故（r02d 实测 -Command 形态在 Java 传参下静默失配返回空——正是"假清白"形态）。
        String encoded = java.util.Base64.getEncoder()
                .encodeToString(query.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));
        Process ps = new ProcessBuilder(resolveShell(), "-NoProfile", "-NonInteractive",
                "-EncodedCommand", encoded)
                .redirectErrorStream(false)
                .start();
        List<Long> pids = new ArrayList<>();
        try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(
                ps.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String t = line.trim();
                if (!t.isEmpty() && t.chars().allMatch(Character::isDigit)) {
                    pids.add(Long.parseLong(t));
                }
            }
        }
        if (!ps.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) {
            ps.destroyForcibly();
            throw new IllegalStateException("WMI 扫描超时（20s），拒绝带着未知进程状态返回空表");
        }
        return pids;
    }

    private static boolean anyAlive(List<Long> pids) {
        return pids.stream().anyMatch(pid -> ProcessHandle.of(pid)
                .map(ProcessHandle::isAlive).orElse(false));
    }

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
        // D57-R02/A-61：此字面已抽常量 CHILD_ENABLED_ARG——serverParameters 与 reclaimStrays
        // 的匹配特征必须同源，否则改一处即静默失配（孤儿子进程从此扫不到）。
        argv.add(CHILD_ENABLED_ARG);
        argv.add("-Dd56.mcp.transport=" + McpLocalSpec.TRANSPORT_STDIO);
        if (extraSystemProperties != null) {
            for (String p : extraSystemProperties) {
                if (p != null && !p.isBlank()) {
                    argv.add(p);
                }
            }
        }
        // 主类名必须最后：其后的 token 一律视为程序参数。
        argv.add(CHILD_MAIN_CLASS);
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

        /**
         * D57-R02/A-61：协议层收尾 + OS 级兜底的合取关闭。
         * 先走 {@code closeGracefully()}（保住 T-E 语义），随后无条件 {@link #reclaimStrays}
         * 扫特征残留——正常路径扫不到东西（返回空表，等价于既有行为），异常路径兜底回收。
         *
         * @return 终态残留 pid 列表；调用方（测试 @AfterAll）应断言其为空
         */
        public List<Long> closeAndReclaim(Duration grace)
                throws InterruptedException, java.io.IOException {
            client.closeGracefully();
            return reclaimStrays(grace);
        }
    }
}
