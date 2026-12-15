# D62 R2-③ DB 实连与 T5／T6 只读对账

连接口径：MySQL `9.7.0-commercial`，catalog `ai_db`，127.0.0.1:3306；口令仅取环境变量 `MYSQL_PASSWORD`（探针只打印 `PRESENT`，不落值）。
探针件：`db\D62DbProbe.java`／`db\D62DbProbe2.java`；原文：`db\d62-e1-dbprobe.txt`／`db\d62-e5-dbprobe2.txt`。本代对数据库**零写入**（只读 SELECT，未建表、未插夹具行、未清理数据）。

## 1. 三级验证结果（存在／有数据／可查询）

| 对象 | 表存在 | 有数据 | 可查询 | 备注 |
| --- | --- | --- | --- | --- |
| `one_spare_stock` | PASS | **PASS（rows=0）** | PASS | 空表是事实，不是失败 |
| `one_ticket_draft` | PASS | PASS（rows=3） | PASS | draft_status：APPROVED 2／REJECTED 1 |
| `one_ticket_approval_audit` | PASS | PASS（rows=26） | PASS | 未取用 |
| `knowledge_document` | PASS | PASS（rows=18） | PASS | 见 §3 |
| `one_auth_principal` | PASS | PASS（total=8） | PASS | enabled=6／**usable=4** |

## 2. T5 对账（本轮最强的一条一致证据）

| 侧 | 观测值 | 证据 |
| --- | --- | --- |
| DB | `one_spare_stock` rows=0 | `d62-e5-dbprobe2.txt` |
| MCP 真链 | `isError=false`，`results=[]`，`resultCount=0`，`origin=SPARE_STOCK_RECORD`，`truncated=false` | `d62-e6b`／`d62-e13` 的 Q3-DUMP |

结论：**两侧同为空，且 MCP 侧落 EMPTY 成功语义而非伪装 BACKEND_FAIL**——数据源可达（连接 PASS）与结果为空是两件独立事实，本代同时取证，避免了"用空结果冒充失败"与"用失败冒充空"两种误述。

## 3. T6 对账（受只读授权边界限制，如实降级）

- DB 侧：`one_ticket_draft` 3 行（`D54E2EDRAFT0001..0003`，user_id=d54e2eUser，fault_code=E-CANBUS/E-SERVO/E-IDEMP，status APPROVED/REJECTED/APPROVED）。
- 工具侧：**NOT RUN（运行时）**。`create_ticket_draft` 是业务写面，本轮授权为只读对账，**未调用写路径**，故幂等键（E-IDEMP 行的存在提示幂等语义在册）未在本代做运行时双链验证。
- 结构层：原生链与 MCP 链的 T6 入参／出参／错误语义一致性由 `NativeToolMcpConsistencyTest` 在册覆盖；该结论**不得顶替**运行时双链对账（§6.5 证据分层纪律）。

## 4. 语料打标缺口（→ 新登 D261）

`knowledge_document` 的三支语料 documentId（`DOC-CNC-COOLING-001`／`DOC-SERVO-TROUBLE-002`／`DOC-WORKORDER-SPEC-003`）的 `tenant_id`／`dept_id`／`device_id` **全部为 NULL**。

推论链（决定了 R2-② 的最终形态）：字段 NULL → `DocumentScope.tagged()` 恒 false → 若在资源面做 document 级 `matchesDocument` 过滤，三支合法资源会被**全部**判为"权限空间外"，功能直接失效。故本代资源面只落"可信身份存在性"门禁，数据级过滤待打标完成后另代实施。

## 5. 身份夹具

usable=4 行：`d54e2eAdmin`（D54E2E／D54-DEPT-A／`["*"]`／ADMIN）、`d54e2eUser`（D54E2E／D54-DEPT-A／`["DEV-A1"]`／USER）、`d55e2eAdmin`、`d55e2eUser`。
真链件取 `d54e2eUser@D54E2E`（USER 档，scopes 非通配，便于同时验正向与越权）。
`chat_message` 中 `content LIKE '%DEV-A1%'` 命中 **0** → T1 真链的"会话投影命中"臂在本代**无法用存量数据构造**（需 seed 夹具，属写库，未获授权，故未做）。