# D56 项目迭代状态件 R01

代际：M5-Java / D56　主题：本地 MCP Server 最小实现（收）
生成：2026-12-09　口径：本件所有数字均为本轮现采，未沿用任务书或历史记忆值
证据目录：`docs\evidence\D56\r01\`　临时件：`docs\temp_docs\D56\`

---

## §1 基线

| 项 | 值 | 取证 |
|---|---|---|
| 开工 HEAD | `415b457`（"D56 项目基础骨架"） | `git rev-parse --short HEAD` |
| 提交数 | 6（`0e4d00a→b644bb0→6f8195c→4b047e6→94ff2c0→415b457`） | `git rev-list --count HEAD` |
| 开工工作区 | porcelain 0 | `git status --porcelain` |
| 当前 HEAD | `415b457`（未变，本代零 commit） | 同上 |
| 当前 porcelain | 8 行（3 M + 5 ??） | 本轮实测 |
| `git ls-files docs` | 107 | 开工时实测 |
| `core.autocrlf` | `true` | `git config core.autocrlf` |
| M4 参考仓 | HEAD `e5accde`，只读，未进入 | 未改动 |

规模面对照（现采）：

| 指标 | D56 开工 | D56 当前 | D55 对照 |
|---|---:|---:|---:|
| main java | 391 | **399** | 391 |
| test java | **0** | **10** | 83 |
| `*Test.java` | 0 | 9 | 81 |
| main resources | 28 | 28 | — |
| test resources | 12 | 12 | — |

test java 从 0 建起是本代事实基线，因此**不存在"回归前基线用例数"**，
§11 对全量回归口径有直接影响。

关键件字节核对（全部与扫描件一致）：根 pom 6237→**8114**B，
模块 pom 8863→**10145**B，application.yml 24776→**27103**B，
logback-spring.xml **2190B/46 行**（未改动），`.gitattributes` 7107B/86 行纯 LF，
`.gitignore` 702B/45 行纯 CRLF。

D144 复核：D55 真实 logback 件位于 `D55\D55_MCP_PAVB\src\main\resources\logback-spring.xml`，
2397B/46 行，与 D56 的 2190B 差 **207B** → D144 的字节差确证成立。

---

## §2 需求三条完成度自评

| 需求 | 自评 | 依据 |
|---|---|---|
| ① 真链路（两 OS 进程 Stdio + 唯一无副作用工具） | **DONE** | L2 8 枚全绿；双 PID 三源一致；6 帧原始往返留痕 |
| ② 五场景 + 三类守卫测试 | **DONE** | 9 类 38 枚全绿，T-A..T-F 与 KP85/86/91/93 均有执行体 |
| ③ 交付物（3 件 evidence + 2 件 proj_docs + 状态件 + 质量报告） | **DONE** | §4 清单，全部落盘并回读校验 |

需求①的判据门槛是"运行时层不得停留在 BLOCKED"。本代达成方式：
`McpLocalSubprocessIntegrationTest` 真实 fork `java` 进程，
父 PID 17216 / 子 PID 29556（surefire 通道），且子进程自报 PID 与协议 payload 内 PID 一致。

---

## §3 实测数字表（口径分列）

**测试数**（三个口径，禁混用）：

- 测试**类**：9 个 `*Test.java`（L1 2 / L2 3 / L3 4）
- 测试**方法**：38 枚 `@Test`
- 源文件：test java 10 件 = 9 测试类 + 1 支撑类 `GuardSourceScanner.java`

可加性校验：逐类 Tests 合计 38 = 总计行 Tests 38 ✓

**依赖数**（口径分列）：

- `dependency:tree` 解析条目（runtime classpath）：257 个 GAV
- GAV 唯一集合变更前 257 / 变更后 257，`Compare-Object` 新增 0、移除 0
- 本地仓 `io.modelcontextprotocol.sdk` 目录：2（mcp-core、mcp-json-jackson2）
- 本地仓 `org.springframework.ai` 名含 mcp 目录：**0**（总 23 目录）
- 抽样 starter/autoconfigure NOT-EXISTS：10/10

**源码规模**：main java 399（391 基线 + 8 本代）；本代 mcp 包 8 件共 55 633 B

**双库**（口径分列，见 §6）：MySQL ai_db 表数 54（限定 TABLE_CAT）/
跨 catalog 93（错尺，已弃用）；PG public BASE TABLE 41

**KP93 Controller 三值**：净 `@RestController` 21 / `@RestControllerAdvice` 2 / 子串尺 23

---

## §4 交付物清单（bytes / 行数 / EOL / BOM）

自撰文档（口径：一律纯 LF + 无 BOM + 尾 LF）：

| 件 | bytes | 行数 | EOL | BOM | 尾 LF | 最长行 |
|---|---:|---:|---|---|---|---:|
| `evidence/D56/r01/mcp-demo-transcript.txt` | 9074 | 170 | LF | 无 | 是 | 415 |
| `evidence/D56/r01/mcp-local-run-config.md` | 8060 | 160 | LF | 无 | 是 | 113 |
| `evidence/D56/r01/mcp-sdk-api-notes.md` | 9389 | 211 | LF | 无 | 是 | 148 |
| `evidence/D56/r01/surefire-summary.txt` | 3185 | 59 | LF | 无 | 是 | 98 |
| `evidence/D56/r01/db-reconcile-before.txt` | 1108 | 24 | LF | 无 | 是 | 77 |
| `evidence/D56/r01/db-reconcile-after.txt` | 1107 | 24 | LF | 无 | 是 | 77 |
| `proj_docs/D56/D56-本地MCP最小链路实现与运行配置.md`（D57-R02 A-60 归位） | 13751 | 294 | LF | 无 | 是 | 99 |
| `proj_docs/D56/D56-MCP本地运行与五场景实践指南.md`（D57-R02 A-60 归位） | 10393 | 249 | LF | 无 | 是 | 130 |
| 本件 | — | — | LF | 无 | 是 | — |

代码件（8 main + 10 test，全部纯 LF 无 BOM，受 `.gitattributes` L68 `*.java text eol=lf` 覆盖）：
main 侧 55 633 B，test 侧 91 719 B。

**两项有意例外（不记为通过，单独说明）**：

1. `temp_docs/d56-run-cp.txt`：27927 B / **1 行** / 无尾 LF / 单行 27927 字符。
   该件用途是把 classpath 原样传给 `java -cp`，尾换行会成为 classpath 的一部分，
   因此"无尾 LF、单超长行"是功能要求，不是排版缺陷。
2. `mcp-demo-transcript.txt` 最长行 415 字符、`temp_docs/probe-frames.txt` 473 字符：
   为 JSON-RPC 原始帧，**不得折行**——折一行就不再是进程真实输出的字节序列。

工具原样输出件（12 个 `mvn-*.txt` / `d56-tree-*` / `d56-resolve-*`）为 CRLF，
由 `Out-File` 落盘。口径：工具原始输出保持原样，不做二次改写；
`docs/**` 在 `.gitattributes` 中是 `-text -eol`（不转换），因此工作区字节即归档字节。
`temp_docs/probe-stdout.txt` 为 MIX（3856B/33 行）——它是 logback 污染 stdout 的
**原始事故证据**，混合 EOL 本身就是污染产物的一部分，故保留不改。
`temp_docs/D56DbProbe.class`（9335B）为探针运行产生的二进制副产物，非交付件，一并登记。

---

## §5 mvn 执行记录（命令原文 / 退出码 / 三数）

统一命令前缀（**禁传 `-Dmaven.repo.local`**，两处 settings 的 `<localRepository>` 已一致）：

```powershell
# Shell: PowerShell 7
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS <goal>
```

| 轮次 | 命令 | 退出码 | Tests / F / E | 结论 |
|---|---|---:|---|---|
| compile r0 | `… clean compile` | 1 | — | `ListToolsResult` 无单参构造器 |
| compile r1 | `… clean compile` | 0 | — | BUILD SUCCESS |
| mcp r0 | `… test '-Dtest=…'` | 1 | — | `ProcessHandle.aliveProcesses` 符号错 |
| mcp r1 | 同上 | 1 | 16 / 1 / 5 | L1 全绿；L2 因 stdout 污染 initialize 超时 |
| mcp r2 | 同上 | 1 | 编译失败 | `ConsoleAppender.Target` 不存在 |
| mcp r3 | 同上 | 1 | 21 / 2 / 0 | 真链路已通；两条断言方向需按实测纠偏 |
| mcp r4 | 同上 | 0 | 21 / 0 / 0 | L1+L2 全绿 |
| mcp r5 | 同上 | 0 | 8 / 0 / 0 | 双 PID transcript 采集 |
| mcp r6 | 同上（+4 守卫） | 1 | 38 / 4 / 0 | 4 处失败全为守卫自身尺问题 |
| mcp r7 | 同上 | 1 | 编译失败 | `McpJsonDefaults.getValidator` 不存在 |
| mcp r8 | 同上 | 1 | 34 / 1 / 0 | 仅剩剥离尺自测 off-by-one |
| mcp r9 | 同上 | 0 | 34 / 0 / 0 | **假绿**：暴露守卫被误删 4 个 @Test |
| mcp r10 | 同上 | 0 | **38 / 0 / 0** | 重建后全绿，用例数回到 38 |
| 终 | `… clean test` | 0 | **38 / 0 / 0** | BUILD SUCCESS |

`-Dtest=` 多类择跑须整体引号，且必须走 `test` 阶段（裸调 `surefire:test` 得 Tests run 0）。
每轮均设 `MAVEN_OPTS=-Duser.language=en -Duser.country=US` 以获得稳定英文 Maven 消息；
surefire fork 的中文断言消息乱码由模块 pom `argLine` 追加三个 `-D*.encoding=UTF-8` 解决
（保留原 mockito javaagent 不覆盖）。

---

## §6 双库真连与对账

连接参数唯一来源：`application.yml` 占位符冒号后默认值（L13 注释口径）；
**未寻找 `application-local.yml`**；PG 口令取环境变量 `PG_VECTOR_PASSWORD`（实测已设置）。

真连结果（`java` 单文件源码模式，零 DDL / 零 DML）：

| 项 | 值 |
|---|---|
| MySQL 版本 | `9.7.0-commercial` |
| MySQL 表数（尺② `TABLE_CAT='ai_db'`） | **54** |
| MySQL 表数（尺③ `information_schema.table_schema='ai_db'`） | **54** |
| MySQL 表数（尺① `getTables(null,…)`） | 93（跨 catalog，**错尺已弃**） |
| 前缀族分布 | `{d39=1,d40=3,d41=5,d42=5,d43=5,d44=5,one_=6,other=24}` 合计 54 ✓ |
| `one_ticket_draft` | COUNT 3 / MAX(id) 402 |
| `one_ticket_approval_audit` | COUNT 25 / MAX(id) 480 |
| PG 版本 | `18.7 (Debian 18.7-1.pgdg12+2)` |
| PG public BASE TABLE | 41（两尺一致） |
| PG extensions | `[hstore, plpgsql, uuid-ossp, vector]` |
| `d56_vector_store` | **EXISTS 且 0 行**（D156） |
| `one_d56_vector_store` | NOT-EXISTS（D156 确证） |

驱动实际解析版本：`com.mysql:mysql-connector-j:8.0.33`、`postgresql:42.7.11`。

**对账结果**：`db-reconcile-before.txt` 与 `-after.txt` 逐值相同（bytes 差 1 仅为时间戳），
且 `McpToolSideEffectGuardTest.databaseStateIdenticalBeforeAndAfterRealMcpCall`
在真跑 `scope=db` 探测后仍相等 → KP92 无副作用成立。
"判 BLOCKED 前必须真连一次"已满足：两库均实际连通。

---

## §7 依赖解析快照

留痕三件：`d56-tree-before.txt`（20612B，exit 0）、`d56-tree-after.txt`（20552B，exit 0）、
`d56-resolve-after.txt`（28953B，exit 0 / BUILD SUCCESS / ERROR 行 0）→ **KP82 满足**。

**D159（本代最重事实）**：变更前 `mcp-core:0.18.3` 与 `mcp-json-jackson2:0.18.3`
**已经**由 `spring-ai-autoconfigure-model-chat-client:1.1.8 → spring-ai-client-chat:1.1.8`
传递进入 compile 作用域（深层 `|  |        +-` 形态），并带入
`com.networknt:json-schema-validator:2.0.0:compile`。

因此任务书 §6 把变更理由建立在"离线仓 0/14"上，只对**装配层 starter**成立。
本代 pom 注释措辞据实改为 **declare-what-you-use**：显式点名不是为了补齐缺失，
而是为了不把装配正确性押在上游内部传递链上。

零版本漂移铁证：GAV 唯一集合前后 257 vs 257（`Compare-Object` 0 新增 0 移除），
仅 `mcp-core` 从深层传递提升为顶层 `+-`。
**pom diff 形态（终轮复核更正）**：两 pom 合计**新增行若干、删除行 1**。
该唯一删除行是 `<argLine>-javaagent:${org.mockito:mockito-core:jar}</argLine>`，
即我为证据可读性把 surefire 编码参数追加进 argLine 所产生的**替换**（L2 需求驱动，
保留原 javaagent 未被丢弃）。
**KP83 的真实判据是"四红线版本行禁动"，不是"零删除行"**——按原文逐行核：
删除行中 `spring-ai.version` / Boot / mysql / velocity 命中均为 **0**，
且四行现值未变（`spring-ai.version=1.1.8`、`java.version=21`、
`velocity-engine-core`、`mysql-connector-java` 原样）→ **KP83 PASS**。
依赖块本身（properties + dependencyManagement + 2 条 dependency）为纯新增。
> 本节初稿曾写"删除行总数 0（纯新增）→ KP83 满足"，那是我给 KP83 加码出的
> 错误口径；argLine 追加后该自设口径不再成立，若沿用会把一条正常的 L2 修改
> 误判成违规。已按任务书原文判据更正，并保留这段说明作为口径修正留痕。

路线 X 再确认：`org.springframework.ai` 下名含 mcp 目录 0 个，抽样 10 个 starter 全 NOT-EXISTS，
resolve exit=1 → 以 starter 实现本需求在本仓不可得（不是"没试"，是"试过并失败"）。

---

## §8 门禁逐条四码（KP81–KP96）

| KP | 判据 | 结果 | 依据 |
|---|---|---|---|
| KP81 | 开工基线留痕完整 | **PASS** | §1，porcelain 0 起算 |
| KP82 | tree/resolve 双 exit 0 | **PASS** | §7 三件 |
| KP83 | 禁动四红线版本行（`spring-ai.version` / Boot / mysql / velocity），diff 逐行核 | **PASS** | 删除行 1 条为 argLine 替换；四红线在删除行中命中 0，现值未变 |
| KP84 | Server/Client 双端装配可用 | **PASS** | 真链路握手成功 |
| KP85 | 键位分界（starter 键 0 命中，transport=stdio） | **PASS** | `McpConfigNamespaceGuardTest` 4/4 |
| KP86 | JSON 入口唯一（旧包零出现） | **PASS** | `McpJsonMapperEntryGuardTest` 4/4 |
| KP87 | 工具唯一性（listTools==1，名逐字） | **PASS** | L1+L2 双侧断言 |
| KP88 | 信道纯净（main 零 stdout + 运行无杂行） | **PASS** | 源码尺 + 修复后 0 脏行 |
| KP89 | 五场景断言方向正确 | **PASS** | T-C 抛 / T-D isError |
| KP90 | 演示日志为真链路（两不同 PID + 往返 + 时间戳） | **PASS** | 三源 PID 一致，帧原文留痕 |
| KP91 | 测试类零代际前缀 + 每件文件头注记 | **PASS** | `TestClassNamingGuardTest` 4/4 |
| KP92 | 无副作用对账恒等 | **PASS** | §6 双库前后逐值等 |
| KP93 | 网络暴露零新增（Controller 仍 21） | **PASS** | 三值口径 21/2/23 |
| KP94 | 文档与证据双向对账 | **PARTIAL** | 引用件全部存在；本代未建独立引用计数脚本，三值（引用数/缺件数/悬空数）未逐值给出，见 §11 |
| KP95 | 交付件 EOL 合规 | **PASS（含 2 项有意例外）** | §4；例外为 classpath 件与原始帧件，理由已登记 |
| KP96 | 全量回归列真实命令与三数 | **PASS** | §5 终轮 38/0/0 |

未使用 NOT RUN 项：本代全部 KP 均有执行体。KP94 记 PARTIAL 而非 PASS，
因缺件数/悬空数未脚本化。

---

## §9 偏差处置表

任务书既有 D143–D158 的复核结论（逐条，不整体沿用）：

| ID | 任务书断言 | 本代实测 | 处置 |
|---|---|---|---|
| D144 | D55 与本代 logback 件字节差 207 | 确证（2397 vs 2190，均 46 行） | 本代零改动，`primaryLogbackConfigUntouched` 钉住 |
| D148 | jackson2 jar 内双轨包并存，ServiceLoader 只认 jackson2 | 确证，并**细化**：mapper 与 validator 分属 `json.jackson2` 与 `json.schema.jackson2` 两个不同子包 | KP86 锁唯一入口 |
| D149 | SDK 不校验 inputSchema，三类非法入参穿透 | 确证 | 服务端自校验，四类全覆盖 |
| D150 | 未知工具话术为固定串 | 确证，并**细化**：`message` 不回填但 `data` 回填请求名 | 只断 message，未扩面 |
| D151 | 协商值 ≠ LATEST 值 | 确证（2024-11-05 vs 2025-11-25） | 双常量并列断言 + 反向钉子 |
| D153 | `tools(true)` 使 listChanged=true | 确证 | 文档记录，未静默关闭 |
| D154 | 缺 jakarta.servlet-api，Stdio 路线绕开 | 确证（本地无 6.1.0） | 未新增依赖 |
| D156 | PG 表存在 ≠ 有数据 | 确证（EXISTS 且 0 行；`one_d56_` 前缀 NOT-EXISTS） | 三层口径守卫 |

**本代新增偏差（编号续 D159）**：

| ID | 内容 | 证据 | 处置 |
|---|---|---|---|
| **D159** | mcp 两件变更前已由 `spring-ai-client-chat:1.1.8` 传递进 compile；任务书"0/14"仅对 starter 成立 | tree 深层条目 + GAV 257/257 | pom 注释改为 declare-what-you-use；§7 |
| **D160** | `McpJsonMapper` 接口无 `readTree`/`valueToTree`，任务书 §8.4 示例照抄必编译失败 | 反射方法集实测 | handler 侧改用自有 ObjectMapper；守卫钉住 |
| **D161** | 未知工具实测 `code=-32602 INVALID_PARAMS`，任务书 §8.4 写 METHOD_NOT_FOUND 族 | transcript 帧 5 原文 | 断言按实测钉 + 反向钉子防洗回 |
| **D162** | `McpSyncServer.closeGracefully()` 返回 `void`；已关闭 Client 再调用抛 `RuntimeException` 非 `IllegalStateException` | 编译期 + 运行期各一次 | T-E 落 Client 侧；T-E2 按实测类型 |
| **D163** | `StdioServerTransportProvider` 真实包为 `io.modelcontextprotocol.server.transport`（任务书未给包名） | javap 命中 | API 笔记登记；按 `.transport.stdio.` 猜得 0 |
| **D164** | 任务书 §8.4 的 `JsonSchemaFactory`/`SpecVersion.VersionFlag`/`ValidationMessage` 是 networknt **1.x** API，项目实为 2.0.0 | 依赖树 + main 侧零命中 | 按仓内 `ToolInputValidator` 范式实现 |
| **D165** | 纯 main 子进程不装载 logback-spring.xml → 默认 root 写 stdout；且 `-Dlogback.configurationFile=classpath:` 形态**实测静默无效** | 修复前 31 脏行/33 行，修复后 0 | 新增 `McpStdioChannelGuard`；自建 xml 已删 |
| **D166** | stdin EOF 后子进程主线程仍 park、不自行退出 | 探针观测 + `Failed to enqueue message` | 登记已知边界，`closeGracefully()` 路径已覆盖 |
| **D167** | `ListToolsResult` 无单参构造器 | 编译失败一次 | `listTools()` 返回裸 `List<Tool>` |

**本代自身执行失误（如实登记，不并入偏差册）**：

1. r9 轮次按行号切除文件时**误删 4 个 @Test**，导致 38→34 仍全绿的假绿状态；
   由 r10 用例数核对发现并重建。
2. 同一原因（PowerShell 变量大小写不敏感）本轮第 5 次踩坑：`$R`（仓库根）
   与循环变量 `$r`（每行日志）同名，导致路径被日志行覆盖、写文件失败。
3. `WriteAllLines` 在 Windows 写 CRLF，本轮再次发生（4 个测试件），已逐件回改 LF 并复验 CR=0。
4. 首轮 `getTables(null,…)` 得 93 与任务书 54 不符，自查为错尺（跨 catalog），已改双尺复测。

---

## §10 越权自检（逐类列实际写入）

本轮全部写入动作：

| 类别 | 具体对象 | 授权层级 | 依据 |
|---|---|---|---|
| 改 | `D56/pom.xml`（properties + dependencyManagement） | L2 | 需求①，§6 片段 |
| 改 | `D56/D56_MIOLMS/pom.xml`（两 dependency 无 version + `argLine` 追加编码） | L2 | 需求① + 需求③证据可读性 |
| 改 | `application.yml`（`app.mcp` 子键插入，只增子键未改父键行） | L2 | 需求①，§7 |
| 增 | `com/zl/d56/mcp/` main 8 件 | 任务书 T2/T3 | 需求① |
| 增 | `src/test/java/com/zl/d56/mcp/` 10 件 | 任务书 T5 | 需求② |
| 增 | `docs/evidence/D56/r01/**` 22 件 + `iteration_records/` | 任务书 §11 | 需求③ |
| 增 | `docs/proj_docs/D56/D56-*.md` 2 件（D57-R02 A-60 归位入子目录） | 任务书 §11 | 需求③ |
| 增 | `docs/temp_docs/D56/**`（探针件、原始帧、classpath） | 留痕 | 既有惯例 |
| 删 | `src/main/resources/logback-mcp-stdio.xml`（**本轮自建**，实测无效） | 自产件回收 | D165 |
| 删 | `D56/D56_MIOLMS/docs/temp_docs/D56/d56-run-cp.txt`（路径错位产生的重复件） | 自产件回收 | 相对路径解析错位 |

**零越权项**（明确未做）：

- 未 `git commit`、未 `git push`、未改 `core.quotepath`
- 未动 `.gitattributes`（A-48 属 L1，虽有实测证据仍待裁决）
- 未动前代任何冻结件（D55 目录、docs/proj_docs/D55-\*、docs/evidence/D55/\*\*）
- 未新增或升级任何依赖坐标（仅显式点名已在树中的两件）
- 未建表、未 ALTER、未写任何 DML（对账仅 SELECT）
- 未修改既有业务类、公共接口、封闭枚举
- 未写入任何明文口令/Key（DB 口令走 yml 占位符默认值与环境变量）

`.idea\` 目录含 `mcp` 字样（源自 D55 模块名），本轮未扫描、未改动、未删除。

---

## §11 遗留与下一轮建议

**待用户拍板（均有实测证据）**：

1. **A-48（升级：从假设变实测）**：D56 的 pom × 2 与 application.yml 共 **3 件**
   `text/eol: unspecified`，叠加 `core.autocrlf=true` → fresh checkout 会改写为 CRLF；
   `git diff` 已出现 **3 条** `LF will be replaced by CRLF` 警告
   （2 个 pom + application.yml，终轮复核实测；初稿记为 2 条是 yml 尚未落盘时取的数）。
   建议：`.gitattributes` 追加 D56 路径点名（`*.xml text eol=lf` / `*.yml text eol=lf`
   或对 D56 目录点名）。注意既有教训——`.gitattributes` 后写覆盖，
   改后必须 `git check-attr` 复验；docs 树**禁**用 `eol=lf`（含 CR 的前代归档会被改写）。
2. **A-50**：根 pom L24 `<opanai.java.verison>` 双拼写是否随本次真实依赖变更同批修
   （当前定义与引用自洽，不影响构建）。
3. **A-51**：是否授权联网补齐 starter 依赖（路线 X 是否重启）。
4. **A-49 / A-52 / A-53 / A-54**：本代均按"不扩面"处置，是否下轮启动需指示。
5. 是否执行 `git commit`（本代 porcelain 8 行未入库）与 `core.quotepath` 复原。

**未闭合项（如实）**：

- KP94 三值（引用数/缺件数/悬空数）未脚本化 → 记 PARTIAL，非 PASS。
- 全量回归无历史基线可比（D56 test 从 0 建起）→ "回归"在本代语义是
  "本代用例全绿"，不等于"未破坏前代"；前代 81 个 D55 测试类不在本模块 test 树内，
  跨模块影响仅由"未改动任何前代文件"这一 git 事实保证。

**下一轮建议**：

1. 先裁 A-48，再谈提交——否则 commit 后他人 checkout 会看到 pom/yml EOL 自改。
2  3. MCP 工具与既有 ToolCallback 体系合并（A-53）宜单独立代，需先给映射层设计。
3. 若继续加依赖，classpath 余量仅约 4.8 k，应先落 `@argfile` 方案。
4. `McpStdioChannelGuard` 的形态值得回看：它证明"不启动 Spring 的入口"必须自带日志治理，
   同类入口（若下轮加独立进程工具）应复用而非各写。

---

## §12 记忆简语

**本代一句话**：两进程一根管，stdout 只走帧；名字错要抛（-32602），参数错要返（isError）；
表存在不等于有数据，全绿不等于没丢用例。

**四码不互洗**：PASS 是跑过的，FAIL 有原文的，NOT RUN 不写通过，BLOCKED 必须真连过。

**三个新钉**：D159 传递已在树中（点名只为 declare-what-you-use）·
D160 mapper 无 readTree · D165 纯 main 入口必须自绑日志。

---

## §13 用户拍板后的执行实况

本轮开头用户给出 6 项 D55 遗留拍板：

| 拍板 | 状态 | 本代执行 |
|---|---|---|
| D132 代际前缀暂不改，后续测试类不用前缀 | 已生效 | 本代 10 件 test 全部无前缀 + `TestClassNamingGuardTest` 承载新规 |
| D135 本代破例改注释面 | 前代已闭合 | 本代未回溯改前代件 |
| D138 授权 git 写 | **未使用** | 本代零 commit / 零 push（用户未在本轮要求提交） |
| (M4/D54) D116 主流方案处理 | 背景 | 本代未触 M4（HEAD `e5accde` 只读） |
| A-42 / A-45 随真实依赖变更同批 | 未触发 | 本代依赖变更未涉及该两件对象 |
| D136 授权全仓 `*.java text eol=lf` | 已在前代落地 | 本代实测该规则覆盖 D56 java ✓，但 yml/xml 不在覆盖面内 → 转为 A-48 新证据 |

本代未收到新的 git 写授权，因此第 3 项授权**保持未行使**状态，工作区 8 行变更未入库。
---

## 14. R02 裁决执行追加（2026-12-09，五项拍板落地）

详证见 `docs\evidence\D56\r01\r02-adjudication-execution.md`。本段只记状态变化与旧字段作废。

### 14.1 拍板执行实况

| 项 | 状态 | 关键实测 |
|---|---|---|
| A-48 本代处置 | **DONE** | `.gitattributes` 追加 6 条；警告 3→**0**；D56 风险件 30→**22**；点名件 `text: unset` 6/6 |
| commit / push | **NOT RUN（按裁决交用户）** | HEAD 仍 `415b457`，commits 6，零 git 写；D138 授权两轮均未行使 |
| A-50 双拼写 | **DONE（范围修正）** | 仅 D56 两处；`opanai.java.verison`→`openai.java.version`（等长 19 字符）；tree exit 0、解析 `openai-java:4.107.0` 正常 |
| A-51 联网补 starter | **DONE（结论反向）** | 两件可得（2431B / 2434B 空壳）但**不引入**；`spring-ai-bom:1.1.8` 已管理 14 个 mcp 构件故点名冗余 |
| D55 跨代回归 | **PASS** | `Tests run: 700, Failures: 0, Errors: 0` / BUILD SUCCESS（`mvn-d55-crossgen.txt` 219633B） |

### 14.2 本代 §1 / §4 字段作废与更新

| 原记（R01） | 现值（R02 终态） |
|---|---|
| `.gitattributes` 7107B / 86 行 | **10277B / 122 行 / CR=0** |
| 根 pom 8114B / 162 行 | **10185B / 181 行** |
| 模块 pom 10145B / 225 行 | **10793B / 230 行** |
| porcelain 8 行（3M + 5??） | **9 行（4M + 5??）**，新增 `M .gitattributes` |
| 终轮 `mvn-full-regression.txt` 38/0/0 | 复跑仍 **38/0/0**（`mvn-r02-final.txt`，改注释后） |
| A-48 列「未决待裁」 | 已处置，见 §14.1 |

`application.yml` 27103B / 441 行、main java 399、test java 10、main resources 28 —— **未变**。

### 14.3 新增偏差（续 D167）

- **D168**：`.gitattributes` 注释含字面警告串 → 污染自有计数尺（自触发同族第 6 次）。
  尺改匹配 `^warning:` 前缀；前代 D136 原文内同串按 L35 不改写，故尺须能区分记载与真警告。
- **D169**：D55 侧 `opanai.java.verison` 被 `D55McpBoundaryGuardTest:103` 钉为契约 → 属性名不可跨代统一。
- **D170**：本代早期「离线 0/14 故禁点名 starter」被联网实测推翻（可得），两处 pom 注释已改写并保留说明。
- **D171**：跑 D55 跨代回归会重刷 13 个前代证据件，与「前代证据不可变」机制级冲突。
  已归档 diff（26169B）+ 13 件重刷态 SHA，并 `git checkout` 还原至改动 0。
- **D172**：D56 测试链路结束后泄漏 MCP Server 子进程 3 个（OS 层实测、CPU 增量 0）→ D166 定性由「使用边界」升为「测试链路缺陷」，修复待授权。

### 14.4 本轮两处口径自纠（必须留痕，不得事后抹平）

1. KP83 被我自行加码成「删除行总数 0」；原文只禁动四红线版本行 → 按原文重核为 PASS（删除行 1 条是 argLine 替换，四红线命中 0）。
2. 根 pom 注释曾写「GAV 由 257 增至 265、净新增 8 件」= **跨口径相减**（classpath 尺 257 减 list 尺 265）。
   正确：list 尺 256→265 差 9；classpath 尺 A 态 257 条 / 27 927 字符，与基线 `Compare-Object` 差集 **0**。

### 14.5 R02 后仍待裁

- D56 余 **22 件** + D55 侧 **23 件** EOL 未覆盖面（是否授权按扩展名收口）。
- D172 进程泄漏修复方案 A/B/C 择一或组合。
- 跨代回归若常态化，需先解 D171（前代证据写出件加仅追加或可指定输出路径）。
- A-49 审计落点、A-52 / A-53 / A-54（本代按不扩面处置）、`core.quotepath` 复原。
- 上下文装载实验（starter 引入是否真破坏装配）记 **NOT RUN**，未冒充完成。

### 14.6 R02 新增件的 EOL 例外登记（防下代误判违约）

本代自撰件仍全纯 LF（`r02-adjudication-execution.md` 13945B / 244 行、
`process-leak-probe-R02.md` 2614B / 42 行、`d55-evidence-refresh-R02-hashes.txt` 1411B、
`quality-report-R01.md` 23920B / 370 行、状态件本身 26174B / 428 行，CR 均为 0）。
另有 **3 件为工具原始输出件，实测含 CRLF，属有意保留而非违规**：

| 件 | 字节 | CR 数 | 生成方式 | 保留理由 |
|---|---:|---:|---|---|
| `d55-evidence-refresh-R02.diff` | 26169 | 246 | `git diff \| Out-File -Encoding utf8` | diff 归档须保持工具原样输出，改写行尾即篡改留痕 |
| `d56-gav-A-baseline.txt` | 11224 | 256 | `dependency:list` 解析后 `Set-Content -Encoding ascii` | 集合差集尺的输入件，改行尾会使 Compare-Object 结果不可复现 |
| `d56-gav-B-withstarter.txt` | 11747 | 265 | 同上 | 同上 |

口径与前代一致：`docs/** -text -eol` 已保证这些件在 fresh checkout 下不被归一化改写
（见 `.gitattributes` D140 段及其自认"docs 内多类件本就含 CR"），
且三件均在 `docs/` 树下，不受 `*.java text eol=lf` 影响。
**判据提醒**：下代若按"docs 全 LF"尺扫，须先区分【自撰件】与【工具输出件】两类口径，
否则会把这些有意保留的 CRLF 误判为违规。
