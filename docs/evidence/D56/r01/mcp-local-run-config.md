# D56 MCP 本地运行配置（app.mcp.\* 键位与运行形态）

生成时间：2026-12-09
判据来源：任务书 §7 键位分界表、§11 交付物 `mcp-local-run-config.md`、KP85
实测对象：`D56/D56_MIOLMS/src/main/resources/application.yml`（27103 B / 441 行 / 纯 LF）

---

## 1 一句话结论

本代 MCP 走 **SDK 直连 + Stdio 传输**，配置落在自研命名空间 `app.mcp.*`；
**零网络端口**、**零 starter**、主应用默认不启用（`enabled` 默认 `false`）。

---

## 2 键位表（本代全部新增键）

| 键 | 默认值（冒号后） | 环境变量 | 语义 | 校验位置 |
|---|---|---|---|---|
| `app.mcp.enabled` | `false` | `D56_MCP_ENABLED` | 三重阻塞开关之一；关则进程入口 exit 2 | `McpLocalServerMain` |
| `app.mcp.transport` | `stdio` | `D56_MCP_TRANSPORT` | 封闭取值，非 stdio 启动即拒 | `McpLocalProperties#validate` |
| `app.mcp.server.name` | `d56-local-server` | `D56_MCP_SERVER_NAME` | initialize 回包 serverInfo.name | 冻结契约 |
| `app.mcp.server.version` | `1.0.0` | `D56_MCP_SERVER_VERSION` | initialize 回包 serverInfo.version | 冻结契约 |
| `app.mcp.server.instructions` | 空 | `D56_MCP_INSTRUCTIONS` | 可选，回包 instructions | 无 |
| `app.mcp.server.request-timeout-ms` | `20000` | `D56_MCP_TIMEOUT_MS` | Server 侧请求超时；必须为正 | `validate` |
| `app.mcp.server.strict-tool-name-validation` | `false` | `D56_MCP_STRICT` | 见 §5，本代实测对行为无差异 | 无 |
| `app.mcp.client.launch` | `manual` | `D56_MCP_CLIENT_LAUNCH` | 禁自动拉起，防主应用启动即派生进程 | 手工调用点 |
| `app.mcp.client.java-executable` | 空 | `D56_MCP_JAVA` | 空 = 回落当前 JVM | `McpLocalClient#currentJavaExecutable` |
| `app.mcp.client.command` | 空 | `D56_MCP_SERVER_COMMAND` | 演示用 Server 可执行 | 无（刻意不作启动门禁） |
| `app.mcp.client.args` | 空 | `D56_MCP_SERVER_ARGS` | 演示用参数 | 无 |

另有仅供测试注入、**不在 yml 中**的三个系统属性（子进程侧三级回落）：
`d56.mcp.db.url` / `d56.mcp.db.user` / `d56.mcp.db.table`，用于 `scope=db` 只读探测。

---

## 3 双装载路径（本代唯一的配置复杂度来源）

`app.mcp.*` 会被装载两次，走两条互不相通的路：

1. **Spring 路径**：`@ConfigurationProperties(prefix = "app.mcp")` + 主类
   `@ConfigurationPropertiesScan`，供 `McpLocalConfigurationValidator` 启动校验。
   注意实测：本仓写的是 `prefix=` 形态，反射取 `value()` 得到的是空串
   （二者互为别名但各自独立返回）。
2. **子进程路径**：`McpLocalServerMain` 是**纯 main、零 Spring**，
   因此用 `McpLocalProperties.fromSystemProperties()` 走
   `系统属性 d56.mcp.* → 环境变量 D56_MCP_* → 代码默认` 三级回落。

两条路径的默认值都锚定 `McpLocalSpec` 常量，不各写一套字面量。

---

## 4 为什么没有 `spring.ai.mcp.*`

离线本地仓实测：`org.springframework.ai` 下名含 mcp 的目录 **0 个**（总 23 目录），
抽样 10 个 starter/autoconfigure 全部 NOT-EXISTS，`resolve` exit=1 →
starter 路线（任务书路线 X）在本仓**根本不可得**。

因此本代不引入任何 starter 键位。若后来者把 Spring AI 2.x 的
`spring.ai.mcp.server.protocol` 一系写进本仓 yml，会出现"配置看起来有、装配其实没有"
的虚假指向——这正是任务书 §13 反例第 5 条，由 `McpConfigNamespaceGuardTest` 钉住
（yml 内该前缀命中必须为 0，且 spring 顶级块内出现任何 mcp 字样即 FAIL）。

**顶级 `app:` 唯一性同属本守卫**：本仓 yml 顶级键必须恰为
`server / spring / mybatis-plus / app` 四个，`app:` 出现次数必须为 1。
原因写在 yml 内既有事故注释里——YAML 重复顶级键会让后块整体覆盖前块。

本代 §7 片段原本是"新起一个顶级 `app:`"，与本仓约束冲突，
故**降级为既有 `app:` 的子键**插入（插在 `ai:` 之前），已在 yml 注释中写明该偏离。

---

## 5 冻结值（不得随 SDK 升级自动变动）

| 项 | 值 | 来源 |
|---|---|---|
| 工具名 | `one_line_runtime_status` | §4，**不带代际前缀** |
| 工具数 | 1 | §4 |
| scope 枚举 | `app` / `db`（封闭） | §4 |
| 协商协议版本 | `2024-11-05` | 真链路实测（D151） |
| jar 内 `LATEST_PROTOCOL_VERSION` | `2025-11-25` | javap 实测常量 |
| `JSONRPC_VERSION` | `2.0` | javap 实测常量 |
| 未知工具错误码 | `-32602` INVALID_PARAMS | 真链路实测（D161，纠正任务书） |
| 未知工具 message | `Unknown tool: invalid_tool_name` | 实测固定串（D150） |
| 非法入参错误码 | `invalid-arguments` | 本代自研，业务层 isError |
| outputSchema | 不声明 | A-52 本代裁决 |
| Client 超时 | 12 s | 短于 Server 20 s，让"起不来"早暴露 |

`strict-tool-name-validation` 说明：官方语义是"严格校验工具名"，
但本代实测开/关对未知工具行为**无差异**（SDK 一律回固定串），
故默认 false，且不对其写任何行为断言——写断言等于给未验证的行为发通过证明。

---

## 6 运行形态

### 6.1 测试内起子进程（推荐，唯一被自动化覆盖的形态）

```java
// 见 McpLocalClient：-D 与 -cp 必须排在主类名之前
McpSyncClient client = McpLocalClient.launch(List.of(
        "-Dd56.mcp.enabled=true",
        "-Dd56.mcp.db.url=" + url,
        "-Dd56.mcp.db.user=" + user,
        "-Dd56.mcp.db.password=" + pwd,
        "-Dd56.mcp.db.table=one_ticket_draft"), null);
client.initialize();
```

三个 JVM 参数缺一不可，否则中文 description/detail 在管道后乱码（本代首轮已踩）：
`-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8`。

### 6.2 手工起（探针/演示）

```powershell
# Shell: PowerShell 7
$cp = (Get-Content docs\temp_docs\D56\d56-run-cp.txt -Raw).Trim() +
      ';D56\D56_MIOLMS\target\classes'
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' `
  '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' `
  '-Dd56.mcp.enabled=true' '-Dd56.mcp.transport=stdio' -cp $cp `
  com.zl.d56.mcp.McpLocalServerMain
```

classpath 实测 27942 字符，距 Windows `CreateProcess` 上限 32767 约 4.8 k 余量；
依赖再增长须改 `@argfile` 或 pathing jar（已登记边界）。

---

## 7 stdout/stderr 分工（本代最容易踩的运行时坑）

Stdio 传输下 **stdout 是 JSON-RPC 协议信道**，任何非帧文本写进去都会让对端解析失败。

本代的实际事故与修复见 `mcp-demo-transcript.txt` §5，要点三条：

1. 污染源不是我们的 `System.out`（main 侧零 System.out，已由守卫静态钉住），
   而是 logback：`McpLocalServerMain` 不启动 Spring，**不装载 `logback-spring.xml`**，
   logback 回落内置默认配置，root 上挂着 `ConsoleAppender(target=System.out)`。
2. `-Dlogback.configurationFile=classpath:xxx` 形态**实测静默无效**，
   自建 xml 已删除（留着一个不生效的配置本身就是虚假指向）。
3. 生效的修法是进程入口第一句编程式重绑：摘 root appender、
   新建 target 为 `System.err` 的 ConsoleAppender（logback 1.5.34 只有
   `setTarget(String)`，**没有** `ConsoleAppender.Target` 枚举）。

因此本代新增 `McpStdioChannelGuard`，其首行输出即证据：
`[d56-mcp] channel guard bound, detached appenders=[console]`。

---

## 8 主应用不受影响的证明

`app.mcp.enabled` 默认 `false`，且：

- `McpLocalConfigurationValidator` 只校验 transport 白名单与超时为正，
  **不看 enabled**，因此主应用启动会校验配置合法性，但不会派生进程；
- `client.launch=manual`，无任何自动拉起入口；
- 全仓 `@RestController` 类数仍为 21（`McpTransportExposureGuardTest` 三值口径钉住），
  本代零新增 HTTP 端点。

回归验证：`mvn -o -B -f D56\pom.xml -pl D56_MIOLMS clean test` → Tests 38 / F 0 / E 0。
