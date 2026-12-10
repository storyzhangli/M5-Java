# D57 SDK 签名复核笔记（sdk-signatures.md，javap 实测 + L2 线路复证）

| API | 实测形态 | 本代用途 |
|---|---|---|
| `StdioServerTransportProvider` | 构造 `(McpJsonMapper, InputStream, OutputStream)`；**包位置=`io.modelcontextprotocol.server.transport`**（非 spec，run1 编译错实证） | 甲-1 注入流形态 / L2 管道对 |
| `McpSchema.Tool` | record；`inputSchema()` 返回 **`McpSchema$JsonSchema`**（非 String） | 同源核对走 tool.schemaJson() 文本面 |
| `Tool.Builder` | `builder()` 无参 + `inputSchema(McpJsonMapper, String)` | 设备件定义构造 |
| `McpSchema.CallToolResult` | 构造 `(String, Boolean)` | 失败/成功回包 |
| `McpServerFeatures.SyncToolSpecification` | 构造 `(Tool, BiFunction)` | 装配 |
| `McpError` | `getJsonRpcError()`；`ErrorCodes` 为常量类 | 表外名臂 |
| L2 线路复证 | 协商恒 `2024-11-05`（t1）；表外名 error 信封 code=-32602 + message 固定 `Unknown tool: invalid_tool_name`（t6 逐字）；SDK 零入参校验（t7 echo 臂） | D149/D151/D161 在册不坠 |
