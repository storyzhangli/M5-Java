# D62 原生工具与 MCP 工具对照实践指南

定位：给"要改这套代码／要演示这条链"的人用的操作件。判据一律指向真实文件与真实命令，不重复 `D62-项目迭代全量与对照证据.md` 的台账内容。

## 1. 一句话架构

原生链是**唯一执行体**，MCP 面是**同一执行体的第二个视图**。

```
模型(Spring AI) ──ToolCallback──┐
                                ├─→ ToolExecutionService.execute(name, rawJson, ctx, traceId, prior)
MCP client ──stdio──→ NativeToolMcpFacade.handle(Map) ─┘        │
                                    （名字/schema/入参类型全部取自 ToolDescriptor）  ├─ ToolInputValidator（唯一校验点）
                                                                        ├─ 权限判定（H3 fail-closed，唯一决策边界）
                                                                        └─ ToolOutcome 七值 → isError 一位 + 载荷 error/code
```

门面里**没有任何工单／知识／库存业务代码**——这是"避免再写一套"的物理形态，由守卫 `a7/a8` 机检。

## 2. 核心实现要点（读代码的顺序）

1. `NativeToolMcpFacade#handle` —— 三道前置闸顺序即语义：序列化失败（4001）→ 主绑定自洽（跨绑定拒绝，**此时尚未触达治理面**）→ 委派。顺序颠倒会让"拒绝时业务查询未执行"不成立。
2. `NativeToolMcpFacade#isErrorFor` —— 七值 `switch` **无 default**：新增 `ToolOutcome` 枚举值会让本方法编译失败，逼显式决策。
3. `NativeToolMcpFacade#resolveDescription` —— 文件优先、缺失回落 `descriptor.description()`、两源皆空才抛（否则 T6 在构造期即炸，见 D259）。
4. `McpLocalServer#start(七参)` —— 装配唯一收口点：`specs` 集合 → 白名单过滤 → **重复名拒启** → `builder.tools(specs)`。六参重载是纯委托，既有调用方零改动。
5. `McpLocalProperties.NativeTools` —— 三键只定义语义与值域，**不持有工具名单**；名单唯一来源是 `ToolDescriptor`（`a7` 锁此纪律）。

## 3. 执行流程（可演示，当日交付物 ②）

### 3.1 演示 A：关闭态恒等（默认，无需任何环境变量）

```powershell
# Shell: PowerShell 7 ／ 工作目录必须是模块根
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java\D62\D62_MCP_NATIVE'
[IO.Directory]::SetCurrentDirectory('E:\AI\project\AI-Learning-one\M5-Java\D62\D62_MCP_NATIVE')
$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o test '-Dtest=NativeToolsRegistrationTest,NativeToolsRealProcessTest' '-DfailIfNoSpecifiedTests=false'
```

期望与实测一致：`8 run / 0 fail`，其中 `r1/p2` 证明关闭态 `tools/list` 恒为 1 支。

### 3.2 演示 B：开启态七支可见＋跨进程调用回断

```powershell
# L1（进程内，看注册表）：r3 断言 7 支
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o test '-Dtest=NativeToolsRegistrationTest#enabledRegistersAllSixNativeTools'
# L2（真子进程，看协议帧）：p1 起 stdio 子进程 → initialize → tools/list → callTool → closeGracefully
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o test '-Dtest=NativeToolsRealProcessTest'
```

子进程侧的实际装配链（`McpTestServerMain`）：
`-Dd62.mcp.native-tools.enabled=true` → `McpLocalProperties.fromSystemProperties()` 读到开启 → 遍历 `ToolDescriptor.all()` 造六支门面 → `McpLocalServer.start(props, null, null, null, null, null, natives)` → 客户端 `tools/list` 得 7 支。

### 3.3 演示 C：白名单与拒启（治理面纪律）

```powershell
# 只放行一支：L2 p3 断言注册面 2 支且 callTool 回结构化错误
'-Dd62.mcp.native-tools.enabled=true' '-Dd62.mcp.native-tools.allowlist=query_spare_stock'
# 拼错名 → 启动期拒（不静默）：props.validate() 抛 IllegalStateException 且消息含该错名
# 重叠 → 拒启：device-tool.enabled=true 且门面含 T1，消息含"重复注册"与 get_device_status
```

## 4. 配置（新增三键，全部默认关闭）

| 键 | env | 默认 | 语义 |
|---|---|---|---|
| `app.mcp.native-tools.enabled` | `MCP_NATIVE_TOOLS_ENABLED` | `false` | 总闸。关闭＝注册面与 D61 恒等 |
| `app.mcp.native-tools.expose-disabled` | `MCP_NATIVE_TOOLS_EXPOSE_DISABLED` | `false` | 三态开关已关的工具是否进 `tools/list`。**当前键已读取但过滤未落地＝D260** |
| `app.mcp.native-tools.allowlist` | `MCP_NATIVE_TOOLS_ALLOWLIST` | 空 | 逗号分隔在册名；空＝按总闸全放行；非空精确匹配，拼错名拒启 |

键位一致性纪律：`application.yml` 外层 env 名与 `fromSystemProperties()` 的 env 名**必须逐字相同**——不一致就会出现"Spring 侧开了、子进程侧没开"（F-6 即此坑的实装修复）。

## 5. 验证方法（怎么证明没写第二套）

| 尺 | 位置 | 判据 |
|---|---|---|
| G-17 名源唯一 | `NativeToolsAssemblyGuardTest#noToolNameLiteralsInMcpLayer` | 门面与装配位代码区六支工具名 **0 命中**，且阳性对照确认确实引用 `ToolDescriptor` |
| G-16 无重复实现 | 同上 `#mcpLayerReimplementsNothing` | mcp 侧代码区禁现 `*Tool` 业务执行体／`VectorStore`／`JdbcTemplate`／`Files.`／`Path.of` 等 |
| G-19 委托恒等 | 同上 `#sixArgOverloadIsPureDelegation` | 六参体只 `return start(..., java.util.List.of())`，且门面入表必在 `if (…isEnabled())` 内 |
| 三源名单互证 | 同上 `#documentIdListsAgreeAcrossSources` | `McpLocalSpec`＝T2＝T4 三支 documentId 相等（前代 javadoc 声称有、实测无，本代补装） |
| 行为恒等 | `NativeToolsRegistrationTest#r1/r2`、`RealProcessTest#p2` | 关闭态注册面元素集与旧签名／旧代际完全相同 |

跑守卫注意：`GuardSourceScanner` 会**剥块注释与字符串**再扫。历史上三次假阳都因未剥（javadoc 反面举例、record 全限定名、`net**two**rknt` 型子串）。新增禁词尺时务必带阳性对照，否则"读空恒零"会给出假绿。

## 6. 注意事项与风险

1. **别在门面里加业务分支**。要新工具：加 `ToolDescriptor` 条目＋schema 文件，门面集合自动覆盖；在 mcp 包写 `if (toolName.equals(...))` 即破 G-17。
2. **`expose-disabled` 目前不等于"已生效"**。开启态会注册三态已关的工具，调用回 `DISABLED`（不是 `DENIED`）——区分二者只能靠载荷 `error`/`code`（`isError` 两位相同，见 D256 口径）。
3. **device-tool 与门面集合不可同时开**（都覆盖 `get_device_status`），当前是**装配期硬拒**。若要并存，必须先决定"谁代表 T1"，不要在 SDK 层赌覆盖顺序。
4. **跨进程身份**：子进程内 `bind=none` 时 `binding=null`，门面仍把请求交治理面，由 H3 判 `DENIED`——这是"缺可信身份不放行"的正解，**不要**改成门面自判或直接放行。
5. **真进程臂的成本**：`p1/p3` 各起停一个 JVM（实测本件 15.13 s）。CI 里若与 `McpBridgeFailClosedTest` 同跑，务必保留 `reapStrayD62Children`，否则 SDK 惰性补连可能留下孤儿子进程。
6. **D61 恒等是行为级主张**，只能由 `r1/r2/p2` 三臂支撑；新增键默认值一旦改动，这三臂即失效——改默认值需同步改判据并重新登记。