# MCP 权限矩阵（D60 · 交付物一 · 执行轮实测版）

生成：2026-12-13　代际：M5-Java / D60「MCP 身份、权限和信任边界」　轮次：r01
判据基线：任务书 §3.2（出件期可裁版）＋ A-91 落码后实跑终态。
**凡与 §3.2 不一致处，本件以实测为准并在「与出件期差异」节列明，禁回填原文。**

图例：`PASS=放行`｜`DENIED(<码>)=拒绝终态，码取配置源`｜`DISABLED=显式回断`｜`EMPTY=空结果非失败`｜`⛔=设计内无判定（缺省恒等）`

---

## 0. 通道总览（身份从哪来，决定谁能拒）

| 通道 | 入口件 | 身份来源 | 授权判定发生地 | 受 C11 一致性闸约束 |
|---|---|---|---|---|
| ① MCP stdio `tools/call` | `McpLocalServer` → `DeviceStatusMcpTool` | **装配期**由 `McpPrincipalBinding.of` 一次性绑定（权威表解析） | `DeviceStatusTool` 三判定 ＋ `requireOwnedSession` | **否**（无对话身份可比，见 §4） |
| ② 对话回合桥路径 | `McpToolTurnRouter.route` → `McpDialogToolBridge` | 对话侧 `ctx[TOOL_CTX_AUTH_CONTEXT]` ＋ 声明侧 `app.mcp.device-tool.bind-*` | **闸在进桥前**（本代新增）＋ P2 内同码判定 | **是** |
| ③ resources / prompts | `FaultManualResourceProvider` / `EquipmentPromptProvider` | **无身份维**（件内零 `access` 包符号，实测命中 0） | URI／模板名精确串白名单 | 否（不适用） |
| ④ 非桥工具直调 | `ToolExecutionService.execute` | 服务端 `ctx` 受控键 | `invokers` 表 ＋ `PermissionScope` | 否（不经桥） |

**读法**：本表是矩阵的坐标系。任何一格「放行/拒绝」结论都必须能落到某一通道，跨通道结论禁互洗（承 D171 与历代四码不互洗纪律）。

---

## 1. 通道① tools × 身份态（`app.access.enabled=true`）

| 工具 | 身份态 | 判定路径 | 实测终态 | 取证位置 |
|---|---|---|---|---|
| `one_line_runtime_status` | 任意（无身份概念） | 件内零身份符号（实测 0 命中） | `SUCCESS` | `McpConfigAbsenceMatrixTest`／承 D59 |
| `get_device_status` | `binding==null` 或 `auth==null` | 判型 fail-closed | **`DENIED(deny-code)`**，payload 104 B | `McpPrincipalTrustBoundaryTest` d 族；探针实录 |
| `get_device_status` | USER `["DEV-A1"]` → DEV-A1 | 三判定命中 | `SUCCESS` ＋ matched，payload 183 B／**恰 7 键** | 同上（正常路径） |
| `get_device_status` | USER `["DEV-A1"]` → DEV-B7 | 三判定全否 | **`DENIED(deny-code)`** | 实测 `DEV-B7` 臂 |
| `get_device_status` | ADMIN `["*"]` | `wildcard` 命中后进归属闸 | `SUCCESS`/`EMPTY`/`DENIED(归属)` | 承 D59 p7 |
| `get_device_status` | 非归属会话指针 | `requireOwnedSession` → IAE 归一 | **`DENIED(deny-code)`**，不外溢存在性 | 承 D59 a5 |
| `get_device_status` | **同租户、异 `deptId`** | 三判定**不含 dept 维** | **不因此拒绝**（`SUCCESS`） | `McpPrincipalTrustBoundaryTest` d3/d4 |
| `create_ticket_draft` 等 4 支 | 任意 | MCP 未注册 | SDK 固定串未知工具 / 桥侧 `DISABLED` | `McpToolAllowlistAndRedactionTest` e1/e2 |

`deny-code` 数值**不写死**：一律取 `AccessProperties#getDenyCode()`（yml `app.access.deny-code: 4030` 为本机默认值，双源互证见 identity-contract §5）。

## 2. 缺省态对照（`app.access.enabled=false`，yml 实测 L444）

| 通道 | 行为 | 实测终态 |
|---|---|---|
| ① tools | 判型与可见性两闸整体跳过（`enabled &&` 前置） | **`EMPTY`**，`authzMode=DISABLED`，payload 137 B（与 `SUCCESS` 的 7 键／183 B 可区分） |
| ② 桥路径 | C11 一致性闸跳过（本代新增分支） | 与引入闸前**逐字恒等**（`McpToolTurnRouterR2Test` 10 例零回归） |
| ③ resources/prompts | 不受 `access` 影响 | 同上 |
| ④ HTTP | `AuthContextFilter` 不装配 | 同口径 |

「不绕过原有授权」的可验证含义＝**`enabled=true` 时 MCP 与 HTTP 同判据；`enabled=false` 时两侧同样不判**。矩阵双态并列（DoD-4）。

---

## 3. 通道② C11 一致性闸五条件（本代新增，实测逐格）

| # | 条件 | 行为 | 实测执行体 |
|---|---|---|---|
| 1 | `access.enabled=false` 或 `AccessProperties` bean 缺席 | **跳过**，照旧进桥 | `…GateTest` c4 ＋ bean 缺席态 |
| 2 | `ctx` 无 `TOOL_CTX_AUTH_CONTEXT`，或键在但型不符 | **跳过**（无对比源禁自造拒绝，DoD-1） | c5 双臂（空 ctx／String 冒充） |
| 3 | `bind-user-id` 或 `bind-tenant-id` 空白（`""`／全空格） | **跳过** | c6 双臂 |
| 4 | 对话 `userId`＋`tenantId` 与声明值**全等** | 放行进桥，计数 1 | c3 |
| 5 | 任一不等 | **fail-closed**：不进桥（`callDeviceStatus` 计数 **0**），产 `DENIED` ＋ `getDenyCode()` ＋ `attempts=1` ＋ `ignoredIdentityKeys=[]` | c1（user 维）／c2（tenant 维） |

判定顺序为**先 user 后 tenant**（短路），故 user 不等时诊断行 `kind=user`；两维全等才会进桥。
诊断串走既有 `McpClientDiagnostics.emit` → `System.err`，形如
`[d60-mcp-client] stage=router … route=DENIED reason=principal-mismatch kind=user bound=u-<12hex> dialog=u-<12hex>`——**双身份只落摘要，零明文**（H88，实测断言 `!contains(绑定原文)`）。

## 4. 闸的覆盖边界（本代新发现，出件期未列）

闸装在 `McpToolTurnRouter`，因此**只覆盖通道②**。以下两类不经该闸，须如实登记而非默认「已全防」：

- **通道①（stdio 直调）**：身份在装配期由 `McpPrincipalBinding.of` 钉死，本就不存在「对话身份」这一对比源，故**无错配可言**——不是漏防，是无此维度。
- **残余窗口（交下代裁决）**：若宿主在**同一子进程**上先后复用不同对话身份，错配只在经 Router 的回合被拒；不经 Router 的自研客户端直调 `tools/call` 时，返回的仍是**装配期绑定者**的授权范围。该形态属 T-02 的未闭尾项，本代机检未覆盖（`NOT RUN`），建议下代以「每对话重建桥」或「桥侧带上行身份校验」处置，二者均为契约面变更，需授权。

---

## 5. 与出件期（任务书 §3.2／§6）的差异登记

| 号 | 任务书表述 | 实测 | 处置 |
|---|---|---|---|
| D245 | 源级断言与运行级混在一格 | 拆为源级/运行级双臂 | 已按拆分执行 |
| D247 | 七禁键注入「整包 4001」 | 终态为 **`SUCCESS` ＋ `ignoredIdentityKeys=[<key>]`**；剥离发生在 closed schema 校验**之前**，4001 只对必填／pattern 违反成立 | 按实测断言；§3.3 T-01 现状列已改 |
| D248 | 审计身份位仅摘要 | `callerUser`＝`u-`＋12hex（摘要）**但 `callerTenant` 为全值**（实测 `D60E2E`）；`deptId`/`role`/`deviceScopes` 零落 | 固化为反向守卫（将来若摘要化即红），残余风险见威胁模型 T-07 |
| D251 | Router ＋18 行（131→149） | 实测 **130→173**（＋43，预算未计闸私有方法体与 javadoc） | 规模偏差登记，不影响判据 |
| D252 | gate 可用 `-DargLine` 注入 | 本模块 pom `argLine` 写死，插件配置优先于命令行 → `-D` 通道到不了 fork JVM | 回滚期发现；测试件已复原 |
| D253 | S150 为「定标贴边」 | **结构性冲突**：客户端超时臂成立域＝`initialize 冷启动上界(≈4.3s) < request < deadline(5000)`，余量仅约 0.7s；抬 request 必消灭超时臂 | 超时件**逐字回滚**（已证与 D59 原件相等），交用户重裁 |
| D254 | G-13「证据树零 64 位十六进制串」 | 与 §10 要求的 `frame_sha256` 取证字段自相矛盾 | 尺限定为**凭据语境**（`token_sha256` 值／`Bearer ` 明文），实测均 0 |
| 口径差 | `McpServerProductionAssembly` 191 行／`McpLocalSpec` 154 行／新类 2 前置件 131 行 | 实测 190／153／130 | 各差 1 行，登记不改判据 |
| 增强差 | 新类 1 ＝ 8 @Test／14 执行 | 实交付 **10 方法／16 执行** | 需求驱动增强，双口径并列登记 |

---

## 6. R2 补修订正（2026-12-13 追加，本节与 §3 冲突处以本节为准）

**触发**：用户下达 D60-R2 补修四项——P0-1 缺可信身份或必要配置 fail-closed（不进 Bridge）、P0-2 统一部门授权判定、P1-1 stdio 直调身份隔离、P1-2 真实测试证据。

**§3 的五条件表已被替换为下表**（原「跳过」语义中，条件 2／3 按 R2 裁决**反转**为拒绝；条件 1 保留为运行模式）：

| # | 条件（`route()` 进桥前） | R01 行为 | **R2 行为** | 执行体 |
|---|---|---|---|---|
| 1a | `AccessProperties`／`McpLocalProperties` bean 缺席 | 跳过 | **跳过＋`mode=RUNTIME reason=access-unprovisioned` 痕** | `…FailClosedTest` f6 尾臂／f7 |
| 1b | `access.enabled=false` | 跳过 | **跳过＋`mode=RUNTIME reason=access-disabled` 痕** | f7 双态对照 |
| 2 | ctx 无 `TOOL_CTX_AUTH_CONTEXT`，或键在型不符 | 跳过 | **DENIED，不进桥**（`kind=missing-identity`） | f5 四臂／c5 双臂 |
| 3 | `bind-user-id` 或 `bind-tenant-id` 空白 | 跳过 | **DENIED，不进桥**（`kind=missing-binding-config`） | f6 四臂／c6 |
| 4 | user＋tenant 全等 | 放行 | 放行（不变） | f1／c3 |
| 5 | 任一不等 | DENIED | DENIED（不变，`kind=user|tenant`） | f2／f3／c1／c2 |

**模式划分的可验证含义**：`enabled=false` 与「已判定放行」在日志层必须可区分——前者落 `route=PASS mode=RUNTIME`，后者无该行。这是补修验收第 7 条的落地形态。

**§4「闸的覆盖边界」已部分闭合（P1-1）**：新增 `McpPrincipalBinding#isSelfConsistent()` ＋ `DeviceStatusMcpTool#handle` 入口闸——错主绑定（A 身份＋B 权限域）在**进治理面之前**即拒，`executionService` 零调用。原 §4 所述「不经 Router 的 stdio 直调」残余窗口，其**错主形态已封堵**；仍存的是「单进程复用同一正确绑定服务多个对话」——该形态身份本身正确（就是绑定者），不属越权，转为部署纪律。

**P0-2 落地形态（代数单源＋租户同主闸，用户选定）**：

- `PermissionScope#deviceVisible(serial)`：设备可见域判定的新唯一入口，三条规则与改造前 `DeviceStatusTool` 自抄式**逐条等价**（admin bypass → `deviceScopes.contains(哨兵)` → serial 命中集合）。**只归位规则源，不改判定结果。**
- `PermissionScope#derivedFrom(auth)`：主体同源性闸。正常装配（`McpPrincipalBinding.of` 由同一 auth 派生 scope）下恒真，不构成收紧。
- **部门维结论更正**：R01 曾在 javadoc 中把两种哨兵语义称作「混成一处」，实测证伪——`matches()` 用「资源标签含哨兵」（chunk.deviceId 可为 `*`），设备路用「授权集合含哨兵」（用户被授权全部设备），二者是不同合法维度，**不可互换**。设备路若接受 `deviceSerial=="*"` 即让模型用入参自证通配权限，故 `deviceVisible` 刻意不含该式，已固化为反向守卫（f11）。
- `DeviceStatusTool` 内 `deviceScopes` 字面归零；d4 源级尺由「设备链无 dept」升级为「设备链须委托代数本体＋不得再自抄三段式」。

**新增登记**：

| 号 | 内容 |
|---|---|
| **D255** | Timeout 件在本机器状态下由偶发转**稳定失败**：`rerunFailingTestsCount=2` 下五臂 3 次尝试全红（15 次计数）。D59 零改动对照同五臂全红、且 D59 本代开工前为 7/0 绿 → 归因环境状态而非代码。成立域仍为 `冷启动 initialize(≈4.1–5.0s) < request 4000ms` 不成立 |
| **D256** | `McpDialogToolBridge#failPayload` 把 `error` 字段定形为 `"BACKEND_FAIL"`，与调用方传入的 DENIED 语义不一致（`code` 位正确为 4030）。故拒绝身份**只能由 outcome＋code 判定，禁从 payload 的 error 名反推终态**（该反推逻辑确实存在于同类 L192-200，属潜在误判面） |
| **D257** | `PermissionScope` record 字段集不含 `userId`（权限域按租户/部门/设备集定义）→ `derivedFrom` 防不了「同租户同部门同设备集下换用户」；该维由 `requireOwnedSession`（auth.userId 贯穿）与 C11 闸（f2）分别覆盖。**不得把 derivedFrom 当全维身份校验使用** |