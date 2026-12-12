# D59-R01 客户端契约闭合件（C1–C9 冻结册 × 实测回填）

> 代际：M5-Java / D59「Spring AI MCP Client 集成」；权威源=任务书 §3 契约冻结册（L164–L265）。
> 口径：逐字字段全部取自**实测帧/实测异常 dump**（run1–run7 日志在册），无一条凭 SDK 记忆填写（S133）。
> 状态三态：PASS=已执行并通过 ／ FAIL=已执行未过 ／ NOT RUN=未执行。

## §A C1–C9 闭合表

| 契约 | 冻结判据（摘要） | 落点测试 | 实测结果 | 状态 |
|---|---|---|---|---|
| C1 | 默认态恰 1 支／开启态恰 2 支；表外名零进入；未知工具信封 `Unknown tool: invalid_tool_name` | #1 c1.x／#3 r3.3／#10 f10.x／#11 | tools/list 集合={d59_one_line_runtime_status, get_device_status}（开启态）；关闭态集合={d59_one_line_runtime_status}；未知名走 `Unknown tool: invalid_tool_name` 等值尺→DISABLED | PASS |
| C2 | 五态状态机；INITIALIZED 判据 protocolVersion="2024-11-05"（D151 恒值禁"协商最新"表述）+serverInfo d59-local-server:1.0.0；CLOSED 后调用抛异常（R2）；INIT_FAILED exit=2 且耗时<requestTimeout（R4） | #2 l3/l5／#3 r3.1/r3.2／#4 d4.x | 全行实测在册；exit=2 真实退出码取证（l5 直接 ProcessBuilder 复用 serverParameters argv） | PASS |
| C3 | 四层超时分层禁混用；硬尺 client<server（12s<20s）；超时异常 R1 先 dump 后 assert | #1 键位矩阵／#5 x5.x | 测试定标 request=4000ms/slowms=9000ms/init=15s（D223 实测修正：0.18.3 initialize 响应等待受 requestTimeout 约束）；R1 逐字见 §B | PASS |
| C4 | closeGracefully 返 true；awaitForExit 收口（禁 sleep 代替）；错误信道 getErrorSink+setStdErrorHandler；断连后调用抛异常不静默（R2） | #4 d4.1–d4.6 | close=true；子 pid 消失（ProcessHandle 交叉）；R2 逐字见 §B；二次 close=true/true（D46-DUMP） | PASS |
| C5 | 三形态分别可复现（入口不存在／拒启 exit=2／中途死）；共性禁挂满 12s+无输出、禁裸 NPE（SDK 包装缺失→D 号） | #6 u6.1–u6.7 | 三形态全复现：R3 完整 RuntimeException→IOException CreateProcess error=2 包装链；R4 elapsedMs=5013；中途死 errorSink=3 行（U65-DUMP）；裸 NPE 例外=awaitForExit(process==null)→登记 **D224-1/DEF-AE** | PASS（含偏差声明） |
| C6 | 服务端 addTool/removeTool/notifyToolsListChanged 两次通知；客户端 toolsChangeConsumer 补线（G-c1）；只断集合差集禁断序/禁断恰好 1 次 | #7 c7.1–c7.9 | 变化前后集合差集={d59_test_temp_probe} 入册与删除各恰等；实测 settle=1 记为**实测事实非契约承诺**（任务书原文条款）；重载保持既有签名零变化（l1 反射尺） | PASS |
| C7 | principal 仅两通道；夹具全内存禁 INSERT；DENIED 原样透出不降级；七值含 DISABLED 逐值闭合；MCP 路径同受 ToolGuardConfigurer 守卫 | #8／#9 auth 族 | DENIED→(DENIED,4030) 原样；principal 全内存（G-8 DB 只读）；invokers 单源六处 put 零扩大（i6 尺=6 命中，`ToolExecutionService:301/:206-222`） | PASS |
| C8 | 键位仅 app.mcp.* 扩张（5 新键）；spring.ai.mcp 0 行；顶级 app: 唯一 | #1 矩阵＋G-4 尺 | yml 现值 5 键在册（env 双形态）；`spring.ai.mcp` 命名空间全文命中 **0 行** | PASS |
| C9 | 七值映射逐行闭合；传输层失败统一 BACKEND_FAIL；**禁回落 local 直连**（fail-closed） | #10 f10.1–f10.10／#11 | mapTransportFailure 实测语义=仅 message 等值 SDK_UNKNOWN_TOOL_MESSAGE→DISABLED、其余一律 BACKEND_FAIL（D227 重定形"已关闭会话"臂）；f10.10 探针尺=桥接失败路径 `mockingDetails(probeHistory).getInvocations()==0` 实测零进入 | PASS |

## §B R 系逐字定稿（全取自 run 日志 dump 行）

| 号 | 场景 | 实测逐字 | dump 出处 |
|---|---|---|---|
| R1 | requestTimeout 触顶（x5.2，4000ms 尺） | `reactor.core.Exceptions$ReactiveException: java.util.concurrent.TimeoutException: Did not observe any item or terminal signal within 4000ms in 'source(MonoDeferContextual)' (and no fallback has been configured)` | run5 `R1-DUMP` |
| R1a | 握手超时显式 API（x5.0，300ms 尺） | `java.lang.RuntimeException: Client failed to initialize by explicit API call` | run5 `R1A-DUMP` |
| R2 | close 后 callTool（d4.3/f10.9） | `java.lang.RuntimeException: Client failed to initialize calling tool`（ping 变体：`…initializing pinging the server`，D44-DUMP） | run5 `R2-DUMP` |
| R3 | javaExe 不存在（u6.x） | 同步面 `java.lang.RuntimeException: Client failed to initialize by explicit API call`；异步面 `reactor.core.Exceptions$ErrorCallbackNotImplemented: java.lang.RuntimeException: Failed to start process with command: [argv…]` → `Caused by: java.io.IOException: Cannot run program "C:/d59-nonexistent/java-nope.exe": CreateProcess error=2, 系统找不到指定的文件。` | run5 日志 |
| R4 | 服务端拒启 exit=2（u6.x） | `elapsedMs=5013`＋R1a 消息——**未挂满 12 s**，C2 判据成立 | run5 `R4-DUMP` |
| 附 | describe-after-close | `state=NOT_INITIALIZED initialized=false closed=true` | `D45-DUMP` |
| 附 | 二次 close | `first=true second=true` | `D46-DUMP` |
| 附 | f10.9 已关闭会话 | `outcome=BACKEND_FAIL code=5000 ex=java.lang.RuntimeException` | `F109-DUMP` |
| 附 | f10.7 无信封（D228） | `noEnvelope outcome=BACKEND_FAIL code=null` | `F107-DUMP` |
| 附 | D229 破案帧 | 空参快拒 `isError=true {"error":"invalid-arguments","violationCount":1,…}` fastMs=120；补 scope=app 后 `isError=false content0={"tool":"one_line_runtime_status","scope":"app",…}` fastMs=88 | run4/run5 `X54-DUMP` |

**措辞偏差登记**：R2 消息面为 "Client failed to initialize calling tool"——SDK 内部把
CLOSED 态复用 initialization-guard 措辞，与语义态"已关闭"不一致；C2"CLOSED 后必须抛异常"
的**行为**成立，**消息文本**以实测为准登记（禁按语义改写逐字段）。

## §C 本代 D 号索引（全文见 defects register）

D220（A-74 改判不引 starter·DECISION）｜D221（帧字节对账→语义自洽·TEST-ADJ）｜
D222（Bridge valueOf(null) NPE·主码 FIXED）｜D223（initialize 受 requestTimeout 约束）｜
D224（transport 两 unset 态 NPE/订阅限，含 -1/-2/-3 三子项）｜D225（Bridge javadoc 纠偏）｜
D226（#9 a4/a9 前提失实修正）｜D227（callTool 惰性补连→fail-closed 臂重定形）｜
D228（McpError null 信封构造 NPE）｜D229（OneLine scope 必填）。
S 号新增：S147（close→await 恒序）、S148（慢兄弟排队触顶模型）、S149（await 仅限已 spawn 臂）。

## §D DEF-AE｜契约共性禁止 vs SDK 实际行为分叉声明

**分叉点**：任务书 C5 共性禁止明文"**不得**抛裸 `NullPointerException`（SDK 包装缺失即登记
为 D 号偏差）"，但实测 MCP SDK 0.18.3 存在两处裸 NPE 面（无包装）：

1. `StdioClientTransport#awaitForExit()` 在 `process==null`（未 spawn 会话）时裸 NPE
   ——**登记 D224-1**；本代处置=测试侧纪律约束（S149：await 仅限已 spawn 臂；run5 实证
   #2 误用 3 处摘除），**不改 SDK、不伪造包装**。
2. `getErrorSink()` 为 unicast Flux——二次订阅抛 IllegalStateException，stderr 收集器
   （`setStdErrorHandler`）为唯一可靠错误信道——**登记 D224-2**；C4"错误信道"行的
   实现面以收集器为准。

**裁决**：以上属 SDK 行为面偏差，本仓以"使用侧约束 + 登记"闭合，不申报为产品缺陷修复；
DEF-AE 分叉集合继承 DEF-AB/AC/AD（历代分叉册），本号为首个 **SDK 裸异常面** 分叉。

## §E 承前对账口径（DEF-AE 附带声明）

- C1"未知工具信封 `-32602`"与 C9"INVALID_ARGS `-32602` 族"：本代实测**工具执行面**的
  参数错误以 **isError 帧内业务 JSON**（`invalid-arguments`）呈现（D229 帧），非 JSON-RPC
  -32602 信封；-32602 仅协议层结构错误出现（D202：SDK 注册表先挡 provider miss，-32602
  线路在本仓不可达定稿）。两口径**禁互洗**（承 D58 契约"本仓 IAE 透 -32603 与规范 -32602
  禁互洗"条款）。
- C6"恰好 1 次通知"：实测 settle=1 按任务书原文以"实测事实"记录，不构成契约承诺。

## §F run 汇总与终账

- run1：93 例 74绿/4F/15E（修前首跑）。run3：#6/#7/#9/#10 绿、#5 2F。
  run4（#5 单类）：7 例 1F→D229 破案。run5：95 例 92绿/0F/3E（唯一 3E=#2 await 误置，
  已摘除登记 S149）。run6：编译期拦停（r3.11 新臂两处 API 失配，修复后并入 run7）。
- **run7（终版全量口径）：待收——本件 §F 终账行以 run7 日志现算回填**。
## §F 终账（回填 · run11 收口）

- **终版全量**：run11（含 r3.11 十键 negotiation 新臂 + D231 reap 修后代码）= **96/96 全绿 BUILD SUCCESS EXIT=0**；run8=96/96（口径恒等复跑）；两轮恒等。
- **surefire 双口径**：surefire 96 = @Test 现算 96（逐类 9/12/8/6/8/11/7/7/10/9/9 十一类）；类数=11；支撑件（Fixture/GuardSourceScanner/McpTestServerMain）@Test=0 不计。DoD-11 闭合。
- **D231 收口实证**：run10 归因普查（#4=2/#10=1/其余 0）→ reapStrayD59Children 四臂 → run10b 15/15 全绿 + REAP-DUMP[d4.3=1,d4.4=1,f10.9=1,f10.10=0] + POST WMI=0；收工终扫 WMI=0。
- **negotiation**：protocol\client-negotiation.json 已由 run11 刷新为 10 键版（capturedBy 规范逐字串/source/frame_sha256 64hex/capturedAt 在册）。
- **boot 双臂（A-78）**：默认态不装桥 + 开启态 Started 8.021s + 假通负向拒启 IllegalStateException 逐字在册（logs\boot-dual-arm-r01.txt）。
- **DB G-8**：开工/收工同值全命中（PG d59_vector_store ROWS=0 禁写兑现）。
- **守卫 G-0..G-12**：14 件全 PASS（口径裁定 S153/S154/S155/S156 在册）。
- **mvn 现算**：test 轮次 run1,2(中止),3,4,4b,5,6(compilefail),7,8,9,10(compilefail),10b,11=13 调用 + dependency:build-classpath 1 + dependency:resolve 3（基线期）=17；超 10 上限=缺陷排查轮如实登记（D224/D228/D229/#2/S150/D231 六案定位成本）。
- **正名**：本件自 records\d59-client-contract-r01.md 迁移至 contract\mcp-client-integration-contract.md（任务书 §10.1）；records 原件留迁移注记。
