package com.zl.d59.config;

import com.zl.d59.D59SpringAiApplication;
import com.zl.d59.access.AccessProperties;
import com.zl.d59.access.AuthContext;
import com.zl.d59.access.AuthPrincipal;
import com.zl.d59.access.AuthPrincipalRepository;
import com.zl.d59.mcp.DeviceStatusMcpTool;
import com.zl.d59.mcp.McpLocalProperties;
import com.zl.d59.mcp.McpPrincipalBinding;
import com.zl.d59.tool.ToolExecutionService;
import io.modelcontextprotocol.json.McpJsonDefaults;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Optional;

/**
 * Server 侧<b>生产装配位</b>（D59-R2 需求①：让 {@code McpLocalServerMain} 获得真实的
 * {@code DeviceStatusMcpTool} 委派实例，且继续复用既有 {@code ToolExecutionService}）。
 *
 * <p><b>为什么落 config 包而不是 mcp 包</b>：D183 装配外移铁律规定 mcp 包代码区禁止出现
 * 数据访问类型引用（G-2 可机检），而本件必然引用 {@code AuthPrincipalRepository}
 * （JdbcTemplate 消费方）与 Spring 容器类型——D183 注释预留的"未来 Spring 装配位"即本件，
 * 它是纪律的正解落点而非例外。</p>
 *
 * <p><b>复用既有执行通道（任务书①"不能另开执行通道"的代码形态）</b>：本件交付的委派件
 * 内部只持 {@code ctx.getBean(ToolExecutionService.class)} 返回的<b>容器单例</b>——
 * 与 HTTP 对话链、直调链是同一个对象、同一张 {@code invokers} 分派表、同一套
 * 校验/剥离/deadline/审计闸。装配点新增的只有"谁来构造委派件"，没有任何第二执行路径。</p>
 *
 * <p><b>可信身份宿主侧绑定（任务书⑤的 Server 端落点）</b>：身份不是模型可写的 arguments，
 * 而是子进程启动时经带外键位（{@code -D app.mcp.device-tool.bind-user-id/bind-tenant-id}，
 * 由宿主拉起方注入）声明、再经 {@code one_auth_principal} 权威表解析出的
 * {@link AuthContext}；解析在装配期完成一次，此后每个 tools/call 复用同一绑定快照
 * （{@link McpPrincipalBinding}），与 {@code AuthContextFilter} 的 HTTP 通道互不复制判定。
 * 三态 fail-closed：键未绑定 → {@link AssemblyRefusal}；表无可用行（不存在/停用/过期）
 * → {@link AssemblyRefusal}；存储不可达 → 原异常上抛（禁把"查不了"降级成"查无此人"）。</p>
 *
 * <p><b>Stdio 信道前提</b>：Spring Boot 的 LoggingSystem 会用 {@code logback-spring.xml}
 * 重建日志上下文并把 CONSOLE（默认 target=System.out）重新挂回 root，直接击穿
 * {@code McpStdioChannelGuard} 的首帧纯净承诺。故容器启动参数钉死
 * {@code logging.config=classpath:logback-mcp-stdio.xml}（全部输出重定向 System.err、
 * 零 FILE appender），且 {@code WebApplicationType.NONE} 保 DoD-2 零端口。
 * 钉项通道为 {@code run(--key=value...)}（commandLineArgs 最高优先级源）——builder
 * properties 落 defaultProperties 会被 application.yml 压制，两形语义差即 R2 首跑
 * 拒启事故的根因（在册教训）。</p>
 *
 * <p><b>代际归属</b>：M5-Java / D59「R2 生产装配与真 E2E」。判据来源：R2 任务书①③⑤。</p>
 */
public final class McpServerProductionAssembly implements AutoCloseable {

    /** 装配拒绝（键未绑定 / 表无可用身份行）：ServerMain 据此 exit(4)，与配置错误 exit(3) 分档。 */
    public static final class AssemblyRefusal extends IllegalStateException {
        public AssemblyRefusal(String message) {
            super(message);
        }
    }

    private final ConfigurableApplicationContext context;
    private final DeviceStatusMcpTool deviceTool;
    private final McpPrincipalBinding binding;

    private McpServerProductionAssembly(ConfigurableApplicationContext context,
                                        DeviceStatusMcpTool deviceTool,
                                        McpPrincipalBinding binding) {
        this.context = context;
        this.deviceTool = deviceTool;
        this.binding = binding;
    }

    /** 已装配的委派件（进 {@code McpLocalServer.start} 六参/四参重载的唯一新物料）。 */
    public DeviceStatusMcpTool deviceTool() {
        return deviceTool;
    }

    /** 身份绑定快照（只读取证面：pid 侧 traceId / 绑定的 userId，供 stderr 摘要与断言）。 */
    public McpPrincipalBinding binding() {
        return binding;
    }

    /**
     * 装配主流程：带外键 → 权威表解析 → 最小容器 → 委派件。
     *
     * <p>顺序是刻意的：身份闸在容器闸之前——键未绑定属"配置性拒绝"，不值得为其
     * 支付一次 Spring 启动成本，也不该把配置错误混进容器异常族。</p>
     */
    public static McpServerProductionAssembly assemble(McpLocalProperties props) {
        McpLocalProperties.DeviceTool dt = props.getDeviceTool();
        if (dt.getBindUserId().isBlank() || dt.getBindTenantId().isBlank()) {
            throw new AssemblyRefusal(
                    "device-tool.enabled=true 但 app.mcp.device-tool.bind-user-id/bind-tenant-id"
                            + " 未带外绑定——生产装配拒绝无身份委派（任务书⑤：身份只能宿主侧注入，"
                            + "禁模型 arguments 传身份）");
        }
        // 最小容器：NONE 型 Web（零端口，DoD-2）+ 日志钉到 stderr（Stdio 信道纯净，KP88）
        // + 只读场景关掉 MCP 客户端桥（子进程自身不再向下游 spawn，防环）。
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(D59SpringAiApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                // 钉项注入通道是 run() 的 --args（commandLineArgs PropertySource，最高优先级），
                // 不是 builder.properties()（落 defaultProperties，最低优先级）——后者会被
                // application.yml 的 app.access.enabled=${ACCESS_ENABLED:false} 现值压制，
                // 条件件 @ConditionalOnProperty(app.access.enabled=true) 恒不注册（R2 探针实证）。
                .run("--logging.config=classpath:logback-mcp-stdio.xml",
                        "--spring.main.web-application-type=none",
                        "--server.port=0",
                        // yml 现值 app.access.enabled=${ACCESS_ENABLED:false}——AuthPrincipalRepository
                        // 是 @ConditionalOnProperty(app.access.enabled=true) 条件件，生产装配的身份
                        // 解析必须有权威源，故本最小容器内强制开闸（只影响子进程自身，主应用零波及）。
                        "--app.access.enabled=true",
                        "--app.mcp.enabled=true",
                        "--app.mcp.transport=" + props.getTransport(),
                        "--app.mcp.device-tool.enabled=true",
                        // 身份来源仍是带外键位：容器参数与本方法入参同源（宿主 -D 注入），
                        // 这里只做透传声明，不在装配位另读环境变量。
                        "--app.mcp.device-tool.bind-user-id=" + dt.getBindUserId(),
                        "--app.mcp.device-tool.bind-tenant-id=" + dt.getBindTenantId(),
                        "--app.mcp.client.dialog-bridge-enabled=false",
                        "--spring.ai.mcp.client.enabled=false");

        ToolExecutionService executionService;
        AuthPrincipalRepository principals;
        AccessProperties access;
        try {
            executionService = ctx.getBean(ToolExecutionService.class);
            principals = ctx.getBean(AuthPrincipalRepository.class);
            access = ctx.getBean(AccessProperties.class);
        } catch (RuntimeException beanFailure) {
            ctx.close();
            throw new AssemblyRefusal("生产装配取容器单例失败: "
                    + beanFailure.getClass().getName() + ": " + beanFailure.getMessage());
        }

        Optional<AuthPrincipal> usable;
        try {
            usable = principals.findUsableByUserIdAndTenantId(
                    dt.getBindUserId(), dt.getBindTenantId());
        } catch (RuntimeException storeFailure) {
            // 存储不可达 ≠ 查无此人：原样上抛（H5 纪律，禁在此转 AssemblyRefusal 掩盖故障）。
            ctx.close();
            throw storeFailure;
        }
        if (usable.isEmpty()) {
            ctx.close();
            throw new AssemblyRefusal("one_auth_principal 无可用凭据行（不存在/停用/过期三态归一"
                    + " fail-closed），绑定用户 " + sanitize(dt.getBindUserId())
                    + " @租户 " + sanitize(dt.getBindTenantId()) + " 拒绝装配");
        }
        AuthPrincipal row = usable.get();
        AuthContext auth = new AuthContext(row.userId(), row.tenantId(), row.deptId(),
                row.deviceScopes(), row.role());
        String traceId = "d59-prod-" + ProcessHandle.current().pid();
        // 装配期绑定一次；deadline/currentMessage 留 null——前者回落 catalog 冻结 5000
        // （禁自造默认），后者属对话侧语义，独立进程形态无"当轮消息"概念。
        McpPrincipalBinding binding = McpPrincipalBinding.of(
                auth, access, traceId, null,
                dt.getBindSessionId().isBlank() ? null : dt.getBindSessionId(), null);
        DeviceStatusMcpTool deviceTool = new DeviceStatusMcpTool(
                McpJsonDefaults.getMapper(), executionService, binding);
        return new McpServerProductionAssembly(ctx, deviceTool, binding);
    }

    /**
     * stderr 摘要白名单化：只放行身份字面里 [A-Za-z0-9._-] 安全集，防日志注入。
     * public：{@code McpLocalServerMain} 跨包打绑定 trace 摘要（同纪律要求单一实现）。
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length() && sb.length() < 64; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 关停顺序：先容器（释放 DB 池/Redis 连接），Server 侧管道由调用方先行 shutdown。 */
    @Override
    public void close() {
        context.close();
    }
}
