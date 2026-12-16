# D63 · MCP v5 架构说明与部署使用指南（阶段验收代）

适用：`D63\D63_MCP_PA`（JDK 21／Spring Boot 3.5.16／Spring AI 1.1.8／MCP SDK `mcp-core` 0.18.3，
无 starter）。取值均为本轮实测，冻结基线见 `docs\evidence\D63\r01\contracts\D63-MCP-v5核心路径冻结清单.md`。

## 1. 分层架构与职责边界

```mermaid
graph TD
  subgraph L0["宿主层 Host"]
    H["MCP Client / 宿主进程"]
  end
  subgraph L1["进程与装配层 Bootstrap"]
    M["McpLocalServerMain"]
    A["McpServerProductionAssembly"]
    G["McpStdioChannelGuard"]
  end
  subgraph L2["协议层 Protocol"]
    S["McpLocalServer"]
    R["McpToolTurnRouter"]
    P["FaultManualResourceProvider"]
    Q["EquipmentPromptProvider"]
  end
  subgraph L3["治理层 Governance"]
    F["NativeToolMcpFacade"]
    D["McpDialogToolBridge"]
    T["ToolExecutionService"]
    C["McpPrincipalBinding 与 McpPrincipalConsistency"]
  end
  subgraph L4["业务与数据层 Backend"]
    B["device / knowledge / ticket / spare 服务"]
    DB[("MySQL · Redis · pgvector")]
  end
  subgraph L5["下游 MCP 客户端"]
    LC["McpLocalClient 与 McpClientSessionFactory"]
  end
  H -->|"stdio JSON-RPC 帧"| M
  M -->|"needsProductionAssembly 三闸或"| A
  A -->|"注入 McpJsonDefaults.getMapper 与绑定身份"| S
  M -->|"stdout 仅协议帧"| G
  S --> R
  S --> P
  S --> Q
  R -->|"allowlist 命中"| F
  R -->|"forbidden 挡在 SDK 注册表"| D
  F -->|"唯一委派，禁自写逻辑"| T
  D --> T
  P -->|"身份门禁先于 URI 白名单"| C
  T --> B
  B --> DB
  LC -.->|"仅 server 侧 enabled 时"| S
```

| 层 | 职责 | 明确不做 |
| --- | --- | --- |
| L1 | 判代际开关、装最小容器（NONE 型 Web 零端口）、注入宿主带外身份 | 不解析业务参数、不写工具逻辑 |
| L2 | JSON-RPC 出入包、tools／resources／prompts 分面 | 不直连数据库、不自造第二套 mapper |
| L3 | 权限判定、身份一致性、审计与终态语义 | 不接受模型传入的身份字段 |
| L4 | 真实业务与数据读写 | 不感知 MCP 协议细节 |

六类验收在图中的挂点：连接＝L1→L2 建链与 L5 客户端矩阵；发现＝`tools/list`（S／R）；调用＝F→T→B 双链对照；
断连＝L1 拒装与 L5 超时；越权＝C 与 P 的门禁路径；原生回归＝R／T 与装配守卫。

## 2. 一次 `tools/call` 的执行流程

1. 宿主按 stdio 拉起 `McpLocalServerMain`，带外传 `-Dd63.mcp.device-tool.bind-user-id/-tenant-id`。
2. Main 读 `McpLocalProperties`（前缀 `d63.mcp.`），`enabled=false` 即退出码 2 拒启。
3. `needsProductionAssembly`（device-tool ∥ native-tools ∥ resource）为真时调 `assemble(props)`；
   缺绑定身份即抛 `AssemblyRefusal`（退出码 4），拒装消息以**实际触发开关名**起始（机器判读契约）。
4. `McpLocalServer` 注册工具面：allowlist 两支（`one_line_runtime_status`／`get_device_status`），
   其余五支由 `MCP_TOOL_FORBIDDEN_ON_MCP` 在 SDK 注册表挡下（`-32602`）。
5. 请求进 `McpToolTurnRouter`：校验参数（`-32602`／`INVALID_ARGS`）→ 分流门面或桥。
6. `NativeToolMcpFacade` 用**注入的** `McpJsonMapper` 序列化入参，委派 `ToolExecutionService`
   走与原生 Tool Calling **同一条**治理链（权限、审计、终态、脱敏）。
7. 终态落 `ToolOutcome` 七值之一；EMPTY 是成功空集，不得当失败处理。
8. 全过程诊断只写 stderr（`[d63-mcp]` 前缀），stdout 保持协议纯净。

## 3. 信任边界（v5 的核心）

| 边界 | 规则 | 机械防护 |
| --- | --- | --- |
| 身份来源 | 只能宿主带外注入，禁模型 arguments 传身份 | 装配缺身份即拒装；越权件验零触达 |
| 一致性 | 绑定与请求主体须同源，摘要比对（DIGEST_LEN 12） | `McpPrincipalConsistencyGateTest` 6 臂 |
| 资源面 | `requireTrustedIdentity()` 先于 URI 白名单，拒绝码 `-32003` | 守卫 f6 锁行序与 private |
| 传输面 | stdout 只走协议帧，日志钉 stderr | `McpStdioChannelGuard` |
| JSON 入口 | `McpJsonDefaults.getMapper()` 唯一，7 处固定落点 | 守卫 f8 锁分布与门面禁自调 |

## 4. 部署与连接使用说明

### 4.1 前置清单

1. JDK 21：`D:\SoftwareInstall\JDK\JDK21`；Maven 3.9.16 离线仓 `D:\SoftwareInstall\Apache\repository`。
2. 真链测试需 MySQL 与 Redis 在听，且环境变量在册：`MYSQL_PASSWORD`、`PG_VECTOR_PASSWORD`
   （本轮实测另有 `AI_API_KEY`、`DASHSCOPE_API_KEY` 在册；`BAILIAN_API_KEY`、`PGVECTOR_PASSWORD` 未设，
   非本模块必需）。密钥只经环境变量注入，禁写入代码与日志。
3. Maven 输出语言钉 en-US，便于按英文汇总行判读：`$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'`。
4. 工作目录须双设到模块根（否则 `moduleSrcRoot()` 兜底生效，路径尺易错）：

```powershell
# PowerShell
$mod='E:\AI\project\AI-Learning-one\M5-Java\D63\D63_MCP_PA'
Set-Location $mod
[IO.Directory]::SetCurrentDirectory($mod)
```

### 4.2 键位三层

| 层 | 写法 | 例 |
| --- | --- | --- |
| 宿主带外 | `-Dd63.mcp.<键>` | `-Dd63.mcp.device-tool.bind-user-id=<真实存在的身份行>` |
| 容器配置 | `app.mcp.<段>.<键>`（yml） | `app.mcp.native-tools.enabled` |
| 环境变量 | `D63_MCP_*`（yml 外层占位符） | `D63_MCP_TRANSPORT`、`D63_MCP_RESOURCE_MAX_CHARS` |

坑（D62 实测踩中，D63 同构）：bind 键属**宿主带外通道**，若改用容器侧
`app.mcp.device-tool.bind-*` 直传，装配判定读不到，子进程以退出码 4 拒装。

### 4.3 起停方式

1. 由宿主拉起（标准用法）：命令 `java -cp <classes+deps> com.zl.d63.mcp.McpLocalServerMain`，
   stdio 即协议信道；停止由宿主关闭流触发，`server closed gracefully` 落 stderr。
2. 测试内自起：`NativeToolsProductionChainTest` 与 `NativeToolsRealProcessTest` 用
   `McpTestServerMain` 起真子进程，`reapStrayD63Children` 按命令行字面回收本轮子进程
   （迁入时该字面必须随代替换，否则会误杀前代进程）。

### 4.4 退出码排障表

| 码 | 含义 | 首查 |
| --- | --- | --- |
| 0 | 正常退出 | — |
| 1 | JVM 层启动失败（classpath／主类缺失） | 是否从模块根运行、依赖是否离线齐 |
| 2 | `enabled=false` 拒启（设计如此） | 宿主是否显式开启 `d63.mcp.enabled` |
| 4 | `AssemblyRefusal` 缺宿主带外身份 | bind 键写成了 `app.mcp.*` 还是 `d63.mcp.*` |
| 7 | 故障注入自杀（测试专用） | 是否误设 `d63.test.die-after-ms` 等注入键 |

## 5. 验证操作

```powershell
# 全量六类验收（含真链 gate）
mvn -o test '-Dd63.r2.process=true'
# 仅跨代真链
mvn -o test "-Dtest=NativeToolsProductionChainTest" '-Dd63.r2.process=true' '-DfailIfNoSpecifiedTests=false'
# 仅冻结守卫
mvn -o test "-Dtest=McpV5FreezeGuardTest" '-DfailIfNoSpecifiedTests=false'
```

预期终态：`Tests run: 183, Failures: 0, Errors: 0, Skipped: 0` ＋ BUILD SUCCESS。
只跑默认（不带 gate）时为 `174／0／0／6 skip`，6 个 SKIP 全部来自 `d63.r2.process` 未开，属设计态而非失败。

## 6. 注意事项与风险

1. **本代未新增功能**：交付价值在冻结与可复核。想改核心路径任一项，先动冻结清单再动代码。
2. 真进程臂负载敏感（Bridge 9.05s、RealProcess 13.08s、真链 65.06s），并发跑其他重任务易出现
   `TimeoutException`；出现红先分"逻辑回归 vs 定标不足"，不得直接改断言求绿。
3. 资源面本代只落**身份存在性**门禁，未做数据级过滤：语料 `tenant_id/dept_id/device_id` 实为 NULL
   （D62 实测），若贸然加 `matchesDocument` 会把三支合法语料全判越权（D261 在册）。
4. 日志中子进程 stderr 中文可能出现 GBK／UTF-8 转码乱码，ASCII 判定串不受影响；需肉眼可见时自行 dump。
5. 无 MCP starter 依赖，server 面由 `McpLocalServer` 手写承载；补 starter 属依赖变更，需授权。