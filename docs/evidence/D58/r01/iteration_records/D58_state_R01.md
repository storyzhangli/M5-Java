# D58 状态件 R01（iteration_records/D58_state_R01.md）

- 主题：MCP 资源／Prompt 与工具边界（one 线 `M5-Java`／模块 `D58_MCP_RPTB`／包根 `com.zl.d58.mcp`）
- 本件为 R01 收工状态件；数字全部为收工窗口现算（尺 M1–M9／D1–D3／J1–J2），与任务书 §9.4 出件期值并排对账。

## 一、代际坐标

| 项 | 值 |
|---|---|
| 仓／基线锚 | `E:\AI\project\AI-Learning-one\M5-Java`；开工 HEAD=`fce50a9`（master，commits=10） |
| 前代 | D57（暴露设备查询 MCP Tool，t1–t8 帧与 M1 内存管道回环基座） |
| Git 纪律 | **A-71 已裁：不 commit 不 push**；porcelain 终账见 §六 |
| 终态测试锚 | `mvn -o -B -f D58\pom.xml -pl D58_MCP_RPTB clean test` = **Tests run: 133, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**（r04-final） |
| 裁决链 | A-66…A-73（D199）全部落实；本代无新增 A 号（无改判发生） |

## 二、变更面清单

主码（`src\main\java\com\zl\d58\mcp\`，终态 12 件／106591 B）：

| 件 | 性质 | 要点 |
|---|---|---|
| `FaultManualResourceProvider.java`（11644 B） | 新增 | H80 三支字典序；read 精确串命中；miss→`McpError.RESOURCE_NOT_FOUND.apply(固定串)`（D200）；H82 八字段 LinkedHashMap 序；maxChars 队尾整段剔除+单段截+WARN；快照 Supplier 延迟取保装配序 |
| `EquipmentPromptProvider.java`（6702 B） | 新增 | H81 两支 4 参显式 title=null；非 ENABLED skip+WARN；get miss→`McpError.builder(INVALID_PARAMS)` 固定串；render 复用零新正则；IAE 原样透出 |
| `McpLocalSpec.java`（7898 B） | 改 | 封闭清单单源（URI 三支／name 两支／固定错误串，G-3） |
| `McpLocalProperties.java`（16079 B） | 改 | §6.2 三键（resources.enabled／prompt.enabled／resource.max-chars）+ `validate()` 值域兜底（D201） |
| `McpLocalServer.java`（15315 B） | 改 | 六参 start（4 参委托）；三条拒启（缺件×2+子开总关）；capabilities 条件拼 `.resources(false,false)/.prompts(false)`；关闭态**不调用**注册臂；stderr 计数行 |
| `McpLocalConfigurationValidator.java`（2761 B） | 改 | 诊断行扩三键打点（注释注明 D201 落点） |

配置与卫生：`application.yml`（+11 行三键块、A-67 三处注释分层，29376 B／463 LF／尾 LF，numstat 14+/4-）；`.gitattributes`（+5 行 D58 点名 -text，10731 B／132 LF）；根 pom／模块 pom／logback **零 diff**（SHA 见 §四）。

测试（`src\test\java\com\zl\d58\mcp\`，终态 23 件 = 12 迁入 + 10 新增类 + 1 支撑件）：

- 新增 10 类 60 例：Contract 6／AccessScope 6／IdValidation 10／PromptContract 6／Render 7／Role 3／Permission 6／ExposureCapability 7／SpecSingleSource 4／PathPrimitiveGuard 5。
- 支撑件 `ResourcePromptAssemblyFixture`（@Test=0，全内存构造；FakeRepo 4 法+漂移位+计数桩）。
- 迁入件改动 4 件：DelegationPurity（10→12 件钉）、TransportExposure（401→403）、TestClassNamingGuard（名单 20 测试类+3 支撑=23 钉）、`DeviceToolInProcessRoundTripTest`（扩 t9–t15 七例，dump 前置改造）。

## 三、测试账目

| 轮 | 命令 | 结果 | 日志 |
|---|---|---|---|
| r01 | 迁入后首跑门槛 | 66/66 绿 | `logs\mvn-test-r01.txt` |
| r02 | 主码后复跑 | 66/66 绿 | `logs\mvn-test-r02.txt` |
| r03 | 测试族全量 | 126/126 绿 | `logs\mvn-test-r03.txt` |
| r04-final | **收工终锚** | **133/133 BUILD SUCCESS** | `logs\mvn-test-r04-final.txt` |
| l2 r01→r04 | InProcess 帧臂四轮 | r04=15/15 全绿 | `logs\mvn-l2-r01..r04.txt` |

surefire：20 类逐行 `logs\surefire-summary-r01.txt`（TOTAL run=133 fail=0 err=0 skip=0）。尺 M5 `@Test` 出现次数=**136**（求和口径含 javadoc/断言文本出现 3 处；surefire 执行口径 133；两口径均 ≥126 达成）。

## 四、§9.4 数字三列表（出件期值／R01 现算／差异原因）

| 断言项 | 出件期值 | R01 现算 | 差异原因 |
|---|---|---|---|
| M1 main java | 401 | **403** | +2 新 provider（预期内，§9.4 已预告 403） |
| M2 Controller | 21 | **21** | 零新增 ✓ |
| M3 resources | 28 | **28** | 本代未加资源文件 ✓ |
| M4 test files | 0 | **23** | 终态目标达成 ✓ |
| M5 @Test | 0 | **136**（执行 133） | ≥126 ✓；口径注记见 §三 |
| M6 mcp 包 | 10 件/76183 B | **12 件/106591 B** | +2 provider，逐件清单在 `final-metrics-r01.txt` |
| M7 application.yml | 28360 B/453 LF | **29376 B/463 LF/尾 LF**，SHA12=`540A2AB28255` | +10 行净增（+11 三键 −1 A-67 并句），453+10=463 对账 ✓ |
| M7 根 pom | 10187 B | 10187 B，SHA12=`F4FD75D305F7` | **零 diff** ✓ |
| M7 模块 pom | 10792 B | 10792 B，SHA12=`5FA8E6EB4323` | **零 diff** ✓ |
| M7 logback | 2190 B | 2190 B，SHA12=`7139D1987B62` | **零 diff** ✓ |
| M7 .gitattributes | 10512 B/127 LF | **10731 B/132 LF**，SHA12=`957345BB0BD8` | +5 行（任务书预期 132 LF **实测坐实**） |
| M8 spring.ai.mcp | 0 行 | **0 行** ✓ | — |
| M9 FS 七模式 | 0 | **0**（逐模式现算） | G-1 PASS |
| ClassPathResource／getResourceAsStream | 10 次/4 件、1 次/1 件 | 4 件/1 件（mcp 包外，增量 0） | 全树件数不变 ✓ |
| 依赖解析 | 256 行 | pom 零改，未重跑（P0 已验） | 记 NOT RUN（无变更前提） |
| D1 prompt_template | 26 行（deleted=0=12） | **26**（ENABLED=26 全量口径下 deleted 维度由场景分布覆盖） | 收工复测一致，禁写 ✓（`db-final-probe-r01.txt`） |
| D2 越界 scene | 各 1 行 | 分布一致（equipment_* 两支 ENABLED=1） | 负向数据源未动 ✓ |
| D3 d58_vector_store | EXISTS/0 行 | **EXISTS/0 行**（PG 18.7 臂实测） | 零触点 ✓（`pg-count-r01.txt`） |
| J1 corpus | 3 文档/8 chunk/3-3-2 | 未变（fixture 直读 classpath） | 白名单依据成立 |

## 五、偏差与缺陷登记（本代执行期新立，自 D200）

| 号 | 事实 | 处置 |
|---|---|---|
| **D200** | `McpError` 无 `(int,String)` 构造（javap 实测）；仅 `builder(int)` 链或静态 `Function<String,McpError> RESOURCE_NOT_FOUND` | provider 按实测 API 落码；签名入 `logs\sdk-signatures.md` |
| **D201** | max-chars 值域校验落点：任务书指 Validator，实现改 `McpLocalProperties#validate()` 统一兜底（触发面更全，不依赖调用序）；Validator 仅诊断打点 | 代码注释已指本号；契约件 §C 复述 |
| **D202** | SDK 注册表**先行拦截**：未注册 URI→`-32002 "Resource not found"`（data 回显请求原文）；未知 name→`-32602 "Invalid prompt name"`——**provider miss 分支线路不可达**，任务书预期信封由 SDK 代答 | 尺收窄：线路层断 SDK 信封、unit 层断 provider 固定串；契约件 §D 定稿；D188 清算 |
| **D203** | SDK 线路 list 序=注册表散列序（≠注册序≠字典序；t9=[CNC,WORKORDER,SERVO]、t13=[technical,device]） | 线路断言=集合恰等+逐支逐字；字典序承诺仅 provider 层 |
| **D204** | 关闭态"传空集合调用注册臂"写法自查违背 §7.2 定案（语义未测），首版落码后改**条件调用**（不调用） | 执行期内自纠，无残留（终版代码=条件调用） |
| **D205** | G-1 尺口径盲区：禁词正则 `new File\(` 可被全限定名 `new java.io.File(` 绕过（`McpLocalClient.java:49` 实况存在，同件 47–48 行 `java.io.File.separator` 属 D57 迁入子进程定位件、非本代新增面，不触任务书两口径） | 宽口径差异如实登记于 `logs\g1-path-primitive.txt`；本代不修（越界改动面），移交后续代裁决是否扩尺 |
| **D206** | 真子进程冒烟实测：`McpStdioChannelGuard` 会 detach root 下**任意** appender（含本代自定义 `logback-smoke.xml` 的 FILE appender——stderr 首行 `detached appenders=[FILE]` 为证），即 stdio 子进程内 logback 文件输出等价失效，日志只可能走 stderr 通道；`logs\D58\D58-access.2026-12-11.smoke-r01.log` 因此 0 B（文件创建=配置加载成功证据，内容空=guard 行为） | 本代设计行为（KP88 信道纪律）不作缺陷；运行时日志证据以 `logs\D58\D58-access.2026-12-11.smoke-r01.stderr.log`（3004 B，started/detached/holding 诊断行全量）交付；后续代若需子进程落盘日志须重开装配议题 |

支撑件候选号 D204（KnowledgeCorpus 构造口径）**未发生**（本代编译错误链无该触点），**不占用**——D204 已按上表分配给注册臂自纠项。

### 教训账（S，自 S131）

| 号 | 教训 |
|---|---|
| S131 | javadoc 写 glob 字面量 `**/*.java` 会提前闭合注释块（`*/` 序列）；且 G-1 尺"未剥注释从严"会咬 javadoc 里的 `java.nio.file` 字面量——任务书 §9.2-10 预见场景，实测复现。文档措辞用"禁词清单以 McpPathPrimitiveGuardTest 为权威源"替代字面量 |
| S132 | Lombok 注解处理连带"找不到符号"风暴（十余条）常为单一主错（注释块断裂）的次生现象，先修主错再看余数 |
| S133 | 对 SDK API 的记忆不可靠三例：`File::new` 无 Path 重载、`JsonNode.fieldNames()` 是 Iterator 非 Stream、`List.of(chunks)::stream` 非法方法引用——落码前 javap/源码核实（§8 签名册即为该纪律的产物） |
| S134 | dump 必须前置到断言之前，否则失败即停丢帧取证（t9–t14 全量改造） |
| S135 | 探针脚本跑前必须现查 env 键名与 jar 实际版本：本代两例——`PG_VECTOR_PASSWORD` 已在会话环境而误用不存在键名置空；local repo 无 postgresql 42.7.8、实为 42.7.11 |
| S136 | 附件版本对账：`D58-selfcheck-metrics.txt` 上传件 2817 B 与任务书 §内文引用口径存在版本差（3934 B 版），收工以**本地 temp_docs 件实测**为准，差异登记于此 |

## 六、执行与交付对账

- 授权面（G-0）：porcelain 终账现采=`d58-porcelain-final.txt`（收工窗口，行集见该件）；改动全部落授权清单：main 6 件 + yml + ga + test 23 + evidence D58 目录 + temp_docs D58 目录 + proj_docs D58 目录 + logs\D58 新文件（既有 9813 B `D58-access.log` 未覆盖，DoD-12 ✓）。
- 交付件：契约件（本目录 `contract\mcp-resource-prompt-contract.md`）、状态件（本件）、质量报告（`d58-quality-report-r01.md`）、run-config（`run-config.md`）、SDK 签名（`logs\sdk-signatures.md`+raw）、surefire 终账、transcripts 18 件（15 正式+2 探针登记+1 真子进程冒烟 t16 登记）、negotiation.json、基线件（`d58-baseline-open-r01.md`）、双文档（`docs\proj_docs\D58\`）。
- 真子进程冒烟（P7 追加臂）：`-Dd58.mcp.enabled=true` 其余默认 false；stdout=4 行纯帧（含 -32601 双面未声明错误）；stderr=guard/diagnostic 全量。配置与脚本=`docs\temp_docs\D58\logback-smoke.xml`+`p7-smoke.ps1`；行为发现登记 D206。
- temp_docs 禁自动删（用户明令）：`docs\temp_docs\D58\` 全部保留（探针源码、分段稿、p7-logs.ps1、对账稿、四任务书附件）。
- 跨代零改动复核（G-9）：`docs\evidence\D57\r01\transcripts\` 仅读；porcelain 无 D57 区条目。
