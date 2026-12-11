# D58 SDK 签名册 R01（§8 全量；原始 javap 输出=`sdk-signatures-javap-raw.txt`，15 类）

- jar：`io.modelcontextprotocol.sdk:mcp-core:0.18.3`；工具：`javap -public -cp <jar> <class>`。
- 本册只摘录与落码判定直接相关的签名行；**全量原始输出在同目录 raw 件**（含时间戳重跑留痕）。

## 1. Resource 侧

| 类型 | 关键签名（实测） | 落码含义 |
|---|---|---|
| `McpSchema$ReadResourceRequest` | `ReadResourceRequest(String uri)` 单参 ctor 存在 | t11/t12 帧构造零歧义 |
| `McpSchema$ReadResourceResult` | `contents()` → `List<ResourceContents>` | H82 断言入口 |
| `McpSchema$TextResourceContents` | `uri()`/`mimeType()`/`text()` | t10 三键断言 |
| `McpServerFeatures$SyncResourceSpecification` | ctor=(Resource, ReadHandler) | provider 返回件 |

## 2. Prompt 侧

| 类型 | 关键签名 | 落码含义 |
|---|---|---|
| `McpSchema$GetPromptRequest` | **仅** `(String, Map)`；无单参 ctor | 传参必须显式带 arguments map（可空 map） |
| `McpSchema$Prompt` | 4 参 ctor（name/description/arguments/**title**） | 陷阱二：title 未填→序列化无该键（t13 帧实证） |
| `McpSchema$PromptArgument` | 4 参 ctor（name/description/required/**extra?**） | 同上，显式传参绕默认 |
| `McpSchema$GetPromptResult` | `description()`/`messages()` | t13 断言 |
| `McpSchema$PromptMessage` | `role()`/`content()` | 单条 USER 断言 |
| `McpSchema$Role` | 枚举无 SYSTEM（D190 依据） | C4 单条 USER 定案前提 |

## 3. Server / 错误 / 能力

| 类型 | 关键签名 | 落码含义 |
|---|---|---|
| `McpSyncServer` | `listResources()`/`listPrompts()` 存在 | **本代未用**（不扩公共面，G-7 走帧）——登记备查 |
| `McpError` | ctor 仅 `(JSONRPCError)`/`(Object)`；**无 (int,String)**；`builder(int)`；静态 `Function<String,McpError> RESOURCE_NOT_FOUND`；`getJsonRpcError().code()` | **D200**；miss 固定串用静态 Function；取码验证用 getJsonRpcError |
| `McpServerExtensions`（builder 链） | `.resources(Boolean,Boolean)`/`.prompts(Boolean)` 条件拼装可用 | §7.2 capabilities 条件声明 |

## 4. ErrorCodes 常量（§8.5 陷阱五前提）

实测 `McpSchema$ErrorCodes` 公开常量集**不含** `PROMPT_NOT_FOUND`；`RESOURCE_NOT_FOUND=-32002`、`INVALID_PARAMS=-32602`、`METHOD_NOT_FOUND=-32601`、`INTERNAL_ERROR=-32603` 在册——H83 定稿（-32002/-32602/-32603 三码）与之吻合（`-32601` 关闭态路径由 unit 层覆盖，见质量报告 NOT RUN 表）。
