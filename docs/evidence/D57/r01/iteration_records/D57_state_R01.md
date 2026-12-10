# D57 状态件 R01（iteration_records/D57_state_R01.md）

> 代际归属：M5-Java / D57「暴露设备查询 MCP Tool」（2026-12）。
> 体例：D56 state 同构六部；数字断言全部收工现算（KP114），禁抄本 trace 任何早期值。

## 一、代际坐标

| 项 | 值 |
|---|---|
| 仓库/模块 | `AI-Learning-one\M5-Java` / `D57\D57_MCP_Tool_EEQ`（包根 `com.zl.d57`） |
| 锚 commit | `b17b7bb`（"D57 项目基础骨架"，commits=8，未 push） |
| 收工态 | **未 commit（L1 红线，留用户裁决）**；porcelain=**18** 行（R01 面 8 行 + R02 裁决执行面 10 行：`.gitattributes`/D56 模块 4 件/D56 state/移动 2 件(D+??)/新测试件??） |
| 主题 | 设备查询 MCP Tool 经 MCP 委派暴露（业务逻辑不动、不绕过原有授权） |

## 二、变更面清单（主码 5 + 测试 12 + 证据/文档件）

| 件 | 类型 | 收工值 |
|---|---|---|
| `mcp/McpPrincipalBinding.java` | 新增 | 3538B（目标 ≤3500B，超 38B 注释密度，如实登记） |
| `mcp/DeviceStatusMcpTool.java` | 新增 | 11433B（目标 ≤9000B，超 2433B，同上） |
| `mcp/McpLocalServer.java` | 改 | 10451B：四参 `start` 重载（D183 装配外移）+ 三参入口拒启守卫 + deviceSpec 条件装配 |
| `mcp/McpLocalProperties.java` | 改 | 12228B：DeviceTool 四键（enabled/bindUserId/bindTenantId/bindSessionId）+ resolve + getter |
| `resources/application.yml` | 改 | **28380B/453 行**（437→449 device-tool 段 G-6 双键；R02 +4 行 D174 证据路径注释=A-65） |
| **R02 面（A-61）** D56 模块 | 改4+增1 | `McpLocalClient.java`（reclaimStrays/scanStrayPids/resolveShell/closeAndReclaim/双常量同源）、Integration+Shutdown 测试类级兜底、NamingGuard 9→10/10→11、**新 `McpSubprocessLeakReclaimTest`(4 例)**；D56 终账 **42/42 全绿（r02e）+OS 零残留** |
| **R02 面（A-59/60）** 仓库 | 改+移动 | `.gitattributes` 122→127 行五条点名（check-attr 五件 unset+对照件 set）；D56 双文档平铺→`proj_docs\D56\`（引用 3 处修正，悬空 0） |
| `src/test/java/com/zl/d57/mcp/` | 新建 | 12 件=10 测试类（66 @Test）+2 支撑件（GuardSourceScanner/DeviceToolAssemblyFixture） |
| `docs\evidence\D57\r01\` | 新建 | **29 件/298201B**（contract×1/records×5/logs×14/transcripts×8/run-config×1；R02 增 adjudication 件+run6+D56 五轮日志） |
| `docs\proj_docs\D57\` | 新建 | 双文档 2 件 |

基线零漂移（KP100 收工=开工）：`DeviceStatusTool` `2DB4B76F…`/12305B、`ToolExecutionService` `7759A07F…`/63997B、`ToolInputValidator` `31300D93…`/9335B、根 pom `AEFF84B4…`/10191B、模块 pom `2B82EEA8…`/10783B。

## 三、测试账目（KP110 闭合）

逐类 `@Test` 现算 = surefire `Tests run`（10/10 类全等）：
AuthContext 10 · Contract 6 · Purity 7 · RoundTrip 8 · Negative 8 · SingleSource 5 · SideEffect 4 · TransportGuard 7 · Registry 6 · Naming 5 = **66/66 全绿，0 fail 0 err 0 skip**。
**收工终锚=run6**（`logs/mvn-test-r06.txt`，A-65 yml 四行回补后全量复跑 BUILD SUCCESS；run5=yml G-6 双键返工锚）。

失败史（四码纪律要求如实分列）：
- run1（mvn-test-r01）：18 失败。定性=**测试抄记忆漂移 14 + 夹具表列名错 2 + 尺设计缺陷 2**，主码行为缺陷 **0**。逐案：B2 文案"内"字、SUCCESS/EMPTY 载荷形态（outcome 在 result 对象不在 payload）、b5 绑定形态、H2 声明"禁出现"逐字、G-1 全文尺撞 description 声明（S121）、`executionService.` 变量名、chain 键=剩余量（S122）、"本代仅支持"文案、one_line required=["scope"]、TOOL_DESCRIPTION 常量、真库 device 表不存在/`user_id` 列名、codeArea 扫不到字符串字面量、yml 嵌套键尺。
- run2（mvn-test-r02）：剩 2 失败（H2 逐字替换未命中、required 尺）→ run3 全绿。
- run3（mvn-test-r03）：66/66 全绿（中间锚）。
- **run4（mvn-test-r04）**：5 失败——①操作侧口令填错（`root`，本机实证 `123456`）致 SideEffect 真库臂 4 ERROR；②G-8 尺断言 yml 单键形态、双键返工后过期 1 FAIL。均非主码缺陷。
- run5：66/66 全绿（收工锚）。
- L2：8 用例各自独立装配回环，transcript 8 件留痕（`transcripts/`，run3 态主码落帧；run4/5 仅动 yml 与该尺，L2 线路语义零变，transcript 不回改）。

## 四、§9.5 数字六项三列表（基线/实测/差异原因）

| 断言 | 任务书/前代值 | 本代实测 | 差异原因 |
|---|---|---|---|
| main java 件数 | 399（D56） | **401** | +McpPrincipalBinding +DeviceStatusMcpTool（扫描现算，skipped=0） |
| Controller 件数 | 21 | **21** | 本代零 web 面 ✓ |
| logback-spring.xml | 2190B/46 行 | **2190B/46 行** | 零改动（stdout 纯净性尺） |
| application.yml | 437 行（骨架） | **453 行/28380B** | +12 device-tool（G-6 双键）+4 D174 注释回补（A-65）；D56 441→D57 骨架 437 差 4 行=D174 **已闭环** |
| `spring.ai.mcp` 键 | 0 | **0** | spring 块行段尺机检（TransportGuard） |
| mcp 包件数 / 测试类数 | D56：8 件/9 类 | **10 件 / 10 类（+2 支撑=12 件）** | 本代新增 2 主件；测试族重建为 10 类制（D173 丢失件按 D57 现态重建，非原样搬迁） |

## 五、偏差与缺陷登记（本代执行期新立）

| ID | 内容 | 处置 |
|---|---|---|
| D181 | TES 实测 63997B ≠ 任务书 F-20 记 55718B（porcelain=0 即锚值，出件字节错） | 已登记基线件+契约 §7；KP100 以实测等值判 |
| D182 | ToolOutcome 七值（含 DISABLED）≠ F-19 六值 | 映射表七支穷尽+switch 无 default；契约 §4 |
| D183 | `McpLocalServer.start` 收**已装配委派件**而非任务书 §8.1 推荐的 `ToolExecutionService`——否则 mcp 包代码区必现数据访问类型引用，G-2 尺必炸 | 装配责任外移（调用方/夹具）；契约 §7；委派决策零复制不变 |
| S120 | 基线出件件型（mvn-compile-r01 等）留痕正常登记于基线件 | 在册 |
| S121 | G-1 "schema 文本七禁零出现"与 schema description 自带 H2 字段名声明矛盾 | 改结构面尺（键名+required），description 豁免；契约 §3 |
| S122 | `TOOL_CTX_CHAIN_DEADLINE_MS` 语义=剩余毫秒（TES:355 注释），run1 按时间戳注入 | 测试侧修正；契约 §4 |
| 件型超标 | DeviceStatusMcpTool 11433B/McpPrincipalBinding 3538B 超目标 | 非硬断言，质量报告登记 |
| A-55..A-65 | R01：未拍板项不扩面 | A-55→M1、A-56→通道①、A-57→EMPTY=false、A-58→子集重建、A-62→夹具全内存已按推荐执行 |
| **R02 裁决** | 用户 2026-12-10 拍板六项 | **A-59 DONE**（五条点名+check-attr）／**A-60 DONE**（归位+3 引用修正悬空 0）／**A-61 DONE**（D172 修复：reclaimStrays WMI 通道+closeAndReclaim+4 例验证臂，r02e 42/42+OS 零残留）／**A-63 CLOSED-ACCEPTED**（不回补登记式补偿）／**A-64 CLOSED-DEFERRED**（不建）／**A-65 DONE**（4 行回补+run6 66/66）。待裁册**清零** |
| S123 | Windows `ProcessHandle.Info#commandLine()` 恒空（JDK-812988）→纯 Java 特征扫描假清白 | 改 WMI 通道；r02 轮 L1/L2 炸出+现场孤儿 5 枚活体实证 |
| S124 | `-Command` 嵌套引号穿 CreateProcess 被吃（同样假清白）→改 `-EncodedCommand` base64；且 surefire fork PATH 不含 WindowsPowerShell 目录须绝对路径 | r02c/d 两轮实证，入 D56 主码注记 |

## 六、执行与交付对账

| 预算/资源 | 用量 |
|---|---|
| mvn D57 面 | 11 次（compile1 + test-compile4 + clean test6：r01-r06），预算 10 **超 1 登记**（超因=R02 用户裁决扩面 run6，非返工） |
| mvn D56 面（R02/A-61） | 5 次（r02/r02b/c/d/e，R02 新立预算线 ≤6 达标）；MySQL 连接复用既有面零新增 |
| boot（独立进程启动） | 0（本代判据=L2 进程内回环 8 装配，无 standalone 启动需求，M2 未拍板） |
| MySQL 连接 | 测试内 4 用例 + 收工脚本 2 查；零 DML |
| PG | 零触点（NOT RUN 登记，见 db-reconcile） |
| 模型调用 | 0（本代无 L5 面） |
| git 写 | 0（status/log/rev-parse 只读；commit 留用户，L1） |

交付链：契约件 `contract/device-mcp-tool-contract.md`（schema 逐字嵌入+三哈希，R02 双键 env 表同步）· `run-config.md` · `logs/sdk-signatures.md` · `iteration_records/db-reconcile.md`（run5 收工复测+终态六值）· `logs/surefire-summary-r01.txt`（**run6 终锚**）· transcripts×8 · **`iteration_records/d57-adjudication-r02.md`（六项裁决执行件）** · 双文档（`docs\proj_docs\D57\`）· 质量报告 `iteration_records/d57-quality-report-r01.md`（含 R02 段）。

**遗留移交 D58**：PG 凭据探针核实；~~M2 子进程真链路~~（**D172 已修，M2 前置解锁**——若批 A-55 升级可直接开工）；`ToolOutcome.DISABLED` 真触发臂；Spring 容器装配位（D183 外移后的生产接线，联动 A-64 重开条件）。待裁册：A-55..A-65 **清零**（A-63/64 以 CLOSED 口径结案）。
