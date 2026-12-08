# D55 MCP 职责边界与路B 接入前置（说明与操作实践指南）

| 项 | 值 |
|---|---|
| 文档性质 | 文档2（任务书 §9）：以"**怎么做 / 怎么判**"为主线，与文档1《D55-MCP协议与版本边界核验》互引 |
| 版本基准 | Spring AI **1.1.8** + MCP Java SDK **0.18.3**（H66：本文只允许这两个版本的结论；2.x 页内容只作分界证据） |
| 取证日期 | 2026-12-08 |
| 本代状态 | MCP 运行时集成 = **BLOCKED（缺 Spring AI 装配层 14 构件，本代不补）**；路B 安全层运行时校验 = **NOT RUN**；路A 全部锚点 = **PASS**（静态实读 + 反射类加载，不含运行时链路验证） |

---

## 1. 怎么判：本代验收判据索引

| 你要判什么 | 看哪里 | 判据 | 本代结果 |
|---|---|---|---|
| 构件到底有没有 | `evidence\D55\r01\dependency-availability.txt` + `dependency-tree-mcp.txt` | BOM 声明数 vs `Test-Path` 命中数；**另须查依赖树**（D130） | 装配层 14 声明 / **0 命中**；SDK 2 件 **在 classpath** |
| 版本是否对齐 | ADR §4 版本矩阵 | 1.1.8 ↔ SDK 0.18.3 ↔ Boot 3.5.16(官方 3.5.15) 三方逐项 | 对齐，唯一差异 = Boot 高 1 补丁（已记依据） |
| 协议支持到哪 | `mcp-jar-probe.txt` javap 段 + 守卫测试锁4 反射 | 常量集恰为 4 项、`LATEST=2025-11-25`、**无 `modern` 包** | 三项全中（javap 与反射互证） |
| 2.x 雷区有没有混进来 | `blacklist-scan.txt` 第 1–3 节 | 逐串 **0 命中**；`2026-07-28` 出现处须带限定词 | 总命中 **0**；带限定 3/3 |
| 传输怎么选 | ADR §3.4 表 + 术语卡 §1.9–§1.11 | 看 **class 字节协议集**，不看文档措辞 | Stdio 或 Streamable 推荐；**SSE 禁选** |
| 边界划在哪 | 术语卡 §4 九维表 | 每维路A 侧有实测锚；结论须落在**治理链** | 9/9 维有锚 |
| 日志有没有串仓 | `log-home-fix\` 三件 | M5 侧出现 bytes>0 的 `D55-access.log`；M4 侧 Length/mtime 逐位不变 | 见 §5 与质量报告 |
| 双库数据能不能查 | `db-mysql-probe.txt` / `db-pg-probe.txt` | 表存在 / 有数据 / 可查 **三态分列**，两侧禁互推 | MySQL 4 张 NOT-EXISTS；PG 表在 0 行 |

---

## 2. 术语卡全量（14 词条，四栏压缩版）

> 完整行文见 `evidence\D55\r01\mcp-glossary.md`；本节按 §6 规格逐词保留四栏（术语｜定义含出处版本｜本项目实测锚｜与直接 Tool Calling 的关系），供"边查边用"。

| # | 术语 | 定义（含出处版本） | 本项目实测锚 | 与直接 Tool Calling 的关系 |
|---|---|---|---|---|
| 1 | MCP（Model Context Protocol，模型上下文协议） | 以 JSON-RPC 2.0 为消息层、把工具/资源/提示词从模型进程外部暴露的开放协议（Spring AI 1.1 文档 + SDK 0.18.3） | 离线仓 SDK 仅 2 件；BOM 声明 14 件命中 0；yml `mcp` 0 处；main java 引用 0 次；**但 SDK 经传递在 classpath（D130）** | 本线只有路A：`ToolCallback` 宽子串 **66 次/14 文件**、`ToolRegistry` 138 行、6 件 schema；MCP = 零实现零配置（装配层） |
| 2 | MCP Server | 实现 `tools/list`/`tools/call`/`resources/*` 并应答的一方（SDK 0.18.3 `McpServer` + Servlet/Stdio transport） | `server` 包 **66 件**、`server/transport` **17 件**；服务端 transport 4 件在册 | 本线无 Server；"服务端"即同 JVM 的工具实现类 |
| 3 | MCP Client | 发起 `initialize`、拉 `tools/list`、把远端工具转本地可调用对象的一方 | `client` **28 件** + `client/transport` **19 件** + `customizer` **5 件**；客户端 transport 3 件在册 | 路B 的 Client 职责现由 `ToolRegistry` 直接承担，无跨进程边界 |
| 4 | `McpTransport` | 承载"消息如何进出"的接口，声明 `protocolVersions()`（`io.modelcontextprotocol.spec`） | javap：`public default java.util.List<String> protocolVersions()`；class 字节含 2024-11-05 | 路A 无对应物（传输 = JVM 方法栈）；**接口可加载 ≠ 有传输在跑** |
| 5 | `McpSession` | 承载已初始化连接状态与请求配对的抽象；**有会话即 Legacy 特征** | 会话族顶层类实读 12 件（`McpSession`/`McpClientSession`/`McpServerSession`/`McpStreamableServerSession`/`McpTransportSession` 等） | 路A 的"会话"是业务字段（`one_ticket_draft.session_id`），**同名不同物** |
| 6 | `initialize` 握手 | Legacy（≤2025-11-25）强制首步：`initialize` → 应答 → `notifications/initialized` | `McpSchema$InitializeRequest`、`$InitializeResult`、`server/McpInitRequestHandler` 三件在库 | 路A 无握手；接入后每连接付一次握手成本 |
| 7 | Legacy vs Modern 代际 | Legacy = ≤2025-11-25（有握手有会话）；Modern = 2026-07-28（无握手无会话）。**本项目属 Legacy，Modern 不适用** | `modern/` 条目 **0**；`Export-Package` 10 包无该项；`ProtocolVersions` 仅 4 常量 | 路A 与代际**无耦合**；代际只在路B 上线后成为变量 |
| 8 | 协议修订日（4 个） | `2024-11-05`/`2025-03-26`/`2025-06-18`/`2025-11-25`（LATEST） | javap + 锁4 反射双证；全 jar 承载件 8/4/4/5 | 路A 无协议协商；路B 只能协商这 4 个 |
| 9 | Streamable-HTTP | 单端点承载 POST/GET + 可选 SSE 升流，官方推荐 | `HttpClientStreamableHttpTransport` 顶层 **0 串**、`$Builder` **4 串全含**；服务端 provider 顶层 **4 串**；键位 `spring.ai.mcp.client.streamable-http` | 路B 默认选型；治理链可原样复用 |
| 10 | SSE（deprecated） | "GET 建流 + POST 发信"两段式，SDK 已标废弃 | `HttpClientSseClientTransport` 与 `HttpServletSseServerTransportProvider` **均仅 2024-11-05** | 路B 禁选；但 yml 里的 SSE 是**路A 模型流式通道**，同名异物 |
| 11 | Stateless | 不维持长连接会话的服务端形态（仍属 Legacy，≠ Modern） | 实现件字节 **0 串**；3 串在接口 `spec/McpStatelessServerTransport`；无会话族 4 件在册 | 与现有"逐请求治理"语义最接近，备选 |
| 12 | `ToolCallbackProvider`（汇合点） | 1.1 Client Starter 的注入物：把远端工具批量产出 `ToolCallback[]` 进同一 ChatClient | MAIN **0 次/0 文件**（唯一命中为测试守卫自指）；`SyncMcpToolCallbackProvider` **0 次**；路A 侧 `FunctionToolCallback` 12 处、`.toolCallbacks(` 1 处 | **本词条即两者关系定义**：边界不在调用形式，在工具归属与治理链 |
| 13 | `spring.ai.mcp.*`（配置面） | 1.1 MCP 自动配置真值源（`enabled/name/version/initialized/request-timeout(默认 20s)/type(默认 SYNC)/toolcallback.enabled` + `.stdio`/`.streamable-http`/`.sse`） | yml L51 `app:` → L52 `ai:`（模型键在自创 `app.ai.*`）；全文 `mcp` **0 处** | 两套命名空间并存互不相通：改 `app.ai.*` 关不掉 MCP |
| 14 | Origin / 头部安全校验 | SDK 服务端传输侧内建的 DNS-rebinding/Origin 白名单层 | 6 件在库 + 3 签名 javap 实读（`validateHeaders(Map)` / `protected validateOrigin(String)` / `static builder()`）；归属包是 SDK 而非 Spring 侧 → 反证 1.1.x 无 Spring transport | 与 `requireAdmin`（main 14 次/10 文件）**叠加而非替代**；路B 需两道都有（H71/H72） |

**路A/路B 职责九维边界表**：见 `mcp-glossary.md` §4（DoD-8/KP76 判据体）。核心结论一句话：**能力同仓、治理同链 → 路A；工具跨信任域 → 路B，且路B 必须先补审计与安全两道链。**

---

## 3. ADR 摘要（怎么定的，怎么推翻）

1. **决策**：本代采**出路 C**（纯静态边界核验），不引依赖、不触 pom。用户 2026-12-08 裁 **A-40 = C**。
2. **决定性依据**：Spring AI 的 MCP 装配层 14 构件在离线仓 **命中 0** → `mvn -o` 加任一 starter 在**解析阶段**即挂；而三件交付物的全部判据不需要构件可解析。
3. **本代被实测修正的一处依据（D130）**：初稿把"缺 14 件"表述成"MCP 类型系统不可用"。依赖树证明 SDK 两件已传递在场 ⇒ **决策不变，成本前提变**：下轮验连通可以**零新构件**走 SDK 直连（ADR §3.5 出路 D）。
4. **传输结论**：推荐 **Stdio**（最小风险：零端口零 Origin 面）或 **Streamable-HTTP**（协议集完整 + 官方推荐）；**禁选 SSE**（字节层只认 2024-11-05 且已 deprecated）；Spring 版 transport 在 1.1.x **不存在**。
5. **连带裁决**：A-45（pom property 拼写）**不做**（不触 pom）；A-42（groupId `org.ai.m4.qw` 残留 M4 字样）**不批**；A-41（LOG_HOME 五处双改）**已批 → 必做**；A-44（`.gitattributes`）**做**。

---

## 4. 三条出路操作步骤（下轮按目标选一条，命令可直接复制）

> Shell：Windows PowerShell 7（`pwsh`）。工作目录固定 `E:\AI\project\AI-Learning-one\M5-Java`。
> 环境：`JAVA_HOME=D:\SoftwareInstall\JDK\JDK21`；`mvn=D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd`；离线仓 `D:\SoftwareInstall\Apache\repository`，**禁传 `-Dmaven.repo.local`**。

### 4.0 先跑一遍本代留痕的复核（只读，零风险）

```powershell
# PowerShell 7
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
& pwsh -NoProfile -ExecutionPolicy Bypass -File .\docs\temp_docs\D55\d55-mcp-artifact-matrix.ps1   # 14 构件可得性
& pwsh -NoProfile -ExecutionPolicy Bypass -File .\docs\temp_docs\D55\d55-mcp-jar-probe.ps1         # jar 条目/协议/归属
& pwsh -NoProfile -ExecutionPolicy Bypass -File .\docs\temp_docs\D55\d55-code-anchor-scan.ps1      # 代码锚点（分 MAIN/TEST 分尺）
& pwsh -NoProfile -ExecutionPolicy Bypass -File .\docs\temp_docs\D55\d55-blacklist-scan.ps1        # 交付件黑名单与形态
```

**注意**：四个脚本都必须用 **`pwsh`（7）** 跑。用 `powershell`（5.1）按 ANSI 解码 UTF-8 无 BOM 文件，中文字符串会被截断成非法 token，直接 `ParserError`（本代实测，自纠留痕）。

### 4.1 出路 D：**零新构件**的 SDK 直连冒烟（D130 后新增，最低成本，本代不执行）

```powershell
# 不动 pom、不需要外网。只做一次"能不能建连"的验证。
cmd /c "`"$env:JAVA_HOME\bin\java`" -p D:\SoftwareInstall\Apache\repository\io\modelcontextprotocol\sdk\mcp-core\0.18.3\mcp-core-0.18.3.jar --list-modules 2>&1" | Select-String modelcontext
```

判定要点（写成断言时的三条，缺一即不算落地）：

1. 客户端能建连并返回 `tools/list` 非空；
2. 取回的工具被包成本地 `ToolCallback`；
3. 该 `ToolCallback` **进入现有 `ToolRegistry` 治理链**（鉴权 → 审批 → 幂等 → 审计四道都在），只验 1 属"只验连通"，H72 不许。

风险：绕过 `spring.ai.mcp.*` 即自造装配，与出路 A 并存会成双轨 ⇒ 同一条工作线**二选一**。

### 4.2 出路 A：联网首拉（须重新申请 A-40）

```powershell
# 唯一允许不带 -o 的一次；前后各存一份 tree
mvn -B -f D55\pom.xml -pl D55_MCP_PAVB dependency:tree > ..\docs\evidence\D55\r02\tree-BEFORE.txt
mvn -B -f D55\pom.xml -pl D55_MCP_PAVB dependency:go-offline
mvn -o -B -f D55\pom.xml -pl D55_MCP_PAVB dependency:tree > ..\docs\evidence\D55\r02\tree-AFTER.txt
mvn -o -B -f D55\pom.xml -pl D55_MCP_PAVB clean test
```

**按 D130 修正申请范围**：只需 Spring AI 的 MCP starter 一批（SDK 两件已在树内），禁再按"14 构件"整批申请。

### 4.3 出路 B：手工入仓

1. 把构件放入 `D:\SoftwareInstall\Apache\repository\org\springframework\ai\<artifact>\<version>\`，记录**入仓时间**；
2. 重跑 `d55-mcp-artifact-matrix.ps1` → 新命中数写入证据件；
3. **同步更新 ADR 与任务书 §0.4 两处**（H67：禁只改一处）；
4. `mvn -o -B ... clean test` 全量回归。

### 4.4 配置只落一处（H68 操作口径）

```yaml
# 下轮启用时，MCP 键只允许写成这样（示意，本代 yml 内 mcp 命中必须为 0）
spring:
  ai:
    mcp:
      client:
        enabled: true
        name: d55-mcp-client
        version: 1.0.0
        request-timeout: 20s     # 1.1 文档默认值
        type: SYNC               # 1.1 文档默认值
        stdio:
          connections: {}
```

自查命令（本代与下轮都要跑）：

```powershell
# PowerShell 7 —— 现状基线：两项都须为 0
$y = 'D55\D55_MCP_PAVB\src\main\resources\application.yml'
([regex]::Matches((Get-Content -Raw $y), '(?i)mcp')).Count
([regex]::Matches((Get-Content -Raw $y), '(?m)^\s*mcp:')).Count
```

---

## 5. 黑名单自查命令（需求②的执行体，怎么判"没越界"）

```powershell
# 判据：第 1 节总命中 = 0；第 2 节 1.1 页址 ≥1 且 2.x 页址 = 0；第 5 节 HTML 标签 = 0；第 7 节全 PASS-纯LF
& pwsh -NoProfile -ExecutionPolicy Bypass -File .\docs\temp_docs\D55\d55-blacklist-scan.ps1
```

四条**必须知道的口径**，否则会得出假结论：

1. **拆词约定**：黑名单整串在交付正文一律以 `+` 断开书写（例：`mcp-json-jackson`+`3`、`WebMvc`+`StreamableServerTransportProvider`、`SDK 1.`+`0.x`）。**断开点必须在串内部**——本代曾把断点落在版本号的小数点之后，前缀仍构成整串，扫描直接判 FAIL（自纠 S-92；19:15 复跑时因叙述该误例二次复发，记 S-95。叙述违规样例同样会违规）。
2. **扫描范围**只含 `docs\proj_docs\D55` 与 `docs\evidence\D55\r01` 的 **md**；`.txt` 证据件与 `.ps1` 脚本**不在内**（脚本自身必须持有黑名单整串才能当尺，纳入即自指）。
3. **2.x 独有协议串**（`2026-07-28`）允许出现，但同句必须带限定词（"不适用 / 非本项目 / 条目数 = 0"）；扫描第 3 节逐行核。
4. **页址分界**：`reference/`+`2.0`、`reference/`+`latest` 命中须为 0；`reference/1.1` 命中须 ≥1（即"确实引用了版本正确的文档"）。

---

## 6. D55 与 M4 差异清单（同族不同仓，迁移时最容易踩的 8 处）

| # | 维度 | M4 线 | M5 线（本代实测） | 操作含义 |
|---|---|---|---|---|
| 1 | **`LOG_HOME` 默认落点** | D54 改为 `M4-Java/logs` | 迁移件曾**仍指 M4** → 已按 §8.4 五处双改（L5/L10/L12 注释 + L13 生效值 + 测试 `:190` 断言）改为 `M5-Java/logs` | 跨仓写日志的根因是"整树拷贝时默认值没跟代际"；每代换仓**必须同步三处注释 + 生效值 + 断言**，只改一半即假绿 |
| 2 | **`.gitattributes`** | 有（2,094 B/24 行：`*.schema.json -text` + D46/D47/D50 三行夹具目录） | 原**缺失** → 本代补建（2 条规则，按 M5 真实资产：6 件 schema + `d55-table-fixtures/**`） | 留痕件称 M4 钉了 `.sh=eol=lf`，实测**M4 无该规则、M5 无 `.sh` 件** → 不照抄不存在的东西（偏差 D128） |
| 3 | **groupId** | `org.ai.m4.qw` | **同名残留**（聚合 pom L11 + 模块 pom L7，共 2 处） | A-42 不批：改坐标牵动构件寻址，本代只登记（D120） |
| 4 | **MySQL 库** | `ai_db` 自有 | **与 M4 共库** `ai_db`（54 表）—— Q4 已裁合规 | 夹具一律 `tenant_id=D55E2E`；**且 `one_ticket_draft` 无 `tenant_id` 列**（D125），该表隔离只能走 `draft_id` 前缀 `D55E2ET` |
| 5 | **PG 向量表** | 每代真建、0 行 | 同：`d55_vector_store` **存在、0 行**；`one_d55_vector_store` **不存在**（SQLState 42P01，D122） | "表在"≠"有数据"≠"可查"，三态分列（H77） |
| 6 | **模块名/包名/端口** | `D54_*` / `com.zl.d54` / 8080 | `D55_MCP_PAVB` / `com.zl.d55` / 8080（同端口 → 两仓不可同时起容器） | 并行跑端到端须改端口或串行 |
| 7 | **测试规模** | D54 终局 694 绿 | 迁移基线 `@Test` 词界 **697 次/81 文件**（现算与留痕件逐字相同）+ 本代新增 6 锁 | 回归对账须给统计口径（次数 / 文件数 / 类数分列），禁只报一个数 |
| 8 | **MCP 装配层可得性** | M4 线未做该核验 | 装配层 14 件缺、**SDK 2 件在 classpath**（D130） | 下轮成本评估按 M5 实测，不得沿用 M4 的假设 |

---

## 7. 本代踩坑与排错（写下来是为了下轮不再踩）

| 症状 | 根因 | 处置 |
|---|---|---|
| `-Dtest=X` 被当成 lifecycle phase → `BUILD FAILURE` | 在 `cmd /c "..."` 内写了 PowerShell 单引号，引号原样传给了 Maven | `cmd /c` 内部**不要**带 PS 引号；写成 `cmd /c "`"$mvn`" ... -Dtest=X"` |
| 脚本 `ParserError`，中文串处报 `Unexpected token` | 用 `powershell`（5.1）跑 UTF-8 无 BOM 脚本，按 ANSI 解码吃掉引号 | 一律 `pwsh`（7） |
| jar 包分布 `spec` 得 147 而非 146 | 把 zip 的**目录条目**计入了包分布 | 加 `-not $_.FullName.EndsWith('/')` 之类过滤 + 只算 `.class` |
| `HttpClientStreamableHttpTransport` 协议串"假空" | 只扫顶层 class，未扫 `$` 嵌套件 | 嵌套类按顶层类聚合后再判（改完 F-07 的包分布数字反而逐字成立） |
| `@RequestMapping` 前缀去重恒得 1 | 先剥字符串字面量再取值 → 全部取成空串 | **端点计数**才剥字面量；**取值统计**只剥行注释 |
| 探针每条查询尾随一行 `SQLException` | 对 `FORWARD_ONLY` 结果集调 `r.first()` | 改布尔标记，ERR 行数归 0 |
| 守卫把禁令自身判成违规（绑定形态尺命中 2） | 尺未排除守卫件与注释自指（如把 `"insert" + " into ..."` 拼接惯例算成绑定） | 尺须加"排除守卫/注释自指"限定；人工逐处判读后真绑定 = 0 |
| 断言"MCP 类不可加载"直接把测试判红 | 凭初稿推断，未实测 classpath | 先跑 `dependency:tree` 再写断言（本代据此反转结论并登记 D130） |

---

## 8. 四码速查（本代所有"没做"都必须是这四码之一，禁写"基本通过"）

| 码 | 含义 | 本代用例 |
|---|---|---|
| `PASS` | 已执行且通过 | 路A 全部锚点；A-41 单类 10 绿；六锁 6 绿；黑名单 0 命中；双库真连 |
| `FAIL` | 已执行且失败，须附错误原文 | 本代交付件无 FAIL 项（过程性失败：首版锁4、首版扫描 4 命中，均已在交付前修毕并留痕） |
| `NOT RUN` | 未执行（本可执行但没做） | 路B 跨进程调用；Origin 拒绝的运行时验证；`tools/list` 实测 |
| `BLOCKED` | 外部条件缺失（须写清缺什么） | MCP 运行时集成（**缺 Spring AI 装配层 14 构件**，本代按 A-40=C 不补） |

---

**页脚注（证据锚 + 日期）**

- 本文件全部数字/类名/行号来源：`mcp-glossary.md`（19,655 B）、`adr-mcp-dependency-transport.md`（约 21 KB）、`mcp-architecture.md`（约 11 KB）+ 五份探针原文（`mcp-jar-probe.txt` 15,989 B、`code-anchor-scan.txt` 6,318 B、`dependency-availability.txt` 2,034 B、`dependency-tree-mcp.txt` 2,507 B、`db-mysql-probe.txt` 5,258 B、`db-pg-probe.txt` 2,649 B）+ 守卫测试类 `D55McpBoundaryGuardTest.java`（6 锁）；取证日期 **2026-12-08**。
- 版本出处：Spring AI 1.1 文档 `https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-client-boot-starter-docs.html`（H66 白名单）+ SDK 0.18.3 jar 实读。
- 本文件与文档1 的互引编号一致（D124 / D125 / D126 / D128 / D129 / D130 / S-87–S-92）。
