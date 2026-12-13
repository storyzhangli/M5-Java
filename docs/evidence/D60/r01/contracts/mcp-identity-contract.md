# MCP 身份契约（D60 · 交付物三 · identity-contract）

生成：2026-12-13　轮次：r01　作用域：`com.zl.d60.mcp` ＋ 其消费的 `com.zl.d60.access`／`com.zl.d60.tool` 受控面。
本件是**约束陈述**，不是设计说明：每条都给出可机检形态与被违反时的表现，便于下代直接复跑。
签名与默认值一律来自 `javap target\classes` 或源码实读（承「`@Data` 类签名结论只能来自 javap」纪律），非记忆值。

---

## 1. 身份来源封闭（三通道，禁第四通道）

| 通道 | 载体 | 生成点 | 允许的读者 |
|---|---|---|---|
| A 服务端受控键 | `ctx[ToolContextKeys.TOOL_CTX_AUTH_CONTEXT]`（值型必须 `instanceof AuthContext`） | `ToolExecutionService.controlledContext(...)` | 治理链／C11 闸 |
| B 装配期绑定 | `McpPrincipalBinding.of(auth, access, traceId, deadlineMs, sessionId, currentMessage)` | **主码调用点恰 1 处**：`McpServerProductionAssembly`（G-14 辅尺实测） | 通道① 工具执行 |
| C 声明侧配置 | `app.mcp.device-tool.bind-user-id`／`bind-tenant-id`／`bind-session-id` | yml → `McpLocalProperties$DeviceTool`（`@Data`，Lombok 生成 getter/setter） | C11 闸、P2 装配 |

**封闭条件**：模型侧参数（`arguments`）永不是身份来源。新增任何「从工具入参读身份」的读点即违约。
实测佐证：主码内 `MCP_TOOL_*`／`AuthContextHolder`／`HttpServletRequest` 在新增件代码区命中 **0**（G-14）。

## 2. 七禁身份键（`ToolContextKeys.FORBIDDEN_IDENTITY_FIELDS`）

- 类型实测为 **`String[]`**（非 `Set`），七值：`userId`/`tenantId`/`deptId`/`role`/`deviceScopes`/`ownerId`/`sessionId`。
- **剥离时点先于 closed schema 校验**（D247 实测）→ 注入后果是 `SUCCESS` ＋ `ignoredIdentityKeys=[<key>]`，而非 4001。
- 多键同时注入时 `ignoredIdentityKeys` **非入参序**（实测 `[role, userId]`）→ 断言须按集合比，禁按 List 序断。
- 审计侧该字段**必须落盘**（有痕纪律）；`argKeys` 仍含被剥离键名（实测 `["deviceSerial","userId"]`），这是"模型确实试过"的取证线索。
- 变更约束：七键属**封闭集**，增删即改契约面（L1，须授权）。本代未动（H87）。

## 3. bind 三键与权威表

| 键 | 消费点 | 无值域校验（D244） | 错配处置 |
|---|---|---|---|
| `bind-user-id` | `McpServerProductionAssembly` L90-97 空白闸 → 权威表双谓词查询 | 长度／字符集／控制符**均未限** | 空白 → 拒绝装配（`AssemblyRefusal`）；非空白但查无 → 同上 |
| `bind-tenant-id` | 同上（双谓词 `user_id=? AND tenant_id=?`） | 同上 | 跨租户组合必查无（真库在册 8 行，`usable` 4） |
| `bind-session-id` | `McpPrincipalBinding.of(..., bindSessionId, null)` | 同上 | 不参与闸判定（闸只比 user/tenant） |

仓储侧事实：`AuthPrincipalRepository#findUsableByUserIdAndTenantId` L72 空白前置拦截（零查询）、L76 对两参 `.trim()`、SQL 恰 2 个 `?` ＋ `enabled = 1` ＋ `ORDER BY token_sha256 LIMIT 1`；`DataAccessException` 不吞、不上抛，降级为 empty。

## 4. C11 一致性闸契约（本代新增）

新增件 `com.zl.d60.mcp.McpPrincipalConsistency`（静态工具，无 Spring 依赖）：

```java
public static String mismatch(AuthContext dialog, McpLocalProperties.DeviceTool bound) // null | "user" | "tenant"
public static boolean sameSubject(AuthContext dialog, McpLocalProperties.DeviceTool bound)
public static String subjectDigest(String userId)   // "u-" + sha256Hex(userId)[0..12) | "u-null"
```

约束（逐条对应实测通过态）：

1. **返回值域封闭**为 `null`／`"user"`／`"tenant"` 三值——只回族别、不回身份原文（H88）。
2. **判定顺序**先 user 后 tenant（短路）；user 不等时 `kind=user`，不得同时回两维。
3. **无源即跳过**：`dialog==null`、`bound==null`、bind 两键任一为 null/空白 → 回 `null`。闸**永不主动造拒绝**。
4. `subjectDigest` 摘要长度与既有审计位**同值**（`DIGEST_PREFIX.length() + DIGEST_LEN == 14`），便于跨日志人工串联；同输入必同摘要，不同输入摘要须可区分。
5. **判定逻辑单点**：本件不得复制 `PermissionScope`／`DeviceStatusTool` 的授权判定（承装配外移纪律——同一判定两处读点＝两套结论可分家）。闸只做「是否同一主体」，权限判定仍在其原处。
6. 违反第 3 条（无源自拒）的可见后果：`McpToolTurnRouterR2Test` 10 例（含 r2.t3 桥 `SUCCESS`）在默认键位下变红 → 该件即闸的恒等哨兵（DoD-9）。

## 5. 拒绝码取源契约（C16 禁新码）

- 闸产码＝`String.valueOf(access.getDenyCode())`，**禁写字面量**。实测 `AccessProperties` 默认 `denyCode=4030`、`enabled=false`、`wildcardSentinel="*"`、`tokenHeader="Authorization"`、`bearerPrefix="Bearer "`、`publicPaths=["/error"]`。
- 三向互证在册：yml `app.access.deny-code`（L450，实测值 4030）× `AccessProperties#getDenyCode()`（javap 实签 `int getDenyCode()`）× 消费方 `String.valueOf(...)`。
- 本代新增/修改行的裸码命中＝**0**（G-15 按 diff 新增行计；`McpToolTurnRouter` 内既有 5 处 `"5000"` 属前代 `BACKEND_FAIL` 遗留，不在本代尺内）。
- 复用既有二元组 `(DENIED, deny-code)`，禁新增枚举值、禁回落 local 执行（承 C9 同族语义）。

## 6. 诊断与审计面

| 面 | 契约 | 实测 |
|---|---|---|
| 诊断 | 只走 `McpClientDiagnostics.emit(stage, detail)` → `System.err`，前缀 `[d60-mcp-client]`（**stdout 是协议信道，禁占**） | 错配行含 `stage=router reason=principal-mismatch kind=<user|tenant> bound=u-… dialog=u-…` |
| 审计 schema | D45 冻结 B 系列**禁扩列** → 双身份摘要**不入审计**，只走诊断通道 | `ToolAuditRecord` 19 字段／事件 22 键全序未变更 |
| 审计身份位 | `callerUser`＝`u-`＋12hex；`callerTenant`＝**全值**（D248，本代固化现状并写反向守卫） | 实测 `u-a5d71728849f`／`D60E2E` |
| 载荷 | `DeviceStatusTool#serialize` 输出键集 == 7 字段白名单，反向七子串（`userId/tenantId/deptId/role/deviceScopes/token/Bearer`）零命中 | G-18 等式成立 |

## 7. 白名单册（承 C13）

`McpLocalSpec` 两支常量（本代落码）：

- `MCP_TOOL_ALLOWLIST = Set.of(TOOL_NAME, DIALOG_BRIDGE_TOOL_NAME)` —— 运行时清单尺与终态尺**共用此一读点**（e1 断言 `tools/list == MCP_TOOL_ALLOWLIST`，禁测试侧另抄）。
- `MCP_TOOL_FORBIDDEN_ON_MCP` —— 五支（`invokers` 六值减 `get_device_status`）。互证等式取**实测口径**：`FORBIDDEN ∪ {ToolNames.GET_DEVICE_STATUS} == ToolNames 六值`（严于任务书 §9.3 的 `⊇`）。
- 两支不相交（`Collections.disjoint` 已断言）；`ALLOWLIST` 含 `one_line_runtime_status`，该值**不在** `ToolNames` 内（MCP 原生工具），故两支并集为 7 支——此为 G-16 易错点，已写入主码 javadoc。
- 常量类**禁 import tool 包**（免反向依赖业务包），等式断言留在测试侧。

## 8. 变更影响面（下代接手须知）

| 若改此物 | 必连动 | 风险 |
|---|---|---|
| 闸判定顺序／返回值域 | c1/c2 的 `kind=` 断言、诊断串消费方 | 静默改变错配归因维度 |
| `DIGEST_LEN` 或前缀 | 跨日志串联、`McpToolAllowlistAndRedactionTest` f2 | 审计与诊断不再可对齐 |
| 七禁键集合 | b1 参数化例数、审计 `ignoredIdentityKeys` 值域 | 封闭集变更属 L1 |
| 在无 `access` bean 时改为拒 | `McpToolTurnRouterR2Test` 10 例 ＋ D59 全 132 例 | 破缺省恒等，回归面最大 |
| `callerTenant` 摘要化 | f2 反向守卫（当前为「全值在册」） | 属输出契约变更，须授权 |

**本代显式未做**（防越线，承 §6.6）：未引 MCP starter（yml `spring.ai.mcp` 实测 0 行）；未改 pom × 2；未改 `access` 包 14 件与 `PermissionScope` 代数；未给 bind 三键加值域校验；未建表／清库／INSERT `one_auth_principal`；未回改 D57/D58/D59 交付件；未 commit/push。

---

## R2 补修订正（2026-12-13 追加，§4 五条件以本节替换）

### 4bis. 闸契约（R2 形态）

`McpPrincipalConsistency` 新增 `refusalKind(dialog, bound)` 为**生产态唯一拒绝尺**，值域封闭为四值：`missing-identity`／`missing-binding-config`／`user`／`tenant`；`null` 才放行。判定短路顺序：**身份 → 配置 → user → tenant**。原 `mismatch` 保留为「仅错配维」的历史视图，**新代码一律取 `refusalKind`**（两尺并存期间禁在调用点混用，否则缺身份形态被静默放行）。

配套：`dialogDigest(dialog)` 取代调用方直取 `dialog.userId()`——生产态缺身份是**合法入参**而非异常，直取必 NPE（f5 四臂即覆盖该形态）。

### 4ter. 身份来源封闭的增补

§1 的三通道表新增一条硬约束：**任何以 `PermissionScope`＋`AuthContext` 为输入的消费点，必须先过 `derivedFrom`**。理由见 D257——`PermissionScope` 不携 `userId`，故同源性只覆盖 tenant／dept／deviceScopes／admin 四维；把它当全维身份校验使用会留下「同权限域换用户」的假安全感。

### 4qua. 拒绝载荷的形态约束（D256 的后果）

`McpDialogToolBridge#failPayload(code, message)` 产出的 `error` 字段恒为 `"BACKEND_FAIL"`（既有件定形，本代不改——改动会波及 D59 迁入断言面）。因此：

1. 判定「是否拒绝」只能取 `ToolInvocationResult#outcome()` ＋ `errorCode()`；
2. 任何从 payload 反推 `ToolOutcome` 的代码（同类 L192-200 的 `valueOf(errorName)` 路径）在遇到 DENIED 载荷时会得 `BACKEND_FAIL`，属**已知误判面**，下代若扩展该反推须先修 `failPayload`；
3. 本代新增的 stdio 拒绝回包 `CROSS_BINDING_PAYLOAD` **刻意不带 code 字段**（另造 4 位码即违 C16），以 `error=DENIED` 与 §4.4 拒绝档同形。

### 4 quin. §8「本代显式未做」中已被 R2 撤销的两条

- ~~「不改 access 包 14 件」~~ → R2 依用户指令改 `PermissionScope`（＋2 方法，未动 record 字段集与 `matches` 语义）；
- ~~「不给 bind 三键加值域校验」~~ → 仍未加值域校验（D244 维持），但新增「启用态空白即拒」，二者不同，勿混。