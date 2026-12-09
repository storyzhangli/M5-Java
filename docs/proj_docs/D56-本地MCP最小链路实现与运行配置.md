# D56 本地 MCP 最小链路实现与运行配置

代际：M5-Java / D56（2026-12）
主题：本地 MCP Server 最小实现（收）
模块：`D56/D56_MIOLMS`　包：`com.zl.d56.mcp`
配套证据：`docs\evidence\D56\r01\`（transcript / surefire 汇总 / SDK API 笔记 / 双库对账）

---

## 1 概述

本代交付一条**真实可运行**的 MCP（Model Context Protocol，模型上下文协议）本地链路：
Server 与 Client 分处**两个操作系统进程**，之间只有 stdin/stdout 管道，
**零网络端口**、**零 starter 依赖**，对外暴露**唯一一个无副作用工具**
`one_line_runtime_status`。

与上一代（D55）的定性差别只有一件：D55 把运行时层判为 BLOCKED，
本代必须把它变成真跑通。为此新增的实现体不是业务功能，而是
`McpStdioChannelGuard`——一个专门解决"日志把协议信道打脏"的进程入口守卫。
这个类不在任务书的设计里，是 L2 层从 error 转绿过程中被实测逼出来的，
属于本代真正的工程增量。

规模（现采）：main java 399 件（基线 391 + 本代 mcp 包 8 件），
test java 10 件（9 测试类 + 1 支撑类），测试 38 枚全绿。

---

## 2 架构

```mermaid
graph TD
    subgraph P1["Parent OS process (test JVM / PowerShell)"]
        CL["McpLocalClient"]
        ST["StdioClientTransport"]
        MC["McpSyncClient"]
        CL --> ST
        CL --> MC
    end
    subgraph P2["Child OS process (plain main, zero Spring)"]
        MN["McpLocalServerMain"]
        CG["McpStdioChannelGuard"]
        SV["McpLocalServer"]
        SR["McpSyncServer"]
        TP["StdioServerTransportProvider"]
        TL["OneLineRuntimeStatusTool"]
        PR["probeDatabase read-only"]
        MN --> CG
        MN --> SV
        SV --> SR
        SR --> TP
        SR --> TL
        TL --> PR
    end
    ST -- "stdin: JSON-RPC frames" --> TP
    TP -- "stdout: JSON-RPC frames" --> ST
    TP -. "stderr: diagnostics only" .-> LOG["stderr sink"]
    PR --> MY["MySQL one_ticket_draft COUNT"]
```

八件 main 源码的职责边界：

| 件 | 职责 | 关键约束 |
|---|---|---|
| `McpLocalSpec` | 冻结契约常量集中地 | 工具名/枚举/超时/错误码只此一份 |
| `McpLocalProperties` | 配置装载与校验 | 双装载路径，默认值锚 Spec |
| `OneLineRuntimeStatusTool` | 工具定义 + handler + 入参自校验 | 零写面；表名走标识符白名单 |
| `McpLocalServer` | SDK 装配 | 只经 `McpJsonDefaults` 取 JSON 入口 |
| `McpLocalServerMain` | 进程入口 | 纯 main、零 Spring、零端口 |
| `McpLocalClient` | 子进程拉起与会话 | `-D`/`-cp` 必须在主类名之前 |
| `McpLocalConfigurationValidator` | 启动 fail-fast | 不看 enabled，无条件校验 |
| `McpStdioChannelGuard` | 协议信道保护 | 本代新增，实测逼出 |

---

## 3 原理：三个非做不可的判断

### 3.1 为什么 Stdio 而不是 HTTP

本仓离线本地仓实测：`org.springframework.ai` 下名含 mcp 的目录 **0 个**，
starter 路线 resolve exit=1 → 装配层根本不可得。
而 SDK 内核（mcp-core）已由 `spring-ai-client-chat:1.1.8` 传递进 compile 作用域，
Stdio 传输**不需要 servlet-api**（D154 的落差因此被绕开）。

选 Stdio 的代价立刻显形：stdout 被协议独占，日志无处可去。这是 §3.3 的由来。

### 3.2 为什么必须服务端自校验入参

SDK **不校验** `inputSchema`（偏差 D149）。四组开关矩阵下，
类型错 / 缺 required / 未知字段三类非法入参全部以 `isError=false` 穿透到 handler。
`ValidationResponse` 作用在 structured **output**，不是入参。

因此协议层的两类失败必须由不同机制承担，方向不可互换：

| 场景 | 层次 | 响应形态 | 断言写法 |
|---|---|---|---|
| 工具名不存在 | 协议层 | JSON-RPC `error`，code `-32602` | `assertThrows(McpError.class)` |
| 入参非法 | 业务层 | `result` + `isError=true` | `assertEquals(Boolean.TRUE, …isError())` |

T-C 写成 `isError` 或 T-D 写成 `assertThrows`，都会得到**假绿**：
前者根本抛不出 result，后者在非法入参时永远不抛而用例直接失败或空过。

### 3.3 为什么需要信道守卫，以及为什么 `-Dlogback.configurationFile` 不够

`McpLocalServerMain` 刻意不启动 Spring（否则一个只为回答只读快照的子进程
要付整套容器启动成本），但这带来一个连锁后果：

```
不启动 Spring
  → 不装载 logback-spring.xml
  → logback 回落到内置默认配置（BasicConfiguration）
  → root logger 挂 ConsoleAppender，target 默认 System.out
  → 每条 INFO 都写进 JSON-RPC 信道
  → 对端解析失败，initialize 12 s 超时
```

修复前实测：stdout 33 行里 **31 行是日志**，只有 2 行是帧，L2 五个用例全 error。

两条走不通的路（都试过，禁重复）：

- `-Dlogback.configurationFile=classpath:logback-mcp-stdio.xml`：
  **实测静默无效**，stdout 仍 31 脏行。该形态下 classpath 前缀不被识别为资源，
  且失败时不报错——留着一个"看似生效"的配置本身就是虚假指向，
  因此自建 xml 已删除。
- `ConsoleAppender.Target.SystemErr`：logback 1.5.34 **无此枚举**，编译不过。
  `ConsoleTarget` 枚举在 `ch.qos.logback.core.joran.spi` 包下，只服务 XML 解析。
  编程式入口是 `setTarget(String)`。

生效实现（`McpStdioChannelGuard`，进程入口第一句调用）：

```java
static final String APPENDER_NAME = "d56-mcp-stderr";

if (!(factory instanceof LoggerContext context)) {
    return;                                  // 非 logback 实现时不做破坏性动作
}
Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
// 摘掉默认 root appender（即日志里那个名为 console 的 stdout appender）
for (var it = root.iteratorForAppenders(); it.hasNext(); ) {
    it.next().detachAndStopAllAppenders();   // 实际逐个 detach + stop
}
PatternLayoutEncoder encoder = new PatternLayoutEncoder();
encoder.setContext(context);
encoder.setCharset(StandardCharsets.UTF_8);  // 中文诊断乱码的第二道防线
encoder.start();
ConsoleAppender<ILoggingEvent> appender = new ConsoleAppender<>();
appender.setContext(context);
appender.setName(APPENDER_NAME);
appender.setTarget("System.err");            // 关键一行：日志只能去 stderr
appender.setEncoder(encoder);
appender.start();
root.addAppender(appender);
root.setLevel(Level.WARN);                   // 子进程诊断降噪
```

修复后 stdout 非帧行数 **0**，而 stderr 首行即自证：
`[d56-mcp] channel guard bound, detached appenders=[console]`
——它直接说明"确实存在过一个 stdout appender，且已被摘除"。

---

## 4 核心代码

### 4.1 装配（`McpLocalServer#start`）

```java
public static McpLocalServer start(McpLocalProperties props, InputStream in, OutputStream out) {
    McpJsonMapper mapper = McpJsonDefaults.getMapper();          // KP86 唯一入口
    OneLineRuntimeStatusTool tool = new OneLineRuntimeStatusTool(mapper);
    StdioServerTransportProvider transport =
            new StdioServerTransportProvider(mapper, in, out);   // 双构造器形态
    McpSyncServer built = McpServer.sync(transport)
            .serverInfo(props.getServer().getName(), props.getServer().getVersion())
            .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
            .tool(tool.registration())
            .build();
```

`builder().tools(true)` 实测使回包 `capabilities.tools.listChanged=true`
（偏差 D153）——本代没有声明 listChanged 语义，却因这个 boolean 参数带上了它。
该现象写入文档而非"顺手关掉"，因为它是 SDK 行为事实。

`closeGracefully()` 在 Server 侧返回 `void`，只有 Client 侧返回 `boolean`（D162 前置），
所以"优雅关闭返回真值"这条断言只能落在 Client 侧，Server 侧靠进程存活状态判定。

### 4.2 入参自校验（`OneLineRuntimeStatusTool`）

```java
private static final SchemaRegistry REGISTRY =
        SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
// 构造期：内容入口，不走 URI（零新增依赖，networknt 2.0.0 由 SDK 带入）
this.inputSchema = REGISTRY.getSchema(McpLocalSpec.INPUT_SCHEMA_JSON, InputFormat.JSON);
// 调用期
for (Error e : inputSchema.validate(node)) { ... }   // List<Error>，非 1.x 的 ValidationMessage
```

### 4.3 只读探测的防注入与止损

```java
s.setQueryTimeout(5);
s.setMaxRows(1);
try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + safeTable)) { ... }
```

`safeTable` 由标识符白名单正则产生，不匹配即拒绝——表名来自配置而非用户入参，
但拼进 SQL 就必须按不可信处理。四级状态口径
`not-configured / rejected / unreachable / ok` 使"没配"与"配错"与"连不上"
三种情形在响应里可区分，禁止用一个 `null` 糊过去。

---

## 5 执行流程（一次 tools/call 的完整跨进程路径）

1. 父进程 `McpLocalClient.launch()` 拼 `java -D… -cp… com.zl.d56.mcp.McpLocalServerMain`，
   `ProcessBuilder` 启动，拿到子进程 PID。
2. 子进程 `main()` 第一句 `McpStdioChannelGuard.redirectRootLoggingToStderr()`
   → 摘 stdout appender，改绑 stderr。
3. 三重开关检查：`enabled` 假则 exit 2；`validate()` 失败则 exit 3；
   通过后 `McpLocalProperties.fromSystemProperties()` 三级回落装载配置。
4. `McpLocalServer.start(props, System.in, System.out)` 装配 SDK，
   注册唯一工具；主线程 `while(!self.isInterrupted()) LockSupport.park()` 挂住。
5. 父进程写 `initialize` 帧 → 子进程回协商版本 `2024-11-05` 与 serverInfo。
6. 父进程写 `notifications/initialized` → 无响应（JSON-RPC 约定）。
7. 父进程写 `tools/list` → 回 1 个工具含中文 description。
8. 父进程写 `tools/call{scope:"app"}` → handler 自校验通过 →
   `buildSnapshot()` 采 `ProcessHandle.current()` → 回 JSON 文本，`isError=false`。
9. 关闭：父进程 `closeGracefully()` 返回 `true`；子进程随管道关闭终止，
   `ProcessHandle.of(pid)` 复核已不存在。

---

## 6 配置

`app.mcp.*` 共 11 键，逐项语义、默认值、环境变量、校验位置见
`docs\evidence\D56\r01\mcp-local-run-config.md` §2。此处只记三条硬约束：

1. 键位必须落在 `app.mcp.*`，**禁占用 `spring.ai.mcp.*`**；
2. 顶级 `app:` 在本仓 yml 必须唯一（重复会让后块整体覆盖前块）；
3. 本代 §7 片段原要求"新起顶级 `app:`"，与本仓约束冲突，
   已**降级为既有 `app:` 的子键**插入 `ai:` 之前，并在 yml 注释中写明该偏离。

---

## 7 验证

实际命令：

```powershell
# Shell: PowerShell 7
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS clean test
```

结果（`mvn-full-regression.txt`）：**Tests run: 38, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**

分层与判据映射：

| 层 | 类 | 枚数 | 覆盖判据 |
|---|---|---:|---|
| L1 | `McpToolDefinitionTest` | 4 | T-A schema 三约束、meta、装配后 listTools==1 |
| L1 | `McpToolCallResultTest` | 5 | T-B / T-D handler 语义、自校验拦截四类 |
| L2 | `McpLocalSubprocessIntegrationTest` | 6 | DoD-1 跨进程、T-A/B/C/D、KP88 信道、KP90 双 PID |
| L2 | `McpServerShutdownTest` | 2 | T-E 优雅关闭 + OS 层复核、T-E2 关闭后不得静默 |
| L2 | `McpToolSideEffectGuardTest` | 4 | DoD-3 / KP92 双库前后对账、PG 三层口径、静态零写面 |
| L3 | `McpTransportExposureGuardTest` | 5 | T-F 零监听、fail-fast、KP93 三值口径、logback 基线 |
| L3 | `McpConfigNamespaceGuardTest` | 4 | KP85 键位分界、顶级唯一、键值同源 |
| L3 | `McpJsonMapperEntryGuardTest` | 4 | KP86 入口唯一、KP88 零 stdout、D160 钉子 |
| L3 | `TestClassNamingGuardTest` | 4 | KP91 命名新规、代际注记、跨代隔离 |

DoD-1 的双 PID 实测：parentPid=17216 / childPid=29556（surefire 通道），
parentPid=24928 / childPid=23808（手工探针通道，PID 在 OS 层、stderr 诊断、
协议 payload 三处一致）。

KP92 双库对账：`db-reconcile-before.txt` 与 `-after.txt` 逐值相同——
MySQL `one_ticket_draft` COUNT 3 / MAX(id) 402，`one_ticket_approval_audit`
COUNT 25 / MAX(id) 480，ai_db 表数 54；PG public BASE TABLE 41，
`d56_vector_store` EXISTS 且 **0 行**（D156：表存在 ≠ 有向量数据）。

---

## 8 注意事项与风险

1. **A-48 已从假设变实测**：`.gitattributes` 的 `*.java text eol=lf`（L68）覆盖 D56 java，
   但 D56 的 **pom.xml 与 application.yml 是 `text/eol: unspecified`**，
   叠加 `core.autocrlf=true` → fresh checkout 会把这 3 件改写为 CRLF。
   `git diff` 已出现 **3 条** `LF will be replaced by CRLF` 警告（2 个 pom + application.yml）。
   L66 注释本身已承认 `*.yml / *.xml / *.json / *.md 未加规则`。
   本代**未擅动** `.gitattributes`（L1 硬熔断），待裁决。
2. **孤儿进程**：stdin EOF 后子进程主线程仍 park、不自行退出。
   真实 Client 走 `closeGracefully()` 不受影响，但手工探针需外部终止。已登记边界。
3. **classpath 逼近上限**：27942 字符 vs Windows 32767。依赖再增长须改
   `@argfile` 或 pathing jar。
4. **D150 可观测性缺陷**：未知工具的 `message` 是固定串，排障时看不出请求了哪个名字
   （`data` 里有，但多数客户端只打 message）。这是 SDK 侧问题，本代仅在文档记录。
5. 本代不合并 MCP 工具与既有 ToolCallback 体系（A-53），不声明 outputSchema（A-52），
   不写夹具（A-54）——三条均为显式裁决，不是遗漏。
