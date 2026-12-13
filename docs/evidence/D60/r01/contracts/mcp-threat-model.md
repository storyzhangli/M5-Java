# MCP 威胁模型（D60 · 交付物二 · T-01…T-10 实测更新版）

生成：2026-12-13　轮次：r01　基线：任务书 §3.3 ＋ A-91 落码后实跑证据。
状态口径：**PASS**＝已执行且通过（附执行体）；**NOT RUN**＝未执行，不得读作通过；**OPEN**＝已识别未闭合。
本件不以「威胁清单」充数——每格须指向一个可复跑的尺或一条已登记的残余风险。

| 号 | 威胁 | 信任边界 | 现状缓解（实测出处） | 残余风险 | 机检状态 |
|---|---|---|---|---|---|
| **T-01** | 模型在 `arguments` 注入身份键 | 模型 ↔ 工具 | closed schema `additionalProperties=false` ＋ `FORBIDDEN_IDENTITY_FIELDS` 七键剥离。**实测修正（D247）**：注入七禁键的终态是 `SUCCESS` ＋ `ignoredIdentityKeys=[<key>]`，**不是整包 4001**——剥离发生在 schema 校验之前，4001 只对必填缺失／pattern 违反成立 | 「先被 schema 拒」是出件期误判；真实防线是**剥离＋有痕**，故 `ignoredIdentityKeys` 必须入审计（否则静默放行无从回溯） | `McpPrincipalTrustBoundaryTest` b1（7 例逐键）／b2／b4 **PASS** |
| **T-02** | **宿主错配**：绑定用户 ≠ 对话认证用户，MCP 返回绑定者授权范围数据 | Client ↔ Server 进程 | **本代闭合**：C11 一致性闸置于 `McpToolTurnRouter.route()` 进桥前，错配即 `DENIED`＋`callDeviceStatus` 计数 0，诊断落双身份摘要 | **OPEN（尾项）**：闸只覆盖对话桥路径；不经 Router 的 stdio 直调仍返回装配期绑定者范围——该形态本代无对比源、无机检（见权限矩阵 §4） | `McpPrincipalConsistencyGateTest` c1/c2（错配拒）／c3（同源放行）/c4/c5/c6（三处跳过恒等）**PASS 6/6**；尾项 **NOT RUN** |
| **T-03** | `enabled=false` 缺省态无授权判定 | 配置 ↔ 运行 | 设计内：与 HTTP 侧同源恒等（`enabled &&` 前置），非 MCP 特有缺陷 | 误把缺省态当生产态部署即裸奔——属部署面而非代码面，本代以矩阵双态并列（DoD-4）显式化 | c4 双态对照 **PASS**；矩阵 §2 **在册** |
| **T-04** | 绑定组合越界／bind 值含空白、控制符、超长 | 宿主 ↔ 权威表 | 谓词下推 `user_id=? AND tenant_id=? AND enabled=1 AND 未过期` → 查无即 `AssemblyRefusal`；`AuthPrincipalRepository` L72 空白前置拦截零查询、L76 双参 `.trim()`；参数化查询无注入面 | **D244**：bind 三键**零值域校验**（长度／字符集未限）。加严属建议级，本代依「不擅自把建议升级为门禁」不动，仅登记 | d1（跨租户组合 `d54e2eUser`×`D55E2E` → 查无）**PASS**；d2（异常值仍走参数化）**PASS**；值域加严 **NOT RUN** |
| **T-05** | 停用／过期凭据取得 MCP 通道 | 权威表生命周期 | 三态归一（不存在／停用／过期）→ empty → 拒启 `exit(4)` | 无 | 承 D59 p8/p9；**D60 不重复造例**（矩阵引用，避免同判据多读点） |
| **T-06** | 写类工具经 MCP 面被唤起 | 注册表 | MCP 注册面恰 2 支（`one_line_runtime_status`／`get_device_status`）；`invokers` 单源 6 处 put（实测）；表外名 SDK 固定串；桥侧 `DISABLED` | 无 | `McpToolAllowlistAndRedactionTest` e1（运行时清单 **==** `MCP_TOOL_ALLOWLIST`）／e2（五支禁入名逐一验缺席）**PASS**；G-16 互证 `FORBIDDEN ∪ {get_device_status} == ToolNames` 六值 **PASS**（注：本代实现为 `==`，严于任务书 §9.3 的 `⊇`） |
| **T-07** | 敏感字段回显（载荷／审计／日志三层） | 输出面 | ①载荷白名单恰 7 键、零身份键；②审计 `callerUser`＝`u-`＋12hex；③访问日志脱敏默认值在册 | **实测修正（D248）**：`callerTenant` 是**全值**而非摘要（实测 `D60E2E`）；`sensitiveFields` 实测 **15 项**（任务书 16）、`sensitiveHeaders` 7 项成立。租户全值入审计属既有契约面，改动即扩 D45 冻结 schema → 本代仅固化现状并写反向守卫 | f1（7 键＋反向七子串）／f2（身份位形态＋注入臂验 `argKeys`/`deadlineMs`/`ignoredIdentityKeys`）／f3（默认值在册＋合成哨兵验生效）**PASS** |
| **T-08** | 资源通道被当任意文件读取入口 | resources 处理器 | URI 与 `PREFIX`＋白名单支**精确串相等**（不 trim／不 lower／不做 URI 解析）；未命中固定串 `RESOURCE_NOT_FOUND`；件内 NIO/io 七尺**全 0 命中**（实测 `import java.nio`／`Paths.get`／`new File(`／`Files.`／`ClassPathResource`／`getResourceAsStream` 均 0） | 语料为 classpath 公共手册（实测 8 chunks、零 `tenant`/`userId` 字面）；**一旦混入用户数据即越权**（前置条件在册） | g1 ＋ 探针六类越界 URI（不存在文档号／`file:///etc/passwd`／`../../` 穿越／大小写／前导空格／空串）全 `McpError`、**`echoBack=false`**、零 classpath 泄漏 **PASS** |
| **T-09** | 停用／越权模板经 `prompts/get` 外泄 | prompts 处理器 | 两支白名单；停用／缺失跳过并 WARN | 无 | 承 D58；D60 仅登记不重测（`EquipmentPromptProvider` 构造需 repo＋validator，成本高于收益）→ **NOT RUN** |
| **T-10** | 身份明文／凭据明文入证据件或日志 | 取证面 | `one_auth_principal` 只存 SHA-256；探针仅报长度不报值；闸诊断走摘要（本代 c1/c2 断言 `!contains(原文)`） | 证据树若贴 `user_id` 全值仍属明文身份——本代实测：`Bearer ` 明文 0、`token_sha256` 值 0 | G-13（精确化口径，D254）**PASS**；见下节 |

---

## G-13 执行结果与口径修正（D254）

任务书原文「`docs\**\D60` 内零 64 位十六进制串」与 §10 自身要求的取证字段（`frame_sha256`）**互斥**——照字面跑必然把自己要求的证据判成违规。故尺限定为**凭据语境**：

| 子尺 | 实测 |
|---|---|
| `Bearer <token>` 明文 | **0** |
| `token_sha256` 赋 16＋位十六进制值 | **0** |
| 裸 64 位十六进制串 | **1**，位于 `docs/evidence/D60/r01/protocol/client-negotiation.json` 的 `frame_sha256`——协议帧摘要，非凭据，定性为**允许** |

该定性须由下代沿用前先复核：若 `frame_sha256` 将来改为直接哈希凭据串，即回退为违规。

## 本代新增防护的事实面（可复现取数）

- 握手耗时三轮实测 **4296／3933／3812 ms**（`d60-spawn-timing.txt`）→ 支撑 D253 的结构性冲突定性。
- `PermissionScope#matches`：同租户同部门 `true`；同租户异部门 **`false`**；异租户 `false`；null 部门 `false`；空租户 `false`；ADMIN 通配跨部门 `true` → 与设备路径「不因 dept 拒绝」构成 **C12／KP125 双路差异铁证**（同一身份 `d60e2eDeptB` 查 DEV-A1：scope 侧 `matches=false`、设备侧 `SUCCESS`）。
- server 侧 `handle(Map)`：`EMPTY` 与 `hit` 同为 `isError=false`，**区分只能取载荷键级**（`matched`/`resultCount`）→ 故 f5 用键级尺而非 isError 位。

---

## R2 补修订正（2026-12-13 追加）

| 号 | R01 记载 | R2 实测改判 |
|---|---|---|
| **T-01** | closed schema 与剥离两层，先手是 schema | 维持 D247 修正（终态 `SUCCESS`＋`ignoredIdentityKeys`）；**补记 D256**：拒绝类载荷的 `error` 字面恒为 `BACKEND_FAIL`，跨层取证禁以 error 名反推终态 |
| **T-02** | 唯一实质缺口 D239，R2 前残余为「stdio 直调无闸」 | **缺口面收窄两级**：① 桥路径缺身份／缺绑定配置从「跳过」改判为 fail-closed（原「无对比源禁自造拒绝」纪律仅保留于 `enabled=false` 运行模式）；② stdio 侧新增 `isSelfConsistent`＋入口闸，错主绑定进治理面即拒。执行体 `McpTrustBoundaryFailClosedTest` f1–f11，**PASS 13/13** |
| **T-03** | 缺省态设计内，风险为「误当生产态部署」 | 该风险现可机检：运行模式必落 `route=PASS mode=RUNTIME`，生产态缺身份必落 `route=DENIED reason=trust-boundary kind=missing-identity`。**两态在证据层已不可混淆**（f7 双臂互证） |
| **T-04** | bind 三键零值域校验（D244） | 现状未变，但语义升级：`enabled=true` 时 bind 空白不再「跳过」而是**拒绝**，故「声明启用生产授权却不给绑定主体」这一最危险组合已被拦。空白值本身仍不加严（长度/字符集），D244 维持 |
| **T-06** | 无残余 | 新增防线不改变注册面：MCP 仍恰 2 支，`invokers` 仍 6 处 put |
| **T-07** | 白名单靠单点用例 | 维持；另记：拒绝载荷与诊断行均经明文反向断言（f5b 断诊断零绑定原文、f5 断载荷零绑定原文） |
| **T-10** | 证据件若贴 `user_id` 全值仍属明文 | 维持 |

**并发信任边界（补修第 8 项）**：f8 以单实例 Router 并发 41 轮（放行方 21／侵入方 20），断言放行方结论稳定为 `SUCCESS`、侵入方稳定为 `DENIED`，并以 `ArgumentCaptor` 校验桥上出现过的 `deviceSerial` **全部等于放行方值**——即「两用户并发无身份串线」在参数面而非仅终态面成立。**PASS**。

**本轮 FAIL 汇总（不并入上文 PASS 计数）**：`McpClientTimeoutTest` 五臂在 `clean test` 下 3 次尝试全红（D255），`McpBridgeFailClosedTest#noLocalLoopbackSideEffect` 首轮红、次轮绿（同根因边缘命中）。二者与本代改动无因果，由 D59 零改动对照确立。