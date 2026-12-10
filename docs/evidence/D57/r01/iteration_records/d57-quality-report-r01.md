# D57 质量报告 R01（iteration_records/d57-quality-report-r01.md）

> 四码纪律：PASS 附命令/输出锚；FAIL 附原文；NOT RUN 不写通过；BLOCKED 给对象。
> 证据锚路径均相对 `docs\evidence\D57\r01\`；测试锚=**run5**（`logs/mvn-test-r05.txt`，66/66 全绿，
> yml G-6 双键返工后全量复跑；run3=中间锚，run4=操作侧口令错+尺过期史见 state §三）。

| KP | 判据 | 码 | 证据锚 |
|---|---|---|---|
| KP97 | 开工基线留痕 | **PASS** | `iteration_records/d57-baseline-open-r01.md`（HEAD b17b7bb/porcelain 0/三件 SHA/双环境变量长度） |
| KP98 | 零依赖变更 | **PASS** | 收工复算两 pom：`AEFF84B4…`/10191B、`2B82EEA8…`/10783B 与开工等值；全程 `mvn -o` 在线解析成功（`logs/mvn-*.txt` BUILD SUCCESS） |
| KP99 | 委派纯度 | **PASS** | `DeviceToolDelegationPurityTest` 7 例绿（G-2 判定原语/G-3 请求属性 API/G-4 数据层 import/G-1 身份清单零复制/execute 单点=1/零监听） |
| KP100 | 原服务零改动 | **PASS** | 三件 SHA 收工=开工逐字（state §二），porcelain 不含 tool 包任何文件 |
| KP101 | schema 三点同源 | **PASS** | `DeviceToolSchemaSingleSourceTest` 5 例绿：磁盘↔rawT1Schema↔schemaJson() 逐字 + 常量引用 + McpLocalSpec 反钉 |
| KP102 | 七禁零出现+清单唯一源 | **PASS（尺修正）** | 结构面尺（S121）：schema 键名/required 无七禁；description 的 H2 声明为契约原文豁免；mcp 包零身份清单复制（PurityTest G-1）。登记于契约 §7 |
| KP103 | 逐态映射方向 | **PASS（七值现态）** | D182：DISABLED 入册→七支穷尽；`DeviceToolNegativePathTest.sevenValueMappingTableIsExhaustive` + EMPTY 双臂（L1+C1+L2 t4）isError=false |
| KP104 | 协议层/业务层不互洗 | **PASS** | L2 t6：-32602+`Unknown tool: invalid_tool_name` 逐字；t2-t5 业务失败全走 result.isError；负向类无一处 assertThrows |
| KP105 | **不绕过原有授权（最高优先）** | **PASS** | B6：四身份键注入仍 4030 且 `ignoredIdentityKeys=[tenantId,deviceScopes,role,userId]` 齐全（L1 双形态：handle 面+直调 execute 面）；B1/B2/B4 三文案逐字复用既有 |
| KP106 | 默认关态行为恒等 | **PASS** | Registry 默认臂=1 件逐字名 + L2 t8 关态线路（tools/list=1、call 设备名=未注册信封）+ 三参/四参双 fail-fast 臂 |
| KP107 | 网络暴露零新增 | **PASS** | TransportGuard：main=401 现算、Controller=21、spring 块行段尺 mcp 键 0、非 stdio 拒启双臂绿 |
| KP108 | 信道纯净分档 | **PASS（L2 档）/ NOT RUN（M2 档）** | mcp 包零 `System.out`（PurityTest）；L2 t1 `assertFramesPureJsonRpc` 全帧纯 JSON；M2 子进程真链路=A-60 未拍板不扩面 |
| KP109 | 副作用对账恒等 | **PASS（MySQL）/ NOT RUN（PG）** | `iteration_records/db-reconcile.md`：四表 before==after、`%device%`=0、principal 8、tenant 列无——测试内真连+脚本双查；PG=本代零触点+凭据未实证（D55 先例同态），不得写通过 |
| KP110 | 用例数账目闭合 | **PASS** | 收工脚本：逐类 @Test 现算 vs surefire 10/10 类等值（10+6+7+8+8+5+4+7+6+5=66），合计=surefire TOTAL 66 |
| KP111 | 测试命名新规 | **PASS** | `TestClassNamingGuardTest` 5 例绿：名单逐字 12 件、零代际前缀、头部归属行 45 行内、d55/d56 零引用、LF/BOM 齐 |
| KP112 | 双向对账脚本化 | **PASS** | 收工脚本三值现算：evidence 磁盘=22 件 165390B vs state §二互等；引用悬空=0（正则截断假悬空 2 处：`schema.json` 为全名 `get_device_status.schema.json` 的片段，实体在 `resources/tools/` 已实证在册）；porcelain=8 行 |
| KP113 | EOL 合规 | **PASS** | 自撰件 32 件（主 5+测试 12+yml+自撰 md 14）全 LF/BOM 0/尾 LF，终检 BAD=0（contract 尾 LF 收工补正入史）；工具输出件（mvn 日志×6/surefire 汇总，Set-Content 产 CRLF）例外注明 |
| KP114 | 数字断言现值化 | **PASS** | state §四六项三列表全齐（401/21/2190B/446 行/键 0/10+12）；本代无一处照抄 399/9-10 |
| KP115 | 禁删令 | **PASS** | `docs\temp_docs\D57\`=**24 件**在册（出件 5 段稿+扫描件+任务书+执行期件全留，含 run4/run5 日志与 DbFinal 探针件），零删除 |
| KP116 | 分类登记 | **PASS** | state §二按「交付物/取证件/临时件/工具输出件」四类分列计数 |

## 主码行为缺陷统计

run1-run5 共 25 个失败/错误用例：**全部为测试侧断言/夹具/尺缺陷或操作侧口令错**
（D181/D182 为任务书出件数字错，非代码缺陷；run4 的 4 ERROR=操作口令填错、1 FAIL=双键返工后尺过期，
均已复正）；**主码行为缺陷 0、修复 0 件**。
（前代同口径参照：D52 run1 十失败全属测试抄记忆漂移。）

## KP112 双向对账（收工脚本现算）

见收工对话输出与 `../../temp_docs/D57/` 探针件；口径：evidence 磁盘件数 vs state §二清单逐名互等、
悬空引用=0、proj_docs=2（+R02 归位的 `proj_docs\D56\` 2 件）、porcelain 终态 **18 行**全在册（state §一）。

## R02 追加段（2026-12-10 用户裁决六项执行，全文见 `d57-adjudication-r02.md`）

| 项 | 码 | 关键复验锚 |
|---|---|---|
| A-59 `.gitattributes` | **DONE** | 122→127 行；`git check-attr text` 五件=unset、对照 java 件=set（误扩防护实证） |
| A-60 D56 文档归位 | **DONE** | 移动 2 件；引用修正 3 处；全仓平铺引用扫描=0；D56 state EOL 保持 |
| A-61 D172 修复 | **DONE** | D56 r02e **42/42 BUILD SUCCESS**；`OS-STRAY-AFTER=0`（开跑前 5 枚跨 JVM 存量孤儿被 @BeforeAll 回收=D172 症状直接反证）；修复四轮史 r02→r02e 日志全入 `logs/d56-mvn-test-r02*.txt`；新立 **S123**（Windows `commandLine()` 恒空假清白）/**S124**（`-Command` 引号穿层被吃→`-EncodedCommand`+绝对路径 fork PATH） |
| A-63 | **CLOSED-ACCEPTED** | logback 2190B/46 行零动维持；登记式补偿落裁决件 |
| A-64 | **CLOSED-DEFERRED** | 零代码；重开条件=装配位议题引用本件 |
| A-65 | **DONE** | yml **453 行/28380B**；**run6=66/66 全绿**（收工终锚改 run6，surefire 10/10 类 EQ 重算入档） |
| KP 复核 | KP110 锚 run6 **PASS**；KP113 R02 新增/改动件 EOL 复扫全净 **PASS**；KP97-98 基线五件 R02 零触点（D56 侧改动不落 D57 基线清单，porcelain M 行互证） |
| 待裁册 | **清零**（A-55..A-65 全数清算；D58 议题移交见 state 尾行，M2 前置随 D172 修复解锁） |
