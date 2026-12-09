# D56 质量报告 R01

> **R02 增补说明（2026-12-09）**：本报告正文（§1–§4）记 R01 轮事实，其中
> 「A-48 待裁」及三处字节数已被 R02 五项裁决执行更新，见 **§5**；
> 正文按"证据只追加"原则保留原值并就地标注，不改写历史读数。
> R02 终态：D56 全量回归 38/0/0，D55 跨代回归 700/0/0，porcelain 9 行，零 commit。

代际：M5-Java / D56　主题：本地 MCP Server 最小实现（收）
生成：2026-12-09　结论先行：**需求①②③全部 DONE，全量回归 38/38 绿，运行时层已从 BLOCKED 转为真跑通**；
遗留 1 项 L1 待裁决（A-48，**R02 已处置**）与 1 项 PARTIAL（KP94）。

---

## 一、实际扫描发现

### 1.1 扫描范围与依据

以当前仓库实测为准，未沿用任务书数字：git（HEAD/porcelain/autocrlf/ls-files）、
目录与模块结构、包与类清单、`application.yml` 顶级键与 `app:` 出现次数、
`.gitattributes` 规则行与 `git check-attr` 生效值、
本地 Maven 仓构件枚举、`dependency:tree` / `resolve` 解析结果、
jar 条目与 sha256、`javap` 反汇编签名、MySQL/PostgreSQL 真连元数据。

### 1.2 实测统计（口径分列）

| 对象 | 数值 | 口径说明 |
|---|---:|---|
| main java（开工 → 当前） | 391 → **399** | 含本代新增 `com.zl.d56.mcp` 8 件 |
| test java（开工 → 当前） | **0 → 10** | 9 测试类 + 1 支撑类 |
| `@Test` 方法 | **38** | surefire 逐类可加，合计=总计行 |
| L1 / L2 / L3 枚数 | 9 / 12 / 17 | 按 §9.1 分层归属 |
| `@RestController` | **21** | 词界尺减 Advice；子串尺 23（含 Advice 2） |
| 依赖 GAV 唯一集合 | **257 → 257** | 变更前后 `Compare-Object` 0 增 0 删 |
| MySQL ai_db 表数 | **54** | 限定 `TABLE_CAT`；跨 catalog 错尺得 93 已弃 |
| PG public BASE TABLE | **41** | 两尺一致 |
| 解析驱动版本 | mysql `8.0.33` / pg `42.7.11` | `build-classpath` 实测 |
| 子进程 classpath | 27 942 字符 | 距 Windows 32 767 上限约 4.8 k |

零命中项也如实记录：`org.springframework.ai` 下名含 mcp 的目录 **0**（总 23 目录）；
yml 内 `spring.ai.mcp.` 命中 **0**；main mcp 包 `System.out` 代码区命中 **0**；
`ServerSocket` / `HttpServlet` / `new Thread` 代码区命中 **0**。

### 1.3 发现的问题与既有机制

**A. 运行时层此前不通的真实根因（本代核心发现）**

L2 五个用例初始全红，错误统一为 `Client failed to initialize by explicit API call`（12 s 超时）。
不是子进程起不来——手工喂帧证明子进程逻辑完全正确，stdout 里确有合法 initialize 响应。
根因是：`McpLocalServerMain` 是纯 main、零 Spring 的进程入口，**不会装载 `logback-spring.xml`**，
logback 回落内置默认配置，root 上挂着 `ConsoleAppender(target=System.out)`，
每条 INFO 都写进 JSON-RPC 信道。修复前实测 stdout 33 行中 **31 行为日志**。

这是任务书 §8.5 / KP88 未覆盖的一面：§8.5 只约束"别用 `System.out` 打诊断"，
而我们的包确实零 `System.out`——污染来自框架默认行为，不是我们的代码。

**B. 任务书的实现级缺陷 6 条**（全部现采证据，已入偏差册）

| ID | 若按任务书照做会怎样 |
|---|---|
| D160 | §8.4 示例调 `mapper.readTree` → **直接编译失败**（接口无此方法） |
| D161 | §8.4 表格写 METHOD_NOT_FOUND → **断言必红**（实测 -32602） |
| D163 | 未给 `StdioServerTransportProvider` 包名 → 按直觉猜 `.transport.stdio.` **javap 命中 0** |
| D164 | §8.4 用 networknt 1.x API，项目实为 2.0.0 → **编译失败** |
| D167 | `new ListToolsResult(list)` 无此构造器 → **编译失败** |
| D162 | 断 Server 侧 `closeGracefully()` 返回真值 → **编译失败**（返回 void） |

**C. D159：任务书立论前提需要修正（非错误，是口径不准）**

任务书 §6 以"离线仓 0/14"作为引入 MCP SDK 的理由。实测：
`mcp-core` / `mcp-json-jackson2` 两件**早已**由 `spring-ai-client-chat:1.1.8`
传递进入 compile 作用域；"0/14"只对**装配层 starter**成立。
故 pom 注释理由改写为 declare-what-you-use，变更性质从"补齐缺失"更正为"显式声明既有依赖"。

**D. 既有机制的复用与落差**

- 复用了仓内 `ToolInputValidator` 的 networknt 2.0.0 范式，未新造校验入口。
- 复用了 `application.yml` 占位符默认值作为唯一连接参数来源，未新增配置文件。
- 落差：`.gitattributes` 只覆盖 `*.java`，yml/xml 不在覆盖面内（见三-1）。

---

## 二、修改内容与结构

### 2.1 修改文件（绝对路径）

配置三件（依赖块纯新增；模块 pom 另有 1 行 argLine 替换，见下）：

- `E:\AI\project\AI-Learning-one\M5-Java\D56\pom.xml`　6237 → **8114 B** / 162 行
- `E:\AI\project\AI-Learning-one\M5-Java\D56\D56_MIOLMS\pom.xml`　8863 → **10145 B** / 226 行
- `E:\AI\project\AI-Learning-one\M5-Java\D56\D56_MIOLMS\src\main\resources\application.yml`
  　24776 → **27103 B** / 441 行（`app.mcp` 段 21 行）

新增 main 8 件（`…\src\main\java\com\zl\d56\mcp\`，共 55 633 B，全纯 LF）：
`McpLocalSpec` 4975 · `McpLocalProperties` 9654 · `OneLineRuntimeStatusTool` 13831 ·
`McpLocalServer` 6452 · `McpLocalServerMain` 4224 · `McpLocalClient` 8329 ·
`McpLocalConfigurationValidator` 2418 · `McpStdioChannelGuard` 4850

新增 test 10 件（`…\src\test\java\com\zl\d56\mcp\`，共 91 719 B，全纯 LF，无代际前缀）：
`McpToolDefinitionTest` 6685 · `McpToolCallResultTest` 10527 ·
`McpLocalSubprocessIntegrationTest` 12513 · `McpServerShutdownTest` 7130 ·
`McpToolSideEffectGuardTest` 13336 · `McpTransportExposureGuardTest` 11613 ·
`McpConfigNamespaceGuardTest` 9208 · `McpJsonMapperEntryGuardTest` 9671 ·
`TestClassNamingGuardTest` 8030 · `GuardSourceScanner`（支撑类）5695

文档 10 件：evidence 8 件 + proj_docs 2 件 + 本状态件（清单见状态件 §4）

### 2.2 新增 / 修改 / 删除对象分列

**新增对象**：`com.zl.d56.mcp` 包（main 8 + test 10）、yml `app.mcp.*` 11 键、
根 pom `mcp-sdk.version` 属性与 2 条 dependencyManagement、模块 pom 2 条 dependency、
surefire `argLine` 3 个编码参数、`McpStdioChannelGuard#redirectRootLoggingToStderr`、
`McpLocalClient#newSession` 与 `Session` record、`McpLocalProperties#fromSystemProperties`。

**修改对象**（同代内多轮自纠）：`McpLocalServer#listTools` 返回类型改裸 `List<Tool>`；
`OneLineRuntimeStatusTool` 自校验改用 networknt 2.0.0 形态；
`McpServerShutdownTest` 的 `aliveProcesses`→`allProcesses`；
两处断言方向按实测纠偏（D161/D162）；yml 注释面改写（首轮自触发 KP85）。

**删除对象**（均为本轮自建件，非用户文件）：
`src/main/resources/logback-mcp-stdio.xml`（实测 `classpath:` 形态静默无效，
保留即虚假指向）、`D56/D56_MIOLMS/docs/temp_docs/D56/d56-run-cp.txt`（相对路径错位产物）。
删除后 main resources 回到 **28 件 = 开工基线**，`git status` 中无该目录变更 ✓

### 2.3 关键差异（修改前后）

| 面 | 修改前 | 修改后 | 证据 |
|---|---|---|---|
| stdout 纯净度 | 31 脏行 / 33 总行 | **0 脏行 / 2 帧行** | `probe-stdout.txt`(MIX 3856B) vs `probe-clean-stdout.txt`(LF 895B) |
| L2 用例 | 5 error（initialize 超时） | 12 枚全绿 | `mvn-mcp-r1.txt` → `mvn-mcp-r10-final.txt` |
| 协议往返 | 拿不到 tools/call 响应 | 6 帧完整往返 | `probe-frames.txt` 2494 B |
| 未知工具断言 | 必红（判 -32601） | 按实测钉 -32602 | 帧 5 原文 |
| 依赖树 | mcp-core 深层传递 | 提升为顶层 `+-`，GAV 集合不变 | tree before/after |
| 测试类命名 | 若沿用旧惯则带 D56 前缀 | 零前缀 + 文件头注记 + 守卫拦截 | `TestClassNamingGuardTest` |

---

## 三、验证结果

### 3.1 实际执行命令与结果

```powershell
# Shell: PowerShell 7
mvn -o -B -f D56\pom.xml -pl D56_MIOLMS clean test
```

**Tests run: 38, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**（`mvn-full-regression.txt`）

逐类：`McpToolDefinitionTest` 4 · `McpToolCallResultTest` 5 ·
`McpLocalSubprocessIntegrationTest` 6 · `McpServerShutdownTest` 2 ·
`McpToolSideEffectGuardTest` 4 · `McpTransportExposureGuardTest` 5 ·
`McpConfigNamespaceGuardTest` 4 · `McpJsonMapperEntryGuardTest` 4 ·
`TestClassNamingGuardTest` 4 = 38 ✓ 可加性成立。

配套命令：`dependency:tree`（before/after exit 0）、`dependency:resolve`（exit 0，ERROR 行 0）、
`build-classpath`（257 条目）、`javap` 若干次、`git diff` / `git check-attr`、
双库探针两次。全部留痕。

### 3.2 通过项（PASS，已执行并通过）

| 判据 | 执行体 | 关键实测值 |
|---|---|---|
| DoD-1 真两进程跨进程链路 | `McpLocalSubprocessIntegrationTest` | parent 17216 / child 29556，PID 三源一致 |
| DoD-2 唯一工具 + 冻结契约 | L1+L2 双侧 | 工具数 1，名逐字，无代际前缀 |
| DoD-3 无副作用 | `McpToolSideEffectGuardTest` | MySQL 3/402 与 25/480 前后逐值等；PG 41；`d56_vector_store` 0 行 |
| 五场景断言方向 | T-A..T-E | 抛 / isError 两类方向各按其层，未互换 |
| T-F 零监听 | `McpTransportExposureGuardTest` 5 枚 | 代码区零 ServerSocket/HttpServlet/new Thread；非 stdio 一律 fail-fast |
| KP85 键位分界 | `McpConfigNamespaceGuardTest` 4 枚 | starter 键 0 命中；顶级 `app:` 唯一；键值与代码同源 |
| KP86/KP88 入口与信道 | `McpJsonMapperEntryGuardTest` 4 枚 | 旧包 0 命中；main 零 stdout；实测装载 jackson2 |
| KP91 命名新规 | `TestClassNamingGuardTest` 4 枚 | 0 前缀；9 件全有代际注记；跨代零引用 |
| KP93 端点零新增 | 同上（三值口径） | 净 21 / Advice 2 / 子串 23 |
| KP83 四红线版本行禁动 | `git diff` 逐行核 | 删除行共 1 条＝argLine 替换；`spring-ai.version`/Boot/mysql/velocity 在删除行中命中 **0**，现值未变（1.1.8 / 21 / 原样） |
| KP84 yml 只增子键 | `git diff` yml | 删除行数 **0**；`  pgvector:` / `  ai:` / `  datasource:` 父键行各仍为 1 处 |
| KP96 全量回归 | 终轮 `clean test` | 38/0/0 |

**本轮口径自纠（保留，不事后抹平）**：初稿把 KP83 写成"两 pom 删除行总数 0（纯新增）"。
这是我给任务书判据**自行加码**出的更强口径——KP83 原文只禁动四红线版本行。
surefire `argLine` 追加编码参数必然产生 1 行替换，于是自设口径先"违背"、
再被误当成问题。已按原文判据重核并更正。教训：判据必须逐字取自任务书，
自我加码的口径既会制造假违规，也会在真违规出现时被自己的宽松尺放过。
| KP92 双库真连 | 探针 + L2 用例 | MySQL 9.7.0 / PG 18.7 均实际连通 |

### 3.3 失败项（FAIL，已执行但失败，含实际错误）

本轮**终态无 FAIL 用例**。过程中出现并已闭合的失败，附原始错误：

| 轮次 | 原始错误 | 定性 | 闭合方式 |
|---|---|---|---|
| compile r0 | `constructor ListToolsResult … cannot find symbol` | 任务书 D167 | 返回裸 `List<Tool>` |
| mcp r0 | `cannot find symbol: method aliveProcesses()` | 我的 API 记忆错 | 改 `allProcesses()` |
| mcp r1 | `Runtime Client failed to initialize by explicit API call` ×5 | 运行时缺陷 D165 | 新增信道守卫，0 脏行 |
| mcp r2 | `cannot find symbol: variable Target` | 我的 API 记忆错 | `setTarget("System.err")` |
| mcp r3 | `expected: <-32601> but was: <-32602>` | 任务书 D161 | 按实测钉 + 反向钉子 |
| mcp r3 | `expected: <IllegalStateException> but was: <RuntimeException>` | 任务书 D162 | 按实测类型断 |
| mcp r6 | `expected: <app.mcp> but was: <>` | 我的尺错（注解用 `prefix=`） | 改读 `prefix()`，并钉 `value()` 为空这一事实 |
| mcp r6 | `全套源码连 jackson2 都没出现过` | 我的反向尺错 | 改运行期 `getMapper().getClass()` |
| mcp r6 | 暴露守卫 4 处命中 | 注释/字符串里的"提及"被判"使用" | 抽共享剥离尺 `GuardSourceScanner` |
| mcp r6 | `TestClassNamingGuardTest 携带前代包声明` | 守卫命中自身（同族第 5 次） | 被禁串一律拼接构造 |
| mcp r7 | `cannot find symbol: method getValidator()` | 我的 API 记忆错 | javap 实测 → `getSchemaValidator()` |
| mcp r8 | `剥离尺不得吃掉真实调用` | 我的自测断言 off-by-one | 改计数式断言 |

### 3.4 未执行项（NOT RUN，不得记为通过）

- **KP94 的引用计数三值**（引用数 / 缺件数 / 悬空数）：未脚本化 → 记 **PARTIAL**。
  本文档与状态件已引用 evidence 清单，但"悬空数"未逐值核对。
- **前代 D55 的 81 个测试类**：未在本模块执行，也**不适用**于本代回归口径
  （跨模块隔离由"未改动任何前代文件"的 git 事实保证，而非测试）。
- **`git commit` / `git push`**：NOT RUN（本轮未获提交指示，工作区 8 行变更未入库）。
- **A-48 的处置动作**：R01 轮记 **NOT RUN**（L1 熔断，待裁决），但**风险本身已实测**：
  `git diff` 出现 **3 条** `LF will be replaced by CRLF` 警告（2 pom + application.yml），
  `git check-attr` 显示 D56 两 pom 与 application.yml 均 `text/eol: unspecified`，
  而 D55 同类件是 `text: unset`（点名 `-text` 生效）。
  → **R02 已处置**（§5.1）；且现算发现真实风险面是 **30 件**而非此处所记 3 件——
  警告数只反映"本轮被触碰的面"，不等于"风险面"。

### 3.5 统计口径声明

- 文件数、测试类数、测试方法数、断言数分别统计：10 / 9 / 38 / 未单独计数（不为凑数统计）。
- "绿"的判定只认 surefire 总计行 + 逐类可加性 + 用例数与上一有效轮次一致
  （r9 就是靠最后一条发现误删）。
- 所有 EOL/BOM 结论来自逐字节回读（`ReadAllBytes` 判 BOM，`ReadAllText` 数 CR/LF），
  非文件属性或扩展名推断。

---

## 四、已知边界与遗留事项

### 4.1 已知缺陷与风险

1. **A-48（EOL 改写风险，已实测化）**：影响 3 件（2 pom + application.yml）。
   不处置则他人 fresh checkout 后 `git status` 立即脏，且 diff 里会混入纯 EOL 改动。
2. **D166 孤儿进程**：stdin EOF 后子进程仍 park。`closeGracefully()` 路径已覆盖并验证，
   但外部手工探针必须自行终止。
3. **classpath 逼近上限**：27 942 / 32 767。
4. **D150 可观测性**：未知工具的 `message` 不含请求名（`data` 含），
   多数客户端只打 message 时排障困难。SDK 侧问题，本代只记录不改上游。
5. **子进程不装载 `logback-spring.xml` 是设计选择**：
   代价是每个纯 main 入口都必须自带日志治理（`McpStdioChannelGuard`）。
   若下轮新增同类入口，应复用该守卫，而不是再踩一次。
6. **KP95 两项有意例外**：classpath 件无尾 LF、原始帧件含超长行——
   功能要求，已在状态件 §4 显式登记，未被"全 LF"口径掩盖。

### 4.2 待用户确认或授权（R01 原列 5 项，R02 已裁 3 项，详见 §5）

1. ~~A-48 是否本代处置~~ → **R02 已处置**，且现算风险面远大于原记（§5.1）。
2. ~~A-50 双拼写是否同批修~~ → **R02 已改**，范围须收窄为"仅 D56"（§5.2）。
3. ~~A-51 是否授权联网补 starter~~ → **R02 已联网**，结论是"可得但不引入"（§5.3）。
4. `git commit` / `push` → **R02 裁决不执行，交用户**；`core.quotepath` 仍未复原。
5. A-49 审计落点、A-52 / A-53 / A-54 → 两轮均按不扩面处置，仍待裁。
6. **R02 新增待裁**：D56 余 22 件 + D55 侧 23 件 EOL 未覆盖面；D172 进程泄漏修复；
   D171 跨代回归与"前代证据不可变"的机制冲突。
### 4.3 后续建议

1. 先裁 A-48 再提交，否则提交内容本身带 EOL 噪声。
2. 补 KP94 的引用计数脚本，把 PARTIAL 转 PASS。
3. A-53（MCP ↔ ToolCallback 映射层）单独立代，先出设计再动代码。
4. `GuardSourceScanner` 的剥离尺可上移为跨代共享测试支撑，
   本代已出现"同一把尺写两份"的真实风险（我在两个守卫里各写了一次，靠自测才发现）。
5. 本代 38 枚中 L3 占 17 枚——守卫密度偏高是刻意的：本代最大风险不是功能跑不起来，
   而是"看起来跑起来了"（假指向、假绿、口径混用）。

---

## 五、R02 增补：五项裁决执行后的质量结论变更

详证：`r02-adjudication-execution.md`、`process-leak-probe-R02.md`、
`d55-evidence-refresh-R02.diff` / `-hashes.txt`、`mvn-r02-final.txt`、`mvn-d55-crossgen.txt`。

### 5.1 A-48（DONE）——原记范围被证明偏小一个数量级

| 尺 | R01 所记 | R02 现算 |
|---|---:|---:|
| `git diff` 行尾警告 | 3 条 | 处置前 3 → **处置后 0** |
| D56 风险件（纯 LF + `text: unspecified`） | 隐含 3 件 | **30 件** |
| 处置后余量 | — | **22 件**（sql 11 / js 4 / html 2 / json 2 / css 1 / yml 1 / example 1） |
| `.gitattributes` | 7107B / 86 行 | **10277B / 122 行 / CR=0** |

关键教训：**警告数只反映"被触碰面"，不反映"风险面"**。
处置沿用前代点名惯例（`-text` 而非 `text eol=lf`），并补三条原清单没有的对象：
`logback-spring.xml`（本代守卫含其字节级断言）、`d56-table-fixtures/**`
（与前代 `d55-table-fixtures/** -text` **完全同构**——前代复制了夹具却没复制保护）、
以及扫描盲区 **`.gitattributes` 自身**（它若被转 CRLF，交付文档里以它字节数入册的断言全部失真）。

### 5.2 A-50（DONE，范围修正）——前置断言拦住一次跨代误伤

原计划全仓改，前置检查写死"命中须为 2"→ 实测全仓 **5 处**，脚本自动中止。
多出 3 处在 D55，其中 **`D55McpBoundaryGuardTest:103` 把 `opanai.java.verison` 钉成了契约**
（`assertTrue(module.contains("opanai.java.verison"))`）——前代守卫把拼写错误固化为断言，
跨代统一会直接红掉前代测试。改为仅动 D56 两处：`dependency:tree` exit 0、
`com.openai:openai-java:jar:4.107.0:compile` 解析正常、占位符残留 0；
两串等长（19 字符）故 pom 字节数不变，diff 干净。

### 5.3 A-51（DONE，结论与预期相反）

两件 starter 联网**确实可得**（jar 各 2431 / 2434 B，空壳聚合件），本代早期
"离线 0/14 故禁点名"的断言被推翻（D170，两处 pom 注释已改写并保留推翻说明）。
最终**既不点名也不引入**，依据全为实测：

- `spring-ai-bom:1.1.8` 已管理全部 14 个 mcp 构件 → 点名是冗余，且破坏版本单点来源；
- 8 个 `AutoConfiguration` **全部** `matchIfMissing=true`（`javap -v` 逐个核）→ 引入即夺装配面；
- 临时引入实测：`dependency:list` 唯一 GAV **256 → 265（净新增 9 件）**，且传递带 `spring-boot-starter:3.5.15`。

反向事实修正一处想当然：starter 传递树内 webmvc/tomcat/jetty/netty **命中 0**，
即默认 STDIO 不开端口；带监听面的是 `-server-webmvc` / `-server-webflux`。
**冲突点在装配面归属与依赖闭包，不在端口。**

诚实声明：带 starter 跑 `clean test` 得 38/0/0，但 D56 无装载主上下文的用例，
自动配置从未被激活——**该绿不构成"引入安全"的证据**。原计划补上下文对照实验，
因单次工具超时未取到输出，记 **NOT RUN**，未冒充完成；决策依据改用字节码级证据。

### 5.4 D55 跨代回归（PASS，但暴露机制级冲突）

`Tests run: 700, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS；
基线现采 D55 test java 83 / `*Test.java` 81 ✓ 与历史一致
→ **R02 的 `.gitattributes` 追加与 D56 pom 改动未影响前代任何用例**。

副作用（本轮我造成、原未预料，D171）：porcelain 由 8 行跳至 **22 行**，
13 个前代证据件被 D55 测试自身重刷。逐件定性：4 件 jsonl 为**纯追加**（删除 0 行，合规）；
9 件为**重刷**（时间戳 / 随机 draftId / JSON 键序），其中 `concurrency-approval.json`
出现 `CN-04 final=REJECTED → APPROVED`——并发胜负本身非确定，该用例断言未锁结果，
说明前代此证据**不可逐字复现**。

处置遵循"信息只追加不抹除"：diff 全量归档（26169B / 246 行）+ 13 件重刷态 SHA 入册，
再 `git checkout -- docs/evidence/D55/` 还原 → 复验 porcelain 回 **9 行**、D55 证据树改动 **0**、
`git diff --stat` 输出为空。由此得约束：**跨代回归与"前代证据不可变"在当前测试设计下互斥**，
常态化前需先给证据写出件加仅追加或可指定输出路径的开关。

### 5.5 D166 → D172：定性由"使用边界"升为"测试链路缺陷"

清理孤儿进程时实测 5 个 `com.zl.d56.mcp.McpLocalServerMain` 驻留
（两次 CPU 采样间隔 6 s，增量≈0）：手工探针 2 个 + **surefire fork 3 个**。
原记只说"手工探针 EOF 后不退出"，定性偏轻——**跑一轮测试即泄漏 OS 进程**。
已按命令行精确匹配终止；用户环境 3 个 java（Nacos / IDEA BuildMain / IDEA RemoteMavenServer36）
未触碰，其中 pid 4620 的时刻与形态极易误判为本轮 Maven 进程，是靠读完整命令行排除的——
**按进程名或启动时间杀进程会误伤用户环境**。修复方案 A/B/C 已列，本代未动代码
（牵动 DoD-1 已钉的关闭语义，且不在本轮裁决范围）。

### 5.6 本轮新增偏差

| ID | 内容 |
|---|---|
| D168 | `.gitattributes` 注释写出字面警告串 → 污染自有计数尺（自触发同族第 6 次）；尺改匹配 `^warning:` 前缀 |
| D169 | 前代守卫把 `opanai.java.verison` 钉为契约 → 属性名不可跨代统一 |
| D170 | "离线 0/14"被联网实测推翻，两处 pom 注释已改写并保留说明 |
| D171 | 跨代回归重刷 13 个前代证据件，与"证据不可变"机制冲突 |
| D172 | 测试链路泄漏 MCP 子进程 3 个（D166 定性升级） |

### 5.7 两处口径自纠（本报告自身的错误，不抹平）

1. **KP83 自我加码**：见 §3.2 末"本轮口径自纠"——判据须逐字取自任务书，加码会造假违规。
2. **跨口径相减**：我曾写"GAV 由 257 增至 265、净新增 8 件"，而 257 是 `build-classpath` 尺、
   265 是 `dependency:list` 尺，两者不可相减。正确读法：list 尺 256→265 差 9；
   classpath 尺 A 态 **257 条 / 27 927 字符**，与变更前基线 `Compare-Object` **差集 0**
   → 本轮 pom 改动零依赖增减，"零版本漂移"结论**依然成立且已复验**。

### 5.8 R02 终态与质量结论

| 项 | 值 |
|---|---|
| D56 全量回归 | **38 / 0 / 0 / BUILD SUCCESS**（`mvn-r02-final.txt`，注释更正后复跑） |
| D55 跨代回归 | **700 / 0 / 0 / BUILD SUCCESS**（`mvn-d55-crossgen.txt`） |
| `.gitattributes` | 10277B / 122 行 / CR=0，点名件 `text: unset` 6/6 |
| 根 pom / 模块 pom | **10185B / 10793B**，XML 合法性通过，CR=0 |
| porcelain | **9 行**（4 M：`.gitattributes` + 2 pom + yml；5 ??：mcp 包、test 树、evidence\D56、proj_docs 两件） |
| git 写 | **零 commit / 零 push**，HEAD `415b457`，D138 授权两轮均未行使 |
| KP 状态 | KP94 仍 **PARTIAL**；A-48 由待裁转 DONE；无新增 KP |

**总体结论**：R02 后 D56 三项需求仍全 DONE，跨代兼容性首次获得实测支撑（700 枚）。
质量短板集中在两处非功能面：**测试链路进程泄漏（D172）** 与
**跨代回归改写前代证据（D171）**——均为本轮新暴露的机制问题，不是本轮引入的回归。
建议下代优先解 D171（使跨代回归可常态化），再解 D172。
