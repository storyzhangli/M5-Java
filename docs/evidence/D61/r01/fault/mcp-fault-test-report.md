# D61 MCP 故障测试报告（交付物一）

生成：2026-12-14（执行轮 r6／r6b）｜仓：`E:\AI\project\AI-Learning-one\M5-Java`｜模块：`D61\D61_MCP_FATT`｜包根：`com.zl.d61`
授权：用户「A-98…A-105 全部采用推荐」＋「不以 token／mvn 轮次／冒烟次数打断质量」。
口径基准：任务书 §11.3（列结构）、§9.2（FT 矩阵）、C22（五层计数禁合并）、AGENTS §1.3（三态）。

---

## 1. 运行标识与统计口径

| 轮 | 命令 | Tests run | Failures | Errors | Skipped | 构建 | 转录 |
|---|---|---|---|---|---|---|---|
| r1（迁入基线，未改主码） | `mvn -o -B -f D61\pom.xml -pl D61_MCP_FATT test` | 193 | 0 | 0 | 15 | SUCCESS | `docs\temp_docs\D61\mvn-r1-test.txt` |
| r2（主码增量后全量） | 同上 | 193 | 0 | 2 | 15 | FAILURE | `mvn-r2-main-incr-test.txt` |
| r1b（门控臂开键） | 同上 ＋ `-Dd61.r2.process=true -Dd61.r2.e2e=true` | 15 | 3 | 0 | 0 | FAILURE | `mvn-r1b-gated.txt` |
| r3/r4 首跑（新 5 件） | 同上 ＋ `-Dtest=` 五件 | 38 | 2 | 3 | 0 | FAILURE | `mvn-r3-r4-new-tests.txt` |
| r3/r4 retry1 | 同上 | 48 | 2 | 4 | 0 | FAILURE | `mvn-r3-r4-retry1.txt` |
| r3/r4 retry2（三件收口） | 同上 | 22 | 0 | 0 | 0 | SUCCESS | `mvn-r3-r4-retry2.txt` |
| **r6（终局全量）** | 同 r1 | **241** | **0** | **2** | **15** | FAILURE | `mvn-r6-full.txt` |
| **r6b（终局复现全量）** | 同 r1 | **241** | **0** | **4** | **15** | FAILURE | `mvn-r6b-full.txt` |
| r6 隔离（单件复跑） | 同上 ＋ `-Dtest=McpClientTimeoutTest` | 7 | 0 | 1 | 0 | FAILURE | `mvn-r6-timeout-isolated.txt` |
| r2 对照（D60 零改动同源件） | D60 单件复跑 | 7 | 0 | 1 | 0 | — | `mvn-r2-d60-control-timeout.txt` |

件数口径：**29 件＝25 测试类（20 迁入＋5 新建）＋4 支撑件（3 迁入＋`D61RebuildEvidence`）**。
注解口径：新建 **37 `@Test`＋2 `@ParameterizedTest`＝39 方法**；参数化展开 td3 六值＋mf1 五值＝11 → 新建件执行数 **48**；迁入 **23 件 168 `@Test`＋5 `@ParameterizedTest`** → 执行数 **193**；合计 **241**（与 r6 首行 `Tests run: 241` 恒等）。
设计数与实建数差异登记：任务书 §9.1 设计 6/7/5/8/8＝34 `@Test`（展开 45），实建 7/7/6/8/9＝37 `@Test`＋2 `@ParameterizedTest`（展开 48）→ 差异入 §18 登记册（新增判据多于设计，无删减）。

---

## 2. FT 全矩阵（逐臂三态＋五层计数）

五层含义（C22）：①子进程 exit 码｜②SDK 异常类名（逐字）｜③`ToolOutcome`（封闭七值）｜④`deny-code`（取自 `AccessProperties#denyCode`，本代现值 **4030**）｜⑤payload `code` 位。跨层不得互推（D256）；`—` ＝该层在本臂不适用或未观测，禁以他层反填。

引用串来源：未标注者取自 `mvn-r6-full.txt`（r6 终局全量）；标注 `(r6b)` 者取自复现全量轮 `mvn-r6b-full.txt`；标注「探针」者取自 `docs\temp_docs\D61\` 对应转录。**pid 与计数为逐轮现值，禁跨轮比对**（承 D163 尺口径）。

| 场景号 | 注入方式（可复现） | ①exit | ②SDK 异常类名 | ③ToolOutcome | ④deny-code | ⑤payload code | 状态 | 判据出处 |
|---|---|---|---|---|---|---|---|---|
| FT-01a 单请求超时 | `newSession(..., Duration.ofMillis(300), Duration.ofSeconds(15), ...)`（入参尺度，绕生产键位） | — | `java.lang.RuntimeException` | — | — | — | **PASS** | `McpClientTimeoutTest#shortRequestHitsHandshake:53`；`X53-DUMP elapsedMs=4014` |
| FT-01a′ callTool 超时 | `McpTestServerMain`＋`slowChild` request=`Duration.ofMillis(4000)`（L46） | — | `java.lang.RuntimeException` ← `java.util.concurrent.TimeoutException: Did not observe any item or terminal signal within 4000ms in 'source(MonoDeferContextual)'` | — | — | — | **FAIL**（归因见 §4） | `mvn-r6b-full.txt`；surefire `McpClientTimeoutTest.txt:168` 行内 4 臂 |
| FT-01b 慢服务端不误伤握手 | 键 `-Dd61.test.slowms=9000` ＋ request=`Duration.ofSeconds(12)`（L82） | — | 无（握手与 `listTools` 正常） | `SUCCESS` | — | `isError=false` | **PASS** | `#initializeUnaffectedBySlowHandler:73`；`X54-DUMP fastMs=90 isError=false`、`X56-DUMP tailMs=4 isError=false content0={"tool":"one_line_runtime_status"…}` |
| FT-01c 超时后重建会话 | 键 `-Dd61.test.hang-ms=6000` ＋ 客户端 init 窗 3000 ms | 子进程未自退（destroy 收口） | `java.lang.RuntimeException`（message `Client failed to initialize by explicit API call`） | — | — | — | **PASS** | `McpServerRestartE2eTest#hangingServerFailsInitializeWithinWindowAndStillCloses:94`；`RS2-DUMP elapsedMs=3005 closeMs=128`；探针 `D61HangProbe`（4182 ms 抛错） |
| FT-02a 主动关闭后调用 | 内存管道会话 `closeGracefully()` 后再写合法帧 | — | `java.lang.RuntimeException`（写侧 `IOException: Read end dead`） | — | — | — | **PASS** | `McpGracefulShutdownTest#probeDistinguishesLiveFromClosedSession:216`；`McpClientDisconnectTest:70,87`；反向探针 `D61FrameProbe3` |
| FT-02b 断连后重建 | 旧会话 destroy → 工厂重开 → initialize → `tools/list` | 旧 pid 消失 | 无 | `SUCCESS` | — | `hasDeviceSerial=true`、`hasError=false` | **PASS** | `McpSessionRebuildTest#rebuildAfterDisconnectYieldsUsableSession:139`；`RB1-DUMP pid1=30404 pid2=31144 newErrLines=9`（r6b）；`RB5-DUMP pid1=24216 pid2=24036`（r6b） |
| FT-02c 主码零自动重试（固格） | 反射尺＋`holder.acquire()` 返回 null 的失败态路由 | — | 无（单次定终态，不循环） | `DENIED`／`BACKEND_FAIL` 原样 | `4030` | 不漂移 | **PASS** | 守卫 G-22（`for/while` 紧邻 retry/reconnect 代码区命中 **0**）＋ `McpToolTurnRouterR2Test:67,78`；`McpDialogBridgeHolder` diff **0 行**（G-20b） |
| FT-03a 服务端中途死 | 键 `-Dd61.test.die-after-ms`（r6 现值 9000）＋父侧 `Process.waitFor(timeout)` 有界观测 | **7** | 无（观测面为 exit，不抛） | — | — | — | **PASS** | `McpServerRestartE2eTest#serverCrashMidSessionIsObservableByExitCode:66`；`RS1-DUMP exited=true exitCode=7 waitedMs=9499 diagHasDeath=true` |
| FT-03b 服务重启复通 | `ProcessHandle.of(pid).destroy()` 终止旧子进程 → 新 spawn | 旧 **—**／新存活 | 无 | `SUCCESS` | — | `hasDeviceSerial=true`、`hasError=false`、`protocol=2024-11-05` | **PASS** | `#negotiationEvidenceAfterRestart:197`；`RS6-DUMP pid1=16696 goneAfterDestroy=true pid2=28552 elapsedMs=3705`；重启后协商件 `protocol\d61-rebuild-negotiation.json`（`restartAfter`） |
| FT-04a 脏帧入站 L1（五值） | 内存管道逐值写 `plain`／`empty`／`nojsonrpc`／`badid`／`huge`（每值一个新服务实例） | — | 非 JSON 族：无异常无应答（读环静默终止）；`nojsonrpc`：无异常且**被受理** | — | — | 非 JSON 族 `frames=1 sample=<<READER-CLOSED>>`；`nojsonrpc frames=2` 应答 `id=9` | **PASS**（实测形，非预期形） | `McpMalformedFrameTest#l1FiveDirtyValuesBehaveAsMeasured:74`；`MF1-DUMP` 五行；`d61-frame-probe2-transcript.txt` |
| FT-04b 脏帧入站 L2（真子进程 stdin） | 经 transport 持有的 `OutputStream` 写 stdin；含「脏帧置于 `initialize` 前」序 | 子进程**一律不退出** | 脏帧后 initialize 永不返回 → `java.lang.RuntimeException` | — | — | 全轮 stdout **0 个 `"error"` 帧**；子进程 stderr 见 `JsonParseException: Unrecognized token 'this'`／`IllegalArgumentException: MCP requests MUST have an ID that is either a string or integer` | **PASS**（A-100 L2 可行性定案：成立） | `#l2RealChildNonJsonFrameFailsClosed:166`／`#l2RealChildAcceptsFrameWithoutJsonrpcMember:188`／`#l2DirtyFrameBeforeHandshakeBlocksInitialize:211`；`MF5-DUMP frames=0 alive=true stdoutHasError=false`、`MF6-DUMP lenient=true followup=true`、`MF7-DUMP framesBeforeInit=0 alive=true`；v2 转录 `d61-l2-probe-transcript-v2.txt` |
| FT-04c 服务端反向脏输出 | 键 `-Dd61.test.bad-frames=plain\|partial\|nonobj` | — | `plain`→后续请求超时 `java.lang.RuntimeException`（SDK 面）／探针面 `reactor.core.Exceptions$ReactiveException`；`partial`→应答**粘连** | — | — | 垃圾行原样可见；粘连样本 `RS4-DUMP glued={"jsonrpc":"2.0","id":{"jsonrpc":"2.0","id":4343,…` | **PASS** | `#outboundGarbageIsVisibleAndServerKeepsServing:123`／`#tornFrameGluesFollowingResponse:142`／`#sdkClientFailsOnOutboundGarbageWithoutSilenceOrCrash:162`；`RS5-DUMP elapsedMs=6017`；`d61-restart-probe-transcript.txt` |
| FT-04c′ 载荷层对照（正向） | 结构合法帧／未知工具名／未知通知 | — | 未知工具→回 **error 帧**且链路存活；未知通知→无应答 | — | — | `MF3-DUMP errorFrame={"jsonrpc":"2.0","id":300,"error":{"code":-32602,"message":"Unknown tool: invalid_tool_name","data":"Tool not found: no_such_tool_d61"}}` | **PASS** | `#reverseValidFramesAreAllAnswered:105`／`#reverseUnknownToolCallYieldsSpecErrorFrame:123`／`#reverseUnknownNotificationIsSilentAndHarmless:148`；`MF2-DUMP` |
| FT-04x 不外溢尺 | 脏帧字面量与内容不得进 stdout／主码 | — | — | — | — | `MF8-DUMP writes=ok/IOException/IOException outboundFrames=1`（脏值零回显） | **PASS** | `#dirtyPayloadNeverLeaksIntoOutboundFrames:231`；`#dirtyFrameLiteralsStayOutOfMainCode:255`；`MF9-DUMP mainFiles=413 needles=3 hits=0`（G-21） |
| FT-05a 错误输出信道纯净 | 全链路（stdio 子进程） | — | — | — | — | 主码包 `System.out.`／`printStackTrace()` 代码区命中 **0** | **PASS** | 守卫 G-23；`GS9-DUMP scannedFiles=21 systemOut=0 printStackTrace=0`；`#stdoutChannelStaysPureInMainPackage:344` |
| FT-05b 关闭三证合取 | `closeGracefully()` 臂 | — | — | — | — | 三证：`boolean=true` ∧ `awaitForExit` 有界返回 ∧ `ProcessHandle.of(pid)` 复查空 | **PASS** | `#realChildExitsAfterGracefulClose:323`；`GS8-DUMP pid=29204 goneAfterClientClose=true`；承 `McpClientDisconnectTest` 6 例 |
| FT-05c 健康快照形态 | `McpConnectionHealthProbe#describe`（A-101，封闭六键） | — | — | — | — | `GS1-DUMP [d61-mcp-health] state=INITIALIZED protocolVersion=2024-11-05 serverInfo=d61-local-server:1.0.0 childPid=27780 alive=true initOk=true pingRttMs=4 probeFailed=none`；`GS3` null→`state=NULL_CLIENT childPid=-1 alive=unknown`；`GS5 closed`→`state=NOT_INITIALIZED alive=false` | **PASS** | `#snapshotOnLiveSessionReportsReadyShape:131`／`#snapshotKeyOrderMatchesContractAndWritesNoStdout:159`／`#nullSessionProducesClosedShapeWithoutThrowing:189`／`#absentPidReportsAliveFalse:198`／`#probeDistinguishesLiveFromClosedSession:216` |
| FT-05d 关停钩子（A-102） | 同包直调 `McpLocalServerMain#shutdownOnce` ×2；真进程 `destroy()`／`destroyForcibly()` 对照 | `destroy` 臂 exit 非 0（Windows `TerminateProcess` 形） | — | — | — | 顺序与幂等：`GS6-DUMP begin=1 end=1 skip=1 protocolFail=0 assemblyFail=0`；源码尺 `GS7-DUMP hookCount=1 protoIdx=3373 containerIdx=3660 lastExitIdx=1933 bodyLen=904` | 直调臂 **PASS**；真进程触发臂 **NOT RUN**（原因见 §5） | `#shutdownOnceIsIdempotentAndOrdered:245`／`#shutdownOrderAndSingleHookArePinnedInSource:284`；`d61-kill-semantics-transcript.txt`＋三个 `killprobe-stderr.*.txt` |

**逐类结果（r6 与 r6b 两次独立全量一致）**

| 新建件 | 展开执行数 | r6 | r6b |
|---|---|---|---|
| `McpTransportDecisionTest` | 13 | 0F／0E | 0F／0E |
| `McpSessionRebuildTest` | 7 | 0F／0E | 0F／0E |
| `McpMalformedFrameTest` | 13 | 0F／0E | 0F／0E |
| `McpGracefulShutdownTest` | 9 | 0F／0E | 0F／0E |
| `McpServerRestartE2eTest` | 6 | 0F／0E | 0F／0E |
| **合计** | **48** | **48 执行／0F／0E** | **48 执行／0F／0E** |

---

## 3. 五层计数分列汇总（C22 交付面）

| 层 | 本代实测取值集合（逐字） | 出现臂 | 禁做事项（已守） |
|---|---|---|---|
| ① exit 码 | `7`（`die-after-ms` 自杀形）；SDK 侧 `Process.destroy()` 后 exit 非 0（Windows destroy 属 TerminateProcess 形，钩子不触发） | FT-03a／FT-05d | 未把 exit 码当作关停成功证据（关停判据＝FT-05b 三证） |
| ② SDK 异常类名 | `java.lang.RuntimeException`（握手／调用超时的统一外壳）；`java.util.concurrent.TimeoutException`（cause）；`reactor.core.Exceptions$ReactiveException`（探针面，出站垃圾）；`java.io.IOException: Read end dead`（关停后写）；SDK 子进程内 `JsonParseException`／`IllegalArgumentException`（stderr） | FT-01／02／03／04 各族 | 未由异常名反推 `ToolOutcome` 或 deny-code |
| ③ `ToolOutcome` | `SUCCESS`（慢服务端仍成功、重建后、重启后）；`DENIED`（重建后越权、伪造身份）；`EMPTY`／`INVALID_ARGS`／`TIMEOUT`／`BACKEND_FAIL`／`DISABLED` 承 D60 冻结值原样，本代未改写（DoD-11） | rb1／rb6／rb7／rs6／x 族 | 协议层故障臂（脏帧）不填本层 |
| ④ deny-code | `4030`（现值取自 `AccessProperties#denyCode`，未写死） | `RB6-DUMP afterOutcome=DENIED afterCode=4030` | 未由 ②反推 |
| ⑤ payload `code` 位 | `isError=false`（正向）；error 帧 `code=-32602`（未知工具，规范码）；`hasError=true`＋零伪造回显（rb7） | MF3／X54／X56／RB7 | 未由 error 帧名反推 payload 语义（D256） |

---

## 4. 红项归因（不写入通过）

### 4.1 `McpClientTimeoutTest`（迁入件）—— r6 现 2 Error／r6b 现 4 Error／隔离复跑 1 Error

失败臂固定落在使用 `slowChild` 的四臂（`callToolTimesOut`、`timeoutElapsedBounds`、`fastToolStillSucceeds`、`repeatedTimeoutsStable`），未落在 300 ms 臂与 12 s 臂。

- 机制（实测闭合，非推测）：`slowChild` 把 request 窗定为 `Duration.ofMillis(4000)`（`McpClientTimeoutTest:46`），而本机子进程冷启现值为 **4.09～4.20 s**（`X51-DUMP initMs=4092`／隔离复跑 `initMs=4092`；前代在册 4296／3933／3812 ms）→ **握手本身**在 request 窗内到点，SDK 抛 `Client failed to initialize by explicit API call`，`TimeoutException … within 4000ms` 为 cause。属 D223／S185（冷启带贴边）同族。
- 与本代改动无关的三条独立证据：① 该件 spawn 的是 **`McpTestServerMain`**（L47/L58/L83），本代主码增量只动 `McpLocalServerMain` 与新增 `McpConnectionHealthProbe`，不在该链路上；② **D60 零改动对照**同源件同样 `7 run／1 error`（`mvn-r2-d60-control-timeout.txt`）；③ r6 与 r6b 同一份代码给出 **2 与 4** 两种 Error 数（次数不稳定＝负载敏感特征，非代码确定性回归）。
- 反证（本代质量）：同一次 JVM 合跑内，本代新建 **48 例 0F／0E**（且 r6／r6b 两次独立复现）。
- 处置：**未修改迁入件**（§6.5 迁入规程＝仅代际字面替换；DoD-9 迁入零语义回归）。建议修复值留待用户授权或 D62：把 `slowChild` 的 request 窗由 4000 ms 提到 ≥9000 ms（本代新件统一取 12000 ms，见 S185 正解）。当前态登记为**环境态红**，不得计入通过。

### 4.2 门控臂 15 例（`McpProductionRealProcessR2Test` 13／`McpProductionDialogE2eR2Test` 2）

- r6／r6b 全量为 **Skipped**（键位未开，与 r1 同形，非新增）。
- r1b 开键实跑：**12 PASS／3 FAIL**。三红＝`seededHistoryHitsThroughGovernance`（期望 SUCCESS 得 DENIED）／`adminWildcardBinding`（期望 EMPTY 得 DENIED）／`disconnectFailsClosed`（期望 SUCCESS 得 DENIED），件内自打印 `P2-DUMP outcome=DENIED code=4030 message="会话不存在或无权访问"`。
- 只读 DB 探针定性（`D61DbGateProbe.java`；起点 `d61-db-gate-probe-transcript.txt`、终态 `d61-db-gate-probe-transcript-r6.txt`）：MySQL `9.7.0-commercial` 可连、`one_auth_principal` 8／usable 4／disabled 2 与起点恒等；`chat_session` 2604／`chat_message` 5168 存在且可查询，但 `session_id LIKE '%r2e2e%'` **0 行**（d59/d60/d61 三代夹具 id 均为 0）→ 命中五种 BLOCKED 成因中的**「无数据」**一类，非语义回归。
- 处置：任务书 §10.2 明令只 SELECT／禁 DML，本代未注入夹具、未放宽期望。三例判 **FAIL（成因已定性）**；门控臂全绿需另批一次「D61 夹具 seed／unseed（`chat_session`／`chat_message` 最小 INSERT＋DELETE）」授权。

---

## 5. NOT RUN（不得描述为通过）

| 项 | 状态 | 原因／替代证据 |
|---|---|---|
| FT-05d 真进程触发 shutdown hook | **NOT RUN** | 实测依据：`D61KillProbe` 两臂 A-destroy／B-forcible 均 `hookRan=false`（Windows `Process.destroy()` 属 TerminateProcess 形，不经 JVM 钩子；转录 `d61-kill-semantics-transcript.txt`＋三个 `killprobe-stderr.*.txt`）。替代证据＝同包直调 `shutdownOnce` 的幂等与顺序尺（GS6／GS7）＋源码单钩子尺。 |
| `taskkill` 形态（C 臂） | **NOT RUN** | `taskkillExit=128`（子进程参数构造错，未取得结论）；不追加尝试（同一动作 3 次失败且无新证据即停纪律）。 |
| 门控臂 15 例全绿 | **NOT RUN（本代不可达）** | 需 DML 授权（§4.2）；r6 未开键故为 Skipped。 |
| `McpClientTimeoutTest` 关闭态全绿证据（241/0/0/15） | **未取得** | r6＝2 Error、r6b＝4 Error；归因见 §4.1。 |
| D61 主码端到端 HTTP/其他传输 | **NOT RUN（本代不做）** | C17／TD-01：唯一传输＝stdio；非-stdio 在构造期即拒（`TD3-DUMP` 六值全抛 `IllegalStateException`）。 |
| §16 四条外链 fetch 复验 | **NOT RUN** | 出件期结论沿用，本执行轮未联网复验；本代全部判据来自代码实测与 javap。 |

---

## 6. 已知边界与移交 D62

1. 迁入件 `slowChild` 定标贴边（§4.1）——移交 D62 或按授权即时修窗；本代不动前代测试语义。
2. 门控臂夹具无数据（§4.2）——需 seed/unseed 授权；D62 首格应先做「夹具在册性」只读预检再开键。
3. Windows 关停钩子语义：`destroy()` 不触发 JVM 钩子＝**本平台的关停保证只能落在「显式调用 `shutdownOnce`＋容器/装配收口」**，不能依赖外部 kill；该结论影响 D62 的运维预案设计。
4. 脏帧行为归因到 SDK 版本 `mcp-core 0.18.3`（`io.modelcontextprotocol.sdk`）：非 JSON 族**静默断链、不回吐 error 帧**、缺 `jsonrpc` 成员**宽松受理**，均为该版本实测形；升级 SDK 须重跑 FT-04 全族。
5. `docs\temp_docs\D61\` 全部临时件按用户参数④保留，未删除；本轮误建于仓根的一个 0 字节文件 `1`（重定向语法误写产生，非用户件）已回收删除，登记入 §18。

---

## 7. 证据件指针

| 内容 | 位置 |
|---|---|
| FT 逐臂原语转录 | `docs\temp_docs\D61\d61-frame-probe2-transcript.txt`／`d61-l2-probe-transcript-v2.txt`／`d61-frame-probe3-transcript.txt`／`d61-restart-probe-transcript.txt`／`d61-hang-probe-transcript.txt`／`d61-ping-probe-transcript.txt` |
| 关停语义探针 | `d61-kill-semantics-transcript.txt`＋`killprobe-stderr.*.txt`＋`killprobe-classes\` |
| 全量跑测 | `mvn-r6-full.txt`／`mvn-r6b-full.txt`／`mvn-r6-timeout-isolated.txt`／单件 `D61\D61_MCP_FATT\target\surefire-reports\com.zl.d61.mcp.*.txt` |
| 守卫七尺 | `docs\evidence\D61\r01\logs\guards-transcript.txt`（G-19…G-25 全 PASS；源件 `docs\temp_docs\D61\guards-transcript.txt` 同字节） |
| 契约闭合 | `docs\evidence\D61\r01\contracts\d61-fault-contract.md`（C17–C22 逐条） |
| 传输决策 | `docs\evidence\D61\r01\transport\transport-decision-record.md`（TD-01…TD-06） |
| 协商与重建证据 | `docs\evidence\D61\r01\protocol\d61-rebuild-negotiation.json`（`sessions[]`／`rebuildAfter`／`restartAfter`）；`client-negotiation.json`（31 532 B，r1 生成） |
| 时序图 | `docs\evidence\D61\r01\sequence\d61-fault-sequence.md`（三张 `graph TD`＋文字时序） |
| DB 对账 | `d61-db-gate-probe-transcript.txt`（起点）／`d61-db-gate-probe-transcript-r6.txt`（终态，计数恒等） |

注：mvn 与探针转录中的中文段可能被控制台 GBK 码页损坏（S166 在册），关键判定行一律以 ASCII 键值对与 `Tests run:` 行为准；`L2` v1 转录因判别力缺陷（S183）**不得引用**。
