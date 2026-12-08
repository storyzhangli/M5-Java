# D54 Tool Calling 阶段验收报告

- 迭代：D54 人工审批之后的**阶段验收轮**（`Tool Calling 阶段验收`）
- 仓库：`E:\AI\project\AI-Learning-one\M4-Java\D54`，模块 `D54_ToolCalling_SA`
- Git 基线：`7b7f73b` / `master`（开工时 `git status` 0 行）
- 本轮性质：**把 D53 的单测级证明升为「真容器 + 真 HTTP + 真 MySQL/PG 回读」的证据层级**
- 权威命令（任务书 §5.3 原文口径）：

```powershell
# PowerShell 7；JAVA_HOME=D:\SoftwareInstall\JDK\JDK21；禁传 -Dmaven.repo.local（离线仓 D:\SoftwareInstall\Apache\repository）
mvn -f E:\AI\project\AI-Learning-one\M4-Java\D54\pom.xml -pl D54_ToolCalling_SA clean test --no-transfer-progress
mvn -f E:\AI\project\AI-Learning-one\M4-Java\D54\pom.xml -pl D54_ToolCalling_SA test -Dsurefire.runOrder=random --no-transfer-progress
```

---

## 第一部分 实际扫描发现

### 1.1 两处任务书「证据形态」被扫描推翻

| 任务书记载 | 实测 | 定性 |
|---|---|---|
| F-03：main「419 文件字节全同」（与 D53 比） | 按「`-creplace` 归一代际字样后比字节」定档：**完全同字节 24 / 仅代际字样差 380 / 另有差异 15**；15 件逐行定性 = import 16 行 + 注释 22 行 + **真代码 0 行** | 功能等价结论成立，但**证据形态写错**；另有 6 件 main 文件的注释整句被代际替换吃掉（守卫锚点损失） |
| §8.2：`one_auth_principal`「14 列、`expires_at=NULL`」 | `SHOW COLUMNS` 实测 **9 列**（`token_sha256` 为 PRIMARY，无 `id` 列），`expires_at` **Null=YES** | 两项均不可能成立，按实测作废 |

过程教训（已入记忆口径）：PowerShell 的 `-replace` **默认大小写不敏感**，会把 `D53` 一并换成 `d54` 造出假差异，必须用 `-creplace`。

### 1.2 基线与规模（全部现算）

| 项 | 值 | 来源 |
|---|---|---|
| 迁移测试件 | 75 件 / 880,980B / 全 LF / 零 BOM | `D54-s04-migrate.ps1` |
| D53 基线用例 | **621**（行首 + 词界 `(?m)^\s*@Test\b`） | `mvn-test-R03-baseline-final.log` |
| 基线复现 | R03 全量 **621 / 0F / 0E / 0S / 01:22** | 同上 |
| 随机类序复跑 | R04 同值 / 53.301s | `mvn-test-R04-randomorder.log` |
| 恒等式 | 512 + 109 = 621（原样成立） | 前代账目继承 |
| 本轮新增 | **73** 件（U1 13 / U2 15 / U3 10 / U4 12 / U5 13 / U6 10） | `D54-s32` 现算 |
| 盘上总用例 | **694** | `D54-s32-fix-closure-scan.ps1` |
| §5.1 配额下限 | 68（12+14+10+12+12+8）→ 实测 73，**超额** | 任务书 §5.1 |

`@Test` 三口径闭合（D110，防「口径不同判成漏测」）：行首 + 词界 **621**（= mvn 权威）｜词界 623（+2 个字符串字面量）｜任意子串 624（+3，再加 `@TestInstance`）。无未执行测试，纯口径差。

### 1.3 冷态红点的逐项归因（R01 = 621/F3/E36/S1，全部归到夹具与迁移，非被测系统）

| 红点族 | 根因 | 处置 |
|---|---|---|
| 8 件 11 处路径错 | 我的机械替换把模块名 `D53_TTLAFR` 一起改掉，而真实目录是 `D54_ToolCalling_SA` | 按目录实测还原 |
| 2 处哈希漂移 | 用「行集差集 + 反向归一重算」做成机器证明：把 T5 件中的 `zl.d54` 还原为 `zl.d52` 后，哈希恰等于测试写死的 D52 基准 `e1119b58…` | 漂移 100% 由 `$id` 代际 token 造成，非夹具损坏 |
| 1 Skipped | `D51NegativeGateTest` 跨类顺序耦合 | 复跑消失 |
| pom 字节锚（R02 唯一红） | **拒绝「改锚即过」**：先做依赖面逐条集合对账（两侧差集全 0），再逐行闭合字节差 | RG-15 两锚重定为 **8,852 / 6,244**，算式写进注释 |

### 1.4 表面对账（触用户裁定的下代门禁 G-1/G-2）

真库 `ai_db` 共 **54 张表**，其中代际 `dNN_` 族 **24 张**（D39 1 张 + D40–D44 各 5 张）、本线 `one_` 族 **6 张**。
本模块 `@TableName` 声明 **16 张**，与真库存在性逐条对账：

| PO | 声明表 | 真库 | 判定 |
|---|---|---|---|
| `AdminAuditPO.java:19` | `d54_admin_audit` | **不存在** | 虚表（审计臂） |
| `DocumentSyncPO.java:19` | `d54_document_sync` | **不存在** | 虚表 |
| `TableExtractPO.java:17` | `d54_table_extract` | **不存在** | 虚表 |
| `TableRowPO.java:16` | `d54_table_row` | **不存在** | 虚表 |
| 其余 12 个 PO（`one_ticket_draft`、`one_ticket_approval_audit`、`one_auth_principal`、`one_document_chunk_index`、`one_document_vector_index`、`one_spare_stock`、`document_chunk_index`、`document_vector_index`、`knowledge_document`、`knowledge_document_page`、`chat_session`、`chat_message`、`prompt_template` 中除 d54 四张者） | — | **全部存在** | 12/12 PASS |

命名族演变的实测证据：`d43_*`/`d44_*` 五张一套真实存在，而 `d45_`~`d54_` 族**一张都没有**（从 D45 起改走 `one_*` 前缀），
但 4 个 PO 注解仍沿用 `d54_*` → **D100 的虚表引用面由此形成**，也解释 D53「审计臂写失败静默丢失」的机制根因。

### 1.5 端点与守卫面（双口径 + 自纠三版尺子）

| 口径 | 值 | 锁 |
|---|---|---|
| 方法级端点（对外可调用面） | **59** | `CAT-02` |
| 含类级前缀的注解总数 | **80**（59 + 21） | `CAT-03` |
| 控制器文件 | **21**（窄）/ 22（宽，差集唯一 = `ControllerAccessLogAspect.java` 7,086B AOP 切面） | `CAT-01/04` |
| 类级前缀 | 21 行 / 去重 **17** 个 | `CAT-07` |
| **受管理守卫端点** | **24 / 59**（端点体直调 4 + 经私有守卫方法 20；含路径变量 9） | 本代新增锁 |
| `requireAdmin` 字面量 | 子串 **16 次** / 词界 **14 次** / 10 文件（差 2 = `requireAdminActor` 声明与调用） | D105 |

**守卫口径的三版自纠**（本代最重要的方法教训，全文见 `verify/catalog-reconcile.md` §2）：v1 报 7（固定 6 行窗口 → 窗口越界假阳 + 不认私有守卫方法假阴）；v2 报 15（花括号配平但**未剥字符串字面量** → `@PostMapping("/{draftId}/approve")` 里的 `{` `}` 使配平在注解行即归零，凡带路径变量的端点方法体从未被检视，审批两端点反被改判为「否」）；v3 定版 **24**。

### 1.6 本轮新发现的两项系统级事实（只在端到端层暴露）

**发现一：`logback-spring.xml` 的 `LOG_HOME` 默认值跨线泄漏（骨架继承缺陷，非 D54 引入）**

原默认值硬编码指向**同级仓** `E:/AI/project/AI-Learning-one/M3-Java/logs`，且 L5 注释自相矛盾写成 M2-Java。
实测 `M3-Java/logs` 下存在 D25..D54 各代目录，本轮往里写入 **432,745B**。无任何测试锁该值。
已按用户每轮明令的日志目录把默认改指 `M4-Java/logs`（保留 `APP_LOG_HOME` 覆盖口），并加机器锁 `CFG-10`
（`D54ConfigConsistencyTest#logHomeStaysInThisLine`）。

**发现二：默认态反证推翻任务书 §0.4/D102 的前提**

七项开关环境变量实测「本就未设」起容器：`/api/v1/ai/health`、`/api/v1/documents` 均 200 且带出真实数据（无拦截成立），
但 24 个受管理守卫端点里 **22 个在默认态一律放行**（`PgVectorController.java:41-46` 的 `getIfAvailable()==null → 跳过`），
**唯审批两端点仍回 4030**（`TicketApprovalController.java:107-114` 的刻意 fail-closed 分支，L110 注释自证）。
库侧独立佐证：`one_ticket_approval_audit` 新增 `id=202,203` 两行 `CONTEXT_MISSING / ANONYMOUS / NONE`。

---

## 第二部分 修改内容与结构

### 2.1 main 侧改动（**4 件**，均为 L2 需求驱动）

| 文件 | 改动 | 字节 | 触发理由 |
|---|---|---|---|
| `src\main\resources\application.yml` | L279 / L309 注释统一到 `PG_VECTOR_PASSWORD`（**L311 实际占位符一字未动**） | 24,780 → **24,776**（−4B），409 行不变 | A-34；命中面实测 **4 处**而非任务书 D101 记的 3 处 |
| `src\main\resources\application-local.yml.example` | L34 键名统一 | — | 同上 |
| `src\main\java\com\zl\d54\document\vectorstore\PgVectorStoreProperties.java` | L11 类注释键名统一 | — | 同上 |
| `src\main\resources\logback-spring.xml` | L14 `LOG_HOME` 默认 `M3-Java/logs` → `M4-Java/logs`；L5 注释 M2→M4；L10-13 注释扩写整改留痕 | 47 行 | 发现一（跨线泄漏整改） |

改动前置校验：先扫测试树内是否存在 yml 字节/行数硬编码（`24780`、`Files.size(*yml)`）→ **命中 0**，故注释改动不会破锚。

### 2.2 测试侧新增（`src\test\java\com\zl\d54\e2e\`，7 件）

| 件 | `@Test` | 覆盖 |
|---|---|---|
| `D54E2eSupport.java` | 0 | 共用支撑：`ensurePrincipals/ownDraft/cleanupOwnDrafts/d54Evidence/appendJsonl/sha256Hex/dbTruth/draftStatus/auditRows/TOK_*` |
| `D54EndToEndDemoChainTest.java`（U1） | 13 | 演示链全环 |
| `D54EndToEndNegativeTest.java`（U2） | 15 | 鉴权五态、越权、伪造 body（含新增 NEG-15） |
| `D54EndToEndIdempotencyTest.java`（U3） | 10 | 幂等键、行数恒定、哈希长度 64 |
| `D54EndToEndApprovalTest.java`（U4） | 12 | 批准/驳回/重复/无权/过期/审计（19,463B / 368 行 / LF / 无 BOM / 无 NUL） |
| `D54CatalogGuardTest.java`（U5） | 13 | 双口径对账、禁词两把尺、交付件名逐字锁定 |
| `D54ConfigConsistencyTest.java`（U6） | 10 | 占位符一致性、`CFG-10` LOG_HOME 锁 |

四个上下文类共用**逐字相同**的 `@SpringBootTest` properties 块以命中 Spring 上下文缓存，`@TestInstance(PER_CLASS)` 支撑 `@AfterAll`。

### 2.3 证据件

`docs\evidence\D54\` 下 `r01\` 21 件、`r01\demo\` 3 件、`r01\verify\` 9 件、`probe\` 9 件、`cost\` 1 件（§9.2 下限 12/3/3/6/1 全数达标，`iteration_records\` 见状态件）。

---

## 第三部分 验证结果

### 3.1 逐场景四码判定（每行带开关组合，H56）

| 场景 | 开关组合 | 证据层级 | 判定 | 指针 |
|---|---|---|---|---|
| **E1 演示链** | `ACCESS_ENABLED=true` + `AI_MODE=mock` + `KB_SOURCE=corpus` + `T3/T4/T5=true` + `TICKET_DRAFT_ENABLED=true` | 真容器 8080 + 真 HTTP + 真库回读；U1 13 件 | **PASS（部分）**——链上 HTTP 可达环全绿；**末环真模型与工具直调 `NOT RUN`** | `r01\e1-demo-chain.md` + `.jsonl`(35 行) + `demo-run-transcript.jsonl` |
| **E2 权限** | 同上 | 24 次真 HTTP + 审计库侧回读；U2 15 件 | **PASS** | `r01\e2-permission.md`、`e2-permission.jsonl` |
| **E2 默认态反证** | 七开关**全部未设** | 真容器（9.493s）+ 7 条零写入探测 | **PASS**（并推翻 D102 前提） | `r01\matrix-selftest.md`、`probe\demo-matrix.md` |
| **E3 EMPTY vs BACKEND_FAIL** | `AI_MODE=mock` + 工具开关半开 | 单测层真绿；HTTP 面无工具直调入口 | 单测 **PASS** / 端到端 **NOT RUN（机制性不可达）** | `r01\e3-empty-vs-fail.md` |
| **E4 工具失败** | 同上 | 全仓无 `fault.inject` / `injectFault` / `FAULT_INJECT` 键；无工具直调端点 | 单测 **PASS** / 端到端 **NOT RUN** | `r01\e4-tool-fail.md`、`e4-tool-fail.jsonl` |
| **E5 幂等** | `TICKET_DRAFT_ENABLED=true` + TTL 86400 | 真库 `uk_draft_key` 回读、行数恒定、同键复跑 23000 | **PASS**；`idempotentHit` **服务层 PASS（`TicketDraftRecord.java:35` 字段位存在且被 `TicketDraftTool.java:172` 赋值，锁于 `D51TicketDraftIdempotencyTest:56`）/ HTTP 面 NOT RUN**（该字段在工具出参 map，不在 HTTP DTO）；`created_at` 未覆盖 **NOT RUN**（未单列断言） | `r01\e5-idempotency.md`、`e5-idempotency.jsonl` |
| **E6 拒绝与守卫** | `audit-required=true` | 审计行 ALLOWED/DENIED 分布、终态不被改写 | **PASS** | `r01\e6-reject-and-guard.md`、`e4-approval-chain.jsonl` |
| **演示录屏** | — | Agent 无录屏能力；替身为机器转录 | **NOT RUN（Agent 无录屏能力）**，禁以截图冒充（H61） | `r01\demo\demo-script.md`（台本）+ `demo-run-transcript.jsonl` |
| **真模型调用** | 需 A-35 | 未授权 | **NOT RUN**（本代零 API 费用，见 `cost\r01-cost-ledger.jsonl`） | — |

### 3.2 测试执行留痕

| 轮 | 命令 | 结果 |
|---|---|---|
| R01 | 迁移后首跑（冷态） | 621 / F3 / E36 / S1 → 逐项归因 §1.3 |
| R02 | 重定锚后 | 621 / F1 / E0 / S0（仅剩 pom 锚） |
| R03 | 基线终局（**权威**） | **621 / 0F / 0E / 0S / 01:22** |
| R04 | `-Dsurefire.runOrder=random` | 621 / 0F / 0E / 0S / 53.301s |
| R05 | 新增 U1–U4 首跑 | U1 3F / U2 5F / U3 1F / U4 12 全绿 |
| R05b | 修夹具错后 | 60 件中 5F（U2/U3/U4 全绿） |
| R05c | U5/U6 首跑 | U5 7F / U6 1F（U1–U4 全绿） |
| R05d | 8 处口径自纠后（U5 单跑） | U5 **13/13 绿**，`mvn-test-R05e-u5.log` BUILD SUCCESS |
| **R06** | 全量首跑 | 694 / 0F / **E1** / 0S → 唯一红点为**本代守卫件把 7 个二进制 PDF 当文本读**（`MalformedInputException`），非系统缺陷 |
| **R07 终局** | `clean test` | **694 / 0F / 0E / 0S / BUILD SUCCESS / 119.2s** |
| **R08** | `-Dsurefire.runOrder=random` | **694 / 0F / 0E / 0S / 75.539s**（同值） |

**三轮红点全部归因到我写错的判据，而非被测系统**（清单见 §3.3）。按项目规则这属 `FAIL` 已定位为测试侧缺陷，
不计入系统缺陷；但**必须以改后复跑为闭合条件**，不接受「应该过了」。

### 3.3 我自己写错的八处判据（逐条改完，改后复跑见 §3.4）

1. `TestRestTemplate` 包名应为 `org.springframework.boot.test.web.client`（非 `web.client` 之外的猜测位）。
2. 发 String body 默认 `text/plain` → 服务端 415 → 被兜底 advice 折成 `5000`；须显式 `application/json;charset=UTF-8`。
3. 工具件实为 `<名>.schema.json`，是 JSON Schema 封闭形态，**顶层无 `name` 字段**；名称可信载体是 `$id` 末段（5 件 title 为 `<名> inputSchema`，`create_ticket_draft` 是裸名）。
4. `audit_id` 实长 **35**（`AA-` + 32 hex），非 40——Q17 实测 `min_len=35 / max_len=35 / kinds=1`。
5. `dbTruth` 串形如 `ai_db@9.7.0-commercial/jdbc:mysql://…`，断言需按整串构造。
6. `CLASS_MAP` 少 `Pattern.MULTILINE` 导致命中恒 0（空洞假 0）。
7. `ToolOutcome` 末位常量 `DISABLED` 无尾逗号 → 文本正则恒得 6；改反射得 **7**。
8. `4030` 不在 `ResultCode` 而在 `AccessProperties.denyCode`（`CAT-10` 据此定档）；`CAT-13` 的子串扫 `template` 会把 `PromptTemplateController` 误判为占位残留 → 改词界尺。

另有一次自伤：PowerShell here-string 替换在 `D54EndToEndApprovalTest.java` 留下重复方法定义 + **1 个 NUL 字节**
（一个 NUL 就让 Read/Edit 把 `.java` 判为二进制而拒改），已用心脚本按字节清净并删重复块。

### 3.4 全量终局（已闭合）

| 命令（PowerShell 7） | 结果 | 日志 |
|---|---|---|
| `mvn -f D54\pom.xml -pl D54_ToolCalling_SA clean test --no-transfer-progress` | **694 / 0 Failures / 0 Errors / 0 Skipped / BUILD SUCCESS / 119.2s** | `r01\mvn-test-R01-final.log`（227,132B，源 `logs\D54\mvn-test-R07-final.log`） |
| `mvn … test -Dsurefire.runOrder=random` | **694 / 0F / 0E / 0S / 75.539s** | `logs\D54\mvn-test-R08-randomorder.log` |
| 基线复现件（621） | 621 / 0F / 0E / 0S / 01:22 | `r01\mvn-test-R01-baseline.log`（77,708B，源 `mvn-test-R03-baseline-final.log`） |

**闭合等式**：621（R03 基线）+ **73**（本代新增，脚本现算）= **694** = mvn 终局汇总 = 测试树 `(?m)^\s*@Test\b` 现算值。四者互核一致，无未解释差值。

终局前曾有 1 处红（R06：`Tests run: 694, Failures: 0, Errors: 1`）——
`D54CatalogGuardTest.crossLineForbiddenTokensAreAbsent` 抛 `java.io.UncheckedIOException: MalformedInputException: Input length = 4`，
根因是**我的守卫把夹具目录里的 7 个二进制 PDF 当文本读**（`filesWithSuffix(fixtures, "")` 空后缀捞全部件），
非被测系统缺陷。修后单跑 U5 13/13 绿（`mvn-test-R05e-u5.log`），再跑全量即 §3.4 首行。
修法是「跳过不可 UTF-8 解码件」**并三重断言留痕**（被跳过者必须全为 `.pdf`、恰 7 件、文本面 ≥15），
防止哪天混进一个 GBK 编码的 `.sql` 被静默漏扫而使禁词守卫失效。

测试后库态复核（6 条只读回读）：`one_ticket_draft` 恒 **3 行**（终态 APPROVED / REJECTED / APPROVED）、
`one_ticket_approval_audit` **10 → 18 行**（`MIN(id)=78` 未变，**只追加**成立）、
`one_auth_principal` 恒 **4 行**、`d43_admin_audit` 恒 **121 行**（末次 `2026-11-26 17:54:04`，**跨线零写入复证**）。


### 3.5 真库与 PG 取证

| 项 | 结果 |
|---|---|
| MySQL 真连 | `ai_db` / **9.7.0-commercial**（探针与测试双向连接，非仅 DDL 推断） |
| PG 真连 | **PostgreSQL 18.7**，扩展 `vector 0.8.7`，`public.d54_vector_store` 存在且 **0 行** |
| PG 判定变化 | D53 记 BLOCKED 的前提（口令未设）已变：`PG_VECTOR_PASSWORD` 用户级已设（长度 13）→ **本代改判可达**（环境变更，非代码变更） |
| 夹具幂等 | `seed-fixtures.sql` 原样复跑被 PRIMARY 以 **sqlState 23000** 拒绝 |
| `git check-ignore` 实测 | `.gitignore:40 /docs/temp_docs/` 命中 `fixture-tokens.json` 与 `seed-fixtures.sql`；`:41 /logs/*` 命中日志目录 → 明文凭据不入版本库 **PASS** |
| 跨线表零写入 | `d43_admin_audit` 121 行全部落在 2026-11-26（`id 342~462`），本轮日期 12-08 → 本轮零新增 |
| 现场 | 三个容器均已停止，8080 监听数 = **0** |

---

## 第四部分 已知边界、缺陷与遗留

### 4.1 系统缺陷（本轮取证暴露，本代不改行为）

| 编号 | 现象 | 根因位置 | 影响 | 建议 |
|---|---|---|---|---|
| DEF-Z1 | `405 / 404 / 415` 三类框架异常一律被兜底 advice 折成 `5000 系统繁忙` | `GlobalExceptionHandler` 兜底分支；实测栈为 `HttpRequestMethodNotSupportedException` / `NoResourceFoundException` / `HttpMediaTypeNotSupportedException` | 对外丧失可辨识性，客户端无法区分「路径不存在」与「服务端故障」 | 下代按异常族分码（属新增错误码 → L1 需授权） |
| DEF-Z2 | `4031 APPROVAL_UNAUTHORIZED` 在 HTTP 面**不可达** | 控制器 `requireAdminActor` 先抛 `AccessDeniedException` → advice 折成 4030；4031 只在服务层 `decide()` 可达 | 越权与凭据无效对外同码（防枚举的代价，但错误码语义冗余） | 文档已明确，代码保持 |
| DEF-Z3 | `ChatController.java:159` 健康检查硬编码 `"application":"D17_DHSA_MTDCA"` | 骨架继承的代际残留，**无测试锁** | 对外报错误代际名 | 建议下代改值并加锁（改名属 L1） |
| DEF-Z4 | 默认态 24 个管理面端点中 22 个放行 | `PgVectorController.java:41-46` 等 `getIfAvailable()==null → 跳过`（**注释自证为设计意图**） | 「默认安全」不成立 | 部署前置：`ACCESS_ENABLED=true`；文档与报告双告警 |
| DEF-Z5 | 4 个 PO 指向不存在的 `d54_*` 表 | `AdminAuditPO.java:19` 等（命名族 D45 起已迁 `one_*`） | 审计/同步/抽取臂写入必然失败（D53 结论的机制根因） | 见 Q2 |

### 4.2 我自身造成并已复原的破坏（不隐瞒）

`s10` 给函数传**单元素配对数组**被 PowerShell 展平成 3 个字符串，导致按字符全局替换，污染 `FIXTURE-SHA256.txt`。
未猜测恢复，按盘上实算重建（`D54-s12`）：10 行全部现算 + 回读自证 + 与 D53 逐行对照 →
**9/10 与 D53 逐字相同（夹具本体从未损坏）**，仅 `fixture-truth.json` 为本代真漂移（`9a00bc72…` → `ff5c8022…`）。

### 4.3 表述收紧（本代自我纠错清单）

| 曾写下的表述 | 问题 | 处置 |
|---|---|---|
| `e5-idempotency.md`：「三次调用后 `created_at` 未被任何一次请求覆盖」 | IDM 用例只锁行数与终态，该字段无断言支撑 | 已改述为「行数与终态已锁；`created_at` 未单列断言」 |
| 目录件：受守卫端点 7 个 | 三版尺子证伪 | 定版 **24**，旧值在 §5 对账表标「不相等——本代自纠」 |
| 扫描留痕：`expires_at` NOTNULL | `SHOW COLUMNS` 实测 `Null=YES` | 以实测为准，已入 `db-snapshots.md` §2 |
| `PG_VECTOR_PASSWORD` 命中 74 | 无原始命令留痕，两种口径均不可复现（现算 21 源码面 / 36 含 target） | 旧数作废 |
| 默认态第一轮 JSONL 被第二轮覆盖 | 覆盖式写入致第一轮结构化留痕丢失（其数据仍在 `boot-r02-default.out.txt`） | 已在 `matrix-selftest.md` §1 标注，判定以第二轮为准 |

### 4.4 待用户拍板（Agent 不代决）

| # | 事项 | 选项与建议 |
|---|---|---|
| Q1 | DEF 续号形态（D53 已用到 DEF-Z） | 建议 A：`DEF-AA…` |
| **Q2** | 4 张 `d54_*` 虚表处置 | 建议 B：**优先修迁移规则**（否则 D55 又漂一位）；三选项与实测对账见 §1.4 |
| Q3 | 端到端模型策略 | 建议 A：E1/E6 真模型 + 其余桩——直接决定 E1/E4/E5 能否从 `NOT RUN` 转 `PASS`，以及是否解禁「仅测试 profile 的工具直调端点」（解禁即新增端点，冲突 §6 相关性预裁与 H59） |
| Q4 | PG 口令与 corpus/RAG 取舍 | 前提已变（PG 可达、表存在 0 行），收敛为纯策略选择，见 `probe\pg-password-key-audit.md` §4 |
| Q5 | 端到端是否纳入默认 `mvn test` | 建议 B：独立 profile；本代实现是**纳入默认**，故无 PG/MySQL 的机器上全量会红 |
| Q6 | `d43` 写入方处置 | 建议 A：属 D53 结论纠错，本代仅更正表述（归因已完成，见 `probe\d43-audit-growth.md` §2） |
| Q7 | 悬空引用建件范围 | 建议 B：只建三件——已建 |
| **Q8** | **DoD-5「E2 三态响应体两两不同」与防枚举设计冲突**：无 token 与无权对外同码同文案，且响应含逐请求变化的 `traceId` 使该判据可被**空洞满足** | 建议 A：判据改「内部原因码三态互异 + 对外刻意同码」；现按字面记 **FAIL**，意图达成部分另计 |
| **Q9** | H64 字面量尺形态：任意子串尺会把工具标识符 `query_maintenance_ticket` 与守卫件自身的禁令声明一并判红 | 本代按「**裸表名 + 绑定形态**」双尺执行（代码位裸名命中 0），请追认 |
| 授权 | A-35 真模型调用、A-37 `.gitattributes` 追加（现况 2,094B / 24 行） | **未获显式授权、未执行**；A-32/A-34/A-36 已执行并留痕 |
| 未表态 | D53 R02 交付验收；「main 侧改动（D95/D96）是否满足 DoD-11 零越界」 | 待用户表态 |
| D53 遗留未回 | `ACCESS_ENABLED=true` 部署前置、401/403 是否折叠 4030、`one_ticket_draft` 列注释 ALTER 是否越权、草稿表写面是否收窄、D84 口径 | 其中「部署前置」本轮已由 DEF-Z4 给出实测支撑 |

### 4.5 编号对账

本代偏差自 **D112** 起登记（候选 16 项：F-03 证据形态失真、15 件迁移副损含 6 处锚删句、夹具清单未随内容重算（D97 同型）、A-34 命中面 4 处、§8.2 主体表冲突、pom 字节漂移已闭合、模块名污染（自纠已修）、未注册路由折 5000、405 同样折 5000、4031 HTTP 面不可达、`health` 仍报 `D17_DHSA_MTDCA`、`documents/{absent}` 用 4001 而非 404 族、logback 默认 LOG_HOME 跨线（已修 + 锁）、默认态审批仍拒 4030（推翻 §0.4/D102）、PG 由 BLOCKED 改判可达、TestRestTemplate 默认 text/plain 致 415→5000）；
自纠自 **S-73** 起（S-70 空号、S-71/72 归编制轮）。守卫口径三版沿革（7→15→24）另计 S 项。

### 4.6 未验证项（明确标注，不折算为通过）

- E1 末环真模型、E4 工具故障注入、E5 `idempotentHit` 字段位：**NOT RUN**（机制性不可达，根因见 §3.1）
- 演示录屏：**NOT RUN**（Agent 无录屏能力）
- `@SpringBootTest` 全量在**无 MySQL/PG 的机器**上的表现：未测（本代端到端纳入默认 `mvn test`，见 Q5）
- D53 主源码差异「真代码 0 行」的结论依赖 §1.1 的逐行定性，未做 AST 级复算

---

## 结论

**功能面判定：main 侧本代零新增能力是与 D53 等价的应然结果**（任务书 §0.1：验收轮），
本轮实际交付的是**证据层级的跃迁**：621 基线复现 + 73 件新增端到端/守卫测试 + 真容器真 HTTP 真库回读 + 两处对任务书前提的实测推翻。

**三项硬风险必须在部署前处理**：默认态管理面 fail-open（DEF-Z4）、审计臂指向虚表（DEF-Z4/Q2）、框架异常折成 5000（DEF-Z1）。

**DoD 逐款判定与四码分行统计见 `iteration_records\D54_state_R01.md`**（§10 十二节口径），
本报告的终局测试数字以该状态件与 `r01\mvn-test-R01-final.log` 为准。
