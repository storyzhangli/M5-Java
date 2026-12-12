# D59 状态件 R01（iteration_records/D59_state_R01.md）

## 一、代际坐标

- 仓：`E:\AI\project\AI-Learning-one\M5-Java`（one 线）；模块 `D59\D59_MCP_CI`；包根 `com.zl.d59`
- 锚：HEAD=`a2ff506`（开工=收工，零 git 写；A-81 不授权 commit/push——已按推荐执行）
- 基线：JDK 21.0.7（`D:\SoftwareInstall\JDK\JDK21`）／Spring Boot 3.5.16／spring-ai 1.1.8／mcp SDK 0.18.3／PowerShell 7 唯一 Shell
- 主题：Spring AI MCP Client 集成——主应用持 `McpSyncClient` 经 stdio 连自拉子进程（两个 OS 进程，禁 direct），只读设备工具经桥接接回对话路径，invokers 单源零扩大，五类场景负向全覆盖
- 收工时间：2026-12-12（run11 终版全绿后）

## 二、变更面清单

主码（4 新 + 4 改）：

1. 新增 `McpClientSessionFactory.java`（会话装配：argv 重建、超时注入、可选 consumer）
2. 新增 `McpDialogToolBridge.java`（对话桥：一次工具调用→`tools/call` 回环；不 import Mapper/DataSource/PO——G-2/S155）
3. 新增 `McpClientDiagnostics.java`（waitForReadiness/spawn 观测）
4. 新增 `McpToolChangeWatcher.java`（toolsChangeConsumer 承载，A-76 默认 false 不装）
5. 新增 `McpClientBridgeConfiguration.java`（A-78 装配位：`@ConditionalOnProperty(dialog-bridge-enabled=true)`，只装能力不装连接，启动期零 spawn——A-79 铁律）
6. 改 `McpLocalClient.java`（重载面，既有 4 入口签名零变——DoD-1 javap 对照）
7. 改 `McpLocalProperties.java`（Client 5 键 + validate 尺3/尺4）
8. 改 `McpLocalConfigurationValidator.java`（启动 validate 挂钩）
9. 改 `McpLocalSpec.java`（客户端常量：默认超时/名/版本）
10. 改 `application.yml`（5 键 + env 双形态；**30 825 B/477 LF 收工现算**）
11. 改 `.gitattributes`（133 行/10 793 B/无 BOM；d59-table-fixtures 点名在册；check-attr unset——G-12）
12. pom **零改**（A-74 已按推荐改判执行=不引 starter，DEF-AE 生效：starter 键位全表降级附录，不落 yml `spring.ai.mcp` 块）

测试（11 类 96 例 + 2 支撑件，全新建 D211）：#1 矩阵 12／#2 生命周期 8／#3 回环 11／#4 断连 6／#5 超时 7／#6 不可用 7／#7 启动失败 9／#8 身份 8／#9 桥权限 10／#10 桥 fail-closed 9／#11 列表变化 9 + `McpClientAssemblyFixture`／`GuardSourceScanner`＋`McpTestServerMain` 支撑。

## 三、测试账目

- 终轮 **run11 = Tests run: 96, Failures: 0, Errors: 0, Skipped: 0／BUILD SUCCESS**（`logs\mvn-test-r11-final-full.txt`）；run8=96/96 恒等复跑
- 两口径恒等（DoD-11）：surefire 96 = `@Test` 现算 96；类数=11；支撑件 @Test=0 不计——差值解释行入 `logs\surefire-summary-r01.txt`
- 轮次史：run1（首跑）／2（中止）／3（28F）／4/4b（x5 修）／5（95+#2 NPE）／6（compilefail）／7（1E=x5.1 贴边）／8（96 全绿）／9（终版+negotiation 落盘）／10（census 批 compilefail）／10b（15/15 reap 验证）／11（终版收口）=13 次 test 调用 + build-classpath 1 + dependency:resolve 3 = **mvn 17 次**（超 10 上限，归因六案排查成本：D224/D228/D229/#2/S150/D231——如实登记）

## 四、§9.4 数字三列表（出件期值／R01 现算／差异原因）

| 件 | 出件期 | R01 现算 | 差异 |
|---|---|---|---|
| application.yml | 29 129 B/461 LF | **30 825 B/477 LF** | 5 键+注释 16 行（本代变更面） |
| .gitattributes | 10 731 B/132 行 | **10 793 B/133 行** | 追加 1 行 d59-table-fixtures（A-79 批） |
| mcp 主码件数 | 12 | **17**（12+5 新） | §11.1 |
| D59 test @Test | 0（D211） | **96/11 类** | 本代自建 |
| logs\D59\D59-access.log | 19 615 B | **19 615 B 未动** | D215 禁覆盖兑现 |
| prompt_template 三值 | 26/12/26 | **26/12/26** | G-8 同值 |
| PG d59_vector_store | EXISTS/0 行 | **EXISTS/0 行** | 禁写兑现 |
| MySQL/PG 版本 | 9.7.0/18.7 | 同 | 零漂移 |

## 五、偏差与缺陷登记（本代自 D220）

- D220 A-74 改判执行（不引 starter，纯自研）／D221 帧字节对账→语义自洽／D222 valueOf(null) NPE 主码修／D223 initialize 受 requestTimeout（SDK 行为实测）／D224 transport 三 unset 态／D225 javadoc 纠偏／D226 #9 前提失实重定形／D227 惰性补连（fail-closed 臂）／D228 McpError null 信封构造 NPE／D229 OneLine scope 必填（x5.4/x5.6/r3.4 修）／**D230** 帧探针三实锤（-32602 wire 信封+data 回显／capabilities 帧级在册／**EOF 不自退**——D57 A-55/M2 同根再证）／**D231** 关闭后调用泄漏+reapStrayD59Children 修（run10 归因→run10b 实证→收工 WMI=0）／**D232** G-1/G-2 域裁定（测试读源豁免）。全文=`records\d59-defect-register-r01.md`。
- 教训账（自 S147）：S147 close→await 恒序／S148 慢兄弟排队触顶模型／S149 await 仅限已 spawn 臂／S150 判别臂 request 带宽带纪律／S151 G-6 前缀口径／S152 探针 exit=-1 与 CLIXML 噪音处置／**S153** 守卫禁词尺自我指涉豁免（注释+断言字面量剥除）／**S154** G-1 归属面=git diff hunk（M 件不扫既有行）／**S155** G-2 尺域从条款语义锚定（桥接五新件）／**S156** boot 键面勘误（`app.mcp.device-tool.enabled` 无 server 段——首传落空反成 §9.3-3 真实 Spring 面负向实锤）。

### 裁决落实对账（§12 八项全按推荐执行）

| 编号 | 处置 |
|---|---|
| A-74 | **已按推荐（改判执行 DEF-AE）**：不引 starter，零 pom 变更，yml 零 `spring.ai.mcp` 键（G-4 键面 0 PASS） |
| A-75 | 已按推荐：复用 `get_device_status`＋invokers 单源；G-3 invokers.put=6 现算；桥接件零第二条通道 |
| A-76 | 已按推荐：consumer 默认 false，`McpToolChangeWatcher` 承载；#11 开启臂实测闭环 |
| A-77 | 已按推荐：5 键位化（G-5 逐键 PASS）；12s 常量降默认值 |
| A-78 | 已按推荐：装配位仅装能力；**容器启动实测双臂**（boot-dual-arm-r01.txt，禁只跑单测兑现） |
| A-79 | 已按推荐：launch=manual，stdio.connections 空映射，启动期零 spawn（boot 日志无子进程证据） |
| A-80 | 已按推荐：G-1 扩尺＋L32 既有行豁免（S154 归属面裁定） |
| A-81 | 已按推荐：**未 commit/push**；收工出 porcelain 对账+manifest |

## 六、执行与交付对账

- DoD-1..16：全 PASS（三态表=`d59-quality-report-r01.md`）。DoD-2 pid 对账（process-census spawned==exited）；DoD-8 G-6 帧 11 行非法 0；DoD-12 run11 逐字入证据；DoD-14 守卫 14 件全 PASS；DoD-16 G-9 porcelain 前代树 0 命中。
- §10.5 跨代回归取舍：**本代未跑 D57/D58 模块**（porcelain 权威口径），前代证据不可变成立。
- 时序图：`sequence\client-call-sequence.md`＋文档1 内嵌 graph TD（DoD-9）。
- 交付：契约（contract\ 正名）＋state＋quality＋manifest＋run-config＋基线件＋14 守卫＋12 轮日志+boot 4 件+帧 6 件+negotiation 10 键版+双文档+§17 终报。
- 遗留（D60 候选）：ServerMain EOF 根治（D230 再证 A-55/M2）／装配位真连接臂（DEF-AD 完全体）／PG 凭据外置／DISABLED 真臂／D205 全限定名裁尺／starter 键位面（DEF-AE 附录若需转正）。
