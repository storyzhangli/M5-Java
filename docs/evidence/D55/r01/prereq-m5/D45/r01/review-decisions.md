# 设计评审决议表 — D45 R01（Tool Calling 原理与安全模型）

> 判据=review-protocol.json（先冻结后评审）。每项决议附机器断言证据，无主观签字项。

## 逐工具决议

| 工具 | 决议 | 机器依据 | 条件与关闭轮次 |
|---|---|---|---|
| **T1 get_device_status** | **ACCEPT-WITH-CONDITION** | validation-results A 系 10/10（本工具 schema）；symbol-alignment 全行实证；矩阵 72 格 ALLOW/DENY 代数闭合 | **T1-COND-1**（D46）：出参强制 `origin=CONVERSATION_PROFILE` 实现断言；**T1-COND-2**（D46+，须授权）：状态枚举/最后更新时间=台账建模输入（本轮已裁出，防凭空字段）|
| **T2 search_fault_manual** | **ACCEPT** | 唯一 AVAILABLE：corpus 实测 3 文档 8 chunk + d45_vector_store 链路双证（C13）；schema A 系全绿；D46 首落端到端路径 | 无条件项。注意：任务书「2 文档」系编制笔误已按实读勘正（H9） |
| **T3 query_maintenance_ticket** | **ACCEPT-WITH-CONDITION** | 候选编号/创建时间无 DTO 组件→已裁出（symbol-alignment REJECTED 行）；FormalTicketPort 不注入实扫（H3）；deadline 8000≤10000 | **T3-COND-3**（D46）：禁建单/派单实现断言（继承 Disabled 范式）；**T3-COND-4**（D46+，须授权）：历史工单查询=表建模；**COND-5**（D46）：执行体默认禁用开关 |
| **T4 query_spare_part** | **ACCEPT-WITH-CONDITION**（REJECT 后收缩形态） | 库存/价格字段 REJECT 记录在 catalog.rejectedFields；partKeyword 必填（防全库枚举）；出参=chunk 形态全实证 | **T4-COND-6**（永久）：库存/价格语义不入本工具——业务需要则另立工具+完整授权建模评审；**COND-5** 同 T3 |

## 全局决议

| 编号 | 决议 |
|---|---|
| R-G1 | **Schema 即 ToolDefinition 输入**成立（javap：`inputSchema():String`），设计产出可被 D46 原样消费，非纯文档 |
| R-G2 | 实现路径裁决：D46 采用**编程式**（`MethodToolCallback`/`FunctionToolCallback`）而非 `@Tool` 注解式——理由：需自定义 inputSchema 与受控扩展元数据，且避免注解反射把类型信息外泄为字段。备选注解式否决记录在案 |
| R-G3 | `internalToolExecutionEnabled=false` 规定为应用端执行边界技术支点（契约语义本轮冻结，D46 落地） |
| R-G4 | 权限第四消费点：仅调用 `PermissionScope.of/matches`，零新写分支（D4）；disabled 态语义沿用+审计 authzMode=DISABLED（A5 条件） |
| R-G5 | **T-COND-5**（生产准入条件）：上生产前 `ACCESS_ENABLED=true` 并重放 288 格矩阵（工具面） |
| R-G6 | 评审机器化成立：50/50 断言 + 288 格矩阵 + 24 格副作用 + 4 不等式均有 JSON 证据，无主观签字项（D7） |

## D46 需新增端口能力清单（H1 只声明不实现）

1. `ChatModelPort.requestToolOptions(model, toolNames, toolContext)` 扩展（default 方法向后兼容范式，沿用 D44 既有注入防御不变式）。
2. `AiChatService` 带工具重载 ×N（Mock/Remote 双实现按 `app.ai.mode` 条件装配）。
3. `TOOL_CTX_*` 常量类 + 受控类型判型（fail-closed）。
4. `ToolAuditRecord`（ModelCallRecord 同族，17→20 键纪律，六不写继承）。
5. 工具执行体 ×4（T2 首落；T1 DERIVED 投影；T3/T4 注册但默认禁用）。
6. 4 个 Schema JSON 原样进 `DefaultToolDefinition.builder().inputSchema(...)`。
7. `toolDescription` 冻结哈希入 D46 manifest。

## 遗留登记（进状态文件）

- O12（拒绝面机器码统一）工具面贯通=D46；O2（测试库隔离🔒DB 变更）列 D46 须授权；O7（sync 归档🔒数据清理）**不纳入**并记录与记忆口径差异（D8 裁决）；d44-table-fixtures 改名已随 FIX-D45-001 提前完成（用户裁决 B，覆盖任务书 D10）；Generator 文件缺失注记（非执行类）。

**评审结论汇总：ACCEPT×1（T2）/ ACCEPT-WITH-CONDITION×3（T1/T3/T4）/ REJECT×0（字段级 REJECT×2 已内化）**
