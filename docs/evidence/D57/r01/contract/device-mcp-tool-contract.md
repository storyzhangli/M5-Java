# D57 设备查询 MCP Tool 接口契约（device-mcp-tool-contract.md）

> 代际归属：M5-Java / D57「暴露设备查询 MCP Tool」（2026-12）。主题名逐字无「收」字。
> 本契约与 `ToolExecutionService` 委派链同源：MCP 侧 schema 为 classpath 资源的**逐字复用**，
> 三点同源由 `DeviceToolSchemaSingleSourceTest`（5 例）机检，本文只记录冻结值与哈希。

## 1. 工具坐标

| 项 | 冻结值 |
|---|---|
| MCP 工具名 | `get_device_status`（唯一书写位 `ToolNames.GET_DEVICE_STATUS`，MCP 侧零重打） |
| 传输 | stdio（`app.mcp.transport=stdio`，非 stdio fail-fast） |
| 服务端 | `d57-local-server`（`McpLocalServer`） |
| 协议版本 | `2024-11-05`（SDK 4.5 协商恒定，D151） |
| 委派链 | `DeviceStatusMcpTool.handle` → `ToolExecutionService.execute` → `executeDeviceStatus` → `DeviceStatusTool.query`（业务逻辑零改动，KP100 基线 SHA 收工等值） |
| 身份来源 | 通道①：装配期 `McpPrincipalBinding`（A-56 推荐态）；`arguments` 身份键先剥离后判定（治理面 :391-397 单点，零复制） |

## 2. description 冻结（逐字，取自 schema 资源 `description` 字段）

```text
T1 R1 只读。查询当前会话内已重建的设备信息投影（DeviceInformation，服务不持有不落库）。身份与可见域不在此声明——由服务端 ToolContext→AuthContext→PermissionScope 裁决（H2）：本 Schema 禁出现 tenantId/deptId/deviceScopes/role/userId 字段。
```

## 3. inputSchema 三约束与七禁字段

| 约束 | 冻结值 | 机检 |
|---|---|---|
| required | `["deviceSerial"]` 恰 1 元素 | ContractTest① / RoundTrip t1 |
| pattern | `^[A-Za-z0-9._-]{4,64}$` | 同上 |
| additionalProperties | `false` | 同上 |
| 七禁字段 | `tenantId/deptId/deviceScopes/role/userId/ownerId/sessionId` 不得作为 schema 键/required 元素；TES 剥离清单为唯一声明点 | ContractTest G-1（结构尺，S121）/ PurityTest G-1 |

### schema 全文（逐字嵌入，SHA256=06D3024FE1B6CE43233E6F770BD5DA31FA5E9FF86CCE4EE4A80F53D7C1004E28）

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://zl.d45/tools/get_device_status.schema.json",
  "title": "get_device_status inputSchema",
  "description": "T1 R1 只读。查询当前会话内已重建的设备信息投影（DeviceInformation，服务不持有不落库）。身份与可见域不在此声明——由服务端 ToolContext→AuthContext→PermissionScope 裁决（H2）：本 Schema 禁出现 tenantId/deptId/deviceScopes/role/userId 字段。",
  "type": "object",
  "properties": {
    "deviceSerial": {
      "type": "string",
      "description": "设备编号，模型从对话中获得的原文编号；服务端将核验其属于 AuthContext.deviceScopes（不在域即 DENY 4030）",
      "pattern": "^[A-Za-z0-9._-]{4,64}$"
    },
    "deviceModel": {
      "type": "string",
      "description": "设备型号（可选缩小匹配面）",
      "minLength": 1,
      "maxLength": 128
    }
  },
  "required": ["deviceSerial"],
  "additionalProperties": false
}
```

## 4. 结果映射（ToolOutcome 七值现态，D182）

| outcome | isError | 说明 |
|---|---|---|
| SUCCESS | false | 载荷=投影结果原样（含 `origin:"CONVERSATION_PROFILE"` 不变式） |
| EMPTY | false | 载荷含 `resultCount:0, matched:false, note`（空结果≠失败，A-57） |
| DENIED | true | 4030；三文案全部复用既有（fail-closed/可见域/归属），MCP 侧零自判 |
| INVALID_ARGS | true | 4001；SDK 不拦非法入参（D149），拒绝来自既有校验链 |
| BACKEND_FAIL | true | 5000；含表外名 UNKNOWN_OR_UNIMPLEMENTED_TOOL 支（禁第二拒绝面） |
| TIMEOUT | true | 5002；`TOOL_CTX_CHAIN_DEADLINE_MS` 语义=**剩余量**非时间戳（S122） |
| DISABLED | true | 枚举封闭支（委派 T1 路径不可达；switch 七支穷尽无 default，新增枚举值编译期+测试期双拦截） |

## 5. 四类负向（§9.3 矩阵 → 测试类映射）

| 负向族 | 期望 | 测试锚 |
|---|---|---|
| A1-A4 非法入参 | isError=true + 4001，投影零调用 | `DeviceToolNegativePathTest`、L2=t3 |
| B1/B2/B4/B6 权限 DENIED | 4030 既有文案三态各逐字；B6 注入四身份键先剥离仍 4030 | `DeviceToolAuthContextTest`、L2=t5 |
| C1/C2 EMPTY | isError=false + resultCount:0 + note 原样 | `DeviceToolAuthContextTest`、L2=t4 |
| D1/D2 服务端异常 | D1=5000 BACKEND_FAIL；D2=表外名 UNKNOWN payload | `DeviceToolNegativePathTest` |

## 6. 装配开关（默认全关，§7.2 约束①）

| 键 | 环境变量 | 默认 |
|---|---|---|
| `app.mcp.device-tool.enabled` | `D57_MCP_DEVICE_TOOL_ENABLED`（主嵌）→`D57_MCP_DEVICE_ENABLED` | false |
| `app.mcp.device-tool.bind-user-id` | `D57_MCP_DEVICE_TOOL_BIND_USER_ID`→`D57_MCP_BIND_USER_ID` | 空 |
| `app.mcp.device-tool.bind-tenant-id` | `D57_MCP_DEVICE_TOOL_BIND_TENANT_ID`→`D57_MCP_BIND_TENANT_ID` | 空 |
| `app.mcp.device-tool.bind-session-id` | `D57_MCP_DEVICE_TOOL_BIND_SESSION_ID`→`D57_MCP_BIND_SESSION_ID` | 空 |

（收工返工：G-6 双 env 形态等值入 yml 占位嵌套，短键为主形态；对账尺
`DeviceToolTransportExposureGuardTest.deviceToolKeysConsistentBetweenYmlAndCode` 同步双键逐字。）

fail-fast 双入口：三参 `start` 与四参 `start` 在 enabled=true 且缺委派件时均拒启（禁"配置显示已开、实际未暴露"假象）。

## 7. 偏差登记（本文与任务书出件差异，全部实测）

- **D181**：`ToolExecutionService.java` 实测 63997B ≠ 任务书 F-20 记 55718B（porcelain=0 即 b17b7bb 本值，出件字节数错）。
- **D182**：`ToolOutcome` 实测七值（含 `DISABLED`）≠任务书 F-19 六值；映射表按七支实现。
- **D183**：`McpLocalServer.start` 由任务书 §8.1 推荐形态（收 `ToolExecutionService`）改为收**已装配的 `DeviceStatusMcpTool`**——若在装配类内 new `DeviceStatusTool(history, extractor, ...)`，mcp 包代码区必然出现 `ChatHistoryService`/`DeviceInformationExtractor` 类型引用，与 G-2 尺（10 件零命中数据访问类型）冲突。装配责任外移至调用方（测试夹具/未来 Spring 装配位），委派决策仍零复制。
- **S121**：G-1"schema 文本七禁零出现"尺与 schema description 自带 H2 声明（含字段名列举）自相矛盾；修正为**结构面尺**（JSON 键名+required 元素），description 文本豁免。
- **S122**：链级超时键 `TOOL_CTX_CHAIN_DEADLINE_MS` 语义为剩余毫秒（TES:355），run1 按时间戳注入致断言漂移（测试侧错误，主码行为正确）。
- 件型超标：`DeviceStatusMcpTool` 11433B / `McpPrincipalBinding` 3538B，超出设计目标 ≤9000B/≤3500B（注释密度所致，功能面未削减）。

## 8. SDK 死路引用（本代实证在册）

D149（SDK 不校验 arguments，t7 echo 臂线路级复证）/ D151（协商恒 2024-11-05，t1 复证）/ D161（未知工具 error.message 固定 `Unknown tool: invalid_tool_name`，t6 逐字复证）/ D162（closeGracefully 返回 void）/ D160（McpJsonMapper 无 valueToTree）。

## 9. 件哈希（收工态）

| 件 | SHA256 |
|---|---|
| `DeviceStatusMcpTool.java` | 7C7EDF58AD06B4E35D4EB16F4B37A0EF39D582C9AEA05B50284888578563F4B1 |
| `McpPrincipalBinding.java` | A21364308D1512A45FF05A63756FE1A399B9309932305D9FAEAA4C38B94994A8 |
| `get_device_status.schema.json` | 06D3024FE1B6CE43233E6F770BD5DA31FA5E9FF86CCE4EE4A80F53D7C1004E28 |
