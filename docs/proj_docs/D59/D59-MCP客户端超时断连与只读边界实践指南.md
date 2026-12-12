# D59 · MCP 客户端超时断连与只读边界：实践指南

> 人设同上。本指南全部命令 PowerShell 7、全部结论带证据件路径。缩写首现给全称+中文。

## 一、先结论

1. **超时是三层预算**，不是两个数字：`initializationTimeout`（握手）／`requestTimeout`（单请求）／server `request-timeout-ms`（20 000）——且 **client 必须 < server**（KP120）；本代实测推翻一个想当然：**`initialize()` 同样受 requestTimeout 约束**（D223），只调 init 不调 request 会贴边假失败（S150 教训）。
2. **断连判定看三硬证**（KP122）：`closeGracefully()` 返回布尔、`awaitForExit()` 拿到退出码、`getErrorSink()`／`setStdErrorHandler` 有无管道异常——三件齐了才算"干净断开"，`isInitialized()=false` 单证不够（D45 形态 `state=NOT_INITIALIZED initialized=false closed=true` 只是必要条件）。
3. **只读边界靠结构不靠约定**：桥接件的执行权在 `ToolExecutionService.invokers` 六枚单源（G-3 现算 put=6），写类工具不在表内即物理不可达；`DENIED` 七值语义原样透出，禁洗成 `BACKEND_FAIL`（#9 10 例互证）。

## 二、五类场景复现步骤

以下 `$R='E:\AI\project\AI-Learning-one\M5-Java'`；单类命令模板：

```powershell
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8'
& "D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd" -o -B -f "$R\D59\pom.xml" -pl D59_MCP_CI test "-Dtest=类名"
```

注意：**单类跑禁 `clean`**（并行批会毁 target）；`surefire:test` 直调不可用（argLine 占位符不展开）。

### 场景 1 连接（正常回环）

- 类：`McpClientRoundTripTest`（11 例）——spawn→initialize→tools/list→callTool→close 全链；r3.11 落 negotiation。
- 关键参数：`request-timeout-ms=12000`（生产默认）；OneLine 调用**必须带 `scope`**（`Map.of("scope","app")`，D229——空参得 `invalid-arguments` 不是超时）。
- 判据：`RESULT.isError=false`；negotiation `protocolVersion=2024-11-05`。

### 场景 2 断连（主动/被动）

- 类：`McpClientDisconnectTest`（6 例）。d4.3/d4.4 演示**关闭后再调用**：SDK 抛 `RuntimeException: Client failed to initialize calling tool`（R2 逐字）——并触发 **D231 惰性补连**（详见排坑 5）。
- 恒序纪律（S147/S149）：`closeGracefully → awaitForExit`，且 await **只允许对已 spawn 的 transport** 调用——对未 initialize 的会话调 `awaitForExit()` 是裸 NPE（`StdioClientTransport:169` process==null，#2 案修）。

### 场景 3 超时

- 类：`McpClientTimeoutTest`（7 例）。判别臂模型：快会话 request=4000 + 慢兄弟 handler 9000——**慢兄弟经 P2 串行队列会拖快臂触顶**（S148），区分"腐蚀"与"排队"要看 elapsedMs 与 dump 帧（先 dump 后 assert，S134）。
- 超时异常逐字（R1）：`reactor.core.Exceptions$ReactiveException: java.util.concurrent.TimeoutException: Did not observe any item or terminal signal within 4000ms in 'source(MonoDeferContextual)' (and no fallback has been configured)`。
- x5.1 定标（S150）：判别臂 request 带必须留冷启动余量（12s 窗口 + initMs<8000 门槛，与 9000 慢投影保留区分度）。

### 场景 4 服务不可用

- 类：`McpClientUnavailabilityTest`（7 例）+ `McpClientLifecycleTest`。坏路径 argv → R3 异步面 `Failed to start process with command: [argv…]` → `CreateProcess error=2`；显式 API 面 R4=`Client failed to initialize by explicit API call`（elapsedMs=5011 < 12s 即预算内快速失败）。
- fail-closed 重定形（D227）：不可用态断言前先确认"会话已关闭"前提，否则测到的是惰性补连后的新会话。

### 场景 5 列表变化

- 类：`McpToolsListChangeTest`（9 例）。开启态 `tools-list-changed-enabled=true` 才注册 consumer；**关闭态服务端仍 notify 时客户端零感知**（负向②，证明没偷注册）。
- 断言只断**集合差集**（D203 散列序不是承诺）；帧级 capabilities 在册 `{logging:{},tools:{listChanged:true}}`（t1 帧）。

## 三、三条负向用例操作法

1. **未知工具经桥**：断 SDK 固定串 `Unknown tool: invalid_tool_name`（D150 恒串），**禁断请求名回显**；wire 层实测 `-32602` error 信封且 data 回显请求工具名（D230 t4 帧——新证）。
2. **写类工具**：表外名不可达——SDK 注册表先挡（provider miss -32002 线路不可达定稿，D202 承前）。
3. **假通配置**：`dialog-bridge-enabled=true` 而 `device-tool.enabled=false` → `IllegalStateException` 拒启（单测面 #1 + 真实 Spring 面 boot 双臂各一证，见 logs\boot-dual-arm-r01.txt）。键面注意 `app.mcp.device-tool.enabled` **无 server 段**（S156）。

## 四、不绕过授权的验证手法

- 静态：G-3 invokers.put=6 现算 + 桥接件零 import Mapper/DataSource（G-2/S155 域=本代桥接五新件）。
- 动态：`one_auth_principal` 全 d54e2e/d55e2e 系无本代写入（DB 探针两测同值）；DENIED 透出帧对账。
- 进程面：boot 默认臂日志零桥关键字（条件不装）；启动期零 spawn（A-79）。

## 五、排坑清单

1. **D231 泄漏**：关闭后再调用（callTool/ping/桥）触发惰性补连 spawn 新子进程，`awaitForExit` 收口不了新进程——测试臂 finally 挂 `reapStrayD59Children(tag)`（WMI 命令行尺，S123 ProcessHandle 恒空假清白 + S124 -EncodedCommand UTF-16LE 通道 + surefire fork 须绝对路径 powershell.exe）。
2. **EOF 不自退**（D230）：子进程对 stdin 关闭不退出（20s kill exit=-1）——凡手工 PS 客户端必须显式 kill；根治留 ServerMain（D60）。
3. **REAP-DUMP 行含 `#< CLIXML` 噪音**：powershell stdout 混入序列化流——G-6 尺原料须过滤（S152）。
4. **守卫禁词自我指涉**（S153）：断言字符串本身含禁词（`"spring.ai.mcp"`）——尺域必须剥注释+剥字符串字面量。
5. **改动文件按全文扫必冤前代**（S154）：G-1 域=git diff `+` 行，既有行（如 McpLocalClient L32）归 D58 代。
6. **PS 内嵌长正则炸解析**：分步写；`[regex]Escape` 错拼，须 `[regex]::Escape`。
7. **Start-Process 参数含空格**（boot 臂）：`-Dspring-boot.run.arguments="…"` 整串入引号，否则空格切分后 mvn 报 Unrecognized option。

## 六、记忆简语

```
三层预算 client 小 server，握手也吃 request 尺。   （KP120/D223）
三硬证才叫断连，await 只等生过的。               （KP122/S149）
scope 必填不空参，快拒慢队看 elapsed。           （D229/S148）
集合差集不散列，固定串不回显。                   （D203/D150）
关后再调补连漏，reap 兜底 EOF kill。             （D231/D230）
```

## 七、层级树

```
五类场景
├── 连接：回环11例 + negotiation10键
├── 断连：三硬证 + R2 恒串 + 惰性补连坑
├── 超时：R1 逐字 + 排队模型 + 定标带宽
├── 不可用：error=2 / explicit API 双形态 + fail-closed 重定形
└── 列表变化：开关双态 + 集合尺 + 零感知负向
```

## 八、R2 增补 · 生产装配形态四异常口径

- 生产装配形态 process 13 例（r14 全绿）：断连=子进程 kill 臂／超时=slow 钩子臂／
  不可用=拒连臂（SIGKILL 中途断供承 R1 尺，R2 未复跑=NOT RUN 如实）／
  列表变化=**能力快照差等价口径**（listChanged=true 协商+两次 list 集合对照；动态 addTool 活体臂未做）。
- 桥不可用恒 BACKEND_FAIL 5000 禁乐观回落（C9）；关闭态桥构造 DISABLED（c1 定案）。
- 慢启动实证：装配形态 initialize 12.2s（JVM+boot 内嵌）——定标带宽须按生产形上界复核。
