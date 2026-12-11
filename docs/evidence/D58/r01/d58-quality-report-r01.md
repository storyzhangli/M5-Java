# D58 质量报告 R01（PASS／FAIL／NOT RUN 三态分列，DoD-13 口径）

- 现算窗口：2026-12-11 收工。测试终锚=133/133 BUILD SUCCESS（`logs\mvn-test-r04-final.txt`）。
- 本件不以"通过"表述覆盖任何未执行项。

## 一、PASS（实测执行并通过）

| 项 | 证据 |
|---|---|
| 全量测试 23 件/133 例四值齐全（fail=err=skip=0） | surefire 终账（20 类逐行） |
| §9.2 十类新增 60 例全绿（含 G-1 最高门禁 5 例） | 同上 |
| L2 帧 t1–t15 全绿；t15 关闭态五项与 D57 恒等（逐节点/逐帧） | `transcripts\`、l2-r04 |
| t1/t2/t6 与 D57 同名件字节恒等（2009/867/679） | 同上 |
| H83 四类负向错误码定稿（-32002×2 场景、-32602、-32603×2） | 契约件 §D、t11/t12/t14 |
| G-1 FS 七模式 0 + 本代新增件禁词 0 | `logs\g1-path-primitive.txt` |
| G-2 mcp 包数据访问引用 0 | `logs\g2-purity.txt` |
| G-3 封闭清单单源（Spec 外 0 文件） | `logs\g3-single-source.txt` |
| G-4 `spring.ai.mcp` 0 行；pom 双件零 diff | `logs\g4-namespace.txt`、SHA 对账 |
| G-5 三键 yml/Java/测试三处互证 | `logs\g5-env-keys.txt` |
| G-6 transcript 帧行合法（91 帧 0 非法，剥方向前缀口径） | `logs\g6-stdout-clean.txt` |
| G-7 capabilities 声明集=注册集（一一对应+缺件/子开总关三条拒启） | `logs\g7-capability.txt`、ExposureCapability 7 例 |
| G-8 DB 只读承诺（收工复测 26 行/8 principal/PG 0 行，与开工一致） | `logs\db-final-probe-r01.txt`、`logs\pg-count-r01.txt` |
| A-67 落实：`d5[6-8]-protocol` 命中=1（L167 新指向）；negotiation.json 三键+帧 SHA256 实测可解析 | DoD-14、`protocol\negotiation.json` |
| `.gitattributes` 五行追加 132 LF 实测；check-attr yml=unset | `logs\g4-namespace.txt` + 收工 check-attr 原始输出 |
| DoD-1/2/3/4/6/7/9/10/11/12 主体判据 | 契约件+state+本件 |
| **真子进程 stdio 冒烟（P7 追加臂）**：stdout 4 行纯帧零污染；未声明态 `resources/list`/`prompts/list` 线路级 `-32601` 实测；stderr 诊断行 `tools=1 resources=0 prompts=0` | `transcripts\t16-subprocess-smoke-stdout.txt`、`logs\D58\D58-access.2026-12-11.smoke-r01.stderr.log`（行为发现 D206） |

## 二、FAIL

无。

## 三、NOT RUN（未执行，如实分列）

| 项 | 原因与影响 |
|---|---|
| 真子进程**开启态**（resource/prompt=true）运行 | P7 冒烟臂只跑默认关态（ServerMain 关态装配为既有事实；开启态需委派件在位，线路由 M1 回环 t9–t14 全覆盖）；子进程关态 stdout 纯净与 -32601 已实测（PASS 表末行），非本项 |
| max-chars 上限在**真实语料**上触发 | 语料最长正文远小于 6000（J1 实测），真实数据不触发是既定事实；生效性仅由合成夹具验证（超限剔除+截段+WARN） |
| provider miss 分支的线路级触达 | D202 实证线路不可达（SDK 先挡），unit 层验证为唯一可行口径 |
| 依赖解析 256 行复跑 | pom 零 diff（SHA 恒等），复跑无信息增量；如需可自行执行 |
| 跨代回归（D56/two 线） | 任务书未列入本代范围；one 线 D57 证据树零改动已复核（G-9） |
| 能力未声明时 traversal 串混合态 | 关闭态不含 resources 注册面，与 §5.5 恒等承诺重叠域，未单独建帧 |

## 四、风险与后续

- **D205 尺盲区**：`new java.io.File(` 全限定名绕过 G-1 正则——本代迁入件实况存在且不触条款，但**后续若在本代新增面复制该写法将逃逸守卫**；建议后续代扩尺（`new\s+(java\.io\.)?File\(`）并裁决 McpLocalClient 豁免注记。
- **D203 集合尺**：线路序不受服务端控制（散列序），若下游误按序消费清单需知晓契约仅承诺集合。
- **A-55 仍未拍板**（承前代，本代不涉及）。
- prompt_template 越界脏 scene（D192）继续保留为负向数据源，禁修改删除。
