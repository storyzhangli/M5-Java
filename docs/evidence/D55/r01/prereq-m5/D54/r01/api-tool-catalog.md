# D54 接口与工具目录（Tool Calling 阶段验收）

本件是 D54 端到端验收轮的目录交付物，覆盖 `D54_ToolCalling_SA` 模块的 HTTP 端点面与 Tool Calling 工具面。

## 1. 双口径端点计数（H62 / D106）

| 统计法 | 计数 | 说明 |
|---|---|---|
| 五动词方法级（`@GetMapping`/`@PostMapping`/`@PutMapping`/`@PatchMapping`/`@DeleteMapping`） | 59 | 与 D53 记录值同，本代零新增（§6 相关性预裁） |
| 含类级 `@RequestMapping`（59 + 21） | 80 | 类级前缀声明本身也是映射点，宽口径计入 |

统计脚本：`docs\temp_docs\D54\D54-s18-endpoints.ps1`（重跑即得本件全部行）。

控制器文件双口径：`*Controller.java` = 21 件（本件分节数）；宽口径 `*Controller*.java` = 22 件，
差集唯一为 `ControllerAccessLogAspect.java`（7,086B，AOP 切面，不承载端点），故端点归属以 21 件为准（KP66）。

## 2. API 目录（按控制器分节，路由前缀一律含 `/api/v1`）

| 控制器 | HTTP 方法 | 完整路由 | `requireAdmin` | 鉴权要求 | 本代端到端覆盖 |
|---|---|---|---|---|
| `ChatController.java` | POST | `/api/v1/ai/chat` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 是 |
| `ChatController.java` | GET | `/api/v1/ai/health` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 是 |
| `ChatStreamController.java` | POST | `/api/v1/ai/chat/stream` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DeviceChatController.java` | POST | `/api/v1/device/chat` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | POST | `/api/v1/documents/register` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | POST | `/api/v1/documents/import` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents/{documentId}` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents/{documentId}/pages` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents/{documentId}/pages/{pageNumber}` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents/{documentId}/chunks` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DocumentController.java` | GET | `/api/v1/documents/{documentId}/chunks/comparison` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DxxSyncController.java` | GET | `/api/v1/sync/status` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DxxSyncController.java` | POST | `/api/v1/sync/retry` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `DxxSyncController.java` | POST | `/api/v1/sync/consistency` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `EmbeddingController.java` | GET | `/api/v1/embeddings/model` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `EmbeddingController.java` | POST | `/api/v1/documents/{documentId}/embeddings` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `EmbeddingController.java` | POST | `/api/v1/embeddings/index/compatibility` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HistoryController.java` | GET | `/api/v1/ai/sessions` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HistoryController.java` | GET | `/api/v1/ai/sessions/{sessionId}/messages` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HybridKeywordIndexController.java` | GET | `/api/v1/hybrid/keyword-index/stats` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HybridKeywordIndexController.java` | POST | `/api/v1/hybrid/keyword-index/rebuild` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HybridRagController.java` | POST | `/api/v1/hybrid/rag/ask` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `HybridSearchController.java` | POST | `/api/v1/hybrid/retrieval/search` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneEmbeddingController.java` | GET | `/api/v1/one/embeddings/usage` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneEmbeddingController.java` | GET | `/api/v1/one/embeddings/model` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneEmbeddingController.java` | POST | `/api/v1/one/embeddings/index/compatibility` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneRagController.java` | POST | `/api/v1/one/rag/ask` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneSimilaritySearchController.java` | POST | `/api/v1/one/retrieval/search` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneVectorIndexController.java` | POST | `/api/v1/one/vector-index/index` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneVectorIndexController.java` | DELETE | `/api/v1/one/vector-index/documents/{documentId}` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneVectorIndexController.java` | GET | `/api/v1/one/vector-index/documents/{documentId}/status` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneVectorIndexController.java` | GET | `/api/v1/one/vector-index/documents/{documentId}/chunks` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `OneVectorIndexController.java` | POST | `/api/v1/one/vector-index/reconcile` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PgVectorController.java` | POST | `/api/v1/vector-store/documents` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PgVectorController.java` | POST | `/api/v1/vector-store/search` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PgVectorController.java` | GET | `/api/v1/vector-store/stats` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | GET | `/api/v1/ai/prompts` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | GET | `/api/v1/ai/prompts/{templateId}` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | POST | `/api/v1/ai/prompts` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | PUT | `/api/v1/ai/prompts/{templateId}` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | PATCH | `/api/v1/ai/prompts/{templateId}/status` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | DELETE | `/api/v1/ai/prompts/{templateId}` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `PromptTemplateController.java` | GET | `/api/v1/ai/roles` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `RagController.java` | POST | `/api/v1/rag/ask` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `SimilaritySearchController.java` | POST | `/api/v1/retrieval/search` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `TableController.java` | GET | `/api/v1/documents/{documentId}/tables` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `TableController.java` | GET | `/api/v1/tables/{tableId}/rows` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `TableController.java` | GET | `/api/v1/documents/{documentId}/tables/query` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `TableController.java` | POST | `/api/v1/documents/{documentId}/tables/extract` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `TicketApprovalController.java` | POST | `/api/v1/ticket/drafts/{draftId}/approve` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 是 |
| `TicketApprovalController.java` | POST | `/api/v1/ticket/drafts/{draftId}/reject` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 是 |
| `VectorIndexController.java` | POST | `/api/v1/vector-index/index` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | POST | `/api/v1/vector-index/documents/{documentId}/index` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | DELETE | `/api/v1/vector-index/documents/{documentId}` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | POST | `/api/v1/vector-index/reconcile` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | POST | `/api/v1/vector-index/recover` | 是 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | GET | `/api/v1/vector-index/documents/{documentId}/status` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |
| `VectorIndexController.java` | GET | `/api/v1/vector-index/documents/{documentId}/chunks` | 否 | 经 `AuthContextFilter` 受控（除 `/error` 外全部拦截） | 否 |

受管理守卫端点 **24 个 / 59**（`D54-s30-apply-admin-v3.ps1` 现算；守卫口径尺子三版沿革见 `verify/catalog-reconcile.md` §2：v1 报 7、v2 报 15 均已作废——v1 用「mapping 后固定 6 行窗口」，窗口越过方法边界致假阳、且不认私有守卫方法致假阴；v2 改用花括号配平但未剥字符串字面量，`@PostMapping("/{draftId}/approve")` 里的 `{` `}` 使配平在注解行即归零，凡带路径变量的端点方法体从未被检视，本次定版补回含路径变量的受守卫端点 9 个）。守卫形态二分为端点体直调 4 个与经本文件私有守卫方法（`guardAdmin()` 内含 `policy.requireCurrent()` + `policy.requireAdmin(context)` 及拒绝留痕；审批为 `decide()` → `requireAdminActor()`）20 个。
声明面另册（D105）：子串 `requireAdmin` 共 16 次 / 词界 `\brequireAdmin\b` 14 次 / 10 文件——两数之差即 `requireAdminActor` 命名（声明与调用各 1），故 16 与 14 同真但口径不同，且均不等于端点面 24，引用必须带口径名。

## 3. 工具目录（6 工具 × 8 列，§8.3 规范）

| toolName | riskLevel | sideEffect | deadlineMs | enabledKey（三态默认值与 yml 行号） | schema 资源路径与字节数 | 现算 SHA-256 | schema 内批准动作字面量命中 |
|---|---|---|---|---|---|---|
| `get_device_status` | R1 | NONE | 5000 | ENABLED_KEY_NONE（""，恒启用） | `src/main/resources/tools/get_device_status.schema.json` / 1020B | `06d3024fe1b6ce43233e6f770bd5da31fa5e9ff86cce4ee4a80f53d7c1004e28` | 0 |
| `search_fault_manual` | R1 | NONE | 5000 | ENABLED_KEY_NONE（""，恒启用） | `src/main/resources/tools/search_fault_manual.schema.json` / 1403B | `fd51cb5a84afce85f4734d822f74e300032974bebad567acac40d1c086246c27` | 0 |
| `query_maintenance_ticket` | R2 | NONE | 8000 | app.tool.t3.enabled（yml L259，缺省 false） | `src/main/resources/tools/query_maintenance_ticket.schema.json` / 1186B | `82eac28fbb2243656ecf4aacf869b8bba9cfcae42cdb8d5e28be3b65d7d9e8ff` | 0 |
| `query_spare_part` | R2 | NONE | 8000 | app.tool.t4.enabled（yml L261，缺省 false） | `src/main/resources/tools/query_spare_part.schema.json` / 1017B | `ab7ae9f37c497cc1c9b6e29ceb6375be282c0458e1b74b493a1e7966f4364ea2` | 2 |
| `query_spare_stock` | R2 | NONE | 8000 | app.tool.t5.enabled（yml L263，缺省 false） | `src/main/resources/tools/query_spare_stock.schema.json` / 1306B | `9f369acb83547a41d4ec2719667dc6b6ec7333d8463e5859c9f7e3c5bdf032f6` | 0 |
| `create_ticket_draft` | R2 | DRAFT_ONLY | 5000 | app.ticket.draft.enabled（yml L285，缺省 false） | `src/main/resources/tools/create_ticket_draft.schema.json` / 1391B | `c545d42982bd408e4ff0d6ffbb793bf1768b6ce0f9df318b06a2985f634139a4` | 0 |

真值源：`ToolRiskMetadata.java`（`riskLevel`/`sideEffect`/`dataOrigin`/`dataSource`/`deadlineMs`/`allowedFields`/`authzRule`）
与 `ToolDescriptor.java:52-66`（开关键常量）。链级墙钟 29000 = T2(5000)+T3(8000)+T4(8000)+T5(8000)，
T6 的 5000 受 H29 恒等条件约束（须等于 max(T1,T2)，禁更高）。

## 4. `tool-data-source` 两态说明

| 取值 | 语义 | 端到端可用性 | yml 行号 |
|---|---|---|---|
| `corpus`（缺省） | 离线确定性辅助链，读 `knowledge/equipment-fault-corpus.json` | 检索面 200 但不等于 RAG 验收通过 | L117 |
| `rag_vector_store` | 正式 RAG 权限检索链，经 `d54_vector_store` | E1/E3 声明为有效配置时采用 | L117 |

实测提示：`ACCESS_ENABLED=true` 且 `tool-data-source=corpus` 时 `FaultManualSearchTool` 打出显式 WARN，
提示「正式 RAG 权限检索链未启用」——该 WARN 是矩阵可信度的正向证据（默认态确实走的是辅助链）。

## 5. KP66 对账表

| 核对项 | 本件登记值 | 本轮复扫值 | 是否相等 |
|---|---|---|---|
| 方法级端点 | 59 | 59 | 相等 |
| 含类级端点 | 80 | 80 | 相等 |
| 控制器件数 | 21 | 21 | 相等 |
| 受管理守卫端点 | 7（v1 尺子） | **24**（v3 定版） | **不相等——本代自纠，旧值作废** |
| requireAdmin 字面量 | 16 次 / 10 文件 | 子串 16 / 词界 14 / 10 文件 | 子串相等；词界另册（口径不同，见 §2 注） |
| get_device_status schema SHA | `06d3024fe1b6…` | `Get-FileHash` 现算同值 | 相等 |
| search_fault_manual schema SHA | `fd51cb5a84af…` | `Get-FileHash` 现算同值 | 相等 |
| query_maintenance_ticket schema SHA | `82eac28fbb22…` | `Get-FileHash` 现算同值 | 相等 |
| query_spare_part schema SHA | `ab7ae9f37c49…` | `Get-FileHash` 现算同值 | 相等 |
| query_spare_stock schema SHA | `9f369acb8354…` | `Get-FileHash` 现算同值 | 相等 |
| create_ticket_draft schema SHA | `c545d42982bd…` | `Get-FileHash` 现算同值 | 相等 |

台账三列制（H63：注释声称值／现算值／是否相等）见 `r01\verify\frozen-hashes.json`，由 `D54CatalogGuardTest` 运行时现算产出。
