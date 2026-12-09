# MCP Java SDK 0.18.3 接口面实测笔记

生成时间：2026-12-09
构件：`io.modelcontextprotocol.sdk:mcp-core:0.18.3` + `mcp-json-jackson2:0.18.3`
取证方式：`javap -cp <jar>` 反汇编 + jar 条目枚举 + 真链路运行观测，**全部现采，无一条凭记忆**
用途：本代实现依据；下一轮若 SDK 升版，本件是唯一的签名基线

---

## 1 构件身份（sha256 锁）

| 构件 | 字节 | sha256 |
|---|---:|---|
| `mcp-core-0.18.3.jar` | 508 609 | `EEF058D9A23CD921BE08503F38CBD6997407C313BC68A5F8FC4F6A6001845E27` |
| `mcp-json-jackson2-0.18.3.jar` | 18 026 | `D1E118F4457B8E4649031E90B1FFD41FFEE4F88258411860FBF40DF9AC1B794F` |

jar 条目：core 322 条（其中 `.class` 301）；jackson2 31 条。
`io/modelcontextprotocol/sdk/` 下仅有 `mcp-core` 与 `mcp-json-jackson2` 两目录，
`mcp`、`mcp-annotations` 均 NOT-EXISTS → 离线仓可得面已被穷举，不是抽样结论。

---

## 2 Stdio 传输类（任务书未给包名，实测补齐）

```
io.modelcontextprotocol.server.transport.StdioServerTransportProvider
  public StdioServerTransportProvider(McpJsonMapper)
  public StdioServerTransportProvider(McpJsonMapper, InputStream, OutputStream)
```

**偏差 D163**：任务书正文只写类名。按 `io.modelcontextprotocol.spec.transport.stdio.`
一类直觉去猜包名，javap 命中为 0；真实包是 `io.modelcontextprotocol.server.transport`。
双构造器都在，第二形态（显式 in/out）是本代测试内注入管道的用法。

客户端侧对应 `io.modelcontextprotocol.client.transport.StdioClientTransport`，
入参为 `ServerParameters`。**注意 `-D` 与 `-cp` 必须排在主类名之前**，
否则 `java` 会把它们当作程序参数传给 Server。

---

## 3 `McpJsonMapper` 接口真实方法集（反射实测）

```
readValue / writeValueAsString / writeValueAsBytes / convertValue
```

**偏差 D160**：**没有** `readTree`，**没有** `valueToTree`。
任务书 §8.4 示例代码调了这两个方法 → **照抄必编译失败**。
本代绕法：handler 侧持有自有 Jackson `ObjectMapper`，用它做 `valueToTree`，
只把 SDK 的 `McpJsonMapper` 用于协议编解码。
`McpJsonMapperEntryGuardTest` 已把"不得对 mapper 变量调用这两个方法"钉成断言。

### 3.1 JSON 入口唯一性（D148 完整形态）

`mcp-json-jackson2-0.18.3.jar` 内同时存在 `json.jackson` 与 `json.jackson2` 两套包
（以及 `json.schema.jackson` / `json.schema.jackson2`），
而 `META-INF/services` 只注册 jackson2 侧：

```
io.modelcontextprotocol.json.McpJsonMapperSupplier
  -> io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapperSupplier
io.modelcontextprotocol.json.schema.JsonSchemaValidatorSupplier
  -> io.modelcontextprotocol.json.schema.jackson2.JacksonJsonSchemaValidatorSupplier
```

后果：直接 new 旧包实现类**能编译、能跑**，但走的是未被 ServiceLoader 认领的路径。
这类缺陷不立刻炸，只能静态拦 → KP86。

`McpJsonDefaults` 实测只暴露两个 public 静态方法：

```
public static synchronized McpJsonMapper getMapper()
public static synchronized JsonSchemaValidator getSchemaValidator()
```

**没有 `getValidator()`**（本代凭记忆写过一次，直接编译失败）。
两个实现分别来自 `json.jackson2` 与 `json.schema.jackson2` 两个不同子包。

---

## 4 服务端的三个"看起来该有其实没有"

| 事项 | 实测 | 影响 |
|---|---|---|
| `McpSyncServer.closeGracefully()` | 返回 **`void`** | 只有 `McpSyncClient.closeGracefully()` 返回 `boolean`；T-E 的"关闭返回真值"只能落在 Client 侧（D162 前置） |
| `new McpSchema.ListToolsResult(list)` | **无单参构造器**，只有 `(List,String)` 与 `(List,String,Map)` | 本代 `McpLocalServer.listTools()` 改为返回裸 `List<Tool>` |
| `CallToolResult.isError()` | 返回**装箱** `Boolean` | 所有断言必须写 `assertEquals(Boolean.FALSE, …)`，直接 `assertFalse(…isError())` 在 null 时拆箱 NPE |

---

## 5 常量实测值（写死进文档前逐个 javap 过）

```
METHOD_NOT_FOUND   = -32601
INVALID_PARAMS     = -32602
RESOURCE_NOT_FOUND = -32002
LATEST_PROTOCOL_VERSION = "2025-11-25"
JSONRPC_VERSION         = "2.0"
```

**运行时协商值 ≠ LATEST 值**：Stdio + Sync 单会话实际协商到 **`2024-11-05`**。
文档若把 2025-11-25 当运行时事实即违 §13 反例第 4 条（D151）。

---

## 6 未知工具的真实响应形态（原始帧）

```json
{"jsonrpc":"2.0","id":4,
 "error":{"code":-32602,
          "message":"Unknown tool: invalid_tool_name",
          "data":"Tool not found: no_such_tool"}}
```

三点必须分开说：

1. 错误码是 **`-32602` INVALID_PARAMS**，任务书 §8.4 表格写的 METHOD_NOT_FOUND
   族**与实测不符** → 偏差 D161。
2. `message` 是**硬编码固定串**，不回填请求的工具名 → 这就是 §9.2 禁止
   "断言消息含请求名"的原因（D150）。
3. 但 **`data` 字段确实回填了请求名**（`Tool not found: no_such_tool`）。
   因此 D150 的准确表述是"message 不回填"，而非"整个 error 不含请求名"。
   本代按任务书只断 message，未擅自扩面到 data。

装配层级复核（反汇编行数取证，D150 定位）：

- `McpAsyncServer` 反汇编 2006 行，命中 1 处
  `ldc_w #852 // String Unknown tool: invalid_tool_name`
- `McpSyncServer` 反汇编 244 行，命中 **0** 处
  → 该固定串产生于 Async 内核，Sync 只是薄封装。

---

## 7 schema 校验：本仓 2.0.0 与任务书 1.x 的 API 落差

**偏差 D164**：任务书 §8.4 示例用
`JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)` +
`ValidationMessage` —— 这是 `com.networknt:json-schema-validator` **1.x** 形态。
本项目实际解析到的是 **2.0.0**，上述类型与方法不存在（main 侧
`JsonSchemaFactory` 命中 0 件佐证），2.0.0 的入口是：

```java
SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
Schema schema = registry.getSchema(jsonText, InputFormat.JSON);   // 内容入口
Schema viaUri = registry.getSchema(SchemaLocation.of(uri));       // URI 入口
List<Error> errors = schema.validate(jsonNode);
```

本代按仓内既有件 `ToolInputValidator` 的范式实现自校验，未采用任务书示例代码。
这是"版本敏感结论必须核对依赖树"的具体体现：0.18.3 与 Spring AI 1.1.8 同时
带入 networknt 2.0.0，而示例是 1.x。

### 7.1 为什么必须服务端自校验（D149）

SDK **不校验** `inputSchema`。四组开关矩阵下，类型错 / 缺 required / 未知字段
三类非法入参**全部 `isError=false` 穿透**到 handler。
`ValidationResponse` 作用在 structured **output**，不是入参。
因此本代在 handler 内自校验，返回 `{"error":"invalid-arguments","detail":[…]}`
且 `isError=true` —— 见 transcript 帧 6。

---

## 8 依赖来源实况（本代最重事实 D159）

`mvn dependency:tree` 变更前实测：`mcp-core:0.18.3` 与 `mcp-json-jackson2:0.18.3`
**已经**由

```
spring-boot-starter → spring-ai-autoconfigure-model-chat-client:1.1.8
  → spring-ai-client-chat:1.1.8 → mcp-core / mcp-json-jackson2 / networknt:2.0.0
```

传递进入 compile 作用域（深层 `|  |        +-` 形态）。

即"仓里并非没有这两件"。任务书 §6 的变更理由建立在"离线仓 0/14"上，
该结论只对**装配层 starter**成立。据此本代 pom 注释措辞改为
**declare-what-you-use**：显式点名的理由不是"补齐缺失"，
而是"不把装配正确性押在上游内部传递链上"。

显式点名后的铁证：**GAV 唯一集合前后完全相同（257 vs 257，
`Compare-Object` 新增 0 / 移除 0）**，仅 `mcp-core` 由深层传递提升为顶层 `+-`
→ 零版本漂移。

---

## 9 本代踩过的符号级错误（禁重复清单）

| 错误写法 | 实测结论 |
|---|---|
| `io.modelcontextprotocol.spec.transport.stdio.StdioServerTransportProvider` | 包名错，应为 `…server.transport` |
| `mapper.readTree(...)` / `mapper.valueToTree(...)` | 接口无此二法（D160） |
| `new McpSchema.ListToolsResult(list)` | 无单参构造器 |
| `assertFalse(result.isError())` | 装箱 `Boolean`，null 时 NPE；须 `assertEquals(Boolean.FALSE, …)` |
| `McpJsonDefaults.getValidator()` | 正确名 `getSchemaValidator()` |
| `ProcessHandle.aliveProcesses()` | 正确名 `allProcesses()` |
| `ConsoleAppender.Target.SystemErr` | logback 1.5.34 无此枚举；须 `setTarget("System.err")` |
| `JsonSchemaFactory` / `SpecVersion.VersionFlag` / `ValidationMessage` | networknt 1.x 形态，项目是 2.0.0（D164） |
| 对已关闭 `McpSyncClient` 调用后断 `IllegalStateException` | 实测抛 `RuntimeException`（D162） |
| `-Dlogback.configurationFile=classpath:xxx` | 实测静默无效，stdout 仍被污染 |

---

## 10 外部引用

《MCP Java SDK 官方仓库 README | MCP Java SDK 官方仓库说明》：
https://github.com/modelcontextprotocol/java-sdk —— 本代未联网核对深层路径，
离线仓实际版本以上述 javap 实测为准。

《JSON Schema Validator (networknt) 文档 | networknt JSON 模式校验器文档》：
无法确认（本代离线，未访问官网；2.0.0 API 形态依据为仓内既有件
`ToolInputValidator` 与 javap 实测）。
