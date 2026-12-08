# tool-catalog（人读版）— D45 R01 · M4-Java

> 机器权威=`tool-catalog.json`（校验 46/46 全绿，见 `validation-results.json`）。框架事实基线：Spring AI 1.1.8 javap 实证 `ToolDefinition.inputSchema()` 返回 JSON 文本（本目录 schemas/ 即 D46 直接输入）；`ToolMetadata` 仅 `returnDirect()`——riskLevel 等为**本项目扩展元数据，非框架字段**（偏差 D3）。

## 总表

| 工具 | 风险 | 数据源三态 | deadline | 评审结论 | 核心语义 |
|---|---|---|---|---|---|
| `get_device_status` | R1 | **DERIVED** | 5000ms | ACCEPT-WITH-CONDITION | 会话内设备信息投影，出参强制 `origin=CONVERSATION_PROFILE`，禁伪装台账 |
| `search_fault_manual` | R1 | **AVAILABLE** | 5000ms | **ACCEPT** | corpus 实测 **3 文档 8 chunk**（任务书 2 文档为编制笔误，以实读为准）+ RAG 链路，唯一端到端可执行路径 |
| `query_maintenance_ticket` | R2 | **MISSING** | 8000ms | ACCEPT-WITH-CONDITION | 工单**候选**只读投影（不落库）；禁建单/派单；执行体默认禁用 |
| `query_spare_part` | R2 | **MISSING** | 8000ms | ACCEPT-WITH-CONDITION（REJECT 后收缩） | 库存/价格字段被 REJECT；收缩为手册文本摘录 `origin=MANUAL_EXCERPT` |

## 全局契约

1. **身份边界（H2）**：4 个 Schema 均不含 `tenantId/deptId/deviceScopes/role/userId`（A8 机器断言零命中）；身份走 `ToolCallingChatOptions.setToolContext` → `PermissionScope.of(AuthContext, wildcardSentinel)` 第四消费点；跨租户全 DENY 4030。
2. **零副作用（H3）**：57 端点恒等（22 ADMIN/35 PUBLIC）；零新增 Java 类/端点/写面；`DeviceChatService` 实扫不注入 `FormalTicketPort`（结构级保证）。
3. **预算（H5）**：Σdeadline(4)=26000 ≤ 30000 = totalDeadline 60000 − 模型预留 30000；maxToolCallsPerTurn=4；topK≤5 服务端封顶。
4. **ToolContext 禁无约束 Map（H6）**：4 常量键（`TOOL_CTX_AUTH_CONTEXT/TRACE_ID/DEADLINE_MS/PERMISSION_SCOPE`）+ 受控类型（AuthContext/PermissionScope/String/Long）+ 判型 fail-closed + 模型同名键一律忽略。
5. **disabled 态（A5）**：`ACCESS_ENABLED=false` 沿用门禁整体跳过语义，但 `TOOL_CALL` 审计必落 `authzMode=DISABLED`（可观测不缺失，条件项）。

## 契约↔代码对齐要点（C06，全表见 symbol-alignment.csv）

- T1 出参 5 字段= `DeviceInformation` 实测字段（**class 非 record**，任务书措辞勘误）；"状态枚举/最后更新时间"无符号支撑→**裁出**列 D46 台账。
- T3 出参= `FaultTicketCandidate` record 组件实扫（symptomSummary@Size500/ticketCategory/deviceModel@128/faultCode@64/observedSymptoms/missingInformation/uncertaintyNote@1000/candidateStatus）+ confidenceLevel（`ClarificationService.resolveLevel` 消费点 8 处实证）；"候选编号/创建时间"无组件→**裁出**。
- T4 出参=corpus chunk 形态（实测 fields=chunkId/section/page/excerpt）。
- documentId 枚举=实测 corpus 全集 3 值。
