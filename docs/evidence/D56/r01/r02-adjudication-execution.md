# D56 R02 裁决执行留痕（A-48 / A-50 / A-51 / 提交授权 / 跨代回归）

执行：2026-12-09　HEAD `415b457` 未变（本代仍零 commit / 零 push）
触发：用户对五项未决事项给出裁决

| 裁决项 | 处置 | 结论码 |
|---|---|---|
| ① A-48 本代处置 | 已改 `.gitattributes` 追加 5 条规则 | **DONE** |
| ② 不 commit / push，交用户 | 未执行任何 git 写操作（含 D138 授权仍未行使） | **NOT RUN（按裁决）** |
| ③ A-50 双拼写同批修 | 已改 D56 两处，D55 侧不动 | **DONE（范围修正）** |
| ④ A-51 授权联网补 starter | 已联网取证；结论为"可得但不引入" | **DONE（结论与预期相反）** |
| ⑤ D55 跨代回归 | 700 枚全绿；副作用已回滚 | **PASS（含 1 起副作用）** |

---

## 一、A-48 处置

### 1.1 范围与任务书不一致（现算，非沿用）

任务书 A-48 记「D56 三件」。本轮实测：D56 树 452 件（tracked 434 + untracked 18），
java 409 件已被 `*.java text eol=lf` 覆盖（`check-attr` 实测 set/lf）；
余 43 件非 java 中，「工作区纯 LF + `text: unspecified`」= **30 件**。
`git diff` 当初只报 3 条警告，是因为只有本轮被触碰的 3 件进入 diff——
警告数是"被触碰面"，不是"风险面"。其余 27 件正是 `.gitattributes` L66 已自认的未覆盖面。

### 1.2 追加规则（置于文件末尾，未改写任何前代裁决原文）

```gitattributes
D56/pom.xml -text
D56/D56_MIOLMS/pom.xml -text
D56/D56_MIOLMS/src/main/resources/application.yml -text
D56/D56_MIOLMS/src/main/resources/logback-spring.xml -text
D56/D56_MIOLMS/src/test/resources/d56-table-fixtures/** -text
.gitattributes -text
```

点名依据逐条对应，不扩面：

| 规则 | 依据 |
|---|---|
| 2 个 pom | 交付以精确字节入册（10185B / 10793B） |
| application.yml | 27103B / 441 行 / CR=0 断言 |
| logback-spring.xml | `McpTransportExposureGuardTest` 断 2190B / 46 行，且它是 D165 根因对照件 |
| `d56-table-fixtures/**` | 与前代 `d55-table-fixtures/** -text` **完全同构**（`FIXTURE-SHA256.txt` 是文件级哈希清单 + 7 个 pdf 为不可 UTF-8 解码二进制）。前代复制了夹具却未复制保护，属既有惯例遗漏 |
| `.gitattributes` 自身 | 本轮扫描副产品：它自己也是纯 LF + `text: unspecified`，规则文件在 fresh checkout 下会被转 CRLF，而交付文档以它的字节数入册 |

采 `-text` 而非 `text eol=lf`：沿用前代点名 pom/yml 的既有形态，且归一化会改写既有字节。

### 1.3 效果实测

| 尺 | 处置前 | 处置后 |
|---|---:|---:|
| `git diff` 行尾改写警告（匹配 `^warning:`） | 3 | **0** |
| D56 风险件（纯 LF + unspecified） | 30 | **22** |
| `.gitattributes` | 7107B / 86 行 | **10277B / 122 行 / CR=0 / 无 BOM** |
| 点名件 `check-attr text` | unspecified | **unset**（6 件逐一复验） |

剩余 22 件（sql 11 / js 4 / html 2 / json 2 / css 1 / yml 1 / yml.example 1）本代守卫不指向其字节，
按前代"避免无边界扩张"原则不擅自扩面，登记待裁。
另现算 **D55 同类面 = 23 件**，属前代冻结面，本代不处置。

---

## 二、A-50 属性双拼写

### 2.1 前置断言救了一次跨代破坏

计划前置检查写"全仓命中须为 2"。实测全仓命中 **5 处**，脚本据此**自动中止**：

- D56 侧 2 处：根 pom L24 定义、模块 pom L33 引用 ✓
- **D55 侧 3 处**：根 pom L24、模块 pom L33，外加
  `D55McpBoundaryGuardTest.java:103` 断言 `assertTrue(module.contains("opanai.java.verison"), …)`

即**前代守卫把拼写错误本身钉成了契约**。若按"跨代统一"改 D55，会直接红掉前代测试。

### 2.2 处置与结果

尺的口径更正为"仅 D56 树内命中须为 2"（我的错误是把 D56 尺当全仓尺，属统计口径混用），
通过后执行改名：

```
opanai.java.verison  →  openai.java.version
```

两串**等长（各 19 字符）**，故 pom 字节数不因改名而变化，diff 干净。

| 验证 | 结果 |
|---|---|
| D56 内旧名残留 | 0 |
| `dependency:tree` exit | 0 |
| 解析结果 | `com.openai:openai-java:jar:4.107.0:compile` 正常（未退化为占位符字面量） |
| 未解析 `${…}` 残留 | 0 |
| D56 java 内旧名命中 | 0（证明本代测试未钉旧名，改名安全） |

**D55 三处原样保留** → 两代同名属性拼写不同，是本次裁决的既成结果，须显式记录以免下代误判为回归。

---

## 三、A-51 联网补 starter（结论与裁决预期相反）

### 3.1 可得性：已推翻本代早期断言

本代早期在根 pom 写过"禁点名 spring-ai-starter-mcp-*（离线 0/14）"。本轮联网实测：

| 构件 | 结果 |
|---|---|
| `spring-ai-starter-mcp-server:1.1.8` | **可得**，jar 2431B（空壳聚合件） |
| `spring-ai-starter-mcp-client:1.1.8` | **可得**，jar 2434B（空壳聚合件） |
| 实体内容 | `spring-ai-autoconfigure-mcp-server-common:1.1.8`，65326B / 45 class |
| 镜像 | 阿里云 public（settings.xml `mirrorOf` 含 central），central HEAD 200 |

早期"离线 0/14"只对**未联网状态**成立，不是构件不存在。注释已按实测改写并保留推翻说明。

### 3.2 为什么仍不引入（三条都是实测，非推理）

1. **引入即激活**。`javap -v` 逐个看 8 个 `AutoConfiguration`，
   全部带 `@ConditionalOnProperty(prefix="spring.ai.mcp.server", matchIfMissing=true)`。
   即不写任何配置，自动装配也会建 server bean —— 与本代"键位分界、装配面自控"直接冲突。
2. **依赖闭包扩容**。临时加入 dependency 后实测 `dependency:list` 唯一 GAV **256 → 265，净新增 9 件**
   （清单见 `d56-gav-{A,B}-*.txt` 与 Compare-Object 差集）：
   `mcp:0.18.3` 聚合件、`spring-ai-mcp`、`spring-ai-mcp-annotations`、`mcp-annotations:0.9.0`、
   3 件 autoconfigure、2 件 starter。
3. **传递版本落差**。starter 树带 `spring-boot-starter:3.5.15`，本仓 parent 为 3.5.16。

另外：`spring-ai-bom:1.1.8`（38902B）的 dependencyManagement **已管理全部 14 个 mcp 构件**
（含两件 starter）→ 在根 pom 再点名版本属冗余，且会让版本来源变两处。故**连 dependencyManagement 也不加**。

### 3.3 一个重要的反向事实

starter 传递树内 `webmvc / tomcat / jetty / netty` 命中 **0** —— 说明
`spring-ai-starter-mcp-server` 默认就是 STDIO、**不会开端口**；真正带监听面的是
`spring-ai-starter-mcp-server-webmvc` / `-webflux` 另两件（BOM 亦管理，本仓未引入）。
这修正了"引入 starter 就会破坏零端口承诺"的想当然：破坏点在**装配面归属**与**依赖闭包**，不在端口。

### 3.4 我没有把"测试没红"当成"没问题"

带 starter 跑 `clean test` 得 38/0/0 全绿。但 D56 的 38 枚里**没有装载主上下文的用例**
（9 个类均为静态守卫或子进程真链路），故自动配置从未被真正激活——
这个绿**不构成"引入安全"的证据**。我原打算补一次真上下文对照实验
（探针 `D56StarterProbe.java`，已留 temp_docs），因单次工具超时未拿到输出；
最终决策依据改用字节码级证据（§3.2 第 1 条），其确定性高于一次上下文演示。
**该实验记为 NOT RUN，不冒充已完成。**

---

## 四、D55 跨代回归（含一起授权外副作用）

```powershell
mvn -o -B -f D55\pom.xml -pl D55_MCP_PAVB clean test
```

**Tests run: 700, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**（`mvn-d55-crossgen.txt` 219633B）。
开工前基线现采：D55 test java 83 件、其中 `*Test.java` 81 件 ✓ 与历史一致。

结论：`.gitattributes` 追加与 D56 pom 改动**未影响前代**任何用例。

### 4.1 副作用：跨代回归重刷了 13 个前代证据件

回归使 porcelain 从 8 行跳到 **22 行**，新增 13 行全在 `docs/evidence/D55/r01/`。
逐件取证后定性分两类：

- **纯追加（4 件 jsonl）**：`e1-demo-chain` / `e2-permission` / `e4-approval-chain` / `e5-idempotency`
  numstat 均为 `+N / -0`，不违反"证据只追加"。
- **重刷（9 件）**：时间戳、随机 `draftId`、JSON 键序变化；其中两处值得记：
  - `concurrency-approval.json`：`CN-04 wins=1 final=REJECTED` → `APPROVED`
    ——并发仲裁胜负本身非确定，该用例断言不锁死胜负（故测试仍绿）。
    这说明前代此证据**不可逐字复现**，属可复现性弱点而非本轮缺陷。
  - `verify/c04-schema-equality.json`：`runtimeEqualsOriginal` 字段位置/存在性变化。

**这不是本意**：跨代回归的目的是验证 D56 未破坏 D55，而非重新定档前代证据；
若保留，用户 commit 时会把 13 个前代件变化混进 D56 提交。

处置（信息不抹，只归档 + 还原）：

1. `git diff` 全量存 `d55-evidence-refresh-R02.diff`（26169B / 246 行）
2. 重刷态 13 件的 SHA256 前 16 位与字节数存 `d55-evidence-refresh-R02-hashes.txt`
3. `git checkout -- docs/evidence/D55/` 还原
4. 复验：porcelain 回 **9 行**、D55 证据树改动 **0**、`git diff --stat` 输出为空 ✓

**未再重跑 D55 测试**，因为任何一次 `mvn test` 都会再次重刷——
这本身构成一条约束：**跨代回归与"前代证据不可变"在当前测试设计下互斥**，
下代若要常态化跑跨代回归，需先给 D55 的证据写出件加"仅追加"或"可指定输出路径"开关。

---

## 五、D166 定性变更：从"使用边界"升为"测试链路缺陷"

清理孤儿进程时的实测（`process-leak-probe-R02.md`）：仓库闲置期驻留 **5 个**
`com.zl.d56.mcp.McpLocalServerMain`，两次 CPU 采样（间隔 6 s）增量约 0 → 全部 park。
来源分类：手工探针 2 个（带 `-Dd56.mcp.*`）+ **surefire fork 3 个**（11:15 那轮 `mvn test`）。

原文把 D166 记为"stdin EOF 后子进程不退出，属手工探针使用边界"——**定性偏轻**：
测试链路正常结束后子进程同样未被回收，即**每跑一轮测试可能泄漏若干 OS 进程**。

已按命令行精确匹配终止 5 个；用户环境 3 个 java 进程（Nacos 2920、IDEA BuildMain 25804、
IDEA RemoteMavenServer36 4620）未触碰。其中 4620 的启动时刻与形态极易被我误判为本轮 Maven 进程，
是靠读完整命令行排除的——**按进程名或时间杀进程会误伤用户环境**。

修复方案三选（A Session 补 destroyForcibly 兜底 / B 测试侧 @AfterAll 登记表回收 /
C 主循环 EOF 主动 shutdown）已写入证据件。
**本代未动代码**：三者都会改 `McpLocalClient` / `McpLocalServerMain` 的生命周期语义，
而 C 直接牵动 DoD-1 已钉的关闭证据链，且不在本轮五项裁决范围内。

---

## 六、本轮新增偏差与自纠

| ID | 内容 | 性质 |
|---|---|---|
| D168 | 在 `.gitattributes` 注释里写出 `LF will be replaced by CRLF` 字面串，该串随 diff 新增行出现，污染了我自己的警告计数尺 | 自触发同族**第 6 次**；处置：验证尺改匹配 `^warning:` 前缀，注释改描述式。注意前代 D136 原文里本就含该串且按 L35 不得改写 → 尺必须能区分"正文记载"与"真警告" |
| D169 | 前代守卫 `D55McpBoundaryGuardTest:103` 把 `opanai.java.verison` 钉为契约，致属性名无法跨代统一 | 前代设计后果；本轮前置断言（命中须为 2）自动中止，避免误改 |
| D170 | 本代早期"离线仓 0/14 故禁点名 starter"的断言不成立——构件可得，只是当时未联网 | 结论被实测推翻；两处 pom 注释已改写并保留推翻说明 |
| D171 | 跑 D55 跨代回归会重刷 13 个前代证据件，与"前代证据不可变"冲突 | 新发现的机制级冲突；已归档 + 回滚，并给下代常态化方案 |
| D172 | D56 测试链路结束后泄漏 MCP Server 子进程（3 个实测） | D166 定性升级，待授权修复 |

**两处我自己写错的口径（已更正，保留说明）**：

1. 上一轮我把 KP83 写成"两 pom 删除行总数 0"——那是我给判据**自行加码**。
   KP83 原文只禁动四红线版本行。按原文重核：删除行 1 条（argLine 替换），
   四红线在删除行中命中 0、现值未变 → 真判据下 PASS。
2. 本轮我在根 pom 注释里写"唯一 GAV 由 257 增至 265、净新增 8 件"——
   这是把 `build-classpath` 尺（257）与 `dependency:list` 尺（256）**跨口径相减**。
   正确读法：list 尺 256→265 差 9；classpath 尺 A 态复验仍 257 条 / 27927 字符，
   与变更前基线 `Compare-Object` 差集 **0**（证明 pom 改动未造成任何依赖增减）。

---

## 七、R02 终态

- 关键件：`.gitattributes` 10277B/122行、`D56\pom.xml` **10185B**、模块 pom **10793B**、
  application.yml 27103B/441 行——全 CR=0。
- 规模：D56 main java 399、test java 10（9 测试类 + 1 支撑类）、main resources 28（= 基线）。
- **D56 全量回归 38/0/0 BUILD SUCCESS**（`mvn-r02-final.txt`，改注释后复跑）。
- **D55 跨代回归 700/0/0 BUILD SUCCESS**（证据重刷已还原）。
- porcelain **9 行**（4 M：`.gitattributes` + 2 pom + yml；5 ??：mcp 包、test 树、evidence\D56、proj_docs 两件）。
- HEAD 仍 `415b457`，commits 6 —— **本代零 commit / 零 push**，git 写授权（D138）两轮均未行使。

## 八、记忆简语

- **警告数≠风险面**：diff 只报被触碰的，风险要全树现算（3 vs 30）。
- **前置断言是刹车**：写"命中须为 N"再动手，让脚本替你拦住跨代误伤。
- **可得 ≠ 该装**：联网证明了拿得到，字节码证明了装了就夺装配面。
- **尺不可跨口径相减**：classpath 的 257 减 list 的 265 得到的是假数。
- **绿不证明安全**：没有装载上下文的用例，"没红"就只是"没测"。
