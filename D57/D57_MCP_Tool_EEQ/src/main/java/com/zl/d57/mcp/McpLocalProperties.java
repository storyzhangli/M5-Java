package com.zl.d57.mcp;

import com.zl.d57.mcp.McpLocalServerMain;
import com.zl.d57.mcp.McpLocalSpec;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.mcp.*} 配置载体（§7 键位分界的唯一自研命名空间）。
 *
 * <p><b>为什么不用 {@code spring.ai.mcp.*}</b>：该命名空间归 Spring AI MCP <b>starter</b> 自动装配专用。
 * 本代走 SDK 直连（路线 Y），未引入 starter，写进去既不会生效，又制造"看起来已配 MCP"的假象
 * —— 这正是 §13 反例第 5 条。yml 内 {@code spring.ai.mcp.} 命中数必须为 0（KP85 断言集）。</p>
 *
 * <p><b>双装载路径（本类最重要的设计点）</b>：本代 MCP Server 有两个装载入口，配置来源不同：</p>
 * <ol>
 *   <li><b>Spring 入口</b>——随主应用装载，由 {@code @ConfigurationPropertiesScan}（主类已开）
 *       绑定 yml 的 {@code app.mcp.*}，含 {@code ${ENV:默认}} 占位符解析；</li>
 *   <li><b>子进程入口</b>——{@link McpLocalServerMain} 是被 Client 用 {@code java -cp} 拉起的
 *       <b>独立 JVM</b>，没有 Spring 容器、不读 yml。若强行让它去解析 application.yml，
 *       等于把"最小实现"做成"自带一套 YAML 装载器"，违最小必要原则。</li>
 * </ol>
 * <p>因此子进程侧走 {@link #fromSystemProperties()}：<b>系统属性 → 环境变量 → 代码默认</b>三级回落，
 * 由父进程（演示/测试）用 {@code -Dd57.mcp.*} 显式注入。三级顺序与 Spring 占位符
 * {@code ${ENV:默认}} 的"外部值优先、默认兜底"语义一致，不会出现两条路径判出不同结果。</p>
 *
 * 判据来源：任务书 §7 键位分界表；KP85。</p>
 */
@ConfigurationProperties(prefix = "app.mcp")
public class McpLocalProperties {

    /** 系统属性前缀（子进程装载路径用），与 Spring 的 app.mcp.* 一一对应。 */
    public static final String SYS_PROP_PREFIX = "d57.mcp.";

    /** 三重阻塞开关之一：默认关。打开后本进程才具备"可被拉起为 MCP Server"的装配能力。 */
    private boolean enabled = false;

    /** 本代仅允许 stdio；其它取值一律 fail-fast（§7）。 */
    private String transport = McpLocalSpec.TRANSPORT_STDIO;

    private final Server server = new Server();

    private final Client client = new Client();

    /** {@code app.mcp.device-tool.*}——D57 新增（代际归属：任务书 §7.2，默认关闭=最小暴露）。 */
    private final DeviceTool deviceTool = new DeviceTool();

    /** {@code app.mcp.server.*}。 */
    public static class Server {
        private String name = McpLocalSpec.SERVER_NAME;
        private String version = McpLocalSpec.SERVER_VERSION;
        private String instructions = "";
        private long requestTimeoutMs = McpLocalSpec.DEFAULT_REQUEST_TIMEOUT_MS;
        /** D150：实测开/关对本代五场景行为无差异，故默认 false 且不参与任何行为断言。 */
        private boolean strictToolNameValidation = false;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getVersion() {
            return version;
        }

        public void setVersion(String version) {
            this.version = version;
        }

        public String getInstructions() {
            return instructions;
        }

        public void setInstructions(String instructions) {
            this.instructions = instructions;
        }

        public long getRequestTimeoutMs() {
            return requestTimeoutMs;
        }

        public void setRequestTimeoutMs(long requestTimeoutMs) {
            this.requestTimeoutMs = requestTimeoutMs;
        }

        public boolean isStrictToolNameValidation() {
            return strictToolNameValidation;
        }

        public void setStrictToolNameValidation(boolean strictToolNameValidation) {
            this.strictToolNameValidation = strictToolNameValidation;
        }
    }

    /** {@code app.mcp.client.*}——本代禁自动拉起（launch 默认 manual），仅演示/测试显式起子进程。 */
    public static class Client {
        private String launch = "manual";
        /** 空 = 回落 {@link ProcessHandle#current()} 所在 JVM。 */
        private String javaExecutable = "";
        /** 空 = 用 javaExecutable + 本模块 classpath 起 {@link McpLocalServerMain}。 */
        private String command = "";
        private String args = "";

        public String getLaunch() {
            return launch;
        }

        public void setLaunch(String launch) {
            this.launch = launch;
        }

        public String getJavaExecutable() {
            return javaExecutable;
        }

        public void setJavaExecutable(String javaExecutable) {
            this.javaExecutable = javaExecutable;
        }

        public String getCommand() {
            return command;
        }

        public void setCommand(String command) {
            this.command = command;
        }

        public String getArgs() {
            return args;
        }

        public void setArgs(String args) {
            this.args = args;
        }
    }

    /**
     * {@code app.mcp.device-tool.*}（D57 本代键位，任务书 §7.2 四条设计约束）：
     * ①{@code enabled} 默认 false → 默认态 tools 仍 1 件（KP106 行为恒等）；
     * ②{@code bind-*} 三键属通道②<b>演示用</b>带外绑定（§3.3），留空即不生效，
     *   生产形态走装配时绑定（通道①，{@code McpPrincipalBinding.of}）；
     * 三键不进入委派件构造，仅作演示通道的身份解析入参（键-码一致性由守卫互证）。
     */
    public static class DeviceTool {
        /** 设备工具注册开关：默认关。开启需要装配方提供治理面实例（McpLocalServer#startWithDeviceTool）。 */
        private boolean enabled = false;
        private String bindUserId = "";
        private String bindTenantId = "";
        private String bindSessionId = "";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBindUserId() {
            return bindUserId;
        }

        public void setBindUserId(String bindUserId) {
            this.bindUserId = bindUserId;
        }

        public String getBindTenantId() {
            return bindTenantId;
        }

        public void setBindTenantId(String bindTenantId) {
            this.bindTenantId = bindTenantId;
        }

        public String getBindSessionId() {
            return bindSessionId;
        }

        public void setBindSessionId(String bindSessionId) {
            this.bindSessionId = bindSessionId;
        }
    }

    /**
     * 启动期校验（fail-fast）。transport 白名单是唯一硬门禁，其它键取到非法值不炸启动。
     *
     * <p>刻意<b>不校验</b> {@code client.command} 是否存在：manual 模式下该值仅在演示时用到，
     * 把它升级成启动门禁会让"只是没配演示命令"变成"应用起不来"，属建议级规范被误升为强制项。</p>
     */
    public void validate() {
        if (transport == null || !McpLocalSpec.TRANSPORT_STDIO.equalsIgnoreCase(transport.trim())) {
            throw new IllegalStateException("app.mcp.transport 本代仅支持 '" + McpLocalSpec.TRANSPORT_STDIO
                    + "'（Stdio 零端口），实际取值: " + transport
                    + "。HTTP 系传输需先解 D154 servlet-api 落差，不在本代范围。");
        }
        if (server.getRequestTimeoutMs() <= 0) {
            throw new IllegalStateException(
                    "app.mcp.server.request-timeout-ms 必须为正数毫秒，实际: " + server.getRequestTimeoutMs());
        }
    }

    /**
     * 子进程装载路径：系统属性 → 环境变量 → 代码默认，三级回落。
     *
     * @param serverNameKey 例如 {@code d57.mcp.server.name} / {@code D57_MCP_SERVER_NAME}
     */
    public static McpLocalProperties fromSystemProperties() {
        McpLocalProperties p = new McpLocalProperties();
        p.setEnabled(Boolean.parseBoolean(resolve("d57.mcp.enabled", "D57_MCP_ENABLED", "false")));
        p.setTransport(resolve("d57.mcp.transport", "D57_MCP_TRANSPORT", McpLocalSpec.TRANSPORT_STDIO));
        p.getServer().setName(resolve("d57.mcp.server.name", "D57_MCP_SERVER_NAME", McpLocalSpec.SERVER_NAME));
        p.getServer().setVersion(
                resolve("d57.mcp.server.version", "D57_MCP_SERVER_VERSION", McpLocalSpec.SERVER_VERSION));
        p.getServer().setInstructions(resolve("d57.mcp.server.instructions", "D57_MCP_INSTRUCTIONS", ""));
        p.getServer().setRequestTimeoutMs(
                Long.parseLong(resolve("d57.mcp.server.request-timeout-ms", "D57_MCP_TIMEOUT_MS",
                        String.valueOf(McpLocalSpec.DEFAULT_REQUEST_TIMEOUT_MS))));
        p.getServer().setStrictToolNameValidation(Boolean.parseBoolean(
                resolve("d57.mcp.server.strict-tool-name-validation", "D57_MCP_STRICT", "false")));
        p.getClient().setLaunch(
                resolve("d57.mcp.client.launch", "D57_MCP_CLIENT_LAUNCH", "manual"));
        p.getClient().setJavaExecutable(
                resolve("d57.mcp.client.java-executable", "D57_MCP_JAVA", ""));
        p.getClient().setCommand(
                resolve("d57.mcp.client.command", "D57_MCP_SERVER_COMMAND", ""));
        p.getClient().setArgs(
                resolve("d57.mcp.client.args", "D57_MCP_SERVER_ARGS", ""));
        // D57 §7.2 四键：沿用既有 resolve 三元回落，禁新写解析器（键-码一致性守卫纳入）。
        p.getDeviceTool().setEnabled(Boolean.parseBoolean(
                resolve("d57.mcp.device-tool.enabled", "D57_MCP_DEVICE_ENABLED", "false")));
        p.getDeviceTool().setBindUserId(
                resolve("d57.mcp.device-tool.bind-user-id", "D57_MCP_BIND_USER_ID", ""));
        p.getDeviceTool().setBindTenantId(
                resolve("d57.mcp.device-tool.bind-tenant-id", "D57_MCP_BIND_TENANT_ID", ""));
        p.getDeviceTool().setBindSessionId(
                resolve("d57.mcp.device-tool.bind-session-id", "D57_MCP_BIND_SESSION_ID", ""));
        p.validate();
        return p;
    }

    /**
     * 单键三级回落。环境变量名由 Spring 占位符同名键推导（{@code d57.mcp.server.name} →
     * {@code D57_MCP_SERVER_NAME}），保证两条装载路径读的是同一批外部值。
     */
    private static String resolve(String sysProp, String envName, String defaultValue) {
        String v = System.getProperty(sysProp);
        if (isUsable(v)) {
            return v.trim();
        }
        v = System.getenv(envName);
        if (isUsable(v)) {
            return v.trim();
        }
        return defaultValue;
    }

    /**
     * 空串是否算"未设置"，必须按键性质分治——这是本代容易写错的一处：
     * {@code instructions} 允许显式留空（无使用说明是合法状态），
     * 而 {@code transport}/{@code server.name} 取到空串属配置损坏，必须回落到默认值而不是接受空值。
     * 故此处只把 null/全空白视为"未提供"，交由各键的 defaultValue 兜底；
     * 需要"显式空"语义的键（instructions）在调用侧把默认值写成空串，效果即为允许空。
     */
    private static boolean isUsable(String v) {
        return v != null && !v.isBlank();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTransport() {
        return transport;
    }

    public void setTransport(String transport) {
        this.transport = transport;
    }

    public Server getServer() {
        return server;
    }

    public Client getClient() {
        return client;
    }

    public DeviceTool getDeviceTool() {
        return deviceTool;
    }
}
