# D58 契约件｜MCP Resource／Prompt 暴露契约（R01 实测定稿）

- 仓：`E:\AI\project\AI-Learning-one\M5-Java`／模块 `D58\D58_MCP_RPTB`／包根 `com.zl.d58.mcp`
- 定稿依据：任务书 §5（H80–H83 冻结契约）+ R01 执行期**实测**（133/133 全绿终锚 + t1..t15 帧）。凡与本件冲突的任务书预测值，以实测为准并登记偏差号（见 §D）。
- 协议帧取证：`docs\evidence\D58\r01\transcripts\`；序列化统一 `McpJsonDefaults.getMapper()`（KP86／D148，无 `new JacksonMcpJsonMapper`）。
- 现算时间：2026-12-11（收工窗口）。三表逐字块 SHA256 以任务书原文块计算（`join "\n"` + 尾 `\n`，UTF-8 无 BOM），对账件 `docs\temp_docs\D58\contract-sha-tri.txt`。

---

## §A H80｜只读 Resource 白名单（3 支，恰等于 `DOCUMENT_ID_ENUM`）——逐字嵌任务书 §5.1

| 序 | uri（逐字） | name（逐字） | title | mimeType | 正文口径 |
|---|---|---|---|---|---|
| 1 | `d58://equipment-manual/DOC-CNC-COOLING-001` | `DOC-CNC-COOLING-001` | 数控机床冷却系统维护手册（教学夹具） | `application/json` | 该文档 chunks 数组，3 段 |
| 2 | `d58://equipment-manual/DOC-SERVO-TROUBLE-002` | `DOC-SERVO-TROUBLE-002` | 伺服电机常见故障排查指南（教学夹具） | `application/json` | 3 段 |
| 3 | `d58://equipment-manual/DOC-WORKORDER-SPEC-003` | `DOC-WORKORDER-SPEC-003` | 设备故障工单分级与响应规范（教学夹具） | `application/json` | 2 段 |

**块 SHA256（任务书 §5.1 表逐字，L609–613）**：`84759650980F60BED6FEB5C80AD67D5B647EB5582201FDFBC5EF9316E5067063`

URI 形态冻结四条（承任务书 §5.1，落码于 `FaultManualResourceProvider#read`）：

1. scheme 固定 `d58:`、authority 固定 `equipment-manual`、path 段只允许三支 documentId 原文（`McpLocalSpec` 单源，G-3）。
2. 比较方式=**精确串相等**；禁 `trim()`／`toLowerCase()`／`normalize()`／`URI.create()` 解析后比较（规范化即攻击面）。
3. 任何含 `/`、`\`、`..`、`%2e`、盘符、`file:`、`classpath:` 形态的串一律走"未命中"分支，且未命中分支零资源装载触达（t12 三帧 + 桩计数双证，见 §C）。
4. `Resource.size`／`annotations` 本代不填（`ResourceSpec.builder` 只调 uri/name/title/description/mimeType 五字段）——实测 t9 帧中三支均无 `size`/`annotations` 键，兑现 C2／D199"禁未实测字段进契约"。

**顺序口径定稿（D203）**：provider 层 `resourceDefinitions()` 清单序=**字典序**（unit 断言逐位锁定）；但 SDK 线路 `resources/list` 返回序=**注册表散列序**，实测 t9 帧序为 CNC→WORKORDER→SERVO，非字典序亦非注册序。契约承诺收窄为：**线路层集合恰等 + 逐支五字段逐字相等**（`containsExactlyInAnyOrder` 尺），不承诺线路序。

## §B H81｜Prompt 白名单（2 支）——逐字嵌任务书 §5.2

| name（逐字 = templateId） | description 口径 | arguments（逐字来自模板 variables） |
|---|---|---|
| `technical_engineer` | 取 DB／seed 的 `description` 原文："D18 技术工程师：归纳故障现象、形成工单分类候选与信息缺口，不自动建单派单。" | `engineering_scope`（`required=false`，有默认值） |
| `device_customer_service` | "D18 设备客服：受理设备故障、澄清缺失信息、表达不确定性，不伪造知识库引用。" | `device_context`（`required=false`，有默认值） |

**块 SHA256（任务书 §5.2 表逐字，L619–622）**：`5323025F7351FCDD28A3CA8289BFF89E257E959AD49D8F4E29CAC70DFE39C319`

映射纪律落码（`EquipmentPromptProvider`）：name←templateId；description←模板原文（禁改写，unit 逐字相等断言）；arguments 三字段←`TemplateVariable` 同名；`Prompt`／`PromptArgument` 一律 4 参显式 `title=null`（陷阱二：SDK 序列化未填 title 键消失，t13 帧实测无 `title` 键）。非 ENABLED 模板 skip+WARN（R-8）；变量合法性沿用 `PromptTemplateValidator.PLACEHOLDER_PATTERN`，零新写正则（G-3 同源）。

线路实测（t13）：`prompts/list` 集合恰等 2 支（D203 集合尺）；`prompts/get(technical_engineer, {engineering_scope:"主轴冷却泵异常"})` 返回**单条** `role:"user"` 消息，正文含注入值（DoD-3／C4／A-70 达成），`description` 逐字。

## §C H82｜资源正文字段白名单——逐字嵌任务书 §5.3 键清单

```
documentId, title, sourceType, url, chunkId, section, page, excerpt
```

**块 SHA256（任务书 §5.3 代码块逐字，L632–634）**：`8F29E456E6DED4750C0B2D0F6F8CB7986CCC529007CFF2DD08596712F9C190E1`

- 键序=上表序（`LinkedHashMap` 保序，t10 帧 `keysInOrder()` 逐位断言恰等 8 键）；禁字段（身份／凭据／向量／自由 Map）零出现。
- 长度预算：`app.mcp.resource.max-chars` 默认 6000（与 `FaultManualSearchTool.RESULT_BYTES_CAP` 同值同源）。**真实语料（3 文档 8 chunk，最长正文实测远小于 6000）不触发该上限**；生效性由合成夹具验证（超限→队尾整段剔除+单段截 excerpt+WARN 三事，unit 断言）。
- 值域校验落点偏差（**D201**）：任务书指 Validator；实现改 `McpLocalProperties#validate()` 统一兜底（≤0 即拒启），Validator 诊断行打点三键值。理由：Validator 触发面窄于装配面，值域属"配置自身合法性"，就近兜底不依赖调用序。

## §D H83｜错误语义表（R01 实测定稿，DoD-5）

| 场景 | 协议层码 | 响应信封（逐字实测） | 归属与定论 |
|---|---|---|---|
| `resources/read` URI 不在白名单（含越界串） | `-32002` | `message="Resource not found"`，`data={"uri":<请求原文回显>}` | **SDK 注册表先行拦截，provider miss 分支线路不可达（D202）**。t11+t12 三帧（traversal／`file:`／`classpath:`）**同码同 message**；message 零回显成立，data 回显=请求原文无服务端增量（D161 同族） |
| 白名单 URI 但语料无对应 documentId（数据漂移） | `-32002` | provider 抛 `McpError.RESOURCE_NOT_FOUND.apply(固定串 "Resource not found")`（D200：无 `(int,String)` 构造，该静态 Function 实测存在） | **线路不可构造**（两支 URI 恒注册、`load()` 恒非 null）；由 unit 层（`McpResourceContractTest` miss 例）验证同一固定串，禁回落空内容 |
| `prompts/get` name 不在白名单 | `-32602` | `message="Invalid prompt name"`，`data="Prompt not found: <name>"` | SDK 先挡（D202 同族）；任务书预测"SDK 无 PROMPT_NOT_FOUND 常量→落 -32602 或 -32601"**实测定稿 -32602**（D188 清算） |
| `prompts/get` 传入未声明变量 | `-32603` | `message="传入了模板未声明的变量: bogus_key"`，`data="IllegalArgumentException: 传入了模板未声明的变量: bogus_key"` | **IAE 原样透出，SDK 包装为 INTERNAL_ERROR（-32603），不转 isError 载荷**。择一理由：变量错误是**调用方请求缺陷**而非工具业务结果，协议错误信封语义正确且与 H83 行 3 同族一致 |
| `prompts/get` 缺必填变量（合成夹具触发） | `-32603` | `message="缺少必填模板变量: engineering_scope"`，`data="IllegalArgumentException: 缺少必填模板变量: engineering_scope"` | 同上；本代两支真实模板均 `required=false`，合成夹具（`equipment_technical_engineer` ENABLED 模板）触发（§5.4 预记路径，实测成立） |
| `resources/list`／`prompts/list` 能力未声明态 | `-32601` | `message="Method not found: resources/list"`／`"Method not found: prompts/list"`（t16 真子进程帧逐字，`transcripts\t16-subprocess-smoke-stdout.txt`） | **线路级已实测**（真子进程 stdio 冒烟，`d58.mcp.enabled=true` 其余默认 false）；unit 层 7 例（`McpExposureCapabilityTest`）同口径全绿 |
| 未知工具（前代冻结） | `-32602` | `isError` 信封 message 逐字 `Unknown tool: invalid_tool_name` | **零变化**：t6/t15 与 D57 同名件字节恒等（679B），t15 逐节点 diff=0 |

## §E 恒等承诺（§5.5 五项，DoD-8 实测）

`app.mcp.enabled=true`、resource/prompt 双开关 false 时，以下与 D57 终态恒等，取证 `t15-disabled-identity.txt`（与 `docs\evidence\D57\r01\transcripts\t1-handshake-list／t2-happy／t6-unknown-tool` 逐帧比对）：

1. `initialize` result.capabilities：JSON 节点 equals 通过（`{logging:{},tools:{listChanged:true}}`，**无 resources/prompts 键**——关闭态不调用注册臂，§7.2）。
2. `tools/list` 结果集与顺序：逐位恰等 2 支（`one_line_runtime_status`→`get_device_status`）。
3. `tools/call` 两工具信封：字段逐字一致。
4. 表外工具 error 信封：code/message/data 三键一致。
5. 协商版本 `2024-11-05`（D151）。

旁证：t1=2009B／t2=867B／t6=679B 与 D57 同名件**字节恒等**（请求帧键序因客户端 `Map.of` 散列波动，非断言对象——t1 L0 行级 diff 记录于此，客户端侧现象无服务端语义）。

## §F negotiation.json 协议件（A-67／D199 落实，DoD-14）

- 路径：`docs\evidence\D58\r01\protocol\negotiation.json`；三键=`protocolVersion`／`capabilities`／`serverInfo` + `frame_sha256`。
- `frame_sha256`=`13100A1EF2117B882F29133BE5EE790D307CF3DB6DAB170055A27E52AB96A73E`（对 t1 `[S→C]` initialize 响应帧原文 UTF-8 现算，**禁手工编造**条款达成：由脚本从帧直接计算落盘）。
- yml 内 `d5[6-8]-protocol` 形态命中现算=**1 处**（L167 新指向注释，含"原 d58-protocol.json 为悬空指路"字样）；三处注释改动均在 G-0 授权清单。

## §G 顺序与集合格式补充定稿

- `resources/list`／`prompts/list` 线路断言=集合恰等+逐支字段逐字（D203）；字典序承诺仅 provider 层。
- H83 各行 message 为**固定串或含请求原文的 SDK 模板串**；provider 侧不回显 URI/name 原文进 message（回显仅出现在 SDK 先挡帧的 data 字段，见 §D 注）。
- 本件为 R01 终版契约；后续代若改行为须开新 H 号，禁事后调整本件。
- ErrorCodes 口径注：javap 实测 `McpSchema$ErrorCodes` 公开 int 常量=**6**（PARSE_ERROR／INVALID_REQUEST／METHOD_NOT_FOUND／INVALID_PARAMS／INTERNAL_ERROR／RESOURCE_NOT_FOUND），任务书 §5.4 称"五常量"为计数小偏差；**"无 PROMPT_NOT_FOUND"结论不变**。原始输出=`logs\sdk-signatures-javap-raw.txt` 补充段。
