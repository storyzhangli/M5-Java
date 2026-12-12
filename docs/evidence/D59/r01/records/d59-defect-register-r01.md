# D59-R01 缺陷与新发现登记册（执行期全册 · run1..run11+守卫批+boot 双臂）

> 代际：M5-Java / D59「Spring AI MCP Client 集成」；编号 D220 起全本代在册（出件期 D207–D219 见任务书 §0.3）。
> 状态口径：FIXED=主码已修 ／ TEST-ADJ=测试口径按实测定案 ／ OPEN=待终轮收口 ／ DECISION=路线裁决登记。

## D220｜A-74 改判：本代不引入 spring-ai-mcp starter（DECISION）

- 出件期 D207 证伪"构件不可得"后，A-74 原推荐（引 starter）在执行轮改判为**备选 A 不引入**：
  ①starter 自动装配默认即开（D208）会夺取 `ToolCallbackProvider` 装配面，与本仓
  `ToolExecutionService` invokers 单源（C1）冲突；②依赖闭包扩容越出学习基线最小面；
  ③"对 D58 零漂移证据"逻辑失效（自动混入新 bean 后关闭态恒等无法自证）。
- 落点：`application.yml` L63 注释逐字在册（`spring.ai.mcp` 命名空间全文 **0 行**，G-4 尺）；
  pom 零改动（G-2 尺）。starter 语义仅保留 C3 表注（"仅当 A-74 引 starter"行）。

## D221｜"帧字节对账"口径修订（TEST-ADJ）

- 任务书 §9.1 多处"逐帧 equals／与 D58 t1/t2/t6 同名件**字节对账**"——但 D212 证实骨架迁移
  做了 `d58→d59` **等长改名**（serverInfo/clientInfo/argv 属性名全变），与 D58 证据件字节恒等
  **逻辑上不可能成立**。
- 定案口径：改**语义自洽**尺——①同会话两次 `tools/list` 名字集合逐值等（r3.10）；
  ②关闭态恒等五节点（`McpClientDisabledIdentityTest` 类注在册）；③帧件生成走本代
  实测捕获（negotiation/process-census），不与 D58 件对 SHA。

## D222｜Bridge mapCallResult 对无 error 字段的 isError 帧 NPE（主码缺陷，已修）

- **发现方式**：写 #10 辅尺时对照主码 L179-186 推演，非运行期爆炸（首跑前自查）。
- **根因**：`ToolOutcome.valueOf(null)` 抛 `NullPointerException` 而非 `IllegalArgumentException`——
  载荷无 `"error":"…"` 字段时 `between()` 返回 null，原实现 `catch (IllegalArgumentException)`
  的"保守 BACKEND_FAIL"兜底被击穿，NPE 直接外抛（违 C9"禁乐观/禁外抛"行，桥面 `callDeviceStatus`
  虽被 RuntimeException catch 接住，但纯函数臂与语义意图不符）。
- **修复**：`errorName == null ? BACKEND_FAIL : valueOf(errorName)`（文件
  `McpDialogToolBridge.java` L179 区，注记 D222）。
- **回归尺**：#10 f10.3（未知工具纯文本帧 → BACKEND_FAIL + payload 透传）。

## D223｜0.18.3 initialize 响应等待受 requestTimeout 约束（SDK 行为，测试定标修正）

- **发现方式**：run1 #5 全 6 例 `TimeoutException within 300ms`（握手即爆）。
- **实测**：`initializationTimeout=12s` 不救 `requestTimeout=300ms` 的会话——子进程 JVM 启动
  2~4s 后回帧，握手响应段按 **requestTimeout** 判定超时。
- **影响**：任务书 §9.1-#5"缩短超时（如 300ms）"在真子进程形态不可直接构造调用超时而过握手；
  C3 超时分层的测试实现口径修正为 request=4000ms（> 启动上界、≪ slowms=9000ms 处理器延迟）。
- **处置**：TEST-ADJ——#5 重定标（x5.0 保留 300ms 臂作 R1a 分层实证 dump 位）；
  偏差申报入契约件（"缩短"语义保持：4s vs 默认 12s，elapsed 双边界同型）。

## D224｜StdioClientTransport 两 unset 态 NPE/订阅限（SDK 行为，测试清理纪律）

1. **awaitForExit() 在未 spawn/process==null 时裸 NPE**（`Cannot invoke "java.lang.Process.waitFor()"
   because "this.process" is null"）——run1 #7 c7.1/c7.2（工厂未连接臂）、#6 u6.1/u6.6（入口不存在臂）、
   #10 清理臂命中。**纪律**：`awaitForExit()` 仅在"已 initialize 且 spawn 成功"的 transport 上调用；
   未连接会话无清理义务（无进程即零残留）。
2. **getErrorSink() 为 Sinks.many().unicast()**——SDK 内部已占唯一 Subscriber，测试侧
   `asFlux()` 再订阅必抛 "only allow a single Subscriber"（run1 #6 u6.5）。**纪律**：stderr 收集器
   （setStdErrorHandler）为唯一错误证据信道（承 D206）；getErrorSink 只做句柄在场断言。
3. **调用序死锁形态（run2 实证追加）**：对**存活**子进程先 `awaitForExit()` 后 `closeGracefully()`
   = 死等 stdin EOF（子进程活着不退出，surefire 无 timeout=整跑挂起，run2 需人工中止并 WMI 回收
   2 枚孤儿 pid 6808/22476）。**S 号纪律（收编入 §15 谱系，新号自 S147）**：清理恒为
   `closeGracefully() → awaitForExit()` 固定序；任何 try 体内不得先 await。

## D225｜Bridge javadoc 成功载荷特征串失实（主码注释纠偏）

- run1 #3 r3.4 FAIL（`"resultCount":1` 缺席）牵出：`DeviceStatusTool.serialize()` 成功载荷
  = 设备字段族（origin/sourceType/deviceSerial/…），**无 resultCount 字段**；
  `resultCount:0,matched:false` 双特征串仅存在于 EMPTY 载荷（L121-124）。
- `mapCallResult` 的"双特征串缺席即 SUCCESS"判据**行为正确**（首稿注释称"成功含
  resultCount:1"失实）。修复：注释纠偏入 L156 区；测试断言改 `"deviceSerial"` 在场 +
  `"matched":false` 缺席（#3 r3.4）。

## D226｜#9 a4/a9 首稿前提失实（测试裁决修正，非产品缺陷）

- **a4"跨租户 DENIED"为任务书外臆造**：§9.1-#9 原文授权场景=principal 缺失／越权／
  DENIED 透出／表外名。本链权限裁决输入=PermissionScope 代数（admin/wildcard/device_scopes，
  `DeviceStatusTool:84`），**tenant 字段不在输入集**（H7 在登录/DB 行层，D46-D48 已证链）。
  实测 OTHER-TENANT admin → SUCCESS=判定同源的正证据。改写为"异租户 admin 按 scope 代数放行"
  （MCP 面禁自造租户分支的反证臂）。
- **a9 EMPTY 臂误传空 arguments**：required schema 使 `Map.of()` 在 ToolInputValidator 层
  落 INVALID_ARGS（run1 实测）。EMPTY 形态=合法 serial + 窗口无该设备投影。修正后断言含
  双特征串对账。INVALID_ARGS 前置形态由 #8 校验臂承载（run1 已绿 9/9）。

## D227｜callTool 未 initialize 时 SDK 惰性补连（SDK 行为，fail-closed 臂重定形）

- **发现方式**：run2 #10 f10.9/f10.10（构造"未 initialize 直调"臂）实测 outcome=**DISABLED**、
  elapsed≈3.5s（≈子进程启动时长）——0.18.3 的 `McpSyncClient#callTool` 在会话未初始化时
  **自动补 spawn+握手**，请求抵达服务端后由 SDK 注册表返回固定串（本臂子进程未开 device-tool，
  `get_device_status` 不在册 → `Unknown tool: invalid_tool_name` → mapTransportFailure
  等值尺 → DISABLED）。
- **结论**："握手前阻断"在该 SDK 版本**不可构造**为传输失败形态；"未 initialize"不是
  fail-closed 的充分负向场景。**重定形**：f10.9/f10.10 改"已关闭会话"臂（C4 close 后调用，
  R2 族异常 → BACKEND_FAIL）；未初始化直调的 DISABLED 实测值保留为 dump 证据行。
- **连带**：C9 表"工具未注册（表外名）→DISABLED"行获得第二个触发形态（服务端注册表臂）。

## D228｜McpError(JSONRPCError) 构造体引用 message()（SDK 行为，测试构造修正）

- run2 #10 f10.7：`new McpError((JSONRPCError) null)` 在**构造期** NPE
  （"Cannot invoke JSONRPCError.message() because jsonRpcError is null"）——null 信封无法
  经该重载构造。无信封臂改用 `new McpError((Object) …)` 重载，getJsonRpcError() 实测形态
  dump-first 后定断言。与 D200（无 (int,String) 构造）同族入"SDK 异常面构造册"。

## D229｜OneLine 工具 scope 必填（run4 破案，测试面修）

- run3 x5.4/x5.6 失败假象="慢兄弟影响快工具"；run4 X54-DUMP 实证真因：
  空参 `Map.of()` 调用 `d59_one_line_runtime_status` 返回
  `isError=true + {"error":"invalid-arguments","violationCount":1,"detail":[": 未找到请求属性『scope』"],…}`
  ——**scope 为必填参数（值域 app/db）**，快拒仅 120ms（会话未腐蚀）。
  4.096s 总时长=慢兄弟在途时 P2 串行队列排队 + 空参错误帧的叠加假象。
- 修：x5.4/x5.6/r3.4 三处补 `Map.of("scope", "app")` 合法参（hits=2+1）。
- S 号候选收编：同会话慢请求在途时后续请求排队时长可触顶 requestTimeout——
  超时族测试的兄弟干扰模型（OneLine handler 与 slow handler 共享子进程执行面）。

## run4 汇总（#5 单类定案轮）

- Tests run: 7, Failures: 1（修前）→ X54/X56/X51/X53 dump 全落日志；
  X51 initMs=3550（x5.1 断言爆点随之在 run5 复核）、X53 elapsedMs=4005 ✓、
  X54 fastMs=120 isError=true（D229 破案帧）。

## D230｜L2 手工帧线实测：-32602 信封 + 子进程 EOF 不自退（run9 帧探针）

- `D59FrameProbe.ps1` 手工客户端直连 `McpTestServerMain` stdout 原始帧（不经 SDK）：
  ①未知工具 wire 层=**JSON-RPC error 信封** `{"code":-32602,"message":"Unknown tool:
  invalid_tool_name","data":"Tool not found: d59_no_such_tool"}`——message 恒串（D150/D161）
  、**data 回显请求工具名**（新证）；与 SDK 客户端面观测（McpError unwrap→等值尺）互证闭合。
  ②握手/列表/双工具调用帧全合法（t1/t2/t3/t5，L0 元信息行+剥前缀 JSON-RPC——G-6 尺原料）。
- ③子进程对 **stdin EOF 不自动退出**（StandardInput.Close 后 20s 存活须 kill）——与 D57
  A-55 挂账 M2（ServerMain EOF 根治）**同根实证**，本代仅探针面登记，不改产品件。
- transcripts 落盘 6 件（t0-child-stderr.log 1 148 B＋t1..t5 帧件），`pid=2288` 与 L0 行对账。

## D231｜"关闭后调用"经 D227 惰性补连泄漏子进程（run10 逐类普查归因，测试面修）

- **现象**：run9 全绿收工后 WMI 命令行尺命中 **13 枚孤儿**（跨 run7/8/9 累积，时间戳 13:30–13:50）。
- **归因**（run10 逐类 census：每类跑完即 WMI 快照）：`McpClientDisconnectTest`=2、
  `McpBridgeFailClosedTest`=1、其余 4 类=0——**泄漏臂=d4.3/d4.4/f10.9/f10.10 四个
  "close→awaitForExit 之后再 callTool/ping/桥调用"臂**：D227 惰性补连对**新** transport
  spawn+initialize（握手失败滞留），而 `awaitForExit` 只收口**本会话原进程**——
  R2 消息 "Client failed to **initialize** calling tool" 即直接佐证。
- **修复**：`McpClientAssemblyFixture.reapStrayD59Children(tag)`——WMI 命令行尺
  （S123 ProcessHandle.commandLine 恒空 + S124 -EncodedCommand UTF-16LE）定位回收，
  四臂 finally 挂调用，REAP-DUMP 行入证据。生产面核查：Bridge 会话失效走
  openManaged 重建，**无"同一已关闭会话再调用"链路**（产品面不触发，登记式不扩码）。
- **口径**：G-10 spawned==exited 的"exited"= 原会话进程由测试断言闭环＋惰性补连子进程
  由 REAP 臂即时回收；收工 WMI 终扫须 0。

## D232｜G-1 扫描域裁定：主码域硬禁，测试件读源 new File( 豁免（守卫口径）

- #10 L43/L59/L68 结构尺（GuardSourceScanner 读盘上源码正则裁决）使用 `new File(`——
  该臂的**职能就是读源文件**，禁词替换会使结构尺失去实现通道；#11 i5 同理。
- 裁定：**G-1 执行域=主码件**（本代新增 4＋改动 4＋骨架 12）；测试件读源豁免登记，
  写路径原语仍禁。守卫件 g1-path-primitive.txt 按双域分列。

## run5 汇总（全量 95 例口径，修前源）

- Tests run: 95, Failures: 0, Errors: 3, Skipped: 0（绿 92）。
- 3E=#2 await 误置（S149）；#5 的 x5.4/x5.6 转绿（D229 修生效，X54 fastMs=88 isError=false）。

## run6/run7 汇总与 S150

- run6：编译期拦停（r3.11 新臂 serverParameters 签名失配+StreamSupport 断言符号——修为
  4 参真签名+8 键显式枚举；非运行期缺陷不占 D 号）。
- run7（全量 96 例口径）：Tests run: 96, Failures: 0, Errors: 1, Skipped: 0（绿 95）。
  #3 11/11 含 r3.11（client-negotiation.json 8 键落盘✓）；唯一 1E=x5.1
  `initializeUnaffectedBySlowHandler` **间歇爆**（FluxTimeout 4162ms>request 4000ms 贴边；
  跨轮 initMs 带宽 2153/3687/4162——run4/5/7）。
- **S150（测试定标纪律）**：子进程冷启动耗时与 requestTimeout 判别窗**必须留带宽带**——
  D223 后握手同受 request 约束，凡"快于慢尺 X"的判别臂，其 request 须 ≥ X×1.5 或改判
  生产默认值；x5.1 重定标 request=12s/门槛 initMs<8000（9000 慢投影区分度保留）。
- 唯一 3E=McpClientLifecycleTest L67/L83/L85/L140 `transport().awaitForExit()` 于
  **未 spawn 会话**（本类 b3/b4/b8 从不 initialize）→ SDK `StdioClientTransport:169`
  process==null 裸 NPE=D224-1 行为面在测试侧的**纪律误用**（S147 仅约束已 spawn 臂）。
- S148（收编自 D229 连带）：同会话慢请求在途时后续请求经 OneLine handler 共享执行面
  排队，等待可触顶 requestTimeout——超时族兄弟干扰模型（run3 4.096s 假象的机制底）。
- S149（纪律修正）："close→await 恒序"必须加**已 spawn 前置条件**；未 spawn 会话
  close 即足、await 反成 NPE 源。run5 实证后 #2 四处摘除。

## run1 汇总（全量 93 例口径）

- Tests run: 93, Failures: 4, Errors: 15, Skipped: 0（绿 74）。
- 分类：#5 6E（D223）｜#6 3E（D224×2）｜#7 2E（D224）｜#10 2F（D227）+1E（D228）｜
  #3 1F（D225）｜#9 2F（D226）。
- **首跑即绿面**：#1 12/12、#2 8/8、#4 6/6、#8 9/9、#11 8/8（修 i5/i7 口径后）——
  配置矩阵/生命周期/断连/桥接正向/关闭态恒等五族一次性通过。

## 纪律追加（S 系，守卫批裁定轮）

- **S153 = 守卫禁词尺的"自我指涉"豁免口径**：G-4（spring.ai.mcp）与 G-9b（d58）若按全文面扫描，守卫说明 javadoc、断言字符串、承前注记本身必命中禁词——尺永假 FAIL。定式：禁词尺域 = 配置键面（yml/xml/properties 全文）+ 代码面（剥 /* */ 与 // 后）**再剥字符串字面量**（`"..."` 内含禁词 = 断言原料，EXEMPT-ASSERT-LITERAL 逐条在册）；注释提及列 EXEMPT-CMT-MENTION。与 S136（D58"MCP transport stdio"注释假阳性）同源，本代前移为脚本内建。
- **S154 = G-1 路径原语尺的归属面判定**：改动文件（M）全文扫会把前代既有行（如 McpLocalClient L32 `new java.io.File(exe)`，D58 期 currentJavaExecutable）计入本代违规。定式：M 件只扫 `git diff -U0` 的 `+` 行（hunk 归属即代际归属），?? 新件全文扫。L32 经 diff 验证不在本代 hunk（首 hunk @@ -40 起）→ 主码面 hits=0。测试域 D232 双分：读源原语（new File/Files.readString）TEST-READ-EXEMPT、写路径原语（FileWriter/Files.write）仍 FAIL 计。
- **S155 = G-2 纯净尺的语义域锚定**："对话路径不触 Mapper"的尺域 = 本代桥接五新件（Bridge/BridgeConfiguration/SessionFactory/ToolChangeWatcher/Diagnostics）import+SQL 面，hits=0 PASS；D58 既有执行体（DeviceStatusMcpTool 等）合法持 Mapper——按 mcp 全包扫会把设计内依赖误报 14+ 处。尺域从任务书条款语义（桥=第二条执行通道禁令）锚定，不从包路径就近取。
- **S157 = EOL 终口径双轨**：md 交付件（10 件）全 LF 无 BOM 硬验（自撰件 run-config.md 剥 CR 一台）；原始输出件（mvn/boot/transcripts/negotiation/g 件等 46 件）保 CRLF 原样=前代同款实证（D57 logs 13/13、D58 20/20 CR-hit）——WriteAllLines 工具默认行尾属生成通道属性非内容污染，收工验尺分轨执行防误伤原样件。
