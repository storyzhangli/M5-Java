# prereq-m5 前置件快照 · 溯源清单

本目录是 **D55 边界核验轮**为让 D54 继承测试树可在全新仓 M5-Java 内独立复跑，而从 M4-Java 仓**只读复制**的前置件快照。

- 复制方式：`Copy-Item -LiteralPath` 逐字节复制，未做任何内容改写（换行与 BOM 原样保留）。
- 校验结果：全部件与源文件 SHA-256 逐位一致（不一致 0 件，见下表逐件哈希前 16 位）。
- 来源仓 HEAD：`e5accde7709cf2d5bd45f70956ac3052c582f3c7`（分支 master，M4-Java）；复制时间：2026-12-08 19:04:41。
- 处置规则：本目录内文件**只读**，禁止改写；下代若需更新，须另建快照目录并保留本目录，不得原地覆盖（证据只追加）。
- 定性（偏差 D133 收口跨仓依赖，D131 为其根因）：测试既不回溯 M4-Java 绝对路径（换机即红、违跨仓约束），
  也不在 M5 伪造 ``docs\evidence\D45`` 等代目录（那会把「M4 产的代证据」冒充「M5 仓内的代证据」，破证据 lineage）。

## 快照分组

| 分组 | 快照路径 | 消费方 | 缺件后果 |
|---|---|---|---|
| D45 只读契约原文（27 件） | ``D45/r01/**`` | ``ToolTestSupport#d45Asset`` → D55ContractConsumptionTest / D55ContractTest / D55DraftGuardTest / D55NegativeGateTest / T3ContractTest / T3MatrixReplayTest / X3PermissionMatrixReplayTest / Z2FaultManualContractTest | 首轮回归 15 红（NoSuchFile/FileNotFound） |
| D49 T5 Schema 基准（1 件） | ``D49/r01/query_spare_stock.schema.json`` | D55SchemaDescriptorGuardTest#t5SchemaDiffersFromD49OnlyInAnnotationKeywords | 首轮 1 红（原写 ../../D49/D49_ROQOSPI 跨仓相对路径） |
| D54 交付五件 | ``D54/r01/**`` | D55CatalogGuardTest CAT-11/12/13 | 首轮 3 红（D55 无接口目录交付项） |
| D54 协议台账（1 件） | ``D54/probe/d54-protocol.json`` | D55EndToEndDemoChainTest#protocolRecordsE1AsNotRun | 首轮 1 红（本仓无 probe/d55-protocol.json） |

## 逐件明细

| 快照相对路径 | 源（M4-Java 仓内相对路径） | 字节 | SHA-256（前 16） |
|---|---|---|---|
| D45/r01/adversarial.md | `docs\evidence\D45\r01\adversarial.md` | 3601 | `ec90f12bf0271d98…` |
| D45/r01/architecture/architecture.md | `docs\evidence\D45\r01\architecture\architecture.md` | 2931 | `5e6e6e0e9655acf2…` |
| D45/r01/endpoint-diff.txt | `docs\evidence\D45\r01\endpoint-diff.txt` | 446 | `bf9f840226f8ff35…` |
| D45/r01/failure-semantics.md | `docs\evidence\D45\r01\failure-semantics.md` | 2792 | `9ea3697b58b786ea…` |
| D45/r01/fixture-manifest-gen.txt | `docs\evidence\D45\r01\fixture-manifest-gen.txt` | 144 | `3dff394c5d2a0bb3…` |
| D45/r01/freeze-manifest-d45.json | `docs\evidence\D45\r01\freeze-manifest-d45.json` | 70959 | `6d51509ee99525c6…` |
| D45/r01/freeze-verify.json | `docs\evidence\D45\r01\freeze-verify.json` | 185 | `58f2b8c0519c6895…` |
| D45/r01/injection-defense.md | `docs\evidence\D45\r01\injection-defense.md` | 3261 | `1192ddcd074b4be8…` |
| D45/r01/normalized-hash-proof.txt | `docs\evidence\D45\r01\normalized-hash-proof.txt` | 721 | `9c76f3d9bff780e6…` |
| D45/r01/permission-matrix.csv | `docs\evidence\D45\r01\permission-matrix.csv` | 40757 | `74a8552bd7cf64d0…` |
| D45/r01/review-decisions.md | `docs\evidence\D45\r01\review-decisions.md` | 4028 | `d3d50d07902fa82f…` |
| D45/r01/review-protocol.json | `docs\evidence\D45\r01\review-protocol.json` | 2341 | `220646df9ffde084…` |
| D45/r01/risk-model.md | `docs\evidence\D45\r01\risk-model.md` | 1838 | `8613718cbe4c219d…` |
| D45/r01/schemas/get_device_status.schema.json | `docs\evidence\D45\r01\schemas\get_device_status.schema.json` | 1020 | `06d3024fe1b6ce43…` |
| D45/r01/schemas/query_maintenance_ticket.schema.json | `docs\evidence\D45\r01\schemas\query_maintenance_ticket.schema.json` | 1186 | `82eac28fbb224365…` |
| D45/r01/schemas/query_spare_part.schema.json | `docs\evidence\D45\r01\schemas\query_spare_part.schema.json` | 1017 | `ab7ae9f37c497cc1…` |
| D45/r01/schemas/search_fault_manual.schema.json | `docs\evidence\D45\r01\schemas\search_fault_manual.schema.json` | 1403 | `fd51cb5a84afce85…` |
| D45/r01/side-effect-matrix.csv | `docs\evidence\D45\r01\side-effect-matrix.csv` | 1002 | `7ab7249fd550aee0…` |
| D45/r01/symbol-alignment.csv | `docs\evidence\D45\r01\symbol-alignment.csv` | 4930 | `d82789f42aa6868e…` |
| D45/r01/timeout-budget.json | `docs\evidence\D45\r01\timeout-budget.json` | 1533 | `c72c7479cd138a72…` |
| D45/r01/timeout-budget.md | `docs\evidence\D45\r01\timeout-budget.md` | 1975 | `4890033814191236…` |
| D45/r01/tool-audit-schema.json | `docs\evidence\D45\r01\tool-audit-schema.json` | 4119 | `f59cfe01bbbcfc28…` |
| D45/r01/tool-catalog.json | `docs\evidence\D45\r01\tool-catalog.json` | 10535 | `9bb0cc42950b121a…` |
| D45/r01/tool-catalog.md | `docs\evidence\D45\r01\tool-catalog.md` | 3042 | `c5576e4fadb4ea34…` |
| D45/r01/validation-protocol.json | `docs\evidence\D45\r01\validation-protocol.json` | 2293 | `9fb9b61837a64c22…` |
| D45/r01/validation-results.json | `docs\evidence\D45\r01\validation-results.json` | 8255 | `f73dd1a5ad112cee…` |
| D45/r01/zero-write.txt | `docs\evidence\D45\r01\zero-write.txt` | 453 | `d182786756d86b09…` |
| D49/r01/query_spare_stock.schema.json | `D49\D49_ROQOSPI\src\main\resources\tools\query_spare_stock.schema.json` | 1310 | `d78d384dc8211710…` |
| D54/r01/api-tool-catalog.md | `docs\evidence\D54\r01\api-tool-catalog.md` | 15190 | `7034d3c7aa49a1c1…` |
| D54/r01/demo/demo-preflight.ps1 | `docs\evidence\D54\r01\demo\demo-preflight.ps1` | 5583 | `cf674a2b3b06a4c0…` |
| D54/r01/demo/demo-run-transcript.jsonl | `docs\evidence\D54\r01\demo\demo-run-transcript.jsonl` | 5273 | `25b6642e3f1e4960…` |
| D54/r01/demo/demo-script.md | `docs\evidence\D54\r01\demo\demo-script.md` | 10043 | `3b089430be845a03…` |
| D54/r01/tool-calling-acceptance-report.md | `docs\evidence\D54\r01\tool-calling-acceptance-report.md` | 24673 | `f6f33cc40d685c2d…` |
| D54/probe/d54-protocol.json | `docs\evidence\D54\probe\d54-protocol.json` | 6608 | `2433d417a6cbea8a…` |

明细合计 34 件（不含本清单自身）/ 245447 字节。
