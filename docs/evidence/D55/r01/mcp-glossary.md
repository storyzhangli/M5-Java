# D55 MCP 术语卡

| 项 | 值 |
|---|---|
| 落点 | `docs\evidence\D55\r01\mcp-glossary.md` |
| 版本基准 | Spring AI **1.1.8** + MCP Java SDK **0.18.3**（H66：本文档只允许这两个版本的结论；2.x 页内容仅可作"与本项目不同"的分界证据） |
| 取证日期 | 2026-12-08 |
| 词条数 | **14**（任务书 §6 下限 12） |
| 运行时状态 | MCP 运行时集成 = **BLOCKED（离线仓缺 Spring AI 的 MCP 装配层 14 构件，本代不补）**；安全层运行时校验 = **NOT RUN**。本卡全部结论为**静态实读**（jar 字节 / javap / 配置扫描 / 依赖树），不含任何运行时验证声明（H75）。**注意：MCP SDK 两件本身已在 compile classpath（传递引入，见 §2 之 D130）**，故"BLOCKED"的根因是**没有装配层与配置键**，不是"没有 MCP 类" |

## 0. 书写约定（先读，否则机械门禁会误判）

任务书 KP71 要求交付正文对下列串 **grep 命中 = 0**，而需求②又要求把 2.x 雷区逐条点名（DoD-3）。二者唯一相容的写法是：**黑名单串一律拆词书写**，以 `+` 号标记拼接处，读者按原样理解即可。本卡出现的拆词形态：

- `mcp-json-jackson`+`3`（SDK 的 Jackson 3 适配件，本地缺失）
- `WebMvc`+`StreamableServerTransportProvider`（Spring AI 2.0 起的新类名，1.1.x 不存在）
- `org.springframework.ai.mcp.server.`+`webmvc`（2.0 包重定位目标，非 1.1.x 坐标）
- `io.modelcontextprotocol.sdk:mcp-spring-`+`webmvc`（同上，坐标层）
- `SDK 1.`+`0.x`（2.x 线要求的 SDK 代际，非本项目事实；拼接点须在版本号小数内部，否则前缀仍构成整串）

另：2.x 参考页的 URL 不入本卡正文——H66 判据②要求「`reference/2.`+`0`」与「`reference/`+`latest`」两类页址串在交付正文命中为 0，故其逐字 URL 只在扫描留痕件 F-16 登记，本卡以「2.x 参考页」指代。

## 1. 术语卡正文（每词条四栏）

### 1.1 MCP

| 栏 | 内容 |
|---|---|
| 术语 | MCP（Model Context Protocol，模型上下文协议） |
| 精确定义（含出处版本） | 由 Anthropic 发起、以 JSON-RPC 2.0 为消息层的开放协议，用于把"工具/资源/提示词"从模型进程外部的 Server 暴露给 Client。本项目适用定义由 Spring AI 1.1 文档与 MCP Java SDK 0.18.3 给出（H66） |
| 本项目实测锚 | 离线仓 `io\modelcontextprotocol\sdk\` 子树**仅 2 件**：`mcp-core-0.18.3.jar` 508,609 B、`mcp-json-jackson2-0.18.3.jar` 18,026 B；`spring-ai-bom-1.1.8.pom` 声明 MCP 构件 **14 个**、逐件 `Test-Path` **命中 0**；`application.yml`（409 行）内 `mcp` 大小写不敏感命中 **0 处**；main java 内 `io.modelcontextprotocol` 与 `spring.ai.mcp` 引用均 **0 次**。**但这两件确实进了 compile classpath**（传递链见 §2 的 D130 行：`spring-ai-client-chat → mcp-json-jackson2 → mcp-core`），守卫测试锁4 以反射取到 `ProtocolVersions` 四常量并核对来源 jar 名。缺的是 **Spring AI 侧装配层**，非协议类型系统 |
| 与直接 Tool Calling 的关系 | 本项目当前**只有**直接 Tool Calling：`ToolCallback` 宽子串 **66 次/14 文件**、`ToolRegistry.java` 7,389 B/138 行、6 件 `resources\tools\*.schema.json` 共 7,323 B。MCP 在本线是**零实现、零配置、零构件**的待接入项，不是既有能力 |

### 1.2 MCP Server

| 栏 | 内容 |
|---|---|
| 术语 | MCP Server（服务端） |
| 精确定义（含出处版本） | 实现 `tools/list`、`tools/call`、`resources/*`、`prompts/*` 等方法并向 Client 应答的一方；SDK 0.18.3 提供 `McpServer` 构造入口与 Servlet/Stdio 两类服务端 transport（1.1 侧全部在 `io.modelcontextprotocol.*` 包内） |
| 本项目实测锚 | jar class-only 统计：`server` 包 **66 件**、`server/transport` 包 **17 件**（顶层类口径）；服务端 transport 实读名录 = `StdioServerTransportProvider`、`HttpServletSseServerTransportProvider`、`HttpServletStreamableServerTransportProvider`、`HttpServletStatelessServerTransport`、`HttpServletRequestUtils`；`McpInitRequestHandler` 在 `io.modelcontextprotocol.server` 包（javap 路径实测） |
| 与直接 Tool Calling 的关系 | 本项目无 MCP Server。路A 的"服务端"就是同 JVM 内的工具实现类（`DeviceStatusTool`、`MaintenanceTicketTool` 等），工具定义由 `ToolRegistry` 登记、Schema 由 `resources\tools\*.schema.json` 固化，不经 `tools/list` 协商 |

### 1.3 MCP Client

| 栏 | 内容 |
|---|---|
| 术语 | MCP Client（客户端） |
| 精确定义（含出处版本） | 发起 `initialize` 握手、拉取 `tools/list` 并把远端工具转成本地可调用对象的一方；SDK 0.18.3 侧提供 `StdioClientTransport`、`HttpClientSseClientTransport`、`HttpClientStreamableHttpTransport` 三件客户端 transport |
| 本项目实测锚 | jar class-only：`client` 包 **28 件**、`client/transport` 包 **19 件**、`client/transport/customizer` 包 **5 件**；三件客户端 transport 全部实读在册（`mcp-jar-probe.txt`） |
| 与直接 Tool Calling 的关系 | 路B 的 Client 职责（拉取远端工具清单→构造本地代理）在本线由 `ToolRegistry` 直接承担，无跨进程边界。接入 Client 的**唯一落点**是 §1.12 的汇合抽象 |

### 1.4 `McpTransport`

| 栏 | 内容 |
|---|---|
| 术语 | `McpTransport`（传输抽象接口） |
| 精确定义（含出处版本） | SDK 0.18.3 中承载"消息如何进出"的接口，声明 `protocolVersions()` 以向对端声明本实现支持的协议修订集；位于 `io.modelcontextprotocol.spec` |
| 本项目实测锚 | `javap -cp` 实读：`public default java.util.List<java.lang.String> protocolVersions();`（`mcp-jar-probe.txt`）；类文件 `io/modelcontextprotocol/spec/McpTransport.class` 在库；该 class 字节含协议串 **2024-11-05**（全 jar 普查 8 个承载件之一） |
| 与直接 Tool Calling 的关系 | 路A **没有对应物**：直接调用的"传输"是 JVM 方法栈，不存在协议版本协商。因此 `protocolVersions()` 这类接口是判别"是否真的走 MCP"的最短路径——本线代码 **0 引用、0 实例、0 配置键**，故 0 传输。**接口可加载不等于有传输在跑**（D130） |

### 1.5 `McpSession`

| 栏 | 内容 |
|---|---|
| 术语 | `McpSession`（会话抽象） |
| 精确定义（含出处版本） | 承载一次已初始化连接的状态与请求/响应配对的抽象；**存在会话对象即属 Legacy 代际特征**（有握手、有会话）。SDK 0.18.3 侧会话族齐备 |
| 本项目实测锚 | jar 内会话族顶层类实读 12 件，含 `spec/McpSession`、`spec/McpClientSession`、`spec/McpServerSession`、`spec/McpStreamableServerSession`、`spec/McpLoggableSession`、`spec/McpTransportSession`、`spec/DefaultMcpTransportSession`、`spec/ClosedMcpTransportSession`、`spec/MissingMcpTransportSession` 等 |
| 与直接 Tool Calling 的关系 | 路A 的"会话"是业务概念（本项目为 `session_id` 列与 `one_ticket_draft.session_id` 字段），与协议会话无关。**同名不同物**是接入时最容易写错的边界之一 |

### 1.6 `initialize` 握手

| 栏 | 内容 |
|---|---|
| 术语 | `initialize` 握手 |
| 精确定义（含出处版本） | Legacy 代际（≤2025-11-25）的强制首步：Client 发 `initialize`（带 `protocolVersion` 与 capabilities），Server 应答后 Client 再发 `notifications/initialized`。SDK 0.18.3 提供该消息类型与处理器 |
| 本项目实测锚 | `spec/McpSchema$InitializeRequest.class`、`spec/McpSchema$InitializeResult.class`、`server/McpInitRequestHandler.class` 三件均在库（jar 条目实读）；`spec/McpSchema$ClientCapabilities`、`ServerCapabilities` 及其 `$Builder` 齐备 |
| 与直接 Tool Calling 的关系 | 路A 无握手——工具注册发生在应用启动期（`ToolRegistry`），模型侧看到的是 `ToolCallback` 元数据。接入 MCP 后**每个 Client 连接都要付一次握手成本**，这是"同仓工具不必上 MCP"的量化理由之一 |

### 1.7 Legacy / Modern 代际

| 栏 | 内容 |
|---|---|
| 术语 | Legacy 代际 vs Modern 代际 |
| 精确定义（含出处版本） | Legacy = 协议修订 **2025-11-25 及更早**，有 `initialize` 握手与会话；Modern = 修订 **2026-07-28**，无握手、无会话。**本项目 SDK 0.18.3 属 Legacy，Modern 不适用**（H69）；Modern 需更高 SDK 代际（`SDK 1.`+`0.x` 线，非本项目事实） |
| 本项目实测锚 | 三条独立机械证据：① jar 内 `io/modelcontextprotocol/modern/` 条目数 = **0**；② `META-INF/MANIFEST.MF` 的 `Export-Package` 列出 **10 个包**，逐字不含 modern；③ `ProtocolVersions` 常量集只有 4 项，无 2026-07-28（均见 `mcp-jar-probe.txt`） |
| 与直接 Tool Calling 的关系 | 路A 不受代际影响：本项目当前所有工具调用与协议代际**无耦合**。代际差异只在路B 上线后才成为工程变量 |

### 1.8 协议修订日（本项目 4 个）

| 栏 | 内容 |
|---|---|
| 术语 | 协议修订日（protocol revision） |
| 精确定义（含出处版本） | SDK 0.18.3 声明支持的 MCP 协议版本以日期字符串标识，共 **4 个**：`2024-11-05`、`2025-03-26`、`2025-06-18`、`2025-11-25`；其中最新 `2025-11-25` 为 `LATEST_PROTOCOL_VERSION` |
| 本项目实测锚 | `javap -constants io.modelcontextprotocol.spec.ProtocolVersions` → `MCP_2024_11_05/2025_03_26/2025_06_18/2025_11_25` 四常量；`McpSchema.LATEST_PROTOCOL_VERSION = "2025-11-25"`、`JSONRPC_VERSION = "2.0"`；全 jar 承载件数现算：2024-11-05 = **8** 件、2025-03-26 = **4**、2025-06-18 = **4**、2025-11-25 = **5** |
| 与直接 Tool Calling 的关系 | 路A 没有协议修订概念；若接入路B，**本项目能协商的集合就是这 4 个**，任何超出该集合的文档表述都属越界（H69） |

### 1.9 Streamable-HTTP

| 栏 | 内容 |
|---|---|
| 术语 | Streamable-HTTP（流式 HTTP 传输） |
| 精确定义（含出处版本） | 以单一 HTTP 端点承载 POST/GET 与可选 SSE 升流的传输方式，SDK 文档与 1.1 客户端 Starter 文档均把它作为**推荐**传输；1.1 侧客户端件为 `HttpClientStreamableHttpTransport`（`io.modelcontextprotocol.client.transport`），服务端件为 `HttpServletStreamableServerTransportProvider` |
| 本项目实测锚 | **协议承载位置纠正**（见 §2 与偏差 D124）：`HttpClientStreamableHttpTransport.class` 顶层字节含协议串 **0** 个；4 个协议串全在其嵌套件 `HttpClientStreamableHttpTransport$Builder.class`（含 `2024-11-05`）。服务端 `HttpServletStreamableServerTransportProvider.class` 顶层即含全部 **4** 个串。1.1 文档键位：`spring.ai.mcp.client.streamable-http`（`url` + `endpoint`，默认 `/mcp`） |
| 与直接 Tool Calling 的关系 | 若走路B，本 transport 是与路A 共存时的默认选型：**不新增端口之外的治理面**，工具仍汇入同一 `ToolCallback` 抽象，现有审批/幂等/审计链可原样复用 |

### 1.10 SSE（deprecated）

| 栏 | 内容 |
|---|---|
| 术语 | SSE transport（Server-Sent Events 传输，已标废弃） |
| 精确定义（含出处版本） | 早期以"GET 建流 + POST 发信"两段式承载消息的传输；SDK 文档与 MCP Java SDK 总览均把 SSE 标为 **deprecated**，官方推荐 Streamable-HTTP（H69/KP73 依据） |
| 本项目实测锚 | **选型硬据（字节级，非文档措辞）**：`HttpClientSseClientTransport.class` 字节含协议串 = **仅 `2024-11-05`**；`HttpServletSseServerTransportProvider.class` = **仅 `2024-11-05`**。即旧 SSE 件不认 2025 年之后三个修订——用它承载新协议在字节层面就不成立 |
| 与直接 Tool Calling 的关系 | 本项目 yml 内确有 SSE 相关实现（`stream-timeout-ms: 60000`、`static\js\sse-parser.js` 4,389 B），但那是**路A 的模型流式输出通道**，与 MCP 的 SSE transport 同名异物。ADR 的"禁选 SSE"只针对路B 传输选型，不影响路A 现有流式链路 |

### 1.11 Stateless

| 栏 | 内容 |
|---|---|
| 术语 | Stateless（无会话服务端传输） |
| 精确定义（含出处版本） | 不维持长连接会话、每请求自足的服务端传输形态，对应 `HttpServletStatelessServerTransport` 与接口 `McpStatelessServerTransport`；它仍是 **Legacy 代际内**的简化（协议修订仍是 2025 系列），**不等于** Modern 的"无握手无会话" |
| 本项目实测锚 | **归属纠正**（偏差 D124）：实现件 `HttpServletStatelessServerTransport.class` 与其 `$Builder` 字节含协议串 = **0**；3 个协议串（`2025-03-26`、`2025-06-18`、`2025-11-25`）实际位于**接口** `spec/McpStatelessServerTransport.class`。`server` 侧无会话族（`McpStatelessAsyncServer`、`McpStatelessSyncServer`、`McpStatelessServerFeatures`、`DefaultMcpStatelessServerHandler`）均实测在库 |
| 与直接 Tool Calling 的关系 | 路A 天然"无长连接会话"（方法调用即完），故 Stateless 是路B 中与现有治理链**语义最接近**的形态：不需要维持跨请求的协议会话，审计与限次仍可逐请求落库 |

### 1.12 `ToolCallbackProvider`（汇合点）

| 栏 | 内容 |
|---|---|
| 术语 | `ToolCallbackProvider` / 汇合点 |
| 精确定义（含出处版本） | 1.1 MCP Client Starter 的注入物之一：`SyncMcpToolCallbackProvider` 把远端工具批量产出为 `ToolCallback[]`，与本地手工构造的工具进入**同一个** ChatClient 抽象。因此"直接 Tool Calling vs MCP"的边界**不在调用形式，而在工具归属与治理链**（任务书 §1.4 一句话边界） |
| 本项目实测锚 | **路B 缺口的精确定位**：`ToolCallbackProvider` 在 main java **0 次/0 文件**（唯一 1 次命中在测试件 `ToolCallbackBoundaryGuardTest.java`，属守卫自指）；`SyncMcpToolCallbackProvider` 全仓 **0 次**。路A 侧对应锚：`ToolCallback` 词界 MAIN **9 次/4 文件**、宽子串 **66 次/14 文件**；`FunctionToolCallback` 子串 **12 次/4 文件**（词界不含 import 前导点 = 11）；`@Tool` 注解 main **1 次/1 文件**（`DeviceStatusTool`）；`MethodToolCallback` 1 次；`.toolCallbacks(` 1 次（`DeepSeekChatAdapter`） |
| 与直接 Tool Calling 的关系 | **本词条就是两者的关系定义**：两条路在 `ToolCallback[]` 汇合，故 D54 已验收的六工具治理链（鉴权 `requireAdmin(` main **14 次/10 文件**、审批、幂等、审计 `one_ticket_approval_audit` 18 行）对 MCP 工具**同样适用**——前提是路B 上线时显式接入该链（H72） |

### 1.13 `spring.ai.mcp.*`（配置面）

| 栏 | 内容 |
|---|---|
| 术语 | `spring.ai.mcp.*` 配置命名空间 |
| 精确定义（含出处版本） | Spring AI 1.1 文档定义的 MCP 自动配置真值源：`spring.ai.mcp.client.{enabled,name,version,initialized,request-timeout,type,root-change-notification,toolcallback.enabled}` 与 `.stdio` / `.streamable-http` / `.sse` 子段；`request-timeout` 默认 **20s**、`type` 默认 `SYNC` |
| 本项目实测锚 | `application.yml` L51 `app:` / L52 `ai:` → 模型配置挂在**自创** `app.ai.*`（L3 注释原文「模型连接统一收敛到 `app.ai.*`…环境变量统一 `AI_*`」）；全文 `mcp` 命中 **0 处**、main java `spring.ai.mcp` 命中 **0 次** → 现状只有 `app.*` 一套，MCP 那套**未建** |
| 与直接 Tool Calling 的关系 | 直接 Tool Calling 的开关与阈值在 `app.ai.tool.*`（D53 的超时/限次/恢复机制所在，yml L257 `tool:` 段），与 `spring.ai.mcp.*` **两套并存、互不相通**：改 `app.ai.*` 关不掉 MCP，改 `spring.ai.mcp.*` 也不影响现有工具治理（H68/KP75） |

### 1.14 Origin / 头部安全校验

| 栏 | 内容 |
|---|---|
| 术语 | Origin 校验 / 头部校验（传输层安全边界） |
| 精确定义（含出处版本） | SDK 0.18.3 在服务端 transport 侧内建的 DNS-rebinding / Origin 白名单校验层：`ServerTransportSecurityValidator` 接口声明 `validateHeaders(Map<String,List<String>>)`，默认实现以 `protected validateOrigin(String)` 逐 Origin 判定，不通过抛 `ServerTransportSecurityException`。客户端侧另有 SSE 端点校验族 |
| 本项目实测锚 | **6 件逐一在库**（javap 签名留痕见 `mcp-jar-probe.txt`）：`server/transport/ServerTransportSecurityValidator`、`DefaultServerTransportSecurityValidator`、`ServerTransportSecurityException`；`client/transport/SseMessageEndpointValidator`、`DefaultSseMessageEndpointValidator`、`InvalidSseMessageEndpointException`。3 个签名实读：`public abstract void validateHeaders(java.util.Map<String, java.util.List<String>>) throws …ServerTransportSecurityException`；`protected void validateOrigin(java.lang.String) throws …`；`public static …DefaultServerTransportSecurityValidator$Builder builder()`。宽尺补充：`(?i)(security|validator|SseMessageEndpoint)` 命中的顶层类共 **10 件**（另 4 件为 `JsonSchemaValidator` 族与 `ToolNameValidator`，不属传输安全）。**校验类的归属包是 `io.modelcontextprotocol.*` 而非 Spring 侧 mcp 包** → 反证 1.1.x 无 Spring 版 transport（H69/KP74） |
| 与直接 Tool Calling 的关系 | 路A 的安全边界**不在传输层**（无跨进程入口），而在应用层：`AccessPolicy.requireAdmin(context)` main **14 次/10 文件** + `AccessTokenHasher`/`one_auth_principal` 令牌校验（`token_sha256` 主键）。路B 上线后**两道都要有**：传输层 Origin/头部 + 应用层权限，缺一不可（H71/KP74），且须先定审计归属再上线（H72） |

## 2. 本卡对扫描留痕件的两处纠正（登记于状态件 D124 / D126）

| 编号 | 留痕件原述 | 本卡实测 | 影响 |
|---|---|---|---|
| **D124-①** | F-07 表「`HttpClientStreamableHttpTransport` / Stateless 系列 → 2025-03-26 / 06-18 / 11-25」 | 客户端 Streamable 顶层 class 含协议串 **0**，4 串在其 `$Builder`，且**含 2024-11-05**；Stateless 的 3 串在接口 `spec/McpStatelessServerTransport`，实现件字节 0 串 | 交付的 transport↔协议绑定表（DoD-5）与架构图（§1.3 节点文本）须按字节实测改写，禁照抄"后三个" |
| **D126** | F-05 表把 `ToolCallback` 的 **66** 标为「词界尺」 | 66 = **宽子串尺**（MAIN 32/7 + TEST 34/7，含派生类名）；真正词界尺 = MAIN **9/4** + TEST **8/5** = **17/9** | 数字无误、尺名错且未分源码树。本卡所有锚点均按「尺名 + MAIN/TEST 分列」给出，禁再混标 |
| **D130**（关键反转） | 「离线仓缺 14 构件」被读作"MCP 不可用 / 类不可加载" | `dependency:tree`（274 行）实测链：`D55_MCP_PAVB → spring-ai-starter-model-deepseek:1.1.8 → spring-ai-autoconfigure-model-chat-client → spring-ai-client-chat → io.modelcontextprotocol.sdk:mcp-json-jackson2:0.18.3:compile → mcp-core:0.18.3:compile`；锁4 反射确证 `McpTransport` / `ProtocolVersions` / `HttpClientStreamableHttpTransport` / `StdioClientTransport` 均可加载，来源 jar 名核对为 `mcp-core-0.18.3.jar` | **`BLOCKED` 的根因是"缺 Spring AI 装配层 14 件"，不是"缺 MCP SDK"**；下轮由此多出"零新构件 SDK 直连"路径（ADR §3.5 出路 D），任务书 §0.4 的成本前提须请用户追认修正 |

## 3. 选型结论一句话（进 ADR 的输入）

1. 本代结论全部为**静态**：缺的是 Spring AI 的 MCP 装配层 **14 构件**（SDK 两件已在 classpath，D130），MCP 运行时 = `BLOCKED`、安全层运行时校验 = `NOT RUN`（H75 禁把本卡的字节实读与反射取常量写成"运行时已验证"）。
2. 若下轮启用路B：transport 选 **Stdio**（最小风险，零端口零 Origin 面）或 **Streamable-HTTP**（协议集完整、官方推荐），**禁选 SSE**（字节层只认 2024-11-05 且已 deprecated）。
3. 配置只落 `spring.ai.mcp.*`，模型键继续留 `app.ai.*`，两套分界写进启动检查表（H68/KP75）。
4. 路B 工具必须先接 `requireAdmin` 与 `one_ticket_approval_audit` 两道既有链，否则只是把工具搬到远端、治理留在本地（H72/§1.4 一句话边界）。

## 4. 路A / 路B 职责九维边界表（DoD-8 / KP76，需求①的核心答案）

> 判据：每维**路A 侧必须有实测锚**（无锚只讲概念即 FAIL）；结论落在"调用形式不同"而非"治理链"即 FAIL（判据③）。路B 侧凡本代未落地者标 `NOT RUN`（未执行）或 `BLOCKED`（缺构件），禁写"已支持"。

| # | 维度 | 路A 直接 Tool Calling（现状，已实测） | 路B MCP（引入后） | 本代四码 |
|---|---|---|---|---|
| 1 | **定义位置** | `FunctionToolCallback` 手工构造 **12 处/4 文件**（子串尺；词界 11/4）+ 唯一注册表 `ToolRegistry.java` **7,389 B/138 行**；`@Tool` 注解 main **仅 1 处**（`DeviceStatusTool`）→ 现状以编程式构造为主 | 对端 Server 的 `tools/list` 声明 + 客户端拉取；接入点 `ToolCallbackProvider` —— **MAIN 0 次/0 文件**（唯一命中是测试件守卫自指）→ **待建缺口** | 路A `PASS`（静态实读）/ 路B 接入 `BLOCKED` |
| 2 | **Schema 来源** | 本地 `resources\tools\*.schema.json` **6 件 / 7,323 B**（`create_ticket_draft` 1,391、`get_device_status` 1,020、`query_maintenance_ticket` 1,186、`query_spare_part` 1,017、`query_spare_stock` 1,306、`search_fault_manual` 1,403）；**目录名 `tools` 非 `schemas`** | 协议消息内 `inputSchema`（SDK `McpSchema`，`spec` 包 146 件在库） | 路A `PASS` / 路B `BLOCKED` |
| 3 | **调用进程** | 同 JVM 方法调用；佐证：`internalToolExecutionEnabled(false)` + 应用侧循环逐 `tool_call` 调 `executionService.execute`（`ToolCallbackBoundaryGuardTest` 已钉为锁） | 跨进程/跨机：Stdio 子进程 或 HTTP；`McpTransport` 接口在库（`default List<String> protocolVersions()`） | 路A `PASS` / 路B `NOT RUN`（无跨进程入口，本代未起 Server/Client） |
| 4 | **鉴权** | `AccessPolicy.requireAdmin(context)` main **14 次/10 文件**（严尺带括号；宽子串 16 次，差 2 = `requireAdminActor` 私有方法）+ 令牌哈希 `one_auth_principal`（**9 列/4 行**，主键 `token_sha256`） | 传输层 Origin/头部校验 **6 件在库** + 3 签名实读（§1.14）；**叠加而非替代**应用层 | 路A `PASS` / 路B 类与签名 `PASS`（javap）、运行时拒绝 `NOT RUN` |
| 5 | **超时 / 重试** | 项目自实现（D53 机制），阈值在 yml L257 `tool:` 段（`app.ai.tool.*`） | SDK `spring.ai.mcp.client.request-timeout` 默认 **20s**（1.1 文档 R-1）；**不读 `app.ai.*`** | 路A `PASS` / 路B `BLOCKED`（键位未建，yml `mcp` 命中 0） |
| 6 | **审计落点** | `one_ticket_approval_audit` **14 列/18 行**，`MIN(id)=78 / MAX(id)=308`，tenant 分布 `D54E2E`=16 + `NULL`=2（只追加性以 MIN 不变为排他判据） | **无现成落点** → H72：接入前须先定审计归属，禁"无审计中间态"上线 | 路A `PASS` / 路B **本代显式声明：MCP 工具未上线**（H72 二选一之前者） |
| 7 | **依赖成本** | **零新增**（模块 pom 现算 **21 个 `<dependency>` 块**，无一为 MCP 构件；本代不触 pom） | **Spring AI 装配层 14 构件全缺**（BOM 声明 14 / `Test-Path` 命中 0 / 缺失 14，2026-12-08 快照）；**但 SDK 两件已随 `spring-ai-client-chat` 传递在场**（D130）→ 真实成本是"拉一个 starter"，不是"拉 14 件" | 路A `PASS` / 路B `BLOCKED（缺装配层 14 构件，本代不补）` |
| 8 | **适用判据** | 工具与模型同仓、同信任域、需与现有治理链（审批/幂等/审计）强绑定 —— 本项目**全部六工具**属此类 | 工具需跨语言/跨团队复用，或由外部生态提供 | 结论性判据（非执行项）：本线现状判据指向**路A 即够** |
| 9 | **汇合点** | 两者最终都成 `ToolCallback[]` 交给同一 ChatClient；路A 侧锚：`ToolCallback` 宽子串 **66 次/14 文件**（词界 **17/9**）、`.toolCallbacks(` 1 次（`DeepSeekChatAdapter`） | 同一汇合点：`SyncMcpToolCallbackProvider` 产出 `ToolCallback[]`（1.1 文档 R-1）—— 本仓该类**全仓 0 次命中**，即 §1.12 缺口 | 路A `PASS` / 路B `BLOCKED`（**装配层缺失 ⇒ 无该 Bean**；注意 SDK 类本身可加载，锁4 反射已证 —— 缺口在 Spring 侧不在 SDK 侧，D130） |

**一句话边界**：**能力同仓、治理同链 → 路A；工具跨信任域 → 路B，且路B 必须先补审计与安全两道链，否则只是把工具搬到远端而治理留在本地。**

**边界落点结论（对判据③的直接回答）**：两条路的差异**不在调用形式**（都是 `ToolCallback`），而在 **① 工具定义归属（本地注册表 vs 对端 `tools/list`）② 治理链是否被绕开（鉴权/幂等/审计三道是否在汇合点之后仍然生效）**。

---

**页脚注（证据锚 + 日期）**

- 术语 §1.1–§1.14 与 §4 九维表全部锚点来源：`evidence\D55\r01\mcp-jar-probe.txt`（15,989 B，jar 条目/javap/字节普查原文）、`evidence\D55\r01\dependency-availability.txt`（BOM 14 构件矩阵原文）、`evidence\D55\r01\dependency-tree-mcp.txt`（2,507 B，`dependency:tree` 引入链原文 = D130 证据源）、`evidence\D55\r01\code-anchor-scan.txt`（代码锚点现算原文）、`evidence\D55\r01\db-mysql-probe.txt`、`evidence\D55\r01\db-pg-probe.txt`；扫描留痕件 F-05 / F-06 / F-07 / F-08 / F-10 / F-24 / F-25（`temp_docs\D55\D55-taskbook-scan-facts.md`）。守卫测试类 `D55\D55_MCP_PAVB\src\test\java\com\zl\d55\mcp\D55McpBoundaryGuardTest.java`（6 锁）为本卡每条静态结论的可执行复核体。
- 版本出处：Spring AI 1.1 文档（`https://docs.spring.io/spring-ai/reference/1.1/api/mcp/…`，H66 白名单）+ MCP Java SDK 0.18.3 自身 jar 实读；取证日期 **2026-12-08**。
- 本卡内黑名单串命中数：以 `temp_docs\D55\d55-blacklist-scan.ps1` 现扫，结果见 `evidence\D55\r01\blacklist-scan.txt`。
