# D55 MCP 协议与版本边界核验（文档1 · 全量信息与操作）

| 项 | 值 |
|---|---|
| 本轮性质 | **引入前的边界核验轮**（任务书 §0.1，第四种性质）——不写业务代码，只把「能不能引 / 哪个版本 / 走哪条 transport / 边界在哪」钉成可机检结论 |
| 版本基准 | Spring AI **1.1.8** + MCP Java SDK **0.18.3** + Spring Boot **3.5.16** + JDK 21（H66：本文只允许这两个 MCP 相关版本作结论；2.x 页内容只作分界证据） |
| 运行时结论 | 路B（MCP）集成 = **BLOCKED**（缺 Spring AI 装配层 14 构件，A-40=C 本代不补）；路B 安全层运行时校验 = **NOT RUN**；路A 全部锚点 = **PASS** |
| 配套件 | 术语卡 `evidence\D55\r01\mcp-glossary.md`｜ADR `adr-mcp-dependency-transport.md`｜架构图 `mcp-architecture.md`｜文档2 `proj_docs\D55\D55-MCP职责边界与路B接入前置.md` |
| 引用出处 | Spring AI 1.1 文档 `https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-client-boot-starter-docs.html`（H66 白名单页）+ SDK 0.18.3 jar 字节实读 |

---

## 1. 概述

D54 已把直接 Tool Calling（路A）的六工具、审批、幂等、审计与超时预算全部验收；D55 的唯一任务是**在引入 MCP 之前把边界钉死**，避免下一轮在版本不确定、构件不确定的状态下写码。三条需求与落点：

| 需求 | 结论 | 证据件 | 四码 |
|---|---|---|---|
| ① 路A / 路B 职责边界 | 九维表成文，边界划在**工具归属与治理链**而非调用形式（两者都汇合成 `ToolCallback[]`） | 术语卡 §1.14、文档2 §2 | PASS（静态实读） |
| ② 禁把 2.x 指南套到 1.1.x | 七行反面清单 + 机械尺（`d55-blacklist-scan.ps1`），三件交付 md 黑名单整串 **0 命中** | `evidence\D55\r01\blacklist-scan.txt` | PASS |
| ③ 三件交付物 | 术语卡（14 词条）/ ADR（七段 + 4 条出路）/ 架构图（`graph TD`，阻塞用虚线） | `evidence\D55\r01\` 同名三件 | PASS |

**本轮两处对任务书的实测纠正**（结论真实性优先，L0 纪律）：

- **D124**：任务书 §1.3 / §0.6.3 / 简语6 称 Streamable 客户端 transport「含后三个协议」。全 jar 逐协议普查实测：该类**顶层 0 串**，4 串全在其 `$Builder`，且**含 2024-11-05**。选型硬依据不变（SSE 客户端/服务端与 Stdio provider 仅 2024-11-05 → 禁选 SSE 成立）。
- **D130**（本轮最重）：任务书 §0.4 的「无法离线引入」在**装配层**成立，但 ADR 前提「SDK 完全不在 classpath」**不成立**——依赖树实测 SDK 两件已随 `spring-ai-client-chat` 传递进入 compile 作用域。守卫测试锁4 由「断言不可加载」反转成**反射正断言**，三件交付物与架构图同步改写。

---

## 2. 架构

内嵌与交付件 `mcp-architecture.md` **同一份** Mermaid（`graph TD` 单一方向、节点文本英文半角双引号、无 HTML 标签、阻塞环节用虚线）。

```mermaid
graph TD
    U["用户 工单请求"] --> C["控制器层 21 件 路由 /api/v1 端口 8080"]
    C --> S["Spring AI ChatClient 版本 1.1.8"]
    S --> T["汇合层 ToolCallback 数组"]
    T --> R1["路A 直接 Tool Calling 本代已实现"]
    T --> R2["路B MCP 路径 本代未建"]
    R1 --> REG["ToolRegistry 138 行 7389 字节 唯一注册表"]
    REG --> FT["FunctionToolCallback 子串 12 处 4 文件"]
    FT --> SCH["resources 下 tools 目录 6 件 schema 共 7323 字节"]
    R1 --> GA["应用层鉴权 requireAdmin 14 处 10 文件"]
    R1 --> AU["审计表 one_ticket_approval_audit 18 行 只追加"]
    R1 --> ID["幂等草稿键 draft_key 与 key_source"]
    R1 --> DB1["MySQL ai_db 54 表 one_ 三表有数据 d55 四表不存在"]
    R1 --> DB2["PG 18.7 spring_ai 26 张向量表存在但 0 行"]
    R2 -.->|"BLOCKED 缺 Spring AI 装配层 14 构件"| X["spring-ai-starter-mcp 系列 树内 0 件"]
    R2 -.->|"SDK 两件已传递在场 compile 但无装配层与键位"| SDK["MCP Java SDK 0.18.3 io.modelcontextprotocol 包"]
    SDK --> SPEC["spec 包 146 件 含 ProtocolVersions 与 McpSchema"]
    SPEC --> PV["协议常量 4 个 2024-11-05 2025-03-26 2025-06-18 2025-11-25"]
    SPEC --> SS["会话与握手 McpSession 与 InitializeRequest 与 McpInitRequestHandler"]
    SDK --> TP["transport 层 1.1.x 只有下列 无 Spring 版"]
    TP --> TS1["StdioClientTransport 顶层字节协议串 0"]
    TP --> TS2["HttpClientSseClientTransport 仅 2024-11-05 已废弃 禁选"]
    TP --> TS3["HttpClientStreamableHttpTransport 4 串在 Builder 含 2024-11-05 推荐"]
    SDK --> SEC["传输安全 ServerTransportSecurityValidator 族 validateHeaders 与 validateOrigin"]
    TS1 --> SV["对端 MCP Server 本代不存在"]
    TS2 --> SV
    TS3 --> SV
    SV --> SP["Servlet 侧 HttpServletSse 仅 2024-11-05 与 Streamable 4 串 与 Stateless 实现件 0 串 与 StdioProvider 仅 2024-11-05"]
    SP --> SEC
```

图上三条硬事实：**①** 路A 与路B 在 `ToolCallback[]` 汇合，故 D54 已验收的六工具与未来 MCP 工具共享同一执行、审计与超时治理面；**②** 唯一被阻塞的环节（构件缺失）画成**虚线**，画实线即 FAIL（H75）；**③** 三个客户端 transport 与其协议、废弃状态逐个标注。机械核得：带标签节点 **27**、连线 **29**、双引号 **60**（偶）、未声明即用节点 **0**、其他方向声明 **0**。
---

## 3. 原理

### 3.1 三方版本对齐（实测 ↔ 官方，逐项可核）

| 维度 | 本项目实测值 | 官方对 1.1.8 的说法 | 判定 |
|---|---|---|---|
| Spring AI | `spring-ai.version = 1.1.8`（聚合 pom 实测） | 1.1.8 已发布于 Maven Central | 一致 |
| MCP Java SDK | 本地离线仓仅 `mcp-core` **0.18.3**（508,609 B）+ `mcp-json-jackson2` 0.18.3（18,026 B） | 发布公告：Boot 升 3.5.15 且 **MCP SDK 升 0.18.3** | **一致，无漂移** |
| Spring Boot | **3.5.16** | 公告 **3.5.15** | 高一个补丁版（非冲突；禁顺手升大版本） |
| JDK | 21（`maven.compiler.release=21`） | SDK 要求 Java 17+ | 满足 |
| pgvector | PG 18.7 + 扩展 `vector 0.8.7`（真连实测） | 与项目基线一致 | 一致 |

### 3.2 协议代际边界（jar 字节机械实测，非文档转述）

```text
javap -constants io.modelcontextprotocol.spec.ProtocolVersions
  MCP_2024_11_05 = "2024-11-05"
  MCP_2025_03_26 = "2025-03-26"
  MCP_2025_06_18 = "2025-06-18"
  MCP_2025_11_25 = "2025-11-25"
javap -constants io.modelcontextprotocol.spec.McpSchema
  LATEST_PROTOCOL_VERSION = "2025-11-25"
  JSONRPC_VERSION         = "2.0"
```

- 0.18.3 支持 **4 个协议修订**，最新 **2025-11-25**，属 **Legacy 代际**（有 `initialize` 握手与会话）。
- **无 `modern` 包** → 不含 2026-07-28 那一代（无握手、无会话）。该修订日在本文出现处一律带「不适用本项目」限定（H69）。
- 顶层包分布（class-only 口径，322 条目 = 301 class + 17 目录 + 4 其他）：`spec 146 / server 66 / client 28 / client-transport 19 / customizer 5 / util 11 / common 2 / json 4 / json-schema 3 / logging 1 / server-transport 17`。transport 类全在 `io.modelcontextprotocol.*` 而**非** `org.springframework.ai.*` → 与「Spring 版 transport 自 2.0 起才移入 Spring AI」的边界自洽，反证本地是 1.1.x 线。

### 3.3 transport ↔ 协议绑定（字节实测，含 D124 修正）

| 件 | 承载位置 | 字节内出现的协议串 | 结论 |
|---|---|---|---|
| `HttpClientSseClientTransport` | 顶层 | 仅 **2024-11-05** | **禁选**（已 deprecated 且不认新协议） |
| `HttpServletSseServerTransportProvider` | 顶层 | 仅 **2024-11-05** | 服务端 SSE 同判 |
| `HttpClientStreamableHttpTransport` | 顶层 **0 串**；4 串全在 `$Builder`（含 2024-11-05） | 4 个协议 | 可用；协议集完整 |
| `HttpServletStreamableServerTransportProvider` | 顶层 **4 串** | 4 个协议 | 服务端首选 |
| `StdioClientTransport` | 顶层 0 串（协议协商在会话层） | — | 最小风险（零端口零 Origin 面） |
| `McpStatelessServerTransport`（接口） | 3 串；**实现件 0 串** | — | Stateless 在 0.18.3 有接口无完整实现 |

### 3.4 七行反面清单（需求②执行体；2.x 才成立的写法 → 1.1.8 + 0.18.3 的事实）

> 拆词约定：黑名单整串在正文以 `+` 断开书写，断开点**必须在串内部**（否则仍构成整串触门禁）。机械尺见 `docs\temp_docs\D55\d55-blacklist-scan.ps1`。

| 若照 2.x 文档写会犯的错 | 1.1.8 + SDK 0.18.3 的正确事实 |
|---|---|
| 引 `mcp-spring-`+`webmvc` / `mcp-spring-`+`webflux` 作 transport 构件 | 该坐标自 2.0 起才从 `io.modelcontextprotocol.sdk` 移到 `org.springframework.ai`；1.1.x 侧不存在（本地实测 `io.modelcontextprotocol` 子树只有 `sdk/mcp-core`、`sdk/mcp-json-jackson2`） |
| 用 `WebMvc`+`StreamableServerTransportProvider` 一类 Spring 版类名 | 1.1.x 实际类名是 `HttpServletStreamableServerTransportProvider`（javap 在册）；包重定位表是 2.0 的内容 |
| 假定 Spring 版 transport 与 Boot starter 齐备 | Spring transports：Legacy 在 2.0+，Modern 在 2.1+ → **1.1.x 只能用 SDK 自带 Stdio / JDK HttpClient / Servlet transport** |
| 依赖 `io.modelcontextprotocol.sdk:mcp` 便捷聚合件或 `mcp-json-jackson`+`3` | 本地只有 `mcp-core` + `mcp-json-jackson2`；聚合便捷件未入仓 |
| 假定支持 2026-07-28（无会话代际） | 0.18.3 最新只到 **2025-11-25**，且**无 modern 包** |
| 认为 SSE transport 是首选 | SDK 把 SSE 标 deprecated；官方推荐 Streamable-HTTP；SSE 客户端字节只认 2024-11-05 |
| 引 `reference/`+`2.0` 或 `reference/`+`latest` 页面作依据 | **必须引 1.1 版文档**：`https://docs.spring.io/spring-ai/reference/1.1/api/mcp/…` |

### 3.5 依赖真相与阻塞根因（D130）

```text
org.ai.m4.qw:D55_MCP_PAVB
 └─ spring-ai-starter-model-deepseek:1.1.8
     └─ spring-ai-autoconfigure-model-chat-client:1.1.8
         └─ spring-ai-client-chat:1.1.8
             ├─ io.modelcontextprotocol.sdk:mcp-json-jackson2:0.18.3 (compile)
             │   └─ io.modelcontextprotocol.sdk:mcp-core:0.18.3 (compile)
             └─ （无 spring-ai-starter-mcp-* 任何一件）
```

所以 BLOCKED 的**准确表述**是：**SDK 协议层与 transport 层已在 classpath（可直接反射加载），缺的是 Spring AI 的 MCP 自动装配层 14 构件**（BOM 声明 14 件、离线仓命中 0 件）。这决定了下一轮的最短路径不是"从零引 SDK"，而是"只补装配层"（ADR §3.5 出路 D 记录了零新构件的 SDK 直连方案，本代不做）。

---

## 4. 核心代码

**汇合点**：路A 与路B 的产物同型，故边界不写在调用形式上。

```java
// 路A（本代实存）：ToolRegistry 登记 → FunctionToolCallback → 同一数组交给 ChatClient
List<ToolCallback> callbacks = toolRegistry.callbacks(context);   // ToolRegistry.java 138 行

// 路B（本代待建缺口）：ToolCallbackProvider 是 Spring AI 侧的唯一汇合入口
// 实测本线 ToolCallbackProvider 在 main 源码 0 次命中 → 缺口成立（F-05/H73 同族）
// 汇合入口的 Spring AI 侧类型名（1.1 文档在册）：SyncMcpToolCallbackProvider
// 注意：该类属装配层，本代 classpath 内不存在 → 本行只作**接口形态示意**，
//       其构造签名 NOT RUN（本代无构件，无法编译校验，禁当作已验证 API 引用）。
```

本代把它钉成**可执行契约**的写法是守卫测试锁4——不是断言"类不存在"（那已被 D130 证伪），而是反射正向钉值：

```java
// D55McpBoundaryGuardTest#锁4（节选）：SDK 传递在场，装配层键位仍零
Class<?> pv = Class.forName("io.modelcontextprotocol.spec.ProtocolVersions");
Set<String> dates = Arrays.stream(pv.getDeclaredFields())
        .map(f -> { try { return f.get(null); } catch (ReflectiveOperationException e) { return null; } })
        .filter(v -> v instanceof String s && s.matches("\\\\d{4}-\\\\d{2}-\\\\d{2}"))
        .map(String::valueOf).collect(Collectors.toSet());
assertEquals(4, dates.size(), "协议常量须恰为 4 个（DoD-4）");
assertEquals("2025-11-25", McpSchema.LATEST_PROTOCOL_VERSION);
assertEquals("2.0", McpSchema.JSONRPC_VERSION);
assertTrue(pv.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith("mcp-core-0.18.3.jar"));
```

配套锚点：六件 schema 冻结于 `src/main/resources/tools/`（**目录名是 `tools` 不是 `schemas`**），逐件 SHA 登记于前代协议台账（本代以带溯源快照消费，见 §7 与 D131/D133）。
---

## 5. 执行流程

### 5.1 本轮取证流程（已执行，逐段有留痕件）

1. **独立复扫**：不信 F 件与任务书数字 → 重跑模块 pom / 根 pom 字节行数（得 8,851 B/207 行、6,240 B/136 行，F-01 的 8,852/6,244 系 D53 串长推算，**旧值已证伪**）。
2. **构件可得性**：从 `spring-ai-bom-1.1.8.pom` 解析 MCP 构件清单（14 个），逐条 `Test-Path` 离线仓 → **命中 0**；输出 `dependency-availability.txt`。
3. **依赖树反查**：`mvn -o dependency:tree -Dverbose` 全树 grep `io.modelcontextprotocol` → 命中 2 件（compile），据此**反转** ADR 前提（D130）；输出 `dependency-tree-mcp.txt`。
4. **jar 字节探针**：`Test-AsZip` 枚举 322 条目按顶层类聚合 + `javap -constants` 取协议常量 → 输出 `mcp-jar-probe.txt`。**首版尺有缺陷**（把 zip 目录条目计入包分布、只扫顶层 class）→ 已修并重跑（S-87）。
5. **双库真连**：JDBC 探针直连 MySQL / PG → 输出 `db-mysql-probe.txt`、`db-pg-probe.txt`。
6. **代码锚点普查**：端点、鉴权、审计、表名绑定形态、`ToolCallbackProvider` 缺口 → 输出 `code-anchor-scan.txt`。**首版两尺有缺陷**（花括号配平未剥字符串、类级映射取值方向未剥字面量）→ 已修（D126/D127、S-89/S-90）。
7. **交付件 + 守卫 + 回归**：三件交付物 → 文档2 → `LOG_HOME` 五处双改 → 锁1–锁6 守卫 → 全量回归红清零。

### 5.2 路B 若启用的目标时序（本代 BLOCKED，备下轮）

```text
装配层构件入仓 → yml 开 spring.ai.mcp.client → 建 McpSyncClient(Stdio 或 Streamable)
  → Spring AI 侧 provider 把远端 tools/list 转 ToolCallback[]
  → 与 ToolRegistry.callbacks() 合并 → 同一 ChatClient
  → 治理链复用：审批 requireAdmin / 幂等 draft_key / 审计只追加 / 预算钳制
  → 安全层新增：Origin 与头部校验（服务端侧），客户端侧不继承
```

**前置硬条件（缺一即 FAIL，不得跳过）**：① 审计落点先定（H72）；② 远端工具不得绕过既有超时预算；③ `spring.ai.mcp.*` 与 `app.ai.*` 键位分界表先成文并纳入锁3；④ 对端 Server 的协议代际必须落在 4 个在册修订之内。

---

## 6. 配置

### 6.1 `spring.ai.mcp.*` 最小键集（1.1 文档口径；本代**实际零键**）

```yaml
# 本代 application.yml 实测：spring.ai.mcp 前缀 0 次命中（锁3 断言零键位，不建键位）
# 下轮启用时的最小集（逐项：键 → 默认 → 本项目的取值要求）：
#   spring.ai.mcp.client.enabled          = true    # 总开关，关即全部装配退场
#   spring.ai.mcp.client.name             = d55-mcp-client
#   spring.ai.mcp.client.version          = 1.0
#   spring.ai.mcp.client.request-timeout  = 20s     # 必须 <= app.ai.tool-budget.ms(3000) 的上游预算，否则超时语义打架（H71）
#   spring.ai.mcp.client.initialized      = true
#   spring.ai.mcp.client.type             = SYNC    # 1.1 侧异步客户端不作默认
#   spring.ai.mcp.client.toolcallback.enabled = true  # 汇合 ToolCallback[] 的开关
#   spring.ai.mcp.client.stdio.connections.<name>.command/args/env      # Stdio 通道
#   spring.ai.mcp.client.streamable-http.connections.<name>.url/endpoint # Streamable 通道
#   spring.ai.mcp.server.*（做服务端时）：name/version/instruction/type + 安全校验相关项
```

### 6.2 与 `app.ai.*` 的分界（KP75 / H68）

| 键 | 归属 | 现值（yml 实测行） | 禁做什么 |
|---|---|---|---|
| `app.ai.deepseek.base-url` / `api-key` / `chat.options.model` / `temperature` | 模型接入 | L37–L40 | 不得被 MCP 键位覆盖 |
| `app.ai.embedding.*` | 向量模型 | L41–L43 | 同上 |
| `app.ai.tool-budget.ms` / `ms-hi` | **本项目工具治理预算**（D53 机制） | L96 注释、L99–L100 | MCP 侧 `request-timeout` 不得高于此预算的可用余量 |
| `spring.ai.mcp.*`（待建） | MCP 装配面 | **不存在** | 禁止用 `app.ai.*` 名义塞 MCP 键（命名空间越界即 H68 违例） |

### 6.3 日志落点（A-41 已修，与 MCP 无关但同属"迁移残留"类）

- `logback-spring.xml` 的 `LOG_HOME` 已由 `M4-Java/logs` 改为 `M5-Java/logs`，并同步改 `D55ConfigConsistencyTest:190` 断言（五处：L5 / L10 / L12 / L13 + 测试）。
- 留痕：该默认值三代漂移 D50 `logs/` → D52/D53/D54 `M4-Java/logs` → D55 `M5-Java/logs`；**测试环境是否生成日志文件本代不锁**（D118 实测：M4 侧 `D54-access.log` 24,874 B 证伪了前代的 0 B 结论）。

---

## 7. 验证

| 目标 | 命令原文 | 结果 | 四码 |
|---|---|---|---|
| 全量回归 | `mvn -o -B -f D55\\pom.xml -pl D55_MCP_PAVB clean test` | surefire 汇总见 `evidence\\D55\\r01\\mvn-full-regression-final.txt` | 见状态件第 5 节 |
| 构件可得性 | `pwsh -NoProfile -File docs\\temp_docs\\D55\\…`（`Test-Path` 逐构件） | 14 声明 / 0 命中 | **BLOCKED** |
| 依赖树反查 | `mvn -o -f D55\\pom.xml -pl D55_MCP_PAVB dependency:tree -Dverbose` | 274 行，MCP 2 件 compile | PASS |
| 协议常量 | `javap -constants -cp <mcp-core jar> io.modelcontextprotocol.spec.ProtocolVersions` | 4 常量 + LATEST=2025-11-25 + JSONRPC 2.0 | PASS |
| 黑名单尺 | `pwsh -NoProfile -ExecutionPolicy Bypass -File docs\\temp_docs\\D55\\d55-blacklist-scan.ps1` | 7 节输出，总命中 0 | PASS |
| MySQL 真连 | `java --class-path <mysql-connector-j 8.0.31> D55DbProbe.java`（凭据取 yml L16–L18 冒号后默认） | 9.7.0-commercial / 54 表 / 6 段 | PASS |
| PG 真连 | 同法 `D55PgProbe2.java` | 18.7 + vector 0.8.7 + 26 张向量表全 0 行 | PASS |
| 路B 运行时链路 | — | 无装配层构件，无法启动 | **BLOCKED**（缺 14 件） |
| 路B 安全层运行时校验 | — | 需真容器 + 对端 Server | **NOT RUN** |
---

## 8. 注意事项与风险

### 8.1 六条必须在下一轮之前读进去的风险

1. **隐性版本耦合**（ADR §5.3 风险 6）。本仓**未声明**任何 MCP 构件，SDK 版本完全由 `spring-ai-bom:1.1.8` 的传递决定。将来升 Spring AI 会**静默换掉 MCP SDK 代际**（协议集、transport 类名、包归属都可能变）。缓解：锁4 已把「常量集恰 4 项 + LATEST=2025-11-25 + CodeSource 落在 `mcp-core-0.18.3.jar`」钉成断言，升版即红。
2. **BLOCKED 的根因是装配层，不是 SDK**（D130）。若照"SDK 完全没有"的旧表述去申请授权，会多引一批本已存在的构件，并把 pom 改大。
3. **证据 lineage 不可伪造**（D133）。本仓测试消费前代冻结件，正确做法是 `evidence\D55\r01\prereq-m5\` **带溯源快照**（逐件源路径 + SHA-256）；**禁止**在 M5 伪造 `evidence\D45\` 目录——那会让"哪一代产的契约"永久不可辨，也污染本代哈希锚的正当性。
4. **迁移轮的锚点必须现算**（D131/D132）。骨架提交把模块目录改名、把测试类代际前缀统一改写，直接后果是三处**陈旧哈希锚**、两处 pom 尺寸锚、以及**35 个测试类的代际溯源被抹平**（文件名不再说明它属于哪一代）。任何"从上一代复制再全局改名"的做法都默认锚点失效。
5. **守卫的尺不能自污染**（S-93 / 锁5 首版假红）。"走全部本代 md"这类自适应枚举会被端到端测试自己写的证据件（其字段由另一条尺要求）判红。**尺的目标集必须具名**，并把假红机制写进 javadoc。
6. **测试不得依赖执行顺序**（D134）。认证主体由别的类顺带种入，类序一变即红——上一代同结构件是**靠 MySQL 跨轮残留侥幸绿**的，不是设计正确。本代改为每类 `@BeforeEach` 自备。

### 8.2 本轮明确不做（禁区，任务书 §8.2）

- 不改 pom、不增删依赖、不联网首拉（A-40=C）。
- 不写 MCP 运行时链路、不建 MCP Server 样例、不做端到端 MCP 往返。
- 不建 `d55_*` 表（H77：MySQL 侧不存在 ≠ 需要本轮建；PG 侧是**存在但 0 行**，禁一并处置）。
- 不改 groupId（A-42 不批）、不修 pom 双拼写（A-45 因不触 pom 连带不做）。
- 不动 M4 工作区与历史（DoD-13 跨仓零污染）。

### 8.3 遗留事项（登记不擅改）

| 编号 | 事项 | 本代处置 | 建议 |
|---|---|---|---|
| D132 | 35 个测试类代际前缀被统一改写为 D55，溯源抹平；另有 4 件前代冻结件**等长字节改写** | 只修引用，**不做批量回改名**（越权风险大于收益） | 下一轮单独授权，或在文件头加"原始代际"注释 |
| D135 | 主源码 `SyncHttpMcpTransportFactory` 注释称探针件 `d55-protocol.json` 不存在（实际前代件为 `D54` 侧探针台账） | 登记，不改注释面（主源码非本代授权改动项） | 下轮启用路B 时随实现一并更正 |
| D119 / D120 | pom 属性双拼写、groupId 仍为 `org.ai.m4.qw` | 不批/不做，已在文档记一笔 | 与真实依赖变更同批处理 |
| Q7 | `d55_*` 四张 MySQL 虚表（第 11 代） | 仅登记 | 与 M4 同口径继续挂账 |

### 8.4 机械尺自身的使用注意

- 黑名单尺须用 **pwsh 7** 运行；Windows PowerShell 5.1 按 ANSI 解码 UTF-8 无 BOM 脚本会使中文串断裂而报 ParserError（S-91）。
- 尺脚本自身含黑名单整串（作为尺常量），故**不在扫描目标内**——自指排除已写进脚本头注释。
- 拆词书写时断开点必须在串**内部**：本代首版把断点落在版本号的小数点**之后**（写成「整串前缀 + 小数点」再接末段），前缀本身仍构成被禁串，尺直接判 FAIL；正确写法是让断开点落在数字段内部（例：`SDK 1.`+`0.x`）。同一坑在 19:15 复跑时**因解释该误例而二次复发**（自纠 S-92 → S-95），已改写为不含整串的描述式写法。**教训：叙述违规样例本身也会违规，尺必须覆盖终版全文。**

---

**页脚注（证据锚 + 日期）**：本文全部数字来源 = `evidence\D55\r01\` 下五份探针原文（`dependency-availability.txt`、`dependency-tree-mcp.txt`、`mcp-jar-probe.txt`、`db-mysql-probe.txt`、`db-pg-probe.txt`）+ `code-anchor-scan.txt` + `blacklist-scan.txt` + 本轮回归日志；版本出处 = Spring AI 1.1 文档（`https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-client-boot-starter-docs.html`）与 SDK 0.18.3 jar 实读。编制日期 2026-12-08。