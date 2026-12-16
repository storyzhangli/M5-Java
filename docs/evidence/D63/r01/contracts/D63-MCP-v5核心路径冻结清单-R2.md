# D63 · MCP 核心路径 v5 冻结清单 R2（P2 规范级）

本件是 R1 版冻结清单（同目录 `D63-MCP-v5核心路径冻结清单.md`）的**修订版**，按用户对 D63 R2 的
两项裁决改写：**R1 备选＝效力层级保持 P2 规范级**、**R2 备选＝守卫 f1 放宽允许同包新增**。
R1 版原件不删除，作为该代基线留档。

口径：全部取值为 `D63_MCP_PA` 本轮实测（源码反射值或代码区命中），非历史快照、非 R1 版复制。
机械防护见 `src/test/java/com/zl/d63/mcp/McpV5FreezeGuardTest.java`（9 臂）。

## 0. 效力层级（R1 备选落地）

**本清单属 P2 规范级，不是 P1 硬门禁。**具体含义：

1. 取值变化**需要说明**——在本代交付汇报中写明改了什么、为什么改、影响面，并同步本件与守卫件断言。
2. **不升格为阻断式契约变更流程**：不因本清单触发"必须逐项授权才可动工"的 P1 门槛；
   项目 P1 硬门禁仍只覆盖 AGENTS.md §2／§6 所指的公共接口、数据库结构、封闭枚举、权限矩阵。
3. 守卫件（f1–f9）是**变更探测器**，不是**变更审批器**：红了表示"这里动了，需要一句话解释"，
   不表示"这里不许动"。为绿而放宽断言属违规，为真实契约演进同步更新断言属正常。

## 1. 成员类面（f1 锁 · R2 已放宽）

`com.zl.d63.mcp` 下 `*.java` 基线 **22 件**，按名字典序：
DeviceStatusMcpTool, EquipmentPromptProvider, FaultManualResourceProvider,
McpClientBridgeConfiguration, McpClientDiagnostics, McpClientSessionFactory,
McpConnectionHealthProbe, McpDialogBridgeHolder, McpDialogToolBridge, McpLocalClient,
McpLocalConfigurationValidator, McpLocalProperties, McpLocalServer, McpLocalServerMain,
McpLocalSpec, McpPrincipalBinding, McpPrincipalConsistency, McpStdioChannelGuard,
McpToolChangeWatcher, McpToolTurnRouter, NativeToolMcpFacade, OneLineRuntimeStatusTool

关联非 mcp 包核心件（不入成员面计数）：`config/McpServerProductionAssembly` 293L、
`tool/ToolDefinitionFactory` 200L、`tool/meta/ToolDescriptor` 153L、`tool/ToolOutcome` 18L、
`tool/ToolExecutionService` 1071L。

**f1 判据（R2 备选版）**：22 件必须**全部在册**；**删除或改名 → 红**；**新增 → 不红**（只报数）。
放宽理由：本代及后续在同包补件（如门面扩展、守卫支撑类）不应被"数量恰好等于 22"误伤，
而成员**身份**（在册与命名）才是真正需要锁的东西。实现在
`McpV5FreezeGuardTest`：`assertEquals(FROZEN_MCP_MEMBERS.size(), 22)` ＋ `removed.isEmpty()`
＋ `actual.containsAll(FROZEN_MCP_MEMBERS)` 三段式，取代原"集合全等"。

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
| MIN／MAX_MAX_CHARS | `1024`／`65536` | McpLocalSpec |
| DIGEST_LEN | `12` | McpLocalSpec |

## 3. 错误码族（f3 锁 · 取证口径已修正）

| 码 | 来源 | 纪律 |
| --- | --- | --- |
| `-32003` | `McpLocalSpec.RESOURCE_DENIED_CODE`（源码硬编码） | 资源身份门禁专用，唯一允许出现在代码区的业务码 |
| `-32002` | SDK `McpError.RESOURCE_NOT_FOUND` 静态工厂 | **禁止写死源码**，只允许注释登记 |
| `-32602` | SDK `INVALID_PARAMS` | 同上 |

**本代 f3 三轮才立住，教训入册**：f3 预期值最初取自**原文**正则，而 `GuardSourceScanner.codeHits`
剥注释后代码区只有 `-32003`。反查证明"**SDK 码值不硬编码**"才是真契约，遂把该事实本身升级为冻结项：
代码区 `-32xxx` 字面集合恒等于 `{-32003}`（实测 1 处）；`-32002/-32602` 注释命中 7 处、代码区 0 处。

## 4. 终态枚举与语义映射（f4 锁）

`ToolOutcome` 封闭七值，顺序即冻结：
`SUCCESS, EMPTY, DENIED, TIMEOUT, INVALID_ARGS, BACKEND_FAIL, DISABLED`

语义：SUCCESS=命中投影；EMPTY=无匹配（200 空集，空结果≠失败）；DENIED=4030；TIMEOUT=deadline 耗尽；
INVALID_ARGS=4001；BACKEND_FAIL=5000/5002 族；DISABLED=禁用显式回断。**加值＝改契约，须评审。**

## 5. 白名单与语料面（f5 锁）

- `MCP_TOOL_ALLOWLIST`＝{one_line_runtime_status, get_device_status}（2）
- `MCP_TOOL_FORBIDDEN_ON_MCP`＝{search_fault_manual, query_maintenance_ticket, query_spare_part, query_spare_stock, create_ticket_draft}（5）
- `RESOURCE_DOCUMENT_IDS`＝{DOC-CNC-COOLING-001, DOC-SERVO-TROUBLE-002, DOC-WORKORDER-SPEC-003}（3）
- `PROMPT_NAMES`＝{technical_engineer, device_customer_service}（2）；`TOOL_COUNT`＝1

## 6. 信任边界与装配（f6／f7 锁）

| 特征 | 落点（实测） | 纪律 |
| --- | --- | --- |
| `requireTrustedIdentity()` | `FaultManualResourceProvider` L155 调用／L190 private 定义／L199 抛 `-32003`／L211 URI `.equals` 白名单 | 必须**先于** URI 白名单；必须 private |
| `needsProductionAssembly` | `McpLocalServerMain` L92-94（**局部变量，非方法**） | device-tool ∥ native-tools ∥ resource 三闸或 |
| `assemblyTrigger()` | `McpServerProductionAssembly` L123 private static | 返回实际触发开关名，作拒装消息前缀（k3 机器判读） |
| `selectFacadeDescriptors()` | `McpServerProductionAssembly` L248 包级 static | 纯函数、不外泄，供同包测试直调 |
| 拒启／拒装退出码 | 0 正常／1 JVM 起不来／2 `enabled=false` 拒启／4 `AssemblyRefusal`／7 故障注入自杀 | 码值语义不得互换 |

## 7. JSON 入口（f8 锁 · 范围已按实测收窄）

唯一协议入口 `McpJsonDefaults.getMapper()` 代码区落点 **7 处**，按文件分布冻结：
McpClientSessionFactory 1／McpLocalClient 1／McpLocalServer 1／McpToolTurnRouter 1／McpServerProductionAssembly 3。

协议报文五件（Facade／ResourceProvider／DialogToolBridge／TurnRouter／LocalServer）裸 `new ObjectMapper(` 零命中。

**门面契约（本代实测纠正两次误判）**：`NativeToolMcpFacade` **只接受注入的 `McpJsonMapper`**
（字段 L94、使用 L75／L179），自身不得调用 `McpJsonDefaults`——门面自造入口即绕过装配链，f8 红。
既存在册事实（不在 f8 尺范围）：`OneLineRuntimeStatusTool:63` 及 tool 包 6 件持有自有 mapper，
其注记自述仅用于 Map→JsonNode 与结果序列化，不经协议层。

## 8. 键位三层（f9 锁）

| 层 | 键位 | 语义 |
| --- | --- | --- |
| 宿主带外通道 | `d63.mcp.device-tool.bind-user-id`／`bind-tenant-id` | 身份唯一来源，禁模型 arguments 传入 |
| 容器配置层 | `app.mcp.*`（enabled／transport／client／device-tool／resource／native-tools） | yml 本体，`name: d63_SpringAI` |
| 环境变量层 | `D63_MCP_*`（`${D63_MCP_TRANSPORT:stdio}`、`D63_MCP_RESOURCE_MAX_CHARS`） | 外层占位符 |

注意两条本代实测死路：容器侧 `app.mcp.device-tool.bind-*` 直传 → 退出码 4 拒装；
测试子进程 `McpTestServerMain` 的使能键是 **`d63.mcp.enabled`**（`fromSystemProperties()` 前缀），
其 stderr 文案 `app.mcp.enabled=false` 只是提示语，照文案传键会得退出码 2 拒启。

## 9. 本代已实施的受控变更（对应 §0 的"须说明"）

| 项 | 变更 | 依据与影响 |
| --- | --- | --- |
| R6 | `logging/CachedBodyAccessLogFilter` L67 改两参构造 `new ContentCachingRequestWrapper(request, 1024*1024)` | 本代唯一 `forRemoval` 命中项；实测 forRemoval 归零。正文最终由 `maxPayloadLength=2048` 截断，1MB 远大于截断点 → 可观测输出零变化 |
| R3 | 迁入的 21 件测试源代际指称统一（小写 `d62`→`d63` 全换、大写按白名单换、正文 `D62`→`D63`） | `@Test` 合计仍 149 不变，CR=0；语义必需的 `reapStrayD62Children`→`reapStrayD63Children` 已随之改，否则本代会按旧字面误杀前代子进程 |
| R4-A | 自 D61 迁入三臂 3 件／20 `@Test`（断连／握手超时／服务不可用） | 补齐 D62 遗留验收面；`McpClientTimeoutTest` 握手定标由 4000ms 上移至 8000ms（详见 §10） |
| R2 | f1 判据放宽（见 §1） | 允许同包新增件 |

## 10. 超时定标重校（R4-A 期间新增，属测试侧非契约侧）

`McpClientTimeoutTest.slowChild()` 原 request=4000ms／slowms=9000ms。本代本机独立冒烟实测
子进程冷启动握手 **3631／3684／4160／5250ms（均值 4181ms）**，已越过 4000ms 窗——源代注记本身
已把该窗登记为"S150 贴边缺陷"。按**原公式整体上移**：request=8000ms、slowms=25000ms、
elapsed 双边界 `[request-500, 2×request)`＝`[7500,16000)`ms；桥接侧
`props(true,true,8000,20000,false,true)` 同步，避免"桥接 4s／客户端 8s"自相矛盾。

三不变式（request＞握手上界、slowms＞elapsed 上界、elapsed∈[request-500,2×request)）原样保留，
判别力不降：若客户端超时键失效仍会挂满 25s 而越界报红。**未放宽任何断言语义。**

## 11. 本轮未冻结／在册缺口（下代或授权后处理）

1. 无 `spring-ai-starter-mcp-server` 依赖，MCP 由手写 `McpLocalServer` ＋ SDK `mcp-core` 0.18.3 承载。
2. 资源面数据级过滤未落（语料 `tenant_id/dept_id/device_id` 实为 NULL，本代仅身份存在性门禁）→ 承 D261。
3. schema 原文脱敏（承 D62 N1）；T6 `create_ticket_draft` 运行时写面对账（承 N4，R4-B 进行中）。
4. MCP 面 10 处 SDK 普通弃用（`CallToolResult(String,Boolean)` 等 7 处、`SyncToolSpecification(Tool,BiFunction)` 3 处）
   **本代未改**：`javap -c` 证 `CallToolResult(String,Boolean)` 等价于 `new CallToolResult(List.of(new TextContent(text)), isError, null)`，
   而 `(List,Boolean)` 与 `(List,Boolean,Map)` 两个构造**同样被标 Deprecated**（仅 4 参未标）；
   `SyncToolSpecification.Builder` 只有 `tool()` ＋ `callHandler(BiFunction<McpSyncServerExchange,CallToolRequest,Object>)`、
   无 `call(Map)` 形态 → 迁移必须连带改 handler 入参并核 SDK 分发语义，属**实现重构**而非等价替换，与本代"验收不改功能"定位冲突。
5. `ConversationMemory:122` 的 `DefaultedRedisConnection.scan(ScanOptions)` 属 Redis 面，未纳入本代。
