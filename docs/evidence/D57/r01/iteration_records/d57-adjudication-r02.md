# D57 裁决执行件 R02（d57-adjudication-r02.md）

> 触发：用户 2026-12-10 对六项待裁逐条拍板。本件=执行留痕+复验记录（D45/D48 r02-adjudication 同族体例）。
> 拍板原文：A-59 批 ／ A-60 批 ／ A-61 **本代修** ／ A-63 不回补·永久关闭（登记式补偿）／ A-64 不建 ／ A-65 批。

## A-59 `.gitattributes` D57 五条点名 — DONE

- 追加（122→127 行，LF/无 BOM/尾 LF 保持）：`D57/pom.xml`、`D57/D57_MCP_Tool_EEQ/pom.xml`、
  该模块 `application.yml`、`logback-spring.xml`、`src/main/resources/tools/**` 各 `-text`。
- 复验：`git check-attr text --` 五件全 `text: unset`（EOL 转换关断）；
  对照件 `DeviceStatusMcpTool.java`=`text: set`（未被点名面行为不变，防误扩）。
- D175 闭环：fresh checkout EOL 自改风险解除（D57 面）。

## A-60 D56 双文档归位 — DONE

- 移动：`docs\proj_docs\D56-*.md` 2 件 → `docs\proj_docs\D56\`（平铺清零，ROOT-LEFT=0）。
- 引用修正 3 处（全部命中清单，无遗漏）：D56 state R01 L98/L99/L298，逐行追加
  「（D57-R02 A-60 归位）」留痕注记；修正后全仓平铺引用扫描=0（FLAT-REFS-LEFT=0）。
- 前代证据件改动合法性：A-60 裁决条目原文即要求「移动须同步改路径引用」，属预授权配套；
  D56 state 文件 EOL 复验 CR=0/尾 LF 保持。

## A-61 D172 子进程泄漏本代修 — DONE（方案 A+B 采纳，C 维持留代）

**取证增补（本代实证，S123/S124 立册见 state）**：
- S123：Windows 下 `ProcessHandle.Info#commandLine()` 恒 `Optional.empty`（JDK-812988）。
  首版纯 Java 全进程特征扫描因此**静默返回空表=假清白**（r02 轮 L1/L2 炸出该缺陷，
  且现场遗留 2→3→5 个活体孤儿，恰好构成 D172 症状的逐字复现）。
- S124：`-Command` 字符串穿 CreateProcess 层嵌套引号被吃（r02d 轮实证，同样假清白）→
  根治改 **`-EncodedCommand`（base64 UTF-16LE）**；WMI 语句先经外层手工验证命中 5 pid 再接入。

**修复面（D56 模块，3 改 1 增）**：
| 件 | 改动 |
|---|---|
| `McpLocalClient.java` | +`CHILD_MAIN_CLASS`/`CHILD_ENABLED_ARG` 同源常量、+`reclaimStrays(Duration)`（WMI 扫→宽限→destroyForcibly→终扫返残留表）、+`scanStrayPids()`、+`resolveShell()`（fork PATH 不含 WindowsPowerShell 目录，绝对路径解析）、`Session.closeAndReclaim()`；`serverParameters` 两处字面量改引常量（防键-码分叉） |
| `McpLocalSubprocessIntegrationTest` | @BeforeAll 清上轮孤儿+@AfterAll 兜底扫（closeGracefully 后无条件 reclaim） |
| `McpServerShutdownTest` | 类级 sweep 前后夹（覆盖 @Timeout 中断路径）；T-E/T-E2 断言语义零改动 |
| `McpSubprocessLeakReclaimTest`（新增 4 例） | R-L1 正常臂 / R-L2 **跳过协议收尾的 D172 症状复现臂** / R-L3 幂等臂 / R-L4 拉起 argv 双特征同源静态臂 |

**验证链（r02→r02e 四轮，全留 `docs\temp_docs\D57\d56-mvn-test-r02*.txt`）**：
- r02：commandLine 假清白暴露（3 fail）；r02b：Session 签名 IOException（编译炸）；
  r02c：fork PATH 无 powershell.exe（CreateProcess error=2）；r02d：-Command 引号被吃；
  **r02e：42/42 全绿 BUILD SUCCESS，OS 终扫=0**——开跑前存量 5 孤儿（含 r02 轮跨 JVM 残留）
  被 @BeforeAll 回收=「跨轮兜底」真实场景实证，非自证循环。
- 误杀防护：匹配=命令行含本仓库主类全名（外部 java 进程 Nacos/IDEA/MavenServer 不命中，
  D56 探针件曾点名 4620 易误判形态）；surefire fork 自身命令行不含该串。

## A-63 永久关闭（登记式补偿） — DONE

- 决定（用户拍板）：**不回补** logback D144 注释行。该件保持 2190B/46 行（D55 两处逐位
  断言钉住，回补=跨代联动改前代测试，收益/风险不成立）。
- 补偿登记：漂移链历史以 D55 状态件 §漂移册原文为唯一权威源；D56/D57 两代 yml/文档内
  「logback 2190B/46 行零动」口径均引此件。**A-63 自本件起从待裁册移除（CLOSED-ACCEPTED）**。

## A-64 不建 — DONE（零代码）

- MCP↔`ToolCallback` 双向映射层本代及下代均不建；DoD-3 同源约束（schema 三点一线 5 例机检）
  维持为唯一收窄手段。**CLOSED-DEFERRED**：若 D58+ 的 Spring 容器装配位需要生产接线，
  届时以「装配位」为议题重开（引用本件），不在 MCP 门面侧预埋半成品。

## A-65 yml 四行证据路径注释回补 — DONE

- 回补 4 处（D174 断链修复）：rerank 段接断句「…冻结于 # docs/evidence/D56/probe/rerank-protocol.json」、
  hybrid 段补 hybrid-params.json 指路、access 段补 fixture-tokens.json 指路（并注 A-62 全内存）、
  vector-index 段补 sync-params.json 指路。
- 现值：yml **449→453 行/28380B**；D57 全量复跑 **run6=66/66 全绿**（G-8 双键尺/行段尺均不受注释行影响，实证）。
- 口径：四行一律注「D57 沿承/零触点」——指路目标为**前代**证据件，本代不伪造新文件。

## 收工账目（R02 增量）

- mvn：D57 侧 11 次（run1-6+test-compile4+compile1）；D56 侧 5 次（r02/r02b/c/d/e）。
  D57 原预算 ≤10 超 1 登记；D56 为 R02 新立预算线（5/6）。
- 证据件：本目录 +`d57-adjudication-r02.md`；logs +`mvn-test-r06.txt` + D56 五轮日志（r02 系列）。
- 编号：新立 **S123/S124**（平台级死路）；D172/D174/D175 三偏差本件闭环；A-59/60/61/62 后
  待裁册仅剩 A-63/64（CLOSED）——**A-55..A-65 全数清算，待裁册清空**。
- git：commit 仍未执行（L1 用户裁决）；porcelain 面新增 `.gitattributes`、D56 模块 3 件+1 新件、
  `docs/proj_docs/D56/`（R+??）、D56 state（M）——终态计数见 state §二。
