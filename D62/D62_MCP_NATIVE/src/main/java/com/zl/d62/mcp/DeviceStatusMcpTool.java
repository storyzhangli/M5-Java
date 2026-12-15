package com.zl.d62.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d62.mcp.McpPrincipalBinding;
import com.zl.d62.mcp.McpPrincipalConsistency;
import com.zl.d62.tool.ToolDefinitionFactory;
import com.zl.d62.tool.ToolExecutionService;
import com.zl.d62.tool.ToolNames;
import com.zl.d62.tool.ToolOutcome;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

/**
 * 代际归属：M5-Java /「暴露设备查询 MCP Tool」（2026-12）。
 * 判据来源：任务书 §8.2 委派骨架、§8.3 schema 同源装载、§4.4 状态映射表（七值现态，见偏差 D182）、
 * §4.3 输出契约、DoD-1/DoD-3/DoD-4、KP99/KP101/KP102/KP103/KP105。
 *
 * <p><b>定位：纯门面，零业务逻辑</b>。本件不查询、不裁决、不剥离身份——协议入参 {@code Map}
 * 序列化后原样交给既有公开委派入口
 * {@link ToolExecutionService#execute(String, String, Map, String, int)}，
 * 校验（networknt draft 2020-12）→ 身份键剥离 → deadline → 幂等重试 → 审计的<b>全部治理</b>
 * 由该入口既有实现承担（DoD-1 可机检形态＝本包源码内零裁决原语，守卫 G-2/G-3/G-4）。</p>
 *
 * <p><b>schema 三点同源（DoD-3）</b>：装载路径常量<b>直接引用</b>
 * {@link ToolDefinitionFactory#T1_SCHEMA_RESOURCE}，与 {@code ToolCallback} 侧
 * （{@code ToolDefinitionFactory.rawT1Schema()}）和校验器侧
 * （{@code ToolInputValidator} 经同一工厂）读的是同一份 classpath 资源。
 * 本代<b>不得</b>照搬 D56 {@code McpLocalSpec} 的内联文本块形态——那在"只有一个自造工具"
 * 时是合理简化，暴露既有服务时再内联一份就是"同一工具两份契约"（§3.4）。</p>
 *
 * <p><b>description 同样逐字取 schema 文件</b>（§4.1 冻结）：既有 description 含身份禁字段的
 * 契约声明（H2 段），另写一句更短的话即丢约束。</p>
 *
 * <p><b>永不向协议层抛异常</b>（§4.3 冻结）：业务失败（含序列化自身失败、治理面不可预期异常）
 * 一律以 {@code isError=true} 的 result 帧表达；抛出即变 JSON-RPC error，Client 将无法区分
 * "工具拒绝了我"与"工具炸了"（与 D56 {@code OneLineRuntimeStatusTool#handle} 同纪律）。</p>
 *
 * <p><b>信道纪律（KP88）</b>：诊断一律 {@code System.err} 且只打类别，<b>参数原文不落日志</b>
 * （继承 {@code ToolExecutionService:403} 的 argsDigest-only 纪律）。</p>
 */
public final class DeviceStatusMcpTool {

    /** 入参不可序列化时的稳定回包（与治理层 4001 形态同构：error/code/message）。 */
    static final String SERIALIZATION_FAILURE_PAYLOAD =
            "{\"error\":\"INVALID_ARGS\",\"code\":\"4001\",\"message\":\"入参无法序列化\"}";

    /** 治理面不可预期异常时的稳定回包（与执行体 fail-closed 文案同族，码恒 5000）。 */
    static final String DELEGATION_FAILURE_PAYLOAD =
            "{\"error\":\"BACKEND_FAIL\",\"code\":\"5000\",\"message\":\"设备信息投影暂不可用\"}";

    /**
     * 绑定段错主（R2 P1-1）的稳定回包。<b>刻意不带 code 字段</b>——本形态不属治理层错误码族，
     * 另造 4 位码即违 C16；{@code error=DENIED} 与 §4.4 映射表的拒绝档同形，{@code isError=true}。
     */
    static final String CROSS_BINDING_PAYLOAD =
            "{\"error\":\"DENIED\",\"message\":\"绑定身份与权限域不同源（fail-closed）\"}";

    /** schema 单一来源：引用既有常量，禁在本类重复书写资源路径字符串（DoD-3 的源头钉子）。 */
    static final String SCHEMA_RESOURCE = ToolDefinitionFactory.T1_SCHEMA_RESOURCE;

    private final McpJsonMapper mapper;

    /** 仅用于 Map→JSON 序列化与 schema 文本解析；协议层 JSON 映射仍走 {@link McpJsonMapper}（D160）。 */
    private final ObjectMapper json = new ObjectMapper();

    private final ToolExecutionService executionService;

    /** 带外身份绑定；null=演示无绑定形态（既有 fail-closed 自然产出拒绝，本类不自造分支）。 */
    private final McpPrincipalBinding binding;

    /** schema 原文（构造期装载一次，fail-fast）；守卫交叉核对用 {@link #schemaJson()}。 */
    private final String schemaJson;

    private final McpSchema.Tool toolDefinition;

    public DeviceStatusMcpTool(McpJsonMapper mapper, ToolExecutionService executionService,
                               McpPrincipalBinding binding) {
        if (executionService == null) {
            throw new IllegalStateException(
                    "DeviceStatusMcpTool 需要既有治理面实例（null=装配错误，禁降级为直查形态）");
        }
        this.mapper = mapper;
        this.executionService = executionService;
        this.binding = binding;
        this.schemaJson = loadSchemaResource();
        String description = parseDescription(schemaJson);
        this.toolDefinition = McpSchema.Tool.builder()
                .name(ToolNames.GET_DEVICE_STATUS)
                .description(description)
                .inputSchema(mapper, schemaJson)
                .build();
    }

    /** 供装配与守卫交叉核对：本类装载的 schema 文本（与 classpath 资源逐字等，不另立一份）。 */
    public String schemaJson() {
        return this.schemaJson;
    }

    /** MCP 工具定义（不含 handler）；name/description/inputSchema 全部同源（§4.1）。 */
    public McpSchema.Tool toolDefinition() {
        return this.toolDefinition;
    }

    /**
     * 协议入口：委派既有治理面，再按 §4.4 映射表落 {@code isError} 分档。
     *
     * @param arguments SDK 透传的入参 Map（<b>未</b>经 SDK 校验，D149——防线在委派面自校验）
     * @return 永远正常返回；SUCCESS/EMPTY 为 {@code isError=false}，其余为 {@code true}
     */
    public McpSchema.CallToolResult handle(Map<String, Object> arguments) {
        String rawInputJson;
        try {
            rawInputJson = json.writeValueAsString(arguments == null ? Map.of() : arguments);
        } catch (Exception serializationFailure) {
            // 序列化自身失败=业务层失败，仍走 isError 通道；只打类别，不打参数原文（argsDigest-only）。
            System.err.println("[d62-mcp] device arguments serialization failed: "
                    + serializationFailure.getClass().getName());
            return new McpSchema.CallToolResult(SERIALIZATION_FAILURE_PAYLOAD, Boolean.TRUE);
        }
        try {
            // R2 P1-1 stdio 信任边界：错主绑定在<b>进治理面之前</b>即拒——本行置于 traceId/execute
            // 之上，是「拒绝时业务查询未执行」可直接断言的前提（测试侧 verify(executionService, never())）。
            // 无绑定演示形态（binding==null）仍走既有 fail-closed，本处不自造分支。
            if (binding != null && !binding.isSelfConsistent()) {
                System.err.println("[d62-mcp] stdio route=DENIED reason=principal-cross-binding bound="
                        + McpPrincipalConsistency.subjectDigest(
                                binding.auth() == null ? null : binding.auth().userId()));
                return new McpSchema.CallToolResult(CROSS_BINDING_PAYLOAD, Boolean.TRUE);
            }
            String traceId = resolveTraceId(rawInputJson);
            Map<String, Object> ctx = ToolExecutionService.controlledContext(
                    binding == null ? null : binding.auth(),
                    binding == null ? null : binding.scope(),
                    traceId,
                    binding == null ? null : binding.deadlineMs(),
                    binding == null ? null : binding.sessionId(),
                    binding == null ? null : binding.currentMessage());
            ToolExecutionService.ToolInvocationResult result = executionService.execute(
                    ToolNames.GET_DEVICE_STATUS, rawInputJson, ctx, traceId, 0);
            return map(result);
        } catch (Exception unexpected) {
            // 治理面理论不外抛（record 注释：payload 永不 null）；真外抛=不可预期异常，
            // 按 BACKEND_FAIL 分档回包，绝不升级为协议层异常（§4.3）。
            System.err.println("[d62-mcp] device delegation unexpected failure: "
                    + unexpected.getClass().getName());
            return new McpSchema.CallToolResult(DELEGATION_FAILURE_PAYLOAD, Boolean.TRUE);
        }
    }

    /**
     * 六行映射表（§4.4）的代码形态：终态 → {@code isError} 分档，载荷原样。
     *
     * <p>枚举现态为七值（含 DISABLED，D182 实测修正任务书 F-19 的六值记载）：
     * switch 穷尽七支且<b>无 default</b>——将来任何新增枚举值都会让本方法编译失败，
     * 这是有意设计（新增值必须在这里显式决策，不许被 default 静默吞掉）。
     * DISABLED 属"显式回断"失败族，与 DENIED/TIMEOUT 同档 {@code true}；
     * 本代委派 T1 路径实测不可达该值（属其它工具位语义），入档仅为枚举封闭性。</p>
     */
    private static McpSchema.CallToolResult map(ToolExecutionService.ToolInvocationResult r) {
        boolean error = isErrorFor(r.outcome());
        String payload = r.payloadJson() != null ? r.payloadJson()
                : DELEGATION_FAILURE_PAYLOAD;
        return new McpSchema.CallToolResult(payload, error ? Boolean.TRUE : Boolean.FALSE);
    }

    /** 映射表唯一可读位（守卫按七值逐态断言方向，KP103 的纯函数形态）。 */
    static boolean isErrorFor(ToolOutcome outcome) {
        return switch (outcome) {
            case SUCCESS, EMPTY -> false;
            case DENIED, INVALID_ARGS, BACKEND_FAIL, TIMEOUT, DISABLED -> true;
        };
    }

    /**
     * traceId 取值纪律（§8.2 注记）：装配路径必须给值（binding.traceId 非空即用它）；
     * 无 binding 的演示形态用 "mcp-" + SHA-256(rawInputJson) 前 12 位——只含摘要，
     * 禁拼任何身份明文，也禁留 null 造成审计断链。
     */
    private String resolveTraceId(String rawInputJson) {
        if (binding != null && binding.traceId() != null && !binding.traceId().isBlank()) {
            return binding.traceId();
        }
        return "mcp-" + digest12(rawInputJson);
    }

    private static String digest12(String raw) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(12);
            for (byte b : d) {
                if (hex.length() == 12) {
                    break;
                }
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.substring(0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    /** 构造期装载 schema 原文（UTF-8 逐字节）；资源缺失属装配错误，必须立即暴露（fail-fast）。 */
    private static String loadSchemaResource() {
        try (InputStream in = DeviceStatusMcpTool.class.getClassLoader()
                .getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("schema resource missing: " + SCHEMA_RESOURCE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("schema resource unreadable: " + SCHEMA_RESOURCE, e);
        }
    }

    /** description 逐字取 schema 文件内字段（§4.1）；缺失=契约被改坏，构造期即炸。 */
    private String parseDescription(String schemaText) {
        String description;
        try {
            description = json.readTree(schemaText).path("description").asText("");
        } catch (Exception malformed) {
            throw new IllegalStateException("schema resource malformed: " + SCHEMA_RESOURCE, malformed);
        }
        if (description.isBlank()) {
            throw new IllegalStateException("schema description missing: " + SCHEMA_RESOURCE);
        }
        return description;
    }
}
