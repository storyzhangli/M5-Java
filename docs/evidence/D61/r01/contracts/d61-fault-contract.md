# D61 故障契约增量件（C17–C22 逐条闭合）

版本：1.0（2026-12-14）　适用范围：`D61/D61_MCP_FATT`，包根 `com.zl.d61`
生成轮次：D61 执行轮 r5（证据树 `docs\evidence\D61\r01\contracts\`）
依据：《D61-项目迭代任务书Prompt-MCP 故障与传输测试.md》§3.2（条款原文）、§9（测试设计）、§10.1（本件结构）

**取数纪律**：本件所有异常类名、退出码、帧序、耗时一律取自执行轮实测转录，未实测的格子写
`NOT RUN`＋原因，不由他格推得（C22）。运行件与转录指针：

| 缩写 | 文件（相对仓根 `E:\AI\project\AI-Learning-one\M5-Java`） |
|---|---|
| 〔T1〕 | `docs\temp_docs\D61\mvn-r3-r4-retry1.txt`（新 5 件首跑，48 run／2 F／4 E） |
| 〔T2〕 | `docs\temp_docs\D61\mvn-r3-r4-retry2.txt`（三件改后复跑，22 run／0 F／0 E，BUILD SUCCESS） |
| 〔P1〕 | `docs\temp_docs\D61\d61-frame-probe2-transcript.txt`（L1 内存管道逐值隔离） |
| 〔P2〕 | `docs\temp_docs\D61\d61-l2-probe-transcript-v2.txt`（L2 真子进程定序修正版；v1 因 S183 判别力缺陷作废，不得引用） |
| 〔P3〕 | `docs\temp_docs\D61\d61-frame-probe3-transcript.txt`（反向三值＋关停后帧面） |
| 〔P4〕 | `docs\temp_docs\D61\d61-restart-probe-transcript.txt`（FT-03 三注入键） |
| 〔P5〕 | `docs\temp_docs\D61\d61-hang-probe-transcript.txt`（FT-01 SDK 面） |
| 〔P6〕 | `docs\temp_docs\D61\d61-ping-probe-transcript.txt`（pid 语义与 ping 应答） |
| 〔P7〕 | `docs\temp_docs\D61\d61-kill-semantics-transcript.txt`＋三个 `killprobe-stderr.*.txt`（钩子触发语义） |
| 〔NV〕 | `docs\evidence\D61\r01\protocol\d61-rebuild-negotiation.json`（测试运行期生成，非手编） |
| 〔G〕 | `docs\evidence\D61\r01\logs\guards-transcript.txt`（G-19…G-25 七尺） |

---

## C17 传输封闭（本代唯一合法传输＝stdio）

| 项 | 内容 |
|---|---|
| 条款要点 | 传输取值非 `stdio` 时 `validate()` 抛；启动期由 `McpLocalConfigurationValidator` 拒启（不看 `enabled`）；SDK 三重载只允许 `McpServerTransportProvider` 一支；禁出现第二种传输的实现代码（含注释保留） |
| 判据出处 | `McpLocalProperties#validate()` L301-305；`McpLocalSpec.TRANSPORT_STDIO` L39；`McpLocalConfigurationValidator` L16-19 javadoc＋L37-39；`application.yml` L53／L70-71 |
| 对应测试例 | `McpTransportDecisionTest#td1`…`#td8`〔T1〕（td3 为 `@ParameterizedTest`，`@ValueSource` 6 值） |
| 实测异常类名 | `java.lang.IllegalStateException`（**非** `IllegalArgumentException`，见 D277 勘误） |
| 实测消息逐字 | `app.mcp.transport 本代仅支持 'stdio'（Stdio 无端口）；实际取值: <原样回显>。HTTP 系传输须先解 D154 servlet-api 落差，不在本代范围。`〔T1〕TD3-DUMP 六值同构 |
| 六值实测取值回显 | `sse`／`streamable-http`／`websocket`／`http`／`tcp`／``（空串）——六值全部抛，且消息内回显实际取值（空值回显为空）〔T1〕 |
| 工厂侧同点 | `McpClientSessionFactory` 构造期 L39 调 `props.validate()` → `McpClientSessionFactoryTest` 臂 `td4` 同码同消息〔T1〕TD4-DUMP `factory-reject=app.mcp.transport 本代仅支持 'stdio'…实际取值: sse` |
| 唯一检查落点 | 主码无独立 transport 分支，`validate()` 是唯一硬门禁：工厂构造 L39 调用点 1 处（`McpServer.sync(` 主码调用点=1，见 G-19〔G〕） |
| 守卫 | **G-19 PASS**〔G〕：`McpStreamableServerTransportProvider`／`McpStatelessServerTransport`／`WebMvcStreamable`／`HttpServletStreamable`／词界 `sse` 剥注释后主码命中 **0**；`McpServer.sync(` 代码区命中 **1**（`McpLocalServer.java` L166；L27 javadoc 属注释区不计） |
| 测试件同尺 | `td8`（G-19 代码区尺）：`mainFiles=413 forbiddenHits=0 syncSites=1`〔T1〕TD8-DUMP |
| 状态 | **PASS** |

## C18 重连语义（无 reconnect API，恢复＝会话重建）

| 项 | 内容 |
|---|---|
| 条款要点 | SDK 0.18.3 无 `reconnect`／`restart`；重连唯一合法形态＝工厂新建 transport＋新建 client＋重新 `initialize`；主码禁自动重试环；`Holder` 一次失败永久不可用的现状改动须 A-99 授权 |
| 判据出处 | §8.2 javap 实测（`StdioClientTransport` 公开方法仅 9 项）；`McpDialogBridgeHolder` L57-59、L28-30；A-99 采用推荐值＝**不改 Holder** |
| 对应测试例 | `McpSessionRebuildTest#rb1`…`#rb7`〔T2〕；Holder 现状固格由迁入件 `McpToolTurnRouterR2Test`（`holder.lastFailure()` 桩）与 `McpBridgeFailClosedTest`（9 例）覆盖 |
| 重建实测（新进程） | `rb5`：`pid1=16128` → `pid2=17092`（不等，证真新子进程）〔T2〕 |
| 重建计数尺 | `rb3`：落盘协商事件 `countBefore=28` → `countAfter=30`，`delta=2`；末条事件字段齐（`protocolVersion=2024-11-05`／`serverInfo.name=d61-local-server`／`initializeElapsedMs>0`／`childPid>0`）〔T2〕〔NV〕 |
| 无残留 | `rb4`：四轮 `pids=[21872, 24084, 31388, 5088]`，`markerDelta=4`，逐 pid 复查全部退出〔T2〕 |
| 守卫 | **G-22 PASS**〔G〕：`com.zl.d61.mcp` 主码包 `retry`／`reconnect`／`backoff` 代码区命中 **0**；`for/while` 紧邻 **0**。尺外分布如实登记：全 `src\main\java` 树同词命中 **0**（首跑按 `mainAll` 判定时亦为 0，见〔G〕`G-22-INFO`） |
| Holder 零改动 | `git diff --numstat` 对 `McpDialogBridgeHolder.java` = **0 行**〔G〕`G-20b` |
| 状态 | **PASS** |

## C19 关闭三证不对称（Client 布尔／awaitForExit／pid 消失合取）

| 项 | 内容 |
|---|---|
| 条款要点 | `McpSyncServer.closeGracefully()` 返回 void；`McpSyncClient.closeGracefully()` 返回 boolean；`StdioClientTransport.closeGracefully()` 返回 `Mono<Void>`；"已关"判定必须三证合取，禁断 Server 侧返回值 |
| 判据出处 | `McpLocalServer` L42-45、L251-254；§8.2 javap 三件签名（`awaitForExit()` 为 void 无参 → S176 禁作唯一等待） |
| 对应测试例 | `McpGracefulShutdownTest#gs8`（三证）＋`#gs5`（活/关对照）＋`#gs6`（A-102 幂等） |
| 实测三证 | ①`closeGracefully()` 正常返回无异常；②`transport.awaitForExit()` 返回；③`ProcessHandle.of(pid)` 复查为空——`GS8-DUMP pid=21068 goneAfterClientClose=true`〔T2〕 |
| 关闭后快照面 | `GS5-DUMP closed=[d61-mcp-health] state=NOT_INITIALIZED childPid=16424 alive=false initOk=false pingRttMs=-1 probeFailed=none`〔T2〕——关会话后 SDK `isInitialized()` 回落 false，探针如实报 `NOT_INITIALIZED`，不伪造布尔 |
| 幂等实测 | `GS6-DUMP begin=1 end=1 skip=1 protocolFail=0 assemblyFail=0`〔T1〕〔T2〕两次调用行序恒为 `shutdown begin` →（`server closed gracefully`）→ `shutdown end` → `shutdown already performed, skipping`（首轮按"begin→skip→end"预期为错，已按实测改尺并登记 D285） |
| 关停后帧面 | 关停后向已关信道写合法帧 → 写入侧抛 `java.io.IOException: Read end dead`、无任何应答、进程内 `listTools()` 仍可返回 size=1〔P3〕（Server 对象与传输信道生命周期不同步，故禁由 Server 侧推断关闭成功） |
| 钩子触发臂 | **NOT RUN**：Windows 下 `Process.destroy()`／`destroyForcibly()` 属 TerminateProcess 型终止，子进程 `hookRan=false`，且 `McpLocalServerMain` 无人 interrupt main 线程〔P7〕（三个 `killprobe-stderr.*.txt`：A-destroy／B-forcible 均 hookRan=false；C-taskkill 形态 `taskkillExit=128` 子进程参数错，该形态结论至今未取得）。故 A-102 的"钩子真跑过"改由同包直调 `shutdownOnce` 断言（gs6），钩子"注册一次＋位置"由源码尺 gs7 承担 |
| 源码尺实测 | `GS7-DUMP hookCount=1 protoIdx=3373 containerIdx=3660 lastExitIdx=1933 bodyLen=904`〔T2〕——`addShutdownHook` 代码区命中 1；`server.shutdown()` 先于 `assembly.close()`；钩子注册在四档 `System.exit(` 之后；`shutdownOnce` 代码体（904 字符）内无 `Repository`／`VectorStore`／`dataSource`／`Connection`／`ChatMessage`／`Principal`／`ToolRegistry` 任一字面 |
| 状态 | **PASS**（钩子真进程触发臂 NOT RUN，理由如上） |

## C20 非法/残缺输入分层归一（线路层 ≠ 载荷层）

| 项 | 内容 |
|---|---|
| 条款要点 | 线路层脏帧（非 JSON、缺 `jsonrpc`、错 `id` 类型、空行、超长行）只由 transport 面处理，结论只能来自实测帧序与 errorSink／stderr；载荷层残缺由桥件归 `BACKEND_FAIL`；两层禁互相冒充，禁把脏帧当空结果归 SUCCESS |
| 判据出处 | `McpDialogToolBridge` L175-203、L214-225；`McpToolTurnRouter` L183 `catch (Exception parseFailure)` |
| 对应测试例 | `McpMalformedFrameTest#mf1`…`#mf9`〔T1〕（mf1 为 `@ParameterizedTest`，脏值 5 值）＋ `#mf9`（G-21 尺） |
| **L1 内存管道实测**〔P1〕 | `plain`／`empty`／`badid`／`huge` 四值：脏帧后追发的合法帧**永不再被应答**（入站读环终止＝fail-closed），且**不回吐任何 error 帧**；每个脏值使用**独立新服务实例**排除串扰 |
| L1 宽松受理例外 | `nojsonrpc`（结构合法但缺 `jsonrpc` 成员）→ **被受理并应答 `id=9`**，链路存活〔P1〕〔T1〕`MF1-DUMP value=nojsonrpc frames=2` |
| **L2 真子进程实测**〔P2〕 | 定序修正版（先发 `notifications/initialized` 再灌脏帧）：非 JSON 四值 `answer1/answer2=<NONE>`；`nojsonrpc` 两帧皆应答；脏帧置于 `initialize` 之前则握手**永不返回**；**子进程一律不退出**（`childAliveRightAfter=true`）；整轮 stdout **0 个 `"error"` 帧** |
| L2 服务端 stderr 原文 | `ERROR i.m.s.t.StdioServerTransportProvider - Error processing inbound message` ＋ `com.fasterxml.jackson.core.JsonParseException: Unrecognized token 'this'`（plain）／`java.lang.IllegalArgumentException: MCP requests MUST have an ID that is either a string or integer`（badid）〔P2〕 |
| 反向（服务端脏输出） | `mf5`：`frames=0 alive=true stdoutHasError=false`〔T1〕——出站垃圾不产生 error 帧、进程不退出；`mf6`：`lenient=true followup=true`〔T1〕——缺 `jsonrpc` 的宽松应答被客户端受理且链路继续 |
| 载荷层（不作线路层判据） | 成功信封零文本／`outcome` 不可识别／`isError=null` → 桥件归 `BACKEND_FAIL`，判据在迁入件 `McpDialogBridgeTest`／`McpToolAllowlistAndRedactionTest`（承 C14/C15，本代零改动，〔T1〕全量 193/0/0/15 复现于 r1） |
| 未知工具（协议面 error 帧） | `MF3-DUMP errorFrame={"jsonrpc":"2.0","id":300,"error":{"code":-32602,"message":"Unknown tool: invalid_tool_name","data":"Tool not found: no_such_tool_d61"}}`〔T1〕——与 C20 的载荷层归一不同层，登记为协议面 error 帧样本 |
| 守卫 | **G-21 PASS**〔G〕＋`mf9`：`mainFiles=413 needles=3 hits=0`〔T1〕——主码树对 `nojsonrpc`／`"jsonrpc":"2.0"` 手工拼串／`this-is-not-a-json-frame` 代码区命中 0 |
| 状态 | **PASS** |

## C21 健康检查面封闭（五 API，零框架依赖）

| 项 | 内容 |
|---|---|
| 条款要点 | 判据只取 `isInitialized()`／`getCurrentInitializationResult()`／`ping()`／`McpClientDiagnostics#describe`／`waitForReadiness`；禁引 actuator/micrometer；禁 import 包私有 `LifecycleInitializer`；`describe` 单行 `state=…`，null 客户端呈现 `state=NULL_CLIENT` |
| 判据出处 | `McpClientDiagnostics` L41-70（含 `PROBE_FAILED` 分支）；D263（两 pom 对 actuator/micrometer 命中 0） |
| 对应测试例 | `McpConnectionHealthProbe`（新主码件，90 LF／4 129 B）＋`McpGracefulShutdownTest#gs1`…`#gs5`、`#gs9` |
| 快照行实测（活会话） | `[d61-mcp-health] state=INITIALIZED protocolVersion=2024-11-05 serverInfo=d61-local-server:1.0.0 childPid=24268 alive=true initOk=true pingRttMs=4 probeFailed=none`〔T2〕GS1-DUMP |
| 快照行实测（null 客户端） | `[d61-mcp-health] state=NULL_CLIENT childPid=-1 alive=unknown initOk=false pingRttMs=-1 probeFailed=none`〔T2〕GS3-DUMP |
| pid 与 ping 语义 | `GS4`：`childPid=999999999 alive=false` 而 `initOk=true pingRttMs=8`——`alive` 只反映 pid 存活，不影响协议面判据〔T2〕；`ping()` 实测 4 ms 返回 `{}`，且服务端 capabilities 只声明 `logging`/`tools`（无 ping capability）仍可应答〔P6〕 |
| 探针失败呈现 | 信道已死时 `pingRttMs=-1 probeFailed=reactor.core.Exceptions$ReactiveException`〔T1〕GS1-DUMP（首轮红现场，归因见 D280／S187） |
| 键序封闭尺 | `gs2` 正则尺〔T2〕`GS2-DUMP` 同 GS1 形态；且探针写 stdout 字节 **0**（A-101 禁污染 stdout） |
| 依赖零新增 | 〔G〕`G-20 PASS`：`D61\pom.xml` 与 `D61\D61_MCP_FATT\pom.xml` 的 `git diff --numstat` 行数 = 0（未新增 actuator/micrometer/starter 任何一项） |
| 守卫 | **G-23 PASS**〔G〕＋`gs9`：`scannedFiles=21 systemOut=0 printStackTrace=0`〔T2〕——`com.zl.d61.mcp` 主码包 stdout 纯度（`Runtime.getRuntime` 属既有豁免） |
| 状态 | **PASS** |

## C22 五层计数禁合并（exit 码／异常类名／ToolOutcome／deny-code／payload code）

| 项 | 内容 |
|---|---|
| 条款要点 | 故障证据五层各自成列，报告任一格不得由另一格推得 |
| 判据出处 | `McpLocalServerMain` L57-93 四档 exit＋`AssemblyRefusal`；D256（payload `error` 名恒为 `BACKEND_FAIL`，不得反推 deny-code） |
| 对应交付 | 交付物一 `docs\evidence\D61\r01\fault\mcp-fault-test-report.md` 的表列即五层分列 |
| ①子进程 exit 码实测 | 自杀键臂 `RS1-DUMP exited=true exitCode=7 waitedMs=9483`〔T2〕；拒启四档（`enabled=false`→exit 2 等）属迁入件既有实测，本代零回归；探针态 `die-after-ms=1500` → `exitCode=7／waitedMs=1994`〔P4〕 |
| ②SDK 异常类名实测 | 握手窗内服务端挂起 → `java.lang.RuntimeException`（消息 `Client failed to initialize by explicit API call`，`elapsedMs=3008`）〔T2〕RS2-DUMP；请求窗内假死 → `reactor.core.Exceptions$ReactiveException`（内含 `java.util.concurrent.TimeoutException`，`elapsedMs=6017`）〔T2〕RS5-DUMP；出站撕帧 → 同 `ReactiveException`（6012／6007 ms）〔P4〕 |
| ③`ToolOutcome` 实测 | 重建后越权 `DENIED`〔T2〕RB6-DUMP；重建后合法调用为成功信封（`hasDeviceSerial=true hasError=false`）〔T2〕RB1-DUMP；载荷层 `BACKEND_FAIL` 判据在迁入件（承 D60 C14） |
| ④`deny-code` 实测 | `4030`，取自 `AccessProperties#getDenyCode()`（C16 禁新码）〔T2〕RB6-DUMP `afterCode=4030` |
| ⑤payload `code` 位实测 | 协议面 error 帧的 `code=-32602`（JSON-RPC 层）〔T1〕MF3-DUMP；业务面 payload 的 `code` 位取自载荷文本（`4030`）〔T2〕RB6-DUMP——**两者不同层，本件分列登记，禁互推** |
| 守卫 | **G-23／G-24 PASS**〔G〕：报告与转录件内"退出码"与"错误码"未同格混计（本件五层分列）；证据/转录件口令三类命中 0（正则字面豁免 1 处，已公示文件与行号） |
| 状态 | **PASS** |

---

## 本件引出的三条新登记（写入 §18 记忆台账更定）

| 号 | 内容 |
|---|---|
| **D280／S187** | `@BeforeAll` 跨方法持有真子进程会话在 surefire 下不稳定：@BeforeAll 末 `aliveAtSetup=true`，进入第一个测试方法已 `handle-absent` 且 `ping()` 到点超时〔T1〕GS1-DUMP＋〔mvn-r3-graceful-only.txt〕；"方法内建会话＋方法内收口"形态全绿。机制未取证（NOT RUN），本代改形态取数，判据不减，移交 D62 |
| **D284** | 测试运行期框架落证件的换行口径：Jackson `writerWithDefaultPrettyPrinter().writeValue(File)` 在 Windows 产出 **CRLF**（首跑 `d61-rebuild-negotiation.json` 实测 CR=418）。本代新件 `D61RebuildEvidence` 改为序列化后统一 `\n` 再 `Files.writeString`（UTF-8 无 BOM＋LF，§10.4）；迁入件 `McpClientRoundTripTest` 写的 `client-negotiation.json`（CR 22）属基线迁入范围，**不改写**（承 D60 同代形态，S175 同族） |
| **S188／S189／S190** | 守卫脚本三坑：① PowerShell 函数 `return ,@($list)` 使调用方 `.Count` 退化为"调用次数"（假 FAIL），改 `return $list`；② yml 键位尺必须先剥 `#` 注释，否则 L49 注释里的 `spring.ai.*` 被误判为命中；③ G-24 口令尺对脚本内**正则字面量**误报，改为单列 `EXEMPT` 公示而非静默放过 |
