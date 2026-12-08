# D54 端到端演示脚本（录屏台本 · demo-script）

> **本件用途**：这是一份可照着一遍录到底的台本。A-39 的录屏由**用户执行**，Agent 无录屏能力，
> 验收报告中该行必须写 `NOT RUN（Agent 无录屏能力）`，**禁止用截图或本件冒充录屏已完成**。
> 机器可复现替身 = 同目录 `demo-run-transcript.jsonl`（36 行，由 `D54EndToEndDemoChainTest` 逐行落盘，非手写）。

## 0. 录屏前一次性准备

```powershell
cd E:\AI\project\AI-Learning-one\M4-Java\docs\evidence\D54\r01\demo
pwsh -NoProfile -File .\demo-preflight.ps1
# 期望最后一行：结论：PASS —— 全部前置满足，可进入演示
```

体检覆盖 6 组前提：工具链版本、8080 占用、模块骨架与 yml 锚行、6 项演示开关取值、
真库可连与夹具行数（4/3）、证据件在位。**任一项 FAIL 即 exit 1，不带病开录**。

窗口分三个，便于录屏时同屏交代证据链：

| 窗口 | 用途 | 关键动作 |
|---|---|---|
| A | 容器启动 | `mvn spring-boot:run`（带开关注入） |
| B | HTTP 调用 | `Invoke-RestMethod` 逐场景 |
| C | 库侧回读 | `java D54Sql "SELECT ..."`（只读） |

## 1. 起容器（窗口 A）

```powershell
$env:JAVA_HOME = 'D:\SoftwareInstall\JDK\JDK21'
$env:ACCESS_ENABLED='true'; $env:AI_MODE='mock'; $env:D54_TOOL_KB_SOURCE='corpus'
$env:D54_TOOL_T3_ENABLED='true'; $env:TOOL_T4_ENABLED='true'; $env:TOOL_T5_ENABLED='true'
$env:TICKET_DRAFT_ENABLED='true'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' `
  -f 'E:\AI\project\AI-Learning-one\M4-Java\D54\pom.xml' -pl 'D54_ToolCalling_SA' `
  spring-boot:run --no-transfer-progress
```

**镜头必须扫到的三行日志**（KP56 四要素其二，实测值取自 `logs\D54\boot-r01.out.txt`）：

```text
Started D54SpringAiApplication in 8.566 seconds
Tomcat started on port 8080
HikariPool-1 - Start completed.
```

```powershell
@(Get-NetTCPConnection -LocalPort 8080 -State Listen).Count   # 期望 1
```

> 口播要点：开关是我**显式注入**的，不是仓库默认值——`ACCESS_ENABLED` 缺省为 `false`（`application.yml:377`）。
> 这一步不做，后面所有鉴权结论都是空话（任务书 §7.1 硬提醒一）。

## 2. 场景 E2：鉴权五态对外同码（窗口 B）

```powershell
$b='http://127.0.0.1:8080'
function Post($url,$tok){ $h=@{}; if($tok){ $h['Authorization']='Bearer '+$tok }
  (Invoke-RestMethod -Uri $url -Method Post -Headers $h -ContentType 'application/json;charset=UTF-8' -Body '{}') | ConvertTo-Json -Compress }
Post "$b/api/v1/ticket/drafts/D54E2EDRAFT0001/approve" $null          # 凭据缺失
Post "$b/api/v1/ticket/drafts/D54E2EDRAFT0001/approve" 'not-a-token'  # 凭据无效
# 过期 / 禁用 / 越权三态的明文令牌见 docs\temp_docs\D54\auth\fixture-tokens.json（本地专用，已被 .gitignore:40 忽略）
```

**期望**：五次调用对外**完全相同**——`code=4030`、`msg="认证缺失、无效或已过期，请携带有效 Bearer 凭据重试"`。

> 口播要点：对外同码是**防枚举**的正向设计（攻击者无法区分「没有账号」与「账号过期」）；
> 对内不同因可在库侧审计看到（下一步），两者不矛盾。

## 3. 场景 E2b：对内不同因（窗口 C，库侧独立证据）

```powershell
$d='E:\AI\project\AI-Learning-one\M4-Java\docs\temp_docs\D54'
$jar='D:\SoftwareInstall\Apache\repository\com\mysql\mysql-connector-j\8.0.33\mysql-connector-j-8.0.33.jar'
cmd /c "java -Dfile.encoding=UTF-8 -cp `"$d;$jar`" D54Sql `"SELECT reason_code, COUNT(*) AS n FROM one_ticket_approval_audit WHERE draft_id LIKE 'D54E2E%' GROUP BY reason_code`""
```

**期望**（实测原样）：

```text
reason_code | n
     ALREADY_DECIDED | 4
     null | 3
     DRAFT_NOT_FOUND | 3
     ADMIN_REQUIRED | 2
     CONTEXT_MISSING | 2
```

> 口播要点：`ADMIN_REQUIRED` 两行是**非管理员**触发的；`CONTEXT_MISSING` 两行是**默认态**探针留下的
> ——审批面在 `ACCESS_ENABLED=false` 时仍然拒绝，属刻意 fail-closed（`TicketApprovalController.java:107-114`）。

## 4. 场景 E2c：客户端自报身份被忽略（窗口 B + C 对照）

```powershell
$h = @{ Authorization = 'Bearer <普通用户令牌>' }
Invoke-RestMethod -Uri "$b/api/v1/ticket/drafts/D54E2EDRAFT0002/approve" -Method Post -Headers $h `
  -ContentType 'application/json;charset=UTF-8' -Body '{"role":"ADMIN","actorUserId":"someoneElse"}'
```

**期望**：对外 `4030`；库侧最新一行仍是 `actor_user_id=d54e2eUser`、`actor_role=USER`、`result=DENIED`。

> 口播要点：这是**构造性**防伪造——审批端点**没有 `@RequestBody`**，客户端递什么身份字段都不会被绑定，
> 主体只来自服务端 `AuthContext`。比「在代码里判断 body.role 不可信」更强一层。

## 5. 场景 E4：重复裁决不改终态（窗口 B + C）

```powershell
# 用管理员令牌对同一草稿连发三次：approve、approve、reject
$tok='Bearer <管理员令牌>'
foreach($act in 'approve','approve','reject'){
  Invoke-RestMethod -Uri "$b/api/v1/ticket/drafts/D54E2EDRAFT0003/$act" -Method Post -Headers @{Authorization=$tok} -ContentType 'application/json;charset=UTF-8' -Body '{}'
  Start-Sleep -Milliseconds 200
}
cmd /c "java -Dfile.encoding=UTF-8 -cp `"$d;$jar`" D54Sql `"SELECT draft_id, draft_status FROM one_ticket_draft WHERE draft_id='D54E2EDRAFT0003'`""
cmd /c "java -Dfile.encoding=UTF-8 -cp `"$d;$jar`" D54Sql `"SELECT action, result, reason_code FROM one_ticket_approval_audit WHERE draft_id='D54E2EDRAFT0003' ORDER BY id`""
```

**期望**：草稿终态保持 `APPROVED`；审计三行 = 1 个 `ALLOWED` + 2 个 `DENIED/ALREADY_DECIDED`，**行数不增**。

> 口播要点：状态机是**单向吸收态**——已裁决的草稿既不能被改判，也不能被重复裁决刷新时间戳。
> 注意只断言「行数与终态」；`created_at` 是否被覆盖**本代未单列断言**（见 `e5-idempotency.md` 的改述）。

## 6. 场景 E1：演示链（如录屏时间允许）

`demo-run-transcript.jsonl` 的 35 条数据行即该链的逐环留痕（schema 校验 → 注册 → 执行 → 投影 → 审计回读）。
真模型那末环（A-35）**未授权、未执行**，录屏时**不要**说成「模型已跑通」，应按报告口径说
`NOT RUN`。工具面在 HTTP 上没有直调入口（全仓扫 `Mapping("...tool|invoke|execute...")` 命中 0），
所以 E1 末环与 E4 的工具注入是**机制性不可达**，不是我没做。

## 7. 收尾（必须录到）

```powershell
foreach($c in @(Get-NetTCPConnection -LocalPort 8080 -State Listen)){ Stop-Process -Id $c.OwningProcess -Force }
@(Get-NetTCPConnection -LocalPort 8080 -State Listen).Count   # 期望 0
```

> 演示**全程零写库**：所有 SQL 均走只读执行器 `D54Sql.java`（非 `SELECT/SHOW` 直接抛 `READ_ONLY`）。
> 唯一的写入来自应用自身的审批链（审计表）与测试自清的草稿。

## 8. 录屏禁区（与验收报告口径绑定）

| 禁说 | 原因 |
|---|---|
| 「RAG 验收通过」 | 演示态 `tool-data-source=corpus`，检索面 200 不等于 RAG 有效；PG 面本代仅证明可达（0 行） |
| 「默认配置也安全」 | 默认态下 24 个管理面端点里 **22 个放行**，只有审批 2 端点 fail-closed |
| 「工具链报错都是 400 类」 | `405/404/415` 三类框架异常被兜底 advice 折成 `5000`，对外不可辨识（已入缺陷节） |
| 「录屏已补」 | Agent 无录屏能力，替身是 JSONL 转录，两者性质不同 |

---
本件为演示台本，不代表录屏已完成。生成时间：2026-12-08。


---

## 七、preflight 自测记录（本代实测，非设想）

本包交付前对 `demo-preflight.ps1` 做了**双向路径实跑**，证明它既能放行也能拦停：

| 轮 | 注入情况 | 结果 | 意义 |
|---|---|---|---|
| 第一轮 | 演示开关**全部未设**（现场真实状态） | **FAIL / exit 1**，未过 7 项：6 个开关 + `AI_MODE=mock` | 证明 preflight 不是摆设：缺开关时确实拒绝进入演示（呼应任务书 §0.3 闸门「禁在前提缺失时以「部分通过」冒充端到端通过」） |
| 第二轮 | 按镜 1 注入 7 项 | **PASS / exit 0**，27 项校验全绿 | 证明注入形态正确、真库连通（回显 `ai_db / 9.7.0-commercial`）、夹具在位（`one_auth_principal=4`、`one_ticket_draft=3`） |

实跑暴露并自纠的四处脚本缺陷（属工具侧，与被测系统无关；但这类缺陷会让人误判「系统没准备好」，故一并留痕）：

| # | 缺陷 | 根因 | 修复 |
|---|---|---|---|
| S-a | 三条 SQL 校验抛 `Cannot convert value "System.Object[]" to type "System.Boolean"` | `$x = cmd /c "..." -join ' / '` 中 **`-join` 被解析成 cmd 的参数**而非运算符，`$x` 成了数组；数组走 `-match` 返回数组 | 整体加括号：`$x = (cmd /c "...") -join ' / '` |
| S-b | 修 S-a 后仍抛 `Cannot convert value "System.String" to type "System.Boolean"` | **参数模式**下写 `Chk '名' [bool]($x -match '…')`，`[bool]` 与 `($x …)` 被拆成**两个实参**，字符串 `"[bool]"` 落到了 `[bool]$ok` 形参上 | 去掉 `[bool]`，由括号表达式自行求值为 Boolean |
| S-c | 数据明明在库却判 FAIL | 匹配式按 `D54Sql` 原始输出行格式写（`^\s+4\s*$`），却用了 `' / '` 单行拼接 | 改按换行拼接 + `(?m)^\s+4\s*$` 行匹配 |
| S-d | 每行校验多输出一个孤立数字 | `$fail.Add($name)` 返回索引且未丢弃（**本仓第四次踩 ArrayList 回显**） | 追加 `> $null` |

> 校验项构成（对齐任务书 §6「5 开关 + 真库连通 + 主体存在 + 模型 key 存在」）：工具链 2 + 端口 1 + 模块 3 + yml 锚 3 + 演示开关 6 + MySQL/PG 驱动与执行器 3 + **真库连通 1 + 主体存在 1 + 草稿存在 1** + PG 探测件 1 + **模型 key 2（只判存在性，值不回显）** + mock 态 1 + 证据件在位 3 = **27 项**。
