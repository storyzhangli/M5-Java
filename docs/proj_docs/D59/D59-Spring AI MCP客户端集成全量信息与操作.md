# D59 · Spring AI MCP Client 集成：全量信息与操作

> 人设：12 年 Java 架构师 + 6 年 AI 工程落地。先结论，后依据；数字带口径；命令 PowerShell 7。
> 版本基线：JDK 21.0.7 ／ Spring Boot 3.5.16 ／ Spring AI 1.1.8 ／ MCP Java SDK 0.18.3（`io.modelcontextprotocol.sdk:mcp`）。

## 一、一句话结论

**不引 starter、纯 SDK 自研客户端**，主应用以 `McpSyncClient` 经 stdio 拉起并连接**自己派生的子进程服务端**（两个 OS 进程），只读设备工具经 `McpDialogToolBridge` 回环接进对话路径——工具名与执行权仍由 `ToolExecutionService.invokers` 单源把关，全代 96 测试用例、守卫 G-0..G-12 全 PASS，默认关闭态与 D58 终态逐值恒等。

## 二、坐标与构件证据

| 项 | 值 | 证据 |
|---|---|---|
| 模块 | `D59\D59_MCP_CI`（包根 `com.zl.d59`） | — |
| SDK 构件 | `io.modelcontextprotocol.sdk:mcp:0.18.3` | 本地仓库 javap（logs\javap-client.md） |
| starter 面 | **零引入**（A-74 改判，DEF-AE） | pom 零 diff；G-4 键面 0 命中 |
| yml | 30 825 B／477 LF（现算） | state §四 |
| 客户端主件 5 枚 | SessionFactory 5 952 B／Bridge 13 453 B／Diagnostics 4 735 B／Watcher 3 313 B／BridgeConfiguration 1 866 B（字节现算） | §11.1 |

《MCP Java SDK | MCP Java SDK 客户端参考》：https://modelcontextprotocol.io/sdk/java/mcp-client
《Spring AI MCP 参考 | Spring AI MCP Reference》：https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html

## 三、装配拓扑（graph TD）

```mermaid
graph TD
    A["主应用 D59SpringAiApplication"] --> B["McpClientBridgeConfiguration 条件装配"]
    B -->|"dialog-bridge-enabled=true 且 device-tool.enabled=true"| C["McpDialogToolBridge"]
    C --> D["McpClientSessionFactory"]
    D --> E["StdioClientTransport spawn 子进程"]
    E -->|"stdio 管道 帧 JSON-RPC"| F["子进程 McpLocalServer d59-local-server"]
    A --> G["ToolExecutionService invokers 单源六枚"]
    C -->|"tools/call 回环"| D
    G -->|"get_device_status 执行权不转移"| F
    H["McpToolChangeWatcher consumer 默认 false 不装"] -.-> D
    I["McpClientDiagnostics waitForReadiness"] -.-> E
```

要点：**执行权不下放**——桥把一次对话工具调用翻成 `tools/call`，子进程服务端仍回到同一 `invokers` 白名单查表执行；MCP 面只是"传输形态"，不是"第二执行通道"（H84 冻结令）。

## 四、键位规格（5 键 · 三处互证）

| yml 键（app.mcp.client.） | env（长/短双形态） | 默认 | 值域尺（validate 拒启） |
|---|---|---|---|
| request-timeout-ms | D59_MCP_CLIENT_REQUEST_TIMEOUT_MS ／ D59_MCP_CLIENT_TIMEOUT_MS | 12000 | [1000, server.request-timeout-ms=20000)，KP120 client<server |
| initialization-timeout-ms | D59_MCP_CLIENT_INIT_TIMEOUT_MS | 12000 | [1000, request-timeout-ms] |
| spawn-wait-ms | D59_MCP_CLIENT_SPAWN_WAIT_MS | 5000 | [500, 30000] |
| tools-list-changed-enabled | D59_MCP_CLIENT_TOOLS_CHANGED_ENABLED | false | true 才注册 consumer |
| dialog-bridge-enabled | D59_MCP_CLIENT_BRIDGE_ENABLED | false | true 须 device-tool.enabled=true 同开，否则假通拒启（§9.3-3） |

**键面勘误（S156）**：device-tool 实际键为 `app.mcp.device-tool.enabled`（无 `server` 段）。boot 冒烟首传 `app.mcp.server.device-tool.enabled` 落空，**反而构成真实 Spring 面的假通负向实锤**——`IllegalStateException` 逐字见 logs\boot-dual-arm-r01.txt。

## 五、逐跳调用时序

图源与逐跳说明单列 `docs\evidence\D59\r01\sequence\client-call-sequence.md`；文档内嵌 `sequence/client-call-sequence.md` 同款。核心链（帧级证据 t1/t3/t5）：

1. 主进程 `ProcessBuilder` spawn 子进程（argv=javaExe+classpath+`-Dfile.encoding=UTF-8`+主类）→ pid 对账入 census。
2. `initialize` 握手：client 侧受 requestTimeout 约束（**D223 实测**，非仅 init 超时）→ `InitializeResult{protocolVersion=2024-11-05, serverInfo=d59-local-server, capabilities{logging,tools.listChanged}}`。
3. `notifications/initialized` → `tools/list` 集合断言（禁断序，D203）。
4. `tools/call get_device_status` → 七值 `ToolOutcome` 透传（DENIED 原样，禁洗）。
5. 断连三硬证（KP122）：`closeGracefully()` 布尔 → `awaitForExit()` → errorSink。

## 六、执行流程（可复现）

```powershell
# 全量测试（离线，UTF-8）
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8'
& "D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd" -o -B -f "E:\AI\project\AI-Learning-one\M5-Java\D59\pom.xml" -pl D59_MCP_CI clean test
# 结果：Tests run: 96, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS（run11）

# boot 开启臂（避让端口 8159；注意 device-tool 键无 server 段）
& mvn.cmd -o -B -f D59\pom.xml -pl D59_MCP_CI spring-boot:run "-Dspring-boot.run.arguments=--server.port=8159 --app.mcp.client.dialog-bridge-enabled=true --app.mcp.device-tool.enabled=true"
```

单类复跑用 `test -Dtest=X`（**禁 clean**——毁并行批 target）；`surefire:test` 直调不可用（argLine 占位符不展开）。

## 七、测试结果汇总

11 测试类 96 例（surefire=@Test 双口径恒等）：矩阵 12／生命周期 8／回环 11／断连 6／超时 7／不可用 7／启动失败 9／身份 8／桥权限 10／桥 fail-closed 9／列表变化 9。L2 帧件 6 枚（t1..t5+t0-stderr）；negotiation 10 键版（frame_sha256=InitializeResult Jackson 序列化字节 SHA-256，**声明非原始线路字节**——SDK 客户端面无原帧获取通道，D230 同根）。

## 八、偏差登记（本代要点，全文=登记册）

- **D229** OneLine 工具 `scope` 必填——空参 `invalid-arguments` 假象曾被误读为会话腐蚀（4.096s=错参快拒 120ms+慢兄弟排队 4.0s 叠加，S148）。
- **D230** 子进程对 stdin EOF **不自动退出**（20s kill，exit=-1）——D57 A-55/M2 挂账问题的同根再证；未知工具 wire 层 `-32602 Invalid params` + data 回显请求工具名（新证）。
- **D231** SDK 0.18.3 对已关闭会话再调用触发**惰性补连 spawn 新子进程**，`awaitForExit` 只收口原进程——测试面泄漏，四臂已挂 reap；产品面核查无此链路。
- **D220/DEF-AE**：starter 13 自动装配件可达性换 3 重耦合（D208 ChatClient 连带），自研面更小更硬。

## 九、记忆简语

```
不引 starter 键不碰，spring.ai.mcp 零命中。   （A-74/DEF-AE）
执行权留 invokers，桥只翻传输不开二道。      （H84/A-75）
握手也吃 request 尺，十二小二十铁律。        （D223/KP120）
断连三证布尔 await errorSink，EOF 不退要 reap。（KP122/D230/D231）
先 dump 后 assert，散列序不是承诺。          （S134/D203）
```

## 十、层级树

```
D59 MCP Client 集成
├── 构件面：mcp SDK 0.18.3 单件（starter 零引入）
├── 装配面
│   ├── McpClientSessionFactory（spawn+超时注入）
│   ├── McpDialogToolBridge（回环，不触持久层）
│   ├── McpToolChangeWatcher（consumer 默认关）
│   ├── McpClientDiagnostics（就绪观测）
│   └── McpClientBridgeConfiguration（@ConditionalOnProperty 能力位）
├── 配置面：app.mcp.client 五键 + validate 四尺
├── 协议面：2024-11-05 / listChanged / -32602 定稿 / EOF 不自退（已知债）
└── 证据面：96 例 + 帧 6 件 + negotiation 10 键 + 守卫 14 件 + boot 双臂
```

---

## 十一、R2 增补 · 生产装配与对话链路（2026-12-12）

- **生产 Server 装配**：`config/McpServerProductionAssembly`（A-82 落 config 包避 D183）以
  `ObjectProvider<ToolExecutionService>` 取真执行体委派注入 `McpLocalServerMain` 四参通道；
  ServerMain exit 四档（2=开关关/3=transport 非法/4=AssemblyRefusal/5=装配故障）。
  **钉项通道定案（D235）**：`SpringApplicationBuilder.properties()` 落 defaultProperties 被 yml
  `${ACCESS_ENABLED:false}` 压制 → 必须 `.run("--app.access.enabled=true", …)` commandLineArgs。
- **对话链路**：`mcp/McpToolTurnRouter`（@ConditionalOnProperty dialog-bridge-enabled）挂
  `RemoteAiChatService`（8 参构造）四规则：非桥目标委托 execute／桥不可用 BACKEND_FAIL 5000 禁回落／
  非法 JSON 委托治理／宿主 ctx 受控键不进桥。懒建常驻=`McpDialogBridgeHolder`。
- **真实 E2E（r17 2/2）**：真模型触发→Client→生产 Server→既有权限治理→回模型→最终回答
  （E1 1288 字符）；负臂 E2=closed schema 带身份键整包 INVALID_ARGS 4001（任务书⑤最严形态）。
- **身份宿主绑定（D233）**：bind-user/tenant/session 三键由装配面读 yml 入宿主 ctx，模型参数零身份面。
- **测试终账（双口径）**：r18 双 gate **132/132 全绿**；r19 默认口径 117+15skip。守卫 8/8 PASS
  （SHA 锚尺反推=SHA256-12，冻结二件与 HEAD blob 零动）。
- **证据**：`docs/evidence/D59/r02/` 27 件（contract json SHA256-12 在册、sequence graphTD 双轨、
  defect-register R2 册=D233-D236+S158-S162+A-82-A-89）。
