# D63 · MCP 核心路径 v5 冻结清单（验收代判定基线）

口径：全部取值为 `D63_MCP_PA` 本轮实测（源码反射值或代码区命中），非历史快照。机械防护见
`src/test/java/com/zl/d63/mcp/McpV5FreezeGuardTest.java`（9 臂，实测 9／0／0／0）。
冻结含义：以下任一取值变化即属契约变更，须逐项授权并同步本件与守卫件，不接受顺手改。

## 1. 成员类面（22 件，f1 锁）

`com.zl.d63.mcp` 下 `*.java` 恰好 22 件，按名字典序：
DeviceStatusMcpTool, EquipmentPromptProvider, FaultManualResourceProvider,
McpClientBridgeConfiguration, McpClientDiagnostics, McpClientSessionFactory,
McpConnectionHealthProbe, McpDialogBridgeHolder, McpDialogToolBridge, McpLocalClient,
McpLocalConfigurationValidator, McpLocalProperties, McpLocalServer, McpLocalServerMain,
McpLocalSpec, McpPrincipalBinding, McpPrincipalConsistency, McpStdioChannelGuard,
McpToolChangeWatcher, McpToolTurnRouter, NativeToolMcpFacade, OneLineRuntimeStatusTool

关联非 mcp 包核心件（不入成员面计数）：`config/McpServerProductionAssembly` 293L、
`tool/ToolDefinitionFactory` 200L、`tool/meta/ToolDescriptor` 153L、`tool/ToolOutcome` 18L、
`tool/ToolExecutionService` 1071L。新增／改名／删除 mcp 包件都会让 f1 先红。

## 2. 协议常量（f2 锁）

| 常量 | 冻结值 | 宿主 |
| --- | --- | --- |
| SYS_PROP_PREFIX | `d63.mcp.` | McpLocalProperties |
| SERVER_NAME / VERSION | `d63-local-server` / `1.0.0` | McpLocalSpec |
| CLIENT_NAME / VERSION | `d63-local-client` / `1.0.0` | McpLocalSpec |
| RESOURCE_URI_PREFIX | `d63://equipment-manual/` | McpLocalSpec |
| RESOURCE_MIME_TYPE | `application/json` | McpLocalSpec |
| TRANSPORT_STDIO | `stdio` | McpLocalSpec |
| TOOL_NAME | `one_line_runtime_status` | McpLocalSpec |
| DIALOG_BRIDGE_TOOL_NAME | `get_device_status` | McpLocalSpec |

## 3. 错误码族（f3 锁）

| 码 | 来源 | 冻结纪律 |
| --- | --- | --- |
| `-32003` | `McpLocalSpec.RESOURCE_DENIED_CODE`（源码硬编码） | 资源身份门禁专用；改动即改协议 |
| `-32002` | SDK `McpError.RESOURCE_NOT_FOUND` 静态工厂 | **不写死源码**，仅注释登记（写死即与 SDK 版本耦合） |
| `-32602` | SDK `INVALID_PARAMS`（工具不在注册表／prompt 未命中） | 同上 |

实测：代码区 `-32xxx` 字面集合＝`{-32003}`（1 处）；`-32002/-32602` 注释命中 7 处、代码区 0 处。
守卫按代码区取证，故本代把"不硬编码 SDK 码值"本身也纳入冻结。

## 4. 终态枚举与语义映射（f4 锁）

`ToolOutcome` 封闭七值，顺序即冻结：`SUCCESS, EMPTY, DENIED, TIMEOUT, INVALID_ARGS, BACKEND_FAIL, DISABLED`
语义：SUCCESS=命中投影；EMPTY=无匹配（200 空集，空结果≠失败）；DENIED=4030；TIMEOUT=deadline 耗尽；
INVALID_ARGS=4001；BACKEND_FAIL=5000/5002 族；DISABLED=禁用显式回断。加值＝改契约，须评审。

## 5. 白名单与语料面（f5 锁）

- `MCP_TOOL_ALLOWLIST`＝{one_line_runtime_status, get_device_status}（2）
- `MCP_TOOL_FORBIDDEN_ON_MCP`＝{search_fault_manual, query_maintenance_ticket, query_spare_part, query_spare_stock, create_ticket_draft}（5）
- `RESOURCE_DOCUMENT_IDS`＝{DOC-CNC-COOLING-001, DOC-SERVO-TROUBLE-002, DOC-WORKORDER-SPEC-003}（3）
- `PROMPT_NAMES`＝{technical_engineer, device_customer_service}（2）；`TOOL_COUNT`＝1

## 6. 信任边界与装配（f6／f7 锁）

| 特征 | 落点（实测） | 冻结纪律 |
| --- | --- | --- |
| `requireTrustedIdentity()` | Provider L155 调用／L190 定义，白名单 L211 | 必须**先于** URI 白名单；必须 private |
| `needsProductionAssembly` | Main L92-94 局部变量 | device-tool ∥ native-tools ∥ resource 三闸或 |
| `assemblyTrigger()` | Assembly L123 private static | 返回实际触发开关名，作拒装消息前缀（k3 机器判读） |
| `selectFacadeDescriptors()` | Assembly L248 包级 static | 纯函数、不外泄，供同包测试直调 |

## 7. JSON 入口（f8 锁）

唯一入口 `McpJsonDefaults.getMapper()` 代码区落点 7 处，按文件分布冻结：
McpClientSessionFactory 1／McpLocalClient 1／McpLocalServer 1／McpToolTurnRouter 1／McpServerProductionAssembly 3。
协议报文五件（Facade／ResourceProvider／DialogToolBridge／TurnRouter／LocalServer）裸 `new ObjectMapper(` 零命中。
门面契约：只接受注入的 `McpJsonMapper`（字段 L94、使用 L75／L179），**自身不得调用** `McpJsonDefaults`——
否则绕过装配链自造入口，f8 直接红。
既存在册事实（不在本尺范围）：`OneLineRuntimeStatusTool:63` 及 tool 包 6 件持有自有 mapper，
注记自述仅用于 Map→JsonNode 与结果序列化，不经协议层。

## 8. 键位三层（f9 锁）

| 层 | 键位 | 语义 |
| --- | --- | --- |
| 宿主带外通道 | `d63.mcp.device-tool.bind-user-id`／`bind-tenant-id` | 身份唯一来源，禁模型 arguments 传入 |
| 容器配置层 | `app.mcp.*`（enabled／transport／client／device-tool／resource／native-tools） | yml 本体，`name: d63_SpringAI` |
| 环境变量层 | `D63_MCP_*`（如 `${D63_MCP_TRANSPORT:stdio}`、`D63_MCP_RESOURCE_MAX_CHARS`） | 外层占位符 |

注意：bind 键属**宿主带外通道**，容器侧 `app.mcp.device-tool.bind-*` 直传会触发拒装（退出码 4）。

## 9. 本轮未冻结（须下代或授权后处理）

1. 无 `spring-ai-starter-mcp-server` 依赖，MCP 由手写 `McpLocalServer`＋SDK `mcp-core` 0.18.3 承载（在册缺口，加依赖属变更）。
2. 资源面数据级过滤未落（语料 `tenant_id/dept_id/device_id` 实为 NULL，本代仅身份存在性门禁）→ 承 D261。
3. schema 原文脱敏、D61 三臂（断连／握手超时／服务不可用）、T6 运行时写面对账 → 承 D62 遗留 N1/N2/N4。