# D56 MCP 本地运行与五场景实践指南

代际：M5-Java / D56（2026-12）
定位：给"要亲手把这条链路跑起来并看懂每一步"的人用的操作件
配套：`D56-本地MCP最小链路实现与运行配置.md`（原理与架构）、
`docs\evidence\D56\r01\mcp-demo-transcript.txt`（原始帧）

---

## 1 是什么

一条**不联网、不占端口**的 MCP 链路：本机起一个 Java 子进程当 Server，
父进程当 Client，两者用 stdin/stdout 传 JSON-RPC 帧。
Server 只提供一个工具 `one_line_runtime_status`，返回本进程运行时快照
或一次数据库只读探测结果。

不是什么东西，先说清楚：不是 HTTP 服务、不是 starter 自动装配、
不是可写业务工具、不是"配了 spring.ai.mcp 就算有 MCP"。

---

## 2 前置自检（三条，30 秒）

```powershell
# Shell: PowerShell 7　工作目录必须是仓库根
$ROOT='E:\AI\project\AI-Learning-one\M5-Java'
[IO.Directory]::SetCurrentDirectory($ROOT)   # .NET CWD 不随 Set-Location 同步，必须显式设

Test-Path 'D56\D56_MIOLMS\target\classes'                     # 期望 True，否则先 mvn -o test-compile
(Get-Content 'docs\temp_docs\D56\d56-run-cp.txt' -Raw).Trim().Length  # 期望约 27927
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' -version        # 期望 21.0.7
```

第 2 行的 classpath 长度是关键：**实测 27942 字符已逼近 Windows `CreateProcess`
的 32767 上限**。若后续依赖增长，起子进程会报"命令行太长"，
届时须改 `@argfile` 或 pathing jar，而不是删依赖。

---

## 3 五场景实操

### T-A 工具发现：`tools/list` 应该看到什么

```java
McpSyncClient client = McpLocalClient.launch(List.of("-Dd56.mcp.enabled=true"), null);
client.initialize();
McpSchema.ListToolsResult tools = client.listTools();
```

期望与实测：

| 断言项 | 值 | 备注 |
|---|---|---|
| `tools.tools().size()` | `1` | §4 冻结，多一个即越界 |
| `name` | `one_line_runtime_status` | 逐字比对，**无代际前缀** |
| `description` | 非空中文串 | 乱码即编码参数没传全 |
| `inputSchema()` | 非 null | 只断存在性，**禁断 record 内部字段布局** |
| `protocolVersion`（握手回包） | `2024-11-05` | 协商值，不是 LATEST |

禁例：断 `tool.inputSchema()` 的 record 字段顺序或类型结构——SDK 版本敏感，升版必红。

### T-B 正常调用：`tools/call{scope:"app"}`

```java
var r = client.callTool(new McpSchema.CallToolRequest(
        "one_line_runtime_status", Map.of("scope", "app")));
assertEquals(Boolean.FALSE, r.isError());          // 注意装箱，见 §4 误区 3
String text = ((McpSchema.TextContent) r.content().get(0)).text();
```

真实返回（本代实测原文）：

```json
{"tool":"one_line_runtime_status","scope":"app","readOnly":true,
 "sideEffectFree":true,"transport":"stdio",
 "generatedAt":"2026-12-09T03:16:30.451412500Z",
 "runtime":{"pid":23808,"javaVersion":"21.0.7",
            "jvmName":"Java HotSpot(TM) 64-Bit Server VM",
            "osName":"Windows 11","uptimeMs":368}}
```

`runtime.pid` 必须 ≠ 父进程 PID——这就是 DoD-1 的判定点，
同进程内 direct 调用会让两者相等而暴露。

`scope=db` 时多一个 `db` 节点，取值口径四级：

| status | 含义 | 触发条件 |
|---|---|---|
| `not-configured` | 没配连接串 | 未注入 `d56.mcp.db.url` |
| `rejected` | 表名不合法 | 表名不过标识符白名单 |
| `unreachable` | 连不上 | 网络/口令/库不存在 |
| `ok` | 真查到值 | 正常 |

四级不可互相替代。把 `not-configured` 写成"探测失败"，
等于把"没接线"和"接了但坏了"混为一谈。

### T-C 未知工具：必须抛异常，方向不可反

```java
McpError e = assertThrows(McpError.class,
        () -> client.callTool(new McpSchema.CallToolRequest("no_such_tool", Map.of("scope","app"))));
assertEquals(McpSchema.ErrorCodes.INVALID_PARAMS, e.getJsonRpcError().code());  // -32602
assertEquals("Unknown tool: invalid_tool_name", String.valueOf(e.getMessage()));
```

实测帧：

```json
{"jsonrpc":"2.0","id":4,"error":{"code":-32602,
 "message":"Unknown tool: invalid_tool_name","data":"Tool not found: no_such_tool"}}
```

三个坑：

1. 错误码是 **-32602 INVALID_PARAMS**，不是任务书说的 METHOD_NOT_FOUND(-32601)；
2. `message` 是硬编码固定串，**不回填请求名** → 禁写"断言消息含 no_such_tool"，那样必红；
3. 但 `data` 里**确实有**请求名。要钉请求名得断 `data`，本代按任务书只断 message。

### T-D 非法入参：必须不抛，走 `isError=true`

```java
var bad = client.callTool(new McpSchema.CallToolRequest(
        "one_line_runtime_status", Map.of("scope", "all")));
assertEquals(Boolean.TRUE, bad.isError());
```

实测 detail（JSON Pointer 形态，证明拦截发生在我们的 handler 内）：

```json
{"error":"invalid-arguments","violationCount":1,
 "detail":["/scope: 枚举 [\"app\", \"db\"] 中没有值"],
 "hint":"scope 必填且只能为 app 或 db；不接受任何未声明字段"}
```

本代覆盖四类：类型错、缺 `required`、未知字段、枚举越界——四类**都必须** `isError=true`。
这是因为 SDK 自己不校验 `inputSchema`，四类若不写自校验会全部穿透成 `isError=false`。

T-C 与 T-D 的断言方向**不可互换**，也不可合并成一条"调用失败"泛断言。

### T-E 优雅关闭：断返回真值 + OS 层复核

```java
assertTrue(client.closeGracefully());                 // Client 侧返回 boolean
// Server 侧同名方法返回 void，不能这样断
boolean gone = !ProcessHandle.allProcesses()
        .anyMatch(h -> h.pid() == childPid);          // 正确名是 allProcesses()
assertTrue(gone, "PID 仍存活说明子进程未真退出");
```

再调一次会抛 **`RuntimeException`**（实测），不是 `IllegalStateException`。
本代只钉"必须抛且类型可判定"，不钉内部话术。

### T-F 网络暴露最小：静态守卫，不是"没测到端口"

```java
// 判据形态：剥掉注释与字符串字面量后，代码区零命中
// ServerSocket / HttpServlet / WebMvcSse*ServerTransport / new Thread
assertEquals(21, pureControllerCount);   // KP93 基线
```

**"跑起来没测到端口占用"不能替代"代码里不存在监听"**——前者只证明本次运行，
后者才是契约。同理，统计 Controller 必须用词界尺减去 Advice：

```powershell
# 错：子串尺得 23（吞掉 @RestControllerAdvice 的两个横切件）
# 对：词界尺 @RestController\b 减去 @RestControllerAdvice\b = 21，Advice = 2，21+2=23
```

---

## 4 常见问题与排坑

**误区 1：以为日志随便打。**
Stdio 传输下 stdout 是协议信道。本代首轮 L2 五个用例全红的根因就是
logback 默认 root appender 写 System.out。表现是 `failed to initialize by explicit
API call`（12 s 超时），看起来像"子进程起不来"，其实是"起来了但被自己的日志呛死"。

**误区 2：以为 `-Dlogback.configurationFile=classpath:xxx` 能修。**
实测静默无效。要么编程式重绑 root appender，要么给 JVM 一个**文件路径**。
并且 `ConsoleAppender` 在这个版本只有 `setTarget(String)`，
没有 `ConsoleAppender.Target` 枚举。

**误区 3：`assertFalse(result.isError())` 偶发 NPE。**
`isError()` 返回装箱 `Boolean`，某些路径为 null。一律写
`assertEquals(Boolean.FALSE, r.isError())`。

**误区 4：把 `LATEST_PROTOCOL_VERSION` 当运行时协商值。**
前者是 jar 内常量 `2025-11-25`，后者实测 `2024-11-05`。文档写后者。

**误区 5：拿"表存在"当"有数据"。**
PG `d56_vector_store` 实测 EXISTS 但 **0 行**；三层口径
（表存在 / 有数据 / 可查询）必须分开验，混用即得出"向量已就绪"的假结论。

**误区 6：`md.getTables(null,null,"%",…)` 判本库表数。**
实测返回跨 catalog 的 **93**，真实 `ai_db` 是 **54**。
必须限定 `TABLE_CAT` 或走 `information_schema WHERE table_schema=`。

**误区 7：新测试类文件名带代际前缀。**
2026-12-08 裁决：新增测试类一律无前缀，代际归属写文件头注记
（`TestClassNamingGuardTest` 会拦）。历史 D55 前缀类保持原名，不回填。

**误区 8：在守卫里把被禁串写成字面量。**
守卫源码自身在扫描范围内，写成本体就自己触发自己。一律拼接构造
（`"Server" + "Socket"`）。本代在 yml 注释、测试源码上各踩过一次。

**误区 9：看到"全绿 + BUILD SUCCESS"就写报告。**
本代 r9 轮次全绿，但用例数从 38 掉到 34——原因是按行号切除文件时
**误删了 4 个 @Test**。用例总数必须是被核对的量，不能是推断量。

---

## 5 可复制命令速查

```powershell
# Shell: PowerShell 7　构建与测试
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS clean test
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS test '-Dtest=McpToolDefinitionTest,McpToolCallResultTest' '-DfailIfNoSpecifiedTests=false'
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS dependency:tree        # 禁传 -Dmaven.repo.local

# 裸调 surefire:test 会得到 Tests run: 0——必须走 test 阶段
# 多类择跑须整体引号，否则逗号被拆成参数
```

```powershell
# javap 查 SDK 签名（内部类含 $，须整体单引号）
$jar='D:\SoftwareInstall\Apache\repository\io\modelcontextprotocol\sdk\mcp-core\0.18.3\mcp-core-0.18.3.jar'
& 'D:\SoftwareInstall\JDK\JDK21\bin\javap.exe' -cp $jar 'io.modelcontextprotocol.spec.McpSchema$ErrorCodes'
```

```powershell
# 双库对账（零 DDL / 零 DML）
$cp=(Get-Content 'docs\temp_docs\D56\d56-run-cp.txt' -Raw).Trim()
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' `
  -cp $cp 'docs\temp_docs\D56\D56DbReconcileProbe.java'
```

---

## 6 记忆简语

**一句话**：两进程、一根管、一个工具、零端口。

**信道口诀**：*stdout 只走帧，日志全走 stderr；不启 Spring 就得手动绑，classpath 前缀不管用。*

**方向口诀**：*名字错要抛（-32602），参数错要返（isError=true）；抛返互换，必是假绿。*

**口径口诀**：*表存在不等于有数据，跑过不等于跑通，全绿不等于没丢用例。*

**三值必查**：协商 `2024-11-05` · 工具数 `1` · Controller `21`。
