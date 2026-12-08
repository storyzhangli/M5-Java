# ADR-D55-01：MCP 依赖与传输选型（本代不引入）

| 项 | 值 |
|---|---|
| ADR 编号 / 状态 | **ADR-D55-01** ｜ **已采纳（Accepted，用户 2026-12-08 裁 A-40 = C）** |
| 决策日期 | 2026-12-08 |
| 适用范围 | `M5-Java` 线 D55 代（模块 `D55\D55_MCP_PAVB`，包 `com.zl.d55`） |
| 关联编号 | H66 / H67 / H68 / H69 / H72 / H75 / H77；KP69–KP75 / KP78；A-40 / A-42 / A-45；DoD-1 / DoD-2 / DoD-5 / DoD-7；F-06 / F-07 / F-08 / F-12 / F-14 / F-16；**本代偏差 D124 / D129 / D130** |
| 运行时状态 | MCP 运行时集成 = **BLOCKED（离线仓缺 14 构件，本代不补）**；本 ADR 全部结论为静态取证，不含运行时验证声明（H75） |

---

## 1. 背景（Context）

D55 是 M5 仓线的**边界核验轮**：在引入 MCP（Model Context Protocol，模型上下文协议）之前，先把「能不能引、引哪个版本、走哪条 transport、边界在哪」四件事钉死（任务书 §0.1）。

三条背景事实构成本决策的前提：

1. **骨架零 MCP**。D55 模块树是 M4-D54 执行终态的整树迁移（迁移基线 main **419** 件 = java 391 + resources 28；test **95** 件 = java 82 + resources 12；同名异字节仅 4 件且全为代际串，F-03/F-04。本代新增 1 件守卫测试后 test 现为 **96** 件 = java 83 + resources 12）。执行轮现算复核：main java 内 `io.modelcontextprotocol` 与 `spring.ai.mcp` 引用均 **0 次**；`application.yml`（409 行 / 24,776 B）内 `mcp` 大小写不敏感命中 **0 处**；模块 pom 的 **21 个 `<dependency>` 块**（现算；聚合 pom 7 块）**无一含 MCP 构件**——扫描留痕件记「22 项」在本代任何尺口径下均不可复现（`artifactId` 总数 25 = 21 依赖 + project + parent + 2 plugin），登记为偏差 **D129**。注意：本模块自身坐标含 MCP 字样，故"全文 `artifactId` 含 mcp"是**自指尺**（全文命中 1 处即自身坐标），已弃。

   **但"零依赖"不等于"零构件在场"——本代关键反转（偏差 D130）**：**MCP Java SDK 本身已在 compile classpath 上**，传递链为 `spring-ai-starter-model-deepseek:1.1.8 → spring-ai-autoconfigure-model-chat-client:1.1.8 → spring-ai-client-chat:1.1.8 → io.modelcontextprotocol.sdk:mcp-json-jackson2:0.18.3 → mcp-core:0.18.3`（`dependency:tree` 共 274 行，原文与两条 JPMS 告警见 `dependency-tree-mcp.txt`；守卫测试锁4 以反射取 `ProtocolVersions` 四常量 + `CodeSource` 断言来源 jar 名）。**缺的是 Spring AI 侧的 MCP 装配层**（starter / autoconfigure / 注解支持 / 便捷聚合，即 BOM 声明的 14 件），不是 MCP 类型系统。同一 tree 内名含 mcp 的 spring-ai 构件行数 = **0**，与 14 件缺失互为印证。决策本身不受影响（无装配层 ⇒ 无 bean、无配置键、无握手，运行时仍 `BLOCKED`），但**成本结构与下轮路径受影响**：见 §3.1、§3.5、§5.3、§8。
2. **能力面已在路A 建齐**。直接 Tool Calling 的现状锚点（宽子串尺 / 词界尺分列）：`ToolCallback` **66 次/14 文件**（词界 17/9）、`FunctionToolCallback` 子串 **12 次/4 文件**、`ToolRegistry.java` **7,389 B/138 行**、6 件 `resources\tools\*.schema.json` 共 **7,323 B**、`@Tool` 注解 main **1 处**、鉴权 `requireAdmin(` main **14 次/10 文件**。治理链（审批 / 幂等 / 审计 / 超时限次）全部挂在这套抽象上。
3. **离线构建口径下 MCP 依赖不可解析**。本仓固定 `mvn -o`，而 BOM 声明的构件本地一件都没有（§3 备选与 §4 决策全部由此决定）。

## 2. 决策驱动力（Drivers）

| # | 驱动力 | 约束来源 |
|---|---|---|
| D-1 | 结论必须有机械证据，禁把"BOM 声明了"当作"本地可用" | **H67**（L0）/ F-06 |
| D-2 | 1.1.8 的行为只能由 1.1 文档 + 本地 jar 实读定义，禁套 2.x 结论 | **H66**（L0）/ 需求②原文 / F-16 |
| D-3 | 依赖变更属 L1 熔断，须用户显式授权且须需求驱动 | 三层制 §0.3 / **A-40** |
| D-4 | 需求①②的字面范围是"比较 / 核验"，不是"接入" | 需求三条原文（§1.1） |
| D-5 | 若引入，命名空间与治理链的边界必须先定，否则会出现"改了开关不生效"和"MCP 工具无审计"两类事故 | **H68 / H72** |
| D-6 | 交付三件文档（术语卡 / ADR / 架构图）的完成度不得被外部构件缺失拖死 | §0.4 出路 C 评估 |

## 3. 备选方案（Options）

### 3.1 出路 A：联网首拉构件（**否决**）

- 动作：该轮不带 `-o` 跑一次 `dependency:go-offline`，随后恢复离线。
- 代价与理由链：需外网（本环境不保证）；引入 14 个新构件属 L1 依赖变更，须逐构件写需求驱动理由；且**需求①②不要求运行时证据**，A 的所得（一次连通）不在本轮验收面上。
- **否决理由（一句话）**：为一个本轮无验收需求的能力，承担 14 构件入仓 + L1 授权 + 外网依赖三重成本。
- **D130 后的成本修正**：该成本被高估了——SDK 两件已传递在场，走 A 实际只需拉**装配层那一批**（一个 `spring-ai-starter-mcp-client` 及其传递），不必 14 件全取。否决的**主因不变**（无验收需求 + L1 授权），但下轮申请时须按修正后的范围提，不得再照"14 构件"报数。
- 保留价值：构件到位后的最小连通路径已写入 §8.3 存档（Stdio 回环 + `tools/list` 非空 + `SyncMcpToolCallbackProvider` 产出物进 `ToolRegistry` 治理链三条冒烟）。

### 3.2 出路 B：手工入仓（**否决**）

- 动作：由用户把构件或完整仓快照放入 `D:\SoftwareInstall\Apache\repository`。
- 理由链：零外网，但把交付进度绑在外部供件节奏上；同样触发 L1；同样不改变"本轮无运行时验收项"的事实。
- **否决理由**：成本从 Agent 转嫁给用户，收益与 A 相同且不落在本轮 DoD 上。

### 3.3 出路 C：纯静态边界核验（**采纳**）

- 动作：不引依赖、不触 pom；交付版本边界表 + 术语卡 + ADR + 架构图 + 双库三态对照；MCP 运行时集成整项记 `BLOCKED`。
- 可行性证明：三件交付物的全部判据（§6）只依赖 jar 实读、BOM 解析、配置扫描与文档引用，**不需要任何 MCP 构件可解析**。
- **采纳理由（用户裁决 2026-12-08）**：符合需求①②字面范围，且三件交付物 100% 可完成、可验收。

### 3.4 传输选型的内部备选（**若下轮启用路B 时的取舍**）

| 备选 transport（1.1.x 实际存在，包 `io.modelcontextprotocol.*`） | 协议集（class 字节实测，非文档措辞） | 新增风险面 | 本 ADR 结论 |
|---|---|---|---|
| `StdioClientTransport` / `StdioServerTransportProvider` | 客户端件 **0** 串；服务端 provider 件 **仅 2024-11-05** | 子进程生命周期、无网络暴露、无 Origin 面 | **推荐（最小风险）**：零端口、零跨源面，适合回环冒烟 |
| `HttpClientStreamableHttpTransport` / `HttpServletStreamableServerTransportProvider` | 客户端顶层件 0 串、其 `$Builder` **4 串全含**；服务端 provider 顶层件 **4 串全含** | HTTP 端点 + Origin/头部校验 | **推荐（生产形态）**：官方推荐路线，协议集完整 |
| `HttpClientSseClientTransport` / `HttpServletSseServerTransportProvider` | **均仅 2024-11-05** | 同上，且旧件不认 2025 年后三个修订 | **禁选**：SDK 已标 deprecated + 字节层协议集不完整（双重理由） |
| `HttpServletStatelessServerTransport` | 实现件 **0** 串，3 串（2025-03-26/06-18/11-25）在接口 `spec/McpStatelessServerTransport` | 无长连接会话 | **备选**：与现有"逐请求治理"语义最接近，但须在下轮实测 `initialize` 路径后再定 |
| Spring 版 transport（`io.modelcontextprotocol.sdk:mcp-spring-`+`webmvc` 等 2.0 坐标） | 不适用 | — | **本代不存在**：0.18.3 jar 内 `WebMvc`+`StreamableServerTransportProvider`、`WebMvc`+`SseServerTransportProvider`、`WebFlux`+`SseServerTransportProvider` 三件实测 **NOT-PRESENT**（类名前缀与后缀之间以 `+` 断开，构成方式见术语卡 §0 约定） |

**依据注**：本表协议列取自 `evidence\D55\r01\mcp-jar-probe.txt` 的字节普查段（全 jar 承载件数：2024-11-05 = 8 件、2025-03-26 = 4 件、2025-06-18 = 4 件、2025-11-25 = 5 件）。该表同时纠正扫描留痕件 F-07 的两处归属错位，登记为偏差 **D124**。

### 3.5 出路 D（本代因 D130 新识别）：**零新构件的 SDK 直连**（**本代不做，登记为下轮最低成本路径**）

既然 `mcp-core` / `mcp-json-jackson2` 已在 compile classpath，理论上**不动 pom** 即可手工 `new` 出 SDK 侧 transport（Stdio / Streamable / SSE 类均可加载，锁4 已反射验证前两者），再把远端工具包成本地 `ToolCallback` 塞进 `ToolRegistry`。本代明确**不执行**，四条理由：

1. **违需求范围**：需求①②是"比较 / 核验"，需求③是三件文档；写 SDK 直连属新增业务代码，与"边界核验轮"定性冲突（任务书 §0.1）。
2. **绕开装配层＝自造一套**：不用 `spring.ai.mcp.*` 而手工装配，正是 H68/KP75 要防的"配置面分叉"，下轮引入 starter 时会留下双轨。
3. **治理链缺口未闭合**：H72 要求接入前**先定审计归属**，本代只登记 `NOT RUN`，不具备上线前提。
4. **隐性版本耦合**：SDK 版本由 spring-ai 传递决定（本代 pom 无控制点），手工直连等于把该耦合写进代码（§5.3 风险 6）。

**结论**：若下轮只想验协议连通（握手 + `tools/list`），**出路 D 是首选且零 L1 成本**；若要 Spring 自动配置与注解面，才回到 A/B 的构件申请。此结论改变了任务书 §0.4 的成本前提，须由用户在下一轮任务书追认。

## 4. 决策（Decision）

**本代采出路 C：不引入任何 MCP 依赖，不触碰任何 pom 文件。**

派生的三条硬结论：

1. **§5 测试矩阵的"运行时"层固定 `BLOCKED`**（非 PASS、非 FAIL、非 NOT RUN）——缺的是外部构件，不是没做（任务书 §0.4 裁决生效口径）。
2. **`dependency:tree` 留痕：pom 未变更 ⇒ 无"变更前后差"可记；本代改记"现状树"**——已实采整树（274 行）并归档 MCP 引入链片段至 `dependency-tree-mcp.txt`（D130 的证据源）。下轮 A-40 获批时须**前后各存一份**并按 H67 同步更新本 ADR 与 §0.4。
3. **引入 14 构件即触发 L1 熔断项 A-40**，下轮须另立任务书重新申请，不得沿用本代裁决。

版本矩阵（**三方对齐**，KP69 判据）：

| 维度 | 项目实测值 | 实测/引用来源 | 一致性 |
|---|---|---|---|
| Spring AI | `spring-ai.version = 1.1.8` | 聚合 pom **L43**（`D55\pom.xml` 6,240 B/136 行，现算） | ✅ |
| Spring Boot parent | **3.5.16** | 聚合 pom **L17-18** | ⚠ 比官方配套公告（3.5.**15**）**高一个补丁版**：非冲突，但须记此依据；禁顺手升大版本（禁 A-45 连带改 pom） |
| MCP Java SDK | **0.18.3** | 离线仓 `mcp-core-0.18.3.jar` 508,609 B，`Implementation-Version: 0.18.3`；`Export-Package` 10 包 version 全 0.18.3 | ✅ 与官方 1.1.8 公告「Upgraded … MCP SDK to 0.18.3」**互相印证，无漂移** |
| JDK | 21（`maven.compiler.release`） | 聚合 pom | ✅ SDK 侧 `Require-Capability: osgi.ee;filter:="(&(osgi.ee=JavaSE)(version=17))"` = 要求 17+，满足 |
| 协议修订 | 4 个，最新 **2025-11-25** | `javap -constants` 实读 | ✅ **无 `modern` 包**（jar 条目 0 + `Export-Package` 无该项）→ 2026-07-28 Modern **不适用** |
| pgvector | PG 18.7 + 扩展 `vector 0.8.7` | 真连实测（`db-pg-probe.txt`） | ✅ 与项目基线一致 |
| **classpath 上的 SDK** | **`mcp-core:0.18.3` + `mcp-json-jackson2:0.18.3`，均 compile 作用域** | `dependency:tree` 274 行 + `dependency:list` + 锁4 反射（`CodeSource` 末段 = `mcp-core-0.18.3.jar`） | ✅ **与"零 MCP 依赖"不矛盾**：pom 无声明但树内有传递件；版本与官方 1.1.8 公告的 SDK 0.18.3 一致 |

**Boot 3.5.16 与官方 3.5.15 的差异处置**：保留现值。理由：① 补丁版非破坏性；② 改动属依赖版本变更（L1），且本代已裁不触 pom（相关性闸门：无需求条目支撑）。

## 5. 后果（Consequences）

### 5.1 正面

1. 三件交付物全部可完成并验收（DoD-9），不因外部构件缺失而悬置。
2. 版本边界、协议边界、命名空间边界、职责边界四条线**一次性钉死**，且每条都有可重跑脚本（`temp_docs\D55\d55-mcp-artifact-matrix.ps1`、`d55-mcp-jar-probe.ps1`、`d55-code-anchor-scan.ps1`、`d55-blacklist-scan.ps1`）。
3. 下轮若走路B，**选型已无歧义**：Stdio 或 Streamable-HTTP，SSE 因字节协议集残缺排除，配置只落 `spring.ai.mcp.*`。
4. 附带修掉一个真实运行缺陷：**A-41 `LOG_HOME` 跨仓写入**（D118/F-27 实测 M4 侧已落 24,874 B 日志）——本代按 §8.4 五处同批改毕，与 MCP 无关但独立成立（DoD-11）。

### 5.2 负面与遗留

| 后果 | 处置 |
|---|---|
| **无 MCP 运行时证据**：`initialize` 握手、`tools/list`、Origin 拒绝路径均只有静态/字节层证据 | 运行时层记 `BLOCKED`，**根因精确到"缺 Spring AI 装配层 14 件"而非"缺 MCP SDK"**（D130）；安全层运行时记 `NOT RUN`；下轮 §8.3 补 |
| 14 构件可得性是**时点值**，随离线仓变动而失效 | §10 状态件第 7 节按日快照；`dependency-availability.txt` 可重跑 |
| `ToolCallbackProvider` 路B 缺口仍为 0（main 侧） | 属预期：本代不建接入点；H72 要求下轮接入前先定审计归属 |
| 连带 **A-45 不做**（pom property 双拼写 `opanai.java.verison` 未修） | 违相关性闸门（无需求条目支撑触 pom），转下轮随真实依赖变更一并处理 |
| **A-42 不批**（groupId `org.ai.m4.qw` 残留 M4 字样，实测 2 处/2 pom） | 改坐标影响构件寻址，本代仅在文档记一笔（D120） |

### 5.3 风险登记（若下轮启用）

1. **双命名空间误配**（H68）：模型键在 `app.ai.*`，MCP 键必须在 `spring.ai.mcp.*`，改前者关不掉后者。
2. **1.1.x 无 Spring 版 transport**：WebFlux 场景须自接 SDK transport，不能照 2.x 示例注入 Spring 版 bean。
3. **SSE 旧件不认新协议**（KP73）：`HttpClientSseClientTransport` 字节只含 2024-11-05。
4. **路B 无审计落点**（H72）：现 18 行审计全部来自路A。
5. **共库串扰**（F-12）：M5 与 M4 共用 `ai_db`（54 表），夹具靠 `tenant_id = D55E2E` 隔离；**注意实测补充：`one_ticket_draft` 既无 `tenant_id` 也无 `dept_id` 列**（偏差 D125），该表隔离只能走 `draft_id`/`draft_key` 前缀——现由 `D55E2eSupport.OWN_PREFIX = "D55E2ET"` 自造自清实现，本代无需新夹具。
6. **隐性版本耦合（D130 派生，本代新发现）**：MCP SDK 版本由 `spring-ai-client-chat` 的传递依赖决定，本代 pom **没有任何控制点**。后果：将来任何一次 spring-ai 版本变动都会**静默替换 MCP SDK 代际**（例如跳到含 `modern` 包的那一代），而本仓不会有任何编译错误提示——直到有人开始用这些类。建议（下轮，须 L2 授权）：在聚合 pom 显式声明 `io.modelcontextprotocol.sdk:mcp-core` 版本或加 `mcp-bom` import，把隐式变显式；**本代不动 pom**，仅登记该风险并留锁4 作为代际哨兵（协议常量集一旦变 5 项即红）。

## 6. 合规与安全边界

### 6.1 命名空间分界（H68 / KP75 / DoD-7）

| 命名空间 | 归属 | 本项目实测键位 | 真值源 |
|---|---|---|---|
| `app.ai.*` | 自创，模型接入面 | yml L51 `app:` → L52 `ai:`；L54 `mode: ${AI_MODE:mock}`、L56 `model`、L58 `base-url`、L60 `api-key: ${AI_API_KEY:}`、L63 `max-message-length: 2000`、L65 `stream-timeout-ms: 60000` | 环境变量 `AI_*` 优先，缺失取冒号后默认值（yml L13 注释成文） |
| `app.ai.tool.*` | 自创，D53 工具韧性面 | yml L257 `tool:` 段（超时/限次/恢复） | 同上 |
| **`spring.ai.mcp.*`** | **Spring AI 1.1 自动配置真值源** | **本代 0 处**（yml 内 `mcp` 命中 0；main java `spring.ai.mcp` 命中 0 次） | 下轮启用时**只允许**落此处；键集见 1.1 客户端 Starter 文档：`enabled / name / version / initialized / request-timeout(默认 20s) / type(默认 SYNC) / root-change-notification / toolcallback.enabled` + `.stdio` / `.streamable-http` / `.sse` 子段 |
| `app.mcp.*` | **禁止** | 0 处（且禁新增） | 反证要求：若在 `app.mcp` 下放开关，MCP 自动配置读不到，行为不变（H68 反证，下轮实做） |

### 6.2 安全边界落到具体类（H71 / KP74 / DoD-6）

- 服务端传输安全：`ServerTransportSecurityValidator`（`validateHeaders(Map<String,List<String>>)`）→ `DefaultServerTransportSecurityValidator`（`protected validateOrigin(String)`、`builder()`）→ 违例抛 `ServerTransportSecurityException`。三件均在 `io.modelcontextprotocol.server.transport` 包，**不在 Spring 侧 mcp 包** → 反证 1.1.x 无 Spring transport。
- 客户端 SSE 端点校验：`SseMessageEndpointValidator` / `DefaultSseMessageEndpointValidator` / `InvalidSseMessageEndpointException`（`io.modelcontextprotocol.client.transport`）。
- 与既有应用层鉴权的关系：**叠加而非替代**。路A 现由 `AccessPolicy.requireAdmin(context)`（main 14 次/10 文件）+ 令牌哈希（`one_auth_principal.token_sha256` 主键，实测 9 列/4 行，tenant 全 `D54E2E`）把关；路B 上线须传输层 Origin/头部 + 应用层权限两道都在，且审计归属先定（H72）。
- 泛述禁令：本 ADR 与术语卡内不得出现"Origin 校验由 Spring 负责"这类越界归因——1.1.x 根本没有 Spring transport 层（KP74 负例①）。

### 6.3 依赖与 pom 留痕

| 判据 | 本代结果 |
|---|---|
| pom 是否改动 | **否**（聚合 pom 仍 6,240 B/136 行；模块 pom 仍 8,851 B/207 行，本代结束后复采须等值） |
| `dependency:tree` 变更前/后 | **未变更，无 tree 差**（本代未跑"加依赖后"的 tree）；**已实采现状整树 274 行**，MCP 引入链片段与两条 JPMS 告警归档 `dependency-tree-mcp.txt`。下轮 A-40 获批时须前后各存一份 |
| 14 构件可得性快照 | 2026-12-08：**命中 0 / 缺失 14**（BOM 38,902 B 声明 14 件；原文见 `dependency-availability.txt`） |
| SDK 本地可得件 | **2 件**：`mcp-core:0.18.3`、`mcp-json-jackson2:0.18.3`（**二者均在 compile classpath，经传递引入 —— D130**）；`mcp`、`mcp-bom`、`mcp-json-jackson`+`3`、`mcp-spring-`+`webmvc`、`mcp-spring-`+`webflux`、`mcp-test` 实测全 **NOT-EXISTS** |
| 凭据 | 未写入代码/配置/日志；PG 口令仅 `System.getenv()` 读取，只报长度 13（F-23） |
| git | 本代零 `add/commit/push`；开工基线 M5 `b644bb0`（porcelain 0）/ M4 `e5accde`（porcelain 0），本 ADR 不改变该状态 |

### 6.4 数据可用性三态（H77 / KP78 / DoD-10，禁互推）

| 侧 | 对象 | 表存在 | 表有数据 | 数据可查 | 根因 |
|---|---|---|---|---|---|
| MySQL（`ai_db`，54 表） | `d55_admin_audit` / `d55_document_sync` / `d55_table_extract` / `d55_table_row` | **否（NOT-EXISTS）** | — | — | 第 11 代从未建表；库内 `dNN_` 最高只到 **d44**（实测代际集合 = d39–d44） |
| MySQL | `one_ticket_draft` | 是 | 3 行（`D54E2E…DRAFT0001..0003`） | 可查 | D54 执行轮产物，保留不动（Q4 已裁） |
| MySQL | `one_auth_principal` | 是 | **4 行 / 9 列**，tenant 全 `D54E2E` | 可查 | 同上 |
| MySQL | `one_ticket_approval_audit` | 是 | **18 行**（`MIN(id)=78 / MAX(id)=308`） | 可查 | 只追加性以 MIN(id) 不变为排他判据 |
| PG（`spring_ai`，40 表） | `d55_vector_store` | **是** | **0 行** | 可查但空 | 每代真建、从不灌数据（d50 对照亦 0 行） |
| PG | `one_d55_vector_store` | **否**（SQLState `42P01`） | — | — | `one_` 轨向量表非既有资产（仅 one_d38/d43/d44 三张）；yml `ONE_PGVECTOR_TABLE` 默认值指向不存在的表 → **D122**，属 enabled=false 下的预期惰性建表 |

**两侧同为"查不到数据"，根因相反**：MySQL 是表不存在，PG 是表在而数据为空。任何一侧的结论禁止推到另一侧（H77）。

## 7. 版本依据（References，仅 1.1 版文档 + SDK 自身）

| # | 出处 | 用途 | 与本项目结论的关系 |
|---|---|---|---|
| R-1 | 《Spring AI 1.1 MCP Client Boot Starter》：`https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-client-boot-starter-docs.html` | 定义 `spring.ai.mcp.client.*` 键集与默认值、`SyncMcpToolCallbackProvider` 注入物 | **本 ADR 唯一的 1.1 行为依据**（H66 白名单） |
| R-2 | 《Spring AI 1.0.9, 1.1.8 Available Now》：`https://spring.io/blog/2026-06-12/spring-ai-1-1-8-1-0-9-avaialble-now/`（原文站 URL 即含 `avaialble` 拼写，逐字保留） | 1.1.8 官方配套「Boot 3.5.15 + MCP SDK 0.18.3」定档 | 支撑 §4 版本矩阵两行；Boot 差 1 补丁版由此显式记录 |
| R-3 | MCP Java SDK 0.18.3 本体（`mcp-core-0.18.3.jar`，SHA256 `EEF058D9A23CD921BE08503F38CBD6997407C313BC68A5F8FC4F6A6001845E27`） | 协议常量、transport 名录、安全类签名、包结构、`modern` 包缺失 | **一切类名/协议/坐标结论的最终裁断源**（本地实测优先于文档措辞） |
| R-4 | 《Spring AI 参考（中文镜像）MCP 总览》：`https://docs.springframework.org.cn/spring-ai/reference/api/mcp/mcp-overview.html` | `@McpTool`/`@McpResource`/`@McpPrompt`/`@McpComplete` 与 client 侧注解名录 | 仅作注解名录参考，不用于推导 1.1.8 的 transport 行为 |
| R-5 | 2.x 参考页（URL 不入正文，逐字见扫描留痕件 F-16 之②③） | **只**作"2.0 与本项目不同"的分界证据：SDK 升至 `1.0.`+`x`、Spring transport 坐标迁移、6 个 transport 类包重定位 | **禁**据此定义 1.1.8 行为（H66/L0）；本 ADR 引用它只为说明"若照抄会犯哪七类错" |

**引用纪律自查**：本 ADR 正文出现的 1.1 版文档 URL **1 处**（R-1，满足 H66 判据③「`reference/1.1` 命中 ≥ 1」）；2.x 页址串命中 **0**；§3.4 与 §6 未出现任何 2.0 类名/坐标的整串形态（拆词书写），命中 **0**（以 `d55-blacklist-scan.ps1` 现扫，见 `blacklist-scan.txt`）。

## 8. 下轮启用条件（本 ADR 不执行，仅登记前置）

0. **先判是否真需要装配层**（D130 的直接收益）：若目标只是"证明本仓能与一个 MCP Server 握手并取到工具清单"，走 **§3.5 出路 D**——**零新构件、零 L1 授权**，手工 `new` SDK 的 `StdioClientTransport`（或 Streamable）+ 把结果包成 `ToolCallback` 交 `ToolRegistry`。代价是自造装配、不享受 `spring.ai.mcp.*`。
1. 若要走 Spring 自动配置面：另立任务书重新申请 **A-40**（本代裁决不外溢），并给出需求条目支撑（相关性闸门）；**申请范围按 D130 修正**——只需 Spring AI 的 MCP starter 一批（SDK 两件已在树内，不必重复申请）。
2. 出路 A 时**唯一允许不带 `-o` 的一次**跑 `dependency:go-offline`，前后各存一份 `dependency:tree`（现状树已存 `dependency-tree-mcp.txt`，可直接作"前"）；出路 B 时须记录构件入仓时间并重跑 §10 第 7 节快照。
3. 只加**一个** starter（`spring-ai-starter-mcp-client`），配置只落 `spring.ai.mcp.*`。
4. transport 取 Stdio 回环；冒烟只验三件事：客户端 bean 装配成功、`tools/list` 非空、`SyncMcpToolCallbackProvider` 产出的 `ToolCallback` 能进现有 `ToolRegistry` 治理链（只验连通不算落地）。
5. 审计归属按 H72 先定后写（禁"MCP 工具调用无审计"的中间态上线）。
6. 同步处理本代登记的两项：显式声明 SDK 版本（消解 §5.3 风险 6 的隐性耦合）、修正任务书 §0.4 的"14 构件"前提（H67 要求同步更新 ADR 与 §0.4，禁只改一处）。

---

**页脚注（证据锚 + 日期）**

- §1 背景数字来源：`code-anchor-scan.txt`、`db-mysql-probe.txt`、`db-pg-probe.txt`（均 2026-12-08 现算）。
- §3.4 / §6.2 来源：`mcp-jar-probe.txt`（jar 条目 322、class 301、`MODERN-ENTRIES = 0`、javap 协议常量与安全类签名、协议串承载件普查）。
- §4 版本矩阵来源：`dependency-availability.txt` + 两 pom 现算 + F-16 之①⑥。
- §6.4 三态来源：`db-mysql-probe.txt`（54 表 / 9 列 / 18 行 / MIN 78 MAX 308 / d55 四张 NOT-EXISTS）、`db-pg-probe.txt`（PG 18.7 / `vector 0.8.7` / 26 张 `dXX_vector_store` 全 0 行 / `one_d55_vector_store` 42P01）。
- 决策生效日期 **2026-12-08**；用户裁决项：A-40 = C、A-41 = 批、Q1 = 顺延水位、Q4 = 共库准许（任务书 §11 裁决留痕）。
