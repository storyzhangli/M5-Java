# D55 MCP 架构图（1.1.8 + SDK 0.18.3 实际可用面）

| 项 | 值 |
|---|---|
| 落点 | `docs\evidence\D55\r01\mcp-architecture.md`（文档1 内嵌同一份） |
| 画图基准 | 任务书 §1.3，**协议标注按本代字节实测修正**（偏差 D124） |
| 硬约束遵守 | 仅画 1.1.8 + SDK 0.18.3 实际存在的件；2.x 才有的件（Spring 版 transport、`modern` 包、重定位类名）**一律不出现**；阻塞环节用**虚线**；节点文本英文半角双引号；**无 HTML 标签**；`graph TD` 单一方向 |
| 运行时状态 | 路B 全链路 = **BLOCKED（离线仓缺 14 构件，本代不补）**；安全层运行时校验 = **NOT RUN**。本图是**依赖与职责边界图**，不是运行时链路图 |

## 0. 与 §1.3 基准图的两处刻意的不一致（可机检优先）

| # | 基准图写法 | 本图写法 | 理由 |
|---|---|---|---|
| ① | 节点文本内含 HTML 换行标签（写作 `<`+`br/>` 拼接形态，本行按术语卡 §0 拆词约定书写，以免触发自检门禁） | 节点文本单行、细节移到 §2 节点表 | §6 硬判据① 要求「无 HTML 标签」，基准图自身与之冲突。取**可机检的那条判据**（自纠 S-92） |
| ② | Streamable 节点标「协议 2025-03-26/06-18/11-25」 | 标「4 串全含，含 2024-11-05，承载件为 `$Builder`」 | 字节实测优先于文档/初稿措辞（H67 同族纪律）；见 D124 |

## 1. 架构图（Mermaid 源）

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
    SEC -.->|"运行时校验 NOT RUN 需构件到位"| H72["审计归属先定后写 H72"]
```

**闭合校验（机械现算，见 `blacklist-scan.txt` 第 6 节）**：带标签节点 **27** 个、连线 **29** 条、双引号 **60**（偶数）、未声明即使用的节点 **0**、`graph TD` 声明 **1** 处、其他方向 0、HTML 标签 **0**、闭合 mermaid 块 **1**、围栏行 2（成对）。节点清单：`U C S T R1 R2 REG FT SCH GA AU ID DB1 DB2 X SDK SPEC PV SS TP TS1 TS2 TS3 SEC SV SP H72`。

## 2. 节点说明表（图内每个数字的口径）

| 节点 | 数字/标注 | 口径与实测来源 |
|---|---|---|
| 控制器层 21 件 | `*Controller.java` **21 文件**；宽尺 `*Controller*` 22 件，差集唯一 `ControllerAccessLogAspect.java` | `code-anchor-scan.txt`；F-10/F-25 |
| 路由 /api/v1 端口 8080 | 类级 `@RequestMapping` 命中 **21 类 / 17 种取值**，重复 `/api/v1/ai`×4、`/api/v1`×2，非 `/api/v1` 起始 = **0**；端口 yml L7 | `code-anchor-scan.txt`；F-25（取值统计须保留字符串字面量，见 S-89） |
| ChatClient 1.1.8 | 聚合 pom L43 `spring-ai.version = 1.1.8`（6,240 B/136 行） | pom 现算；F-18 |
| **汇合层 ToolCallback 数组** | `ToolCallback` 宽子串 **66 次/14 文件**（MAIN 32/7 + TEST 34/7），词界 **17 次/9 文件**（MAIN 9/4 + TEST 8/5） | F-05 + 本代尺纠正 **D126**（66 属宽子串尺，非词界尺） |
| ToolRegistry 138 行 7389 字节 | 物理件实测 7,389 B / 138 行；引用面 main **8 次/7 文件** | `code-anchor-scan.txt`；F-24 |
| FunctionToolCallback 12 处 | 子串尺 **12/4**（含 import 行前导点）；词界尺（不含 import）**11/4** | F-24 + 本代尺细化（两尺并列，见 §3） |
| tools 目录 6 件 7323 字节 | `create_ticket_draft` 1,391 / `get_device_status` 1,020 / `query_maintenance_ticket` 1,186 / `query_spare_part` 1,017 / `query_spare_stock` 1,306 / `search_fault_manual` 1,403；目录名是 `tools` 非 `schemas` | 逐件字节现算；F-24 |
| requireAdmin 14 处 | MAIN 严尺带括号 **14 次/10 文件**；宽子串 MAIN 16 次（差 2 = `requireAdminActor` 私有方法）；TEST 侧另 8 次/6 文件 | `code-anchor-scan.txt`；D113 双尺口径复现 |
| 审计表 18 行 | `COUNT=18 / MIN(id)=78 / MAX(id)=308`，tenant 分布 `D54E2E`=16 + `NULL`=2 | `db-mysql-probe.txt` 现算（MIN 不变才证只追加） |
| MySQL 54 表 | 表总数 **54**；`one_ticket_draft` 14 列/3 行、`one_auth_principal` **9 列**/4 行、`one_ticket_approval_audit` 14 列/18 行、`one_spare_stock` 16 列/0 行；`d55_` 四张 **NOT-EXISTS**；代际集合 d39–d44 | `db-mysql-probe.txt`；F-12/F-13 |
| PG 26 张 0 行 | PostgreSQL **18.7**、扩展 `vector 0.8.7`、public 表 40 张、`d30..d55_vector_store` **26 张全存在**、d50–d55 行数**全 0**、`vector_store` 旧表 30 行；`one_d55_vector_store` **42P01 不存在** | `db-pg-probe.txt`；F-14（与 MySQL 侧根因相反，H77 禁互推） |
| SDK 0.18.3 | `mcp-core-0.18.3.jar` 508,609 B、SHA256 `EEF058D9…845E27`；条目 **322** = class **301** + 目录 17 + 其他 4；`Implementation-Version: 0.18.3` | `mcp-jar-probe.txt`；闭合等式现算 |
| **SDK 的 classpath 归属（D130）** | `dependency:tree`（274 行）实测链：`D55_MCP_PAVB → spring-ai-starter-model-deepseek:1.1.8 → spring-ai-autoconfigure-model-chat-client → spring-ai-client-chat → io.modelcontextprotocol.sdk:mcp-json-jackson2:0.18.3:compile → mcp-core:0.18.3:compile`。**即 SDK 层已在 compile classpath（传递），非"零 MCP 构件"** | `dependency-tree-mcp.txt`（同日）；守卫测试锁4 以 `CodeSource` 断言来源 jar 名 |
| **装配层缺失** | 同一 tree 内名含 mcp 的 **spring-ai 构件行数 = 0**；模块 pom **21 个 `<dependency>` 块**无一含 mcp；yml `mcp` 命中 0 → 缺的是自动配置/注解支持/便捷聚合层（BOM 声明 14 件，命中 0） | 同两文件 + `dependency-availability.txt` |
| spec 包 146 件 | class-only 完整包路径口径：`spec 146`、`server 66`、`client 28`、`client/transport 19`、`server/transport 17`、`client/transport/customizer 5`、`util 11`、`json 4`、`json/schema 3`、`common 2`，合计 301 | 同文件；F-07 口径复现（首版含目录条目会得 147，见 S-87） |
| 协议常量 4 个 | `javap -constants`：`MCP_2024_11_05 / 2025_03_26 / 2025_06_18 / 2025_11_25`；`McpSchema.LATEST_PROTOCOL_VERSION = 2025-11-25`、`JSONRPC_VERSION = 2.0` | 同文件；DoD-4 |
| 会话与握手 | `McpSession`/`McpClientSession`/`McpServerSession`/`McpStreamableServerSession`/`McpTransportSession` 族在库；`McpSchema$InitializeRequest`、`McpSchema$InitializeResult`、`server/McpInitRequestHandler` 在库 → **Legacy 代际特征成立** | 同文件；H69 |
| transport 三客户端件 | Stdio 顶层件 **0** 串；SSE 件**仅 2024-11-05**；Streamable 顶层件 **0** 串而 `$Builder` **4 串全含** | 同文件字节普查；DoD-5（**修正 D124**） |
| 传输安全 | 6 件在库 + 3 签名 javap 实读；归属包 `io.modelcontextprotocol.*`（非 Spring 侧 mcp 包） | 同文件；DoD-6/H71 |
| Servlet 侧四件 | `HttpServletSseServerTransportProvider` 仅 2024-11-05；`HttpServletStreamableServerTransportProvider` 4 串全含；`HttpServletStatelessServerTransport` 实现件 0 串（3 串在接口 `spec/McpStatelessServerTransport`）；`StdioServerTransportProvider` 仅 2024-11-05 | 同文件；**修正 D124** |

## 3. 图上的三条硬事实（与任务书 §1.3 一致，且经本代复算）

1. **路A、路B 在 `ToolCallback[]` 汇合** → D54 已验收的六工具与其治理链（鉴权 14 处 / 审批 / 幂等 / 审计 18 行）对未来 MCP 工具**同一套**；因此"边界"划在**工具归属与治理链**，不在调用形式。汇合点缺口精确定位：`ToolCallbackProvider` 在 MAIN **0 次/0 文件**（全仓唯一 1 次命中是测试件 `ToolCallbackBoundaryGuardTest` 的守卫自指）、`SyncMcpToolCallbackProvider` **0 次**。
2. **被阻塞的环节是"Spring AI 的 MCP 装配层"，不是 MCP 类型系统**（本代关键反转，偏差 **D130**）。图中以两条虚线分别标注：`spring-ai-starter-mcp 系列`（tree 内 0 件）与 `SDK 两件已传递在场但无装配层/无键位`。SDK 层能加载（锁4 反射证明）只说明**类型可用**，不等于任何握手、`tools/list` 或 transport 收发发生过——那仍是 `BLOCKED`。禁把任一段画成实线（H75 判 FAIL）。
3. **transport 与其协议/废弃状态逐个标注**，且标注来源是 **class 字节**而非文档措辞：SSE 只认 2024-11-05 故禁选；Streamable 认全部 4 个（承载位置在 `$Builder`）故推荐；Stdio 顶层件不含协议串（协议集由 `protocolVersions()` 默认实现提供），适合回环。

## 4. 本图不主张的事（防误读）

- 不主张 MCP 客户端/服务端曾成功连通（`BLOCKED`）。
- **不主张"MCP 类不可用"**：SDK 两件确在 compile classpath（传递引入）。本图只主张**没有装配层、没有配置键、没有实例化的 transport/client/server**（D130 的准确表述）。
- 不主张 Origin 校验在运行时拒绝过非法请求（安全层运行时 `NOT RUN`）。
- 不主张存在 2.x 线的任何件（图中 `SDK 0.18.3` 子树内 `modern` 包条目实测 **0**，`Export-Package` 10 包无该项）。
- 不主张 PG 与 MySQL 的"查不到数据"同源（MySQL 是表不存在，PG 是表在 0 行，H77）。

---

**页脚注（证据锚 + 日期）**

- 构件与协议标注来源：`mcp-jar-probe.txt`（2026-12-08，15,989 B）；14 构件缺失来源：`dependency-availability.txt`（同日）；路A 锚点来源：`code-anchor-scan.txt`（同日）；双库三态来源：`db-mysql-probe.txt`、`db-pg-probe.txt`（同日）。
- 版本出处：Spring AI 1.1 文档 `https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-client-boot-starter-docs.html` + SDK 0.18.3 jar 实读（H66）。
- 本图 Mermaid 语法自查：`graph TD` 单方向、节点文本全为英文半角双引号、无 HTML 标签、无 2.x 类名整串（经 `blacklist-scan.txt` 机械复核）。
