package com.zl.d56.mcp;

/**
 * D56 本地 MCP 最小链路的冻结契约常量集中地（需求①/§4 契约冻结）。
 *
 * <p><b>为什么单开一个类</b>：本代契约里有 6 个"值本身即判据"的量（工具名、工具数、传输取值、
 * 作用域枚举、server 标识、超时默认）。若散落在装配代码里，测试断言就只能重复字面量，
 * 一旦某处改写，断言与实现会同时漂移而测试仍绿。集中后测试可直接引用本类常量做交叉核对，
 * 但注意——**断言仍须写明期望字面量**，否则实现错、断言跟着错，等于没断言。</p>
 *
 * <p><b>代际归属</b>：M5-Java / D56「本地 MCP Server 最小实现收」（2026-12）。
 * 判据来源：docs\temp_docs\D56\D56-项目迭代任务书Prompt-本地 MCP Server 最小实现收.md §4/§8。</p>
 *
 * <p><b>命名纪律</b>：{@link #TOOL_NAME} 取 {@code one_line_runtime_status}，
 * 刻意<b>不带</b> d56_ 代际前缀——工具名是对外协议面（写进 MCP 报文、由第三方 Client 调用），
 * 代际号进协议面即把内部编号泄漏成外部契约，将来跨代改名即破坏兼容。
 * 代际归属由本类 Javadoc 与状态件偏差册承载（用户 2026-12-08 新规的同一口径）。</p>
 */
public final class McpLocalSpec {

    /** §4 冻结：本代有且仅有一个工具，工具名逐字为此。 */
    public static final String TOOL_NAME = "one_line_runtime_status";

    /** §4 冻结：工具描述（T-A 断言非空即锚在此）。 */
    public static final String TOOL_DESCRIPTION =
            "返回本进程运行时快照（JVM/进程/服务器元信息，或数据库只读探测结果）。"
                    + "纯只读：不建表、不写表、不写文件、不发外部 HTTP、不改缓存。";

    /** §4 冻结：注册工具数。KP87 的断言目标。 */
    public static final int TOOL_COUNT = 1;

    /** §4 冻结：作用域封闭枚举——仅 app / db 两个取值。 */
    public static final String SCOPE_APP = "app";
    public static final String SCOPE_DB = "db";

    /** §7 冻结：本代唯一合法传输取值。其它取值启动即 fail-fast。 */
    public static final String TRANSPORT_STDIO = "stdio";

    /** §4/§8.2 冻结：serverInfo 标识。 */
    public static final String SERVER_NAME = "d56-local-server";
    public static final String SERVER_VERSION = "1.0.0";
    public static final String CLIENT_NAME = "d56-local-client";
    public static final String CLIENT_VERSION = "1.0.0";

    /** §7 冻结：request-timeout 默认 20000ms（沿用官方 1.1 stateless 页 request-timeout 默认值）。 */
    public static final long DEFAULT_REQUEST_TIMEOUT_MS = 20000L;

    /**
     * §4 冻结：inputSchema 原文（JSON Schema draft 2020-12 文本形态）。
     *
     * <p>三条易错点，逐条对应探针实证：</p>
     * <ol>
     *   <li>{@code required} <b>必须真有值</b>——探针证 {@code required:[]} 或缺字段时，
     *       SDK 连"缺必填"都不报错（D149）；</li>
     *   <li>{@code enum} <b>必须显式写进 JSON</b>——不写则连枚举约束都不生效（§8.4 括注）；</li>
     *   <li>{@code additionalProperties:false} <b>必须写</b>——否则"未知字段"这一类非法入参
     *       在自校验层也检不出来（T-D 三类之一）。</li>
     * </ol>
     *
     * <p><b>但 schema 声明 ≠ 校验发生</b>：D149 实测 SDK 不拦截任何非法入参，
     * 本 schema 的真实作用是①给 Client 侧看的能力描述，②被本代
     * {@link OneLineRuntimeStatusTool} 自校验器当作校验源复用。二者缺一即假绿。</p>
     */
    public static final String INPUT_SCHEMA_JSON = """
            {
              "type": "object",
              "properties": {
                "scope": {
                  "type": "string",
                  "enum": ["app", "db"],
                  "description": "快照范围：app=进程与JVM运行时；db=数据源只读探测（未注入探测参数时返回 unavailable 并说明原因）"
                },
                "verbose": {
                  "type": "boolean",
                  "description": "是否附带附加字段（进程参数名、classpath 条目数等非敏感派生量）"
                }
              },
              "required": ["scope"],
              "additionalProperties": false
            }
            """;

    /** 自校验失败时回给 Client 的稳定错误码字面（T-D detail 断言锚点）。 */
    public static final String ERROR_CODE_INVALID_ARGUMENTS = "invalid-arguments";

    /** 未知工具名场景的 SDK 固定话术（D150：实测恒为此值，不回填入参名）。 */
    public static final String SDK_UNKNOWN_TOOL_MESSAGE = "Unknown tool: invalid_tool_name";

    private McpLocalSpec() {
        throw new AssertionError("常量类禁实例化");
    }
}
