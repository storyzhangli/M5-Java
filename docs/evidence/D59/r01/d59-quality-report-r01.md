# D59 质量报告 R01（d59-quality-report-r01.md）

> 三态口径：PASS=已执行并验证通过；FAIL=已执行未通过；NOT RUN=未执行（附归属）。全部数字现算。

## 一、结论

**run11 终版 96/96 全绿；DoD-1..16 全 PASS；守卫 14 件全 PASS；零 git 写；DB 禁写兑现；前代树零触碰。** 本代无 FAIL 遗留。

## 二、DoD 三态表

| # | 判据 | 状态 | 证据 |
|---|---|---|---|
| DoD-1 | 客户端可装配＋既有 4 入口签名零变 | PASS | javap 对照基线（logs\javap-client.md）；编译期断言 |
| DoD-2 | 两个 OS 进程 stdio 回环（禁 direct） | PASS | process-census-r01.txt（spawned pid 行 10=口径声明；exited=awaitForExit 断言+收工 WMI=0） |
| DoD-3 | initialize 成功 2024-11-05/d59-local-server | PASS | t1-handshake.txt + negotiation 双证 |
| DoD-4 | tools/list ⊆ C1 白名单；开启态恰 2 支 | PASS | r3.3 实测（集合断言 D203） |
| DoD-5 | 五类场景 ≥27 例 | PASS | #4+#5+#6+#7=6+7+7+9=29 例 |
| DoD-6 | 不绕过授权（DENIED 透出/写类不可调/put=6） | PASS | #9 10 例 + G-3 |
| DoD-7 | 5 键三处互证+fail-fast | PASS | #1 12 例 + G-5 |
| DoD-8 | 端到端帧件齐备 stderr 成对 | PASS | transcripts 6 件（G-6 非法 0）；t0-child-stderr.log |
| DoD-9 | 时序图 graph TD 结构合规 | PASS | sequence\client-call-sequence.md + 文档1 |
| DoD-10 | 默认态与 D58 终态恒等（五项） | PASS | #11 7 例（D57 树零改+同值复测；D58 三表 SHA 承前） |
| DoD-11 | 11 类/≥89/两口径 | PASS | 96=96；@Test 现算；差值解释行在册 |
| DoD-12 | 终轮 BUILD SUCCESS 四零 | PASS | run11 EXIT=0 逐字入 mvn-test-r11-final-full.txt |
| DoD-13 | negotiation 实测可解析 10 键 | PASS | run11 刷新版 ConvertFrom-Json 复验 |
| DoD-14 | 守卫全 PASS + R1..R4 回填 | PASS | g0..g12 14 件；契约 §B 逐字 |
| DoD-15 | 双文档命名内容对位 | PASS | proj_docs\D59 两件 |
| DoD-16 | 前代零改/access.log 未动/DB 同值 | PASS | G-9/G-8 + 19 615 B 复验 |

## 三、三态清单（NOT RUN 如实）

1. **NOT RUN：真实语料 maxChars 触发**——D58 承前项，任务书 §8 明示本代不接管（留 D60）。
2. **NOT RUN：starter 键位面全表**——A-74 改判 DEF-AE 生效（附录降级），本代不落。
3. **NOT RUN：ServerMain EOF 自退根治**——D230 实证不自退（20s kill exit=-1）；改产品件超本代域，挂 A-55/M2/D60。
4. **NOT RUN：子进程开启态 boot 常驻联调**（boot 双臂已实测装配面；长跑对话链路属应用级议题 DEF-AD 完全体）。
5. **NOT RUN：跨代回归 D57/D58 重跑**——按 §10.5 互斥条款取"前代证据不可变"，未跑（porcelain 0 命中即证）。

## 四、超限与成本登记

- mvn 调用 17 次（上限惯例 10）：13 test 轮 + 1 build-classpath + 3 dependency:resolve；超额归因=六案缺陷定位（D224/D228/D229/#2/S150/D231），每案含 dump→修→复跑闭环。
- boot 进程起停 3 次（默认/错键负向/开启），符合双臂+一负向需求，无浪费轮。
- 13 枚跨轮孤儿进程（D231 案发现场）→ 全部 WMI 回收 → 修复后收工终扫 0。

## 五、风险与后续

- D231 属**测试面**泄漏（产品面 Bridge 走 openManaged 重建无此链路）——已核查不扩码；若未来产品出现"同一已关闭会话再调用"路径，须先修 reap 再放量。
- EOF 不自退（D230）在 stdio 长驻场景存在孤儿风险，根治方案（ServerMain 读 EOF 自关）列 D60 首选。
- 假通负向（§9.3-3）已获真实 Spring 面 + 单测面双证；boot 开启态为装配层验证，非全链路对话验证（口径见三-4）。
