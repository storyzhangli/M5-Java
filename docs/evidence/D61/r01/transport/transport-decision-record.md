# D61 传输决策记录（TD-01…TD-06）

版本：1.0（2026-12-14）　适用范围：`D61/D61_MCP_FATT`，包根 `com.zl.d61`
依据：任务书 §6.1（"只写不实现"的正解）、§11.4（本册结构）、§3.2 C17（冻结条款）
执行轮取数：〔T1〕`docs\temp_docs\D61\mvn-r3-r4-retry1.txt`、〔T2〕`docs\temp_docs\D61\mvn-r3-r4-retry2.txt`、〔G〕`docs\evidence\D61\r01\logs\guards-transcript.txt`

**本代结论一句话**：传输面**零实现扩张**——唯一合法传输仍是 `stdio`，本代只补"写决策"与"加尺防回退"两件事，新增尺全部落在 `McpTransportDecisionTest`（8 个 `@Test`／展开 13 执行数，全 PASS）与守卫 **G-19**（PASS）。

---

## TD-01 本代唯一传输＝stdio（进程边界即信任边界）

| 列 | 内容 |
|---|---|
| 背景 | D57 起本线 MCP 只走子进程 stdio：客户端在主进程内 `ProcessBuilder` 拉起服务端主类，工具调用即跨进程边界。`application.yml` L53 注释与 L70-71 键位明确"本代仅 `stdio`，取其它值 fail-fast" |
| 备选项 | ①`sse`；②`streamable-http`；③`stateless`（HTTP 系三支）；④自定义传输 |
| 判据 | `McpLocalSpec.TRANSPORT_STDIO` L39；`McpLocalProperties#validate()` L301-305（唯一硬门禁）；`McpLocalConfigurationValidator` L16-19 javadoc＋L37-39（启动即拒，不看 `enabled`）；测试 `td1`/`td2`/`td3`/`td4`〔T1〕 |
| 实测 | 六脏值（`sse`／`streamable-http`／`websocket`／`http`／`tcp`／空串）全部 `java.lang.IllegalStateException`，消息原样回显实际取值〔T1〕TD3-DUMP；工厂构造期同点同码〔T1〕TD4-DUMP；argv 中固定注入 `-Dd61.mcp.transport=stdio`〔T1〕TD5-DUMP |
| 结论 | **维持 stdio 唯一**，不新增任何传输实现（含注释保留形态，G-19 尺覆盖） |
| 失效条件 | 见 TD-06 |

## TD-02 SDK 另两重载（streamable／stateless HTTP 系）不实现

| 列 | 内容 |
|---|---|
| 背景 | `McpLocalServer` L27-31 原文已录两条硬约束：官方安全语义——HTTP 系传输**默认公开未认证端点**，Stdio 不存在该议题；本工程实测落差——D154 登记的 servlet-api 依赖缺口 |
| 备选项 | ①实现 `McpStreamableServerTransportProvider`；②实现 `McpStatelessServerTransport`；③只在文档与守卫层"封口" |
| 判据 | G-19 主码类名命中尺（先剥注释、`\b` 词界）；`McpServer.sync(` 调用点唯一性；pom 无 HTTP 传输构件 |
| 实测 | 〔G〕`G-19 PASS`：四类实名＋词界 `sse` 代码区命中 **0**（raw 口径的 26 处 `sse` 全在注释——`ChatStreamController`／`SsePayloads`／`McpLocalConfigurationValidator` L12 等）；`McpServer.sync(` 代码区 **1**（`McpLocalServer.java` L166）、测试树 **1**；〔T1〕`td8` `forbiddenHits=0 syncSites=1` |
| 结论 | **选 ③**：写决策＋加尺，不实现。引入第二传输等于推翻本代 DoD 与 C17，属跨代契约变更（需单独授权，本代不申请） |
| 失效条件 | 需跨机访问，或需多客户端并发会话，或 SDK 弃用 `StdioServerTransportProvider`——三者任一即重开议题，届时先解 servlet-api 落差与鉴权面设计 |

## TD-03 不引 `spring-ai-starter-mcp-*`（装配位议题）

| 列 | 内容 |
|---|---|
| 背景 | 模块 pom 注释逐字记录：早期"离线仓 0/14"断言已被 R02 联网实测推翻，但**本代仍零引用**；D59 的 **A-74 改判**（全链零 starter）在册为既有裁决 |
| 备选项 | ①继续手写装配（现状）；②引 starter 换自动装配 |
| 判据 | G-20 零依赖尺（两 pom `git diff --numstat` = 0）；yml 无 `spring.ai.mcp` 键位（G-25） |
| 实测 | 〔G〕`G-20 PASS` 两 pom 差异 **0 行**；`G-25 PASS`：`app:` 顶级唯一=1、`spring.ai.mcp` **键位命中 0**（yml L49 的 `spring.ai.*` 字样属注释，已按 S189 剥注释口径公示 INFO 行）、`health`/`shutdown`/`graceful`/`reconnect` 键位命中 **0** |
| 结论 | **选 ①**：装配仍由 `McpLocalConfiguration`／`McpServerProductionAssembly` 手写，本代不因"接入更省事"改判 A-74 |
| 失效条件 | 若未来必须与官方 starter 生态共（例如对外提供 streamable HTTP），须与 TD-02 同批裁决，并先解鉴权面设计 |

## TD-04 依赖最小面（仅 mcp-core ＋ mcp-json-jackson2）

| 列 | 内容 |
|---|---|
| 背景 | SDK 版本 `io.modelcontextprotocol.sdk:mcp-core:0.18.3` 由父 pom 治理；JSON 入口收口在 `McpJsonDefaults`（禁 `new` 具体实现） |
| 备选项 | ①保持最小面；②为健康检查加 actuator/micrometer（C21 禁）；③为传输扩展加 spring-web/webmvc 构件 |
| 判据 | 〔G〕`G-20`／`G-23`；测试 `td2`（pom 无 HTTP 传输构件字面）、`td7`（主码包 import 面尺） |
| 实测 | 〔T1〕`td7` `pkgFiles=21 rejectedScanned=5`——mcp 主码包 21 个 java 件，扫描 5 类禁用构件字面命中 0；〔T2〕`gs9` `scannedFiles=21 systemOut=0 printStackTrace=0`；〔G〕`G-20 PASS` pom 零改动 |
| 结论 | **选 ①**：健康探针（A-101）以纯静态工具件实现，零 bean、零端口、零依赖新增 |
| 失效条件 | 出现"必须暴露 HTTP 健康端点给外部编排系统"的真实运维需求，且 A-101 备选（引 actuator）获单独授权 |

## TD-05 客户端进程形态（manual 拉起＋三重阻塞开关＋exit 四档）

| 列 | 内容 |
|---|---|
| 背景 | 服务端主类 `McpLocalServerMain` L23-29 原文与 L57-93 实现：`enabled`／`transport`／`device-tool.enabled` 三重键；配置非法一律拒启并给明确 exit 码 |
| 备选项 | ①manual 拉起＋fail-fast（现状）；②懒加载拉起；③容器优雅关闭（`server.shutdown: graceful`） |
| 判据 | `McpLocalClient#serverParameters` argv 构造；`System.exit` 档位；shutdown hook 数量与位置 |
| 实测 | 〔T1〕`td5` argv 全序列：`-cp <cp> -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Dd61.mcp.enabled=true -Dd61.mcp.transport=stdio <extras> <mainClass>`；〔T2〕`gs7` `lastExitIdx=1933 < hookIdx`（钩子注册在四档 exit 之后）；`gs7` `hookCount=1`；自杀注入臂 `exitCode=7`〔T2〕RS1-DUMP；`disabled → System.exit(2)`〔P4〕 |
| 结论 | **选 ①＋A-102 推荐**：保留 manual 拉起与四档 exit，仅新增**一个**幂等 shutdown hook（与 main 中断路径共用 `shutdownOnce`）。**拒绝备选 ③**：本进程 `WebApplicationType.NONE`，`server.shutdown: graceful` 对非 Web 子进程无效，属误导性配置（D263 实测 yml 无该键） |
| 失效条件 | 若服务端改为 Web 形态（与 TD-02 绑定），优雅关闭键位才成为可谈项 |

## TD-06 何时必须重开传输议题（失效条件汇总）

| 触发条件 | 现状态 | 重开前必须先解 |
|---|---|---|
| 需跨机访问 MCP Server | 不成立（本机 stdio） | servlet-api 落差（D154）；鉴权面设计（HTTP 系默认公开未认证端点） |
| 需多客户端并发会话 | 不成立（单主进程单会话工厂） | 会话隔离与身份透传矩阵（承 D60 §4 残余窗口，移交 D62 裁决） |
| SDK 弃用 `StdioServerTransportProvider` | 未发生（0.18.3 在册） | 版本升级属依赖变更，需单独授权（AGENTS §3.4） |
| 外部编排系统要求 HTTP 健康端点 | 不成立（A-101 以探针件满足） | 引 actuator 与"零网络端口"DoD 的冲突裁决（A-101 备选） |

**本代不做清单（越界即需重新授权）**：第二种传输、任何依赖新增、冻结值改动（`CLIENT_TIMEOUT=12s`／`DEFAULT_REQUEST_TIMEOUT_MS=20000`／`CLIENT_SPAWN_WAIT_MS=5000`／`MCP_TOOL_ALLOWLIST` 两支／`SDK_UNKNOWN_TOOL_MESSAGE`）、D60 权限矩阵残余窗口的关闭、yml 键位新增。故障测试需要不同尺度时一律走**入参形态**（KP131），本代实测已按此执行（如 12 000 ms 超时走 `newSession` 入参，不动 `CLIENT_TIMEOUT`）。
