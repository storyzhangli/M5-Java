# D63 · MCP v5 里程碑判定 R2（按 R4 备选：暂缓定级）

本件修订 R1 判定件 `D63-MCP-v5里程碑判定.md`（原件留档不删）。

**判定结论：MCP 核心路径技术面已达 v5 水准，但本代不予结项定级，改为「条件性冻结·待裁决」。**

改判依据是用户 R4 裁决取**备选**，其定义为"追加 D61 三臂与 T6 写面对账后再定 v5"。
两项追加均已执行，其中三臂并入后暴露出超时面的定标前提失效（4 项 FAIL，待用户裁决处置口径），
故 v5 正式定级顺延至该项收口。

## 1. 准入条件与本轮实测

| # | 准入条件 | 实测 | 证据 | 判定 |
| --- | --- | --- | --- | --- |
| 1 | 编译与测试编译基线绿 | 414 main 件 ＋ **25 test 件** 0 ERROR | a11／e3 | PASS |
| 2 | 六类验收全 PASS | 203 执行／**4 F**／0 E／0 S，22 类 03:46 | e3 | **未达**（失败面局限于超时三臂） |
| 3 | 冻结有机械防护 | `McpV5FreezeGuardTest` 9 臂全绿（f1 已按 R2 放宽） | e3 | PASS |
| 4 | 真链臂本轮实际执行 | `Chain` 6 ＋ `RealProcess` 3，gate 开，0 skip | e3 | PASS |
| 5 | 未破前代 | D62 同命令 **174／0／0／0**，02:04 | e4 | PASS |
| 6 | 工作区无非授权改动 | porcelain 4 行＝1 个 M（R6 授权件）＋3 个本代未跟踪目录；HEAD 仍 `b139a26`、commits 24、**未 commit** | git status | PASS |
| 7 | R4-A 三臂补齐（追加项） | 断连 6／0 **PASS**、不可用 7／0 **PASS**、超时 7 中 **4 FAIL** | e3、a13 | **部分达成** |
| 8 | R4-B T6 写面对账（追加项） | L1 SQL 面全链 PASS；L2 产品代码首写 PASS；H28 同键重入受探针装配限制 FAIL；3→4→3 对账闭环 | `db\D63-R4B-T6写面对账.md`、a15 | **部分达成** |
| 9 | 弃用 API 本代处置（R6 备选） | `forRemoval` 命中由 1 → **0**（`CachedBodyAccessLogFilter` 已修） | a11 | PASS |

## 2. 已达成的实质（与 R1 判定一致，且证据面扩大）

1. **不可信输入不会意外放行**：越权面 81 项全绿（TrustBoundary 16／FailClosed 13／
   BridgeFailClosed 9／BridgeAuth 10／ConsistencyGate 6／ResourceGate 9／DisabledIdentity 8），
   身份门禁先于 URI 白名单的顺序由 f6 锁实测（`Provider` L155 调用＜L211 白名单）。
2. **契约不靠注释维系**：f1–f9 九臂在成员面放宽后仍全绿，SDK 码值不硬编码已升级为冻结项。
3. **门面是唯一委派路径**：`NativeToolMcpConsistencyTest` 13 臂证同请求同结果同错误语义。
4. **断连与服务不可用首次进入验收面**（D62 无此覆盖）：`Disconnect` 6 ＋ `Unavailability` 7
   ＝13 臂全绿，含"不存在可执行文件必须 fail-fast"与子进程退出码族核对。

## 3. 阻断定级的一件事：超时面的归属需用户裁决

事实链（详见测试报告 R2 §3）：本代实测子进程握手 3631~5250ms，而服务端逐工具
deadline 固定 5000ms 且 `ToolExecutionService:338` 明写**禁改（H18）**，
`McpLocalProperties:394-395` 又要求 client＜server。三条件在本机无法同时满足，
导致"x5.2／x5.3／x5.5 依赖客户端先超时"这一**测试前提**失效。

关键定性：**这不是行为回归**。服务端把超时返回为
`isError=true` ＋ `{"error":"TIMEOUT","code":"5002"}`、桥接映射 `ToolOutcome.TIMEOUT`，
是比"抛裸异常"更完整的产品语义（超时有码、有归属、不吞成 500），
D62 跨代 174 全绿亦佐证产品码未变。矛盾在于 R1 冻结的断言写的是"必抛"。

因此定级前需要用户在三个口径中选一个（推荐甲，理由见收工汇报）：

- **甲**：三臂加 gate 默认 skip，另立一臂锁本代实测契约（isError＋5002＋TIMEOUT）。
- **乙**：直接把三臂断言改为锁实测契约，异常族覆盖交还 x5.0（该臂 `request=300ms` 仍在跑且 PASS）。
- **丙**：判为本代范围外，超时面按 NOT RUN 记录，v5 先行定级并在下代处理。

## 4. 冻结效力层级（R1 备选落地）

按用户 R1 备选，本代冻结保持 **P2 规范级**：取值变化须说明并同步清单与守卫，
**不升格为"必须逐项授权才可动工"的 P1 硬门禁**。守卫件定位为变更探测器而非审批器。
完整措辞见 `contracts\D63-MCP-v5核心路径冻结清单-R2.md` §0。

## 5. 本代相对 R1 的增量变更

| 项 | 内容 | 状态 |
| --- | --- | --- |
| R2 | 守卫 f1 三行断言替换（删除改名红、新增不红） | PASS，件 13394B／236L |
| R3 | 21 件迁入件代际指称统一（小写 d62→d63 归零、`@Test` 仍 149、CR=0） | PASS |
| R4-A | D61 三臂 3 件／20 `@Test` 迁入并适配（含超时定标上移） | 编译 PASS，执行见 §3 |
| R4-B | T6 写面对账与清理（3→4→3，既有 3 行零改动） | PASS，新发现见 §6 |
| R6 | `CachedBodyAccessLogFilter` 两参构造修 `forRemoval` | PASS，main 唯一改动 |
| R1 | 冻结效力层级措辞降级 | 已落 R2 版清单 |
| R5 | 不 commit／不 push，改动清单交用户 | 已遵守，见 §1#6 |

## 6. 追加发现（R4-B 期间，属新登记事项）

`MybatisTicketDraftStore.putIfAbsent` 的 H28 幂等分支 catch 的是 Spring 的
`DuplicateKeyException`，而该类型由 **mybatis-spring 的 `MyBatisExceptionTranslator`** 产生。
脱离 Spring 手工装配 `SqlSessionFactory` 时，同键重入抛的是
`PersistenceException`（cause＝`SQLIntegrityConstraintViolationException: Duplicate entry … uk_draft_key`），
幂等分支不可达。生产路径有翻译器故不受影响，且失败方向是**报错而非静默放行**（安全侧），
但这是一个真实的**容器前提耦合**，建议下代把 catch 扩展至 cause 链判定。
用户裁决项见收工汇报 D264。

## 7. 遗留登记（不影响本代交付，须下代或授权处理）

| 编号 | 事项 | 建议 |
| --- | --- | --- |
| **D263** | 超时三臂断言前提失效（原 D262 已修，本号为新发现） | 本轮裁决甲／乙／丙 |
| **D264** | H28 幂等分支依赖 Spring 异常翻译 | 下代扩 catch 或改 cause 链判定 |
| D261 | 资源面数据级过滤（语料三列 NULL） | 待数据侧裁决 |
| — | MCP 面 10 处 SDK 普通弃用 | 属实现重构，见冻结清单 R2 §11.4 |
| — | `spring-ai-starter-mcp-server` 缺失 | 依赖变更，需授权 |
| — | T6 的 `findByKey`／`countAll`／并发竞态终裁 | NOT RUN，需 Spring 上下文或 `InMemoryTicketDraftStore` |
