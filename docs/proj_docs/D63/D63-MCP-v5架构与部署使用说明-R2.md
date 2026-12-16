# D63 R2 · MCP v5 架构与部署使用说明（补修段修订）

本件修订 R1 交付件 `D63-MCP-v5架构与部署使用说明.md`（原件留档）。修订动因有四处：
R1 件 §6 记 D262 弃用 API"本代不改"已被 R6 否证；本代新实测出**两层超时窗的耦合关系**、
`McpTestServerMain` 的**误导性拒启文案**、以及 T6 写面的 **H28 容器前提耦合**，
三项都会直接导致部署或排障走弯路，必须入册。

## 1. 核心路径与超时归属（本代新增关键认知）

```mermaid
graph TD
  "Model or HTTP caller" --> "ToolTurnRouter"
  "ToolTurnRouter" --> "NativeToolMcpFacade"
  "NativeToolMcpFacade" --> "ToolExecutionService"
  "ToolExecutionService" --> "TicketDraftStore write surface"
  "ToolExecutionService" --> "ChatHistoryService projection read"
  "McpLocalServerMain" --> "McpServerProductionAssembly"
  "McpServerProductionAssembly" --> "McpLocalServer"
  "McpLocalServer" --> "FaultManualResourceProvider"
  "McpLocalServer" --> "NativeToolMcpFacade"
  "FaultManualResourceProvider" --> "requireTrustedIdentity gate"
  "requireTrustedIdentity gate" --> "URI allowlist"
  "McpLocalClient" --> "Stdio child process"
  "Stdio child process" --> "McpLocalServer"
```

**两层超时窗（实测数值）**：

| 层 | 位置 | 值 | 可否调 | 超时表现 |
| --- | --- | --- | --- | --- |
| 服务端逐工具 deadline | `ToolExecutionService` L338 解析，缺省回落 catalog | **5000ms** | **禁改（H18）** | 返回 `isError=true` ＋ `{"error":"TIMEOUT","code":"5002","message":"工具执行超时"}`，**不抛** |
| 客户端 requestTimeout | `McpLocalClient.CLIENT_TIMEOUT`／`newSession` 第 3 参 | 生产默认 **12s**；`McpLocalSpec:55` server 侧默认 20000ms | 可调 | 抛 `RuntimeException`（与握手共用同一窗，D223 实证） |
| 桥接结果映射 | `McpDialogToolBridge` | 随注入 props | — | 服务端超时→`ToolOutcome.TIMEOUT`；客户端抛异常→`BACKEND_FAIL` |

由此得出两条**部署与排障纪律**：

1. `client.request-timeout-ms` 必须落在 `[1000, server.request-timeout-ms)`，
   且 `initialization-timeout-ms ∈ [1000, client.request-timeout-ms]`
   （`McpLocalProperties:394-402` 的校验尺 1／尺 2，越界直接 `IllegalStateException`）。
2. **子进程冷启动握手实测 3.6~5.3s**，因此任何 `requestTimeout < 5s` 的配置都会让
   首个请求死于**握手**而非业务超时，表现为 `Client failed to initialize by explicit API call`。
   这不是服务故障——排查该消息时应先看握手耗时，再看配置窗。

## 2. 三层键位与两条拒启死路

| 层 | 键 | 说明 |
| --- | --- | --- |
| 宿主带外通道 | `d63.mcp.device-tool.bind-user-id`／`-tenant-id` | 身份唯一来源；**禁止**由模型 arguments 传入 |
| 容器配置层 | `app.mcp.*` | yml 本体，`name: d63_SpringAI` |
| 环境变量层 | `D63_MCP_TRANSPORT`（默认 stdio）、`D63_MCP_RESOURCE_MAX_CHARS` | 占位符 |

**死路 A（本代再次实测）**：给测试子进程传 `app.mcp.enabled=true` 无效——
`McpTestServerMain` 经 `McpLocalProperties.fromSystemProperties()` 取值，真实键是
**`d63.mcp.enabled`**；其 stderr 文案 `refusing to start: app.mcp.enabled=false` 属误导性描述。
照文案配键会得**退出码 2**（拒启）而看不到任何栈。

**死路 B（承 R1）**：容器侧 `app.mcp.device-tool.bind-*` 直传 → **退出码 4**（`AssemblyRefusal` 拒装）。

退出码族（语义固定，不得互换）：`0` 正常／`1` JVM 起不来／`2` `enabled=false` 拒启／
`4` 装配拒绝／`7` 故障注入自杀（`d63.test.die-after-ms`）。

## 3. 测试子进程注入键（部署联调常用）

`McpTestServerMain` 支持键全集（注意 `slowms` 等经 `longProp()` 包装读取，
用 `getProperty("字面")` 检索会漏）：

| 键 | 作用 |
| --- | --- |
| `d63.mcp.enabled` | 使能总闸，false → 退出码 2 |
| `d63.mcp.device-tool.enabled` | 设备工具装配（三闸之一） |
| `d63.test.bind` | `user`／`admin`／`none` 子进程侧身份绑定 |
| `d63.test.slowms` | 投影读前 sleep，超时臂慢响应源（无上限截断） |
| `d63.test.change-delay-ms`／`extra-tool` | tools/list 变更臂 |
| `d63.test.hang-ms`／`die-after-ms` | 挂起与自杀臂（后者 exit 7） |
| `d63.test.bad-frames` | 畸形帧臂 |

真链总 gate：`-Dd63.r2.process=true`（不开则 6 臂 skip，非失败）。

## 4. 独立冒烟手法（无 mvn 也能验握手）

本代用它定标超时窗，可直接复用：

```powershell
# 1) 导出含 test scope 的 classpath
mvn -o dependency:build-classpath '-Dmdep.outputFile=…\d63-cp-test.txt' '-Dmdep.includeScope=test'
# 2) argfile：每行一参；路径不加引号（引号内 \ 会被转义，导致 ClassNotFoundException）
#    -Dd63.mcp.enabled=true / -Dd63.mcp.device-tool.enabled=true / -Dd63.test.bind=user / -cp / <cp>
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' "@$argf" com.zl.d63.mcp.McpTestServerMain
# 3) stdin 写一行 initialize 帧，读 stdout 首行计时
```

探针脚本存档：`temp_docs\D63\d63-probe-argfile.txt`。

## 5. T6 写面部署与运维说明

- 表 `one_ticket_draft`：**14 列**，双唯一键 `uk_draft_key`／`uk_draft_id`，
  `draft_status` 默认 `PENDING_APPROVAL`，`created_at/updated_at` 为 `datetime(3)` 且
  `updated_at` 带 `on update CURRENT_TIMESTAMP(3)`。终态枚举 `PENDING_APPROVAL→APPROVED/REJECTED`
  终态不可逆；"过期"是**读时派生**（H34，不入库）。
- **`create_ticket_draft` 属 MCP 面禁入集**（f5 锁），写面只能经原生工具路径进入；
  经 MCP `tools/list` 试图调用会在 SDK 注册表即被挡（`-32602`）。
- 运维提示：若在**非 Spring 环境**（批处理、独立工具、裸 `SqlSessionFactory`）复用
  `MybatisTicketDraftStore`，同键重入会得到 `PersistenceException`（cause
  `SQLIntegrityConstraintViolationException … uk_draft_key`）而**不是**幂等命中——
  因为 `catch (DuplicateKeyException)` 依赖 mybatis-spring 的异常翻译器。
  失败方向为报错、不静默放行，属安全侧，但接入方需自行兜该异常（改进项 D264）。

## 6. 弃用 API 现状（纠 R1 §6 口径）

R1 记"D262 本代不改"——**本代已按用户 R6 备选修毕**：
`CachedBodyAccessLogFilter:67` 改两参 `ContentCachingRequestWrapper(request, 1MB)`，
`forRemoval` 命中 1→**0**。这是本代唯一的 main 改动，跨代回归 D62 174／0 证明未破前代。

其余 10 处属 SDK **普通**弃用（非 forRemoval），本代**保留未动**：
`CallToolResult(String,Boolean)` 7 处、`SyncToolSpecification(Tool,BiFunction)` 3 处。
原因：`javap -c` 证 `(List,Boolean)` 与 `(List,Boolean,Map)` 同样被标 Deprecated（仅 4 参未标），
且 `SyncToolSpecification.Builder` 只有 `tool()` ＋ `callHandler(BiFunction<…CallToolRequest,…>)`、
**无 `call(Map)` 形态** → 迁移必然连带改 handler 入参并核 SDK 分发语义，属实现重构。
另有 `ConversationMemory:122` 属 Redis 面，未纳入本代。

## 7. 验证入口速查

```powershell
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java\D63\D63_MCP_PA'
[IO.Directory]::SetCurrentDirectory((Get-Location).Path)
$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'
mvn -o test '-Dd63.r2.process=true'                 # 终态全量（本代 203／4F／0E／0S）
mvn -o test "-Dtest=McpV5FreezeGuardTest"           # 冻结守卫 9 臂
mvn -o test "-Dtest=McpClientDisconnectTest,McpClientUnavailabilityTest"   # 断连与服务不可用
```

R1 的架构图、部署参数、连接说明各节内容未失效，本文不再重复；如需完整骨架见
`D63-MCP-v5架构与部署使用说明.md`，两件套用时的**差异以本件为准**。

## 8. 本件 Mermaid 自查

`graph TD` 单一图型；节点文本全部英文半角双引号；无 HTML 标签；
实测连线 13 条、去重节点 14 个（脚本统计，非估数），无悬空节点与未闭合括号。
