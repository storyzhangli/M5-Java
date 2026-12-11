# D58-R01 开工基线件（d58-baseline-open-r01.md）

> 现采时刻：2026-12-11（执行轮开工第一步，§1.1 要求）。任务书所载值=出件期读数，本件=执行期权威。
> 结论：**13 项全部与任务书一致，零漂移**；porcelain=0 成立，G-0 白名单尺可用（改动即显形）。

## §一 git 基线（现采）

| 项 | 实测 | 任务书 §1.1 | 判定 |
|---|---|---|---|
| HEAD | `fce50a9` | `fce50a9` | 一致（提交名「D58 项目基础骨架」） |
| 分支 | `master` | master | 一致 |
| commits | **10** | 10 | 一致 |
| porcelain | **0** | 0 | 一致 |

早前读数（`fa4d6d0`/commits=9/porcelain=3）按任务书口径作废，不再引用。

## §二 M 尺复算（§9.4 三列表之「执行期要求」列的实测落点）

| 尺 | 实测 | 出件期 | 判定 |
|---|---|---|---|
| M1 `src\main\java\**\*.java` | **401** | 401 | 一致（本代终态预期 403=+2 provider） |
| M2 `*Controller.java` | **21** | 21 | 一致（本代禁新增，终态须仍 21） |
| M3 `src\main\resources` | **28** | 28 | 一致（本代不加资源文件则终态 28） |
| M4 `src\test\java` | **0** | 0 | 一致（D185 确认；迁移后 12→终态 23） |
| M5 `@Test` 总数 | **0** | 0 | 一致（终态 ≥126） |
| M6 mcp 包 | **10 件／76 183 B** | 同 | 一致（终态 12 件） |

## §三 关键件现采（改前基线值，禁作改后判据）

| 件 | 字节 | LF | CR | BOM | 尾LF | SHA12 | 出件期对照 |
|---|---|---|---|---|---|---|---|
| `D58\pom.xml` | 10 187 | 180 | 0 | 无 | False | `F4FD75D305F7` | 全等 ✓ |
| `D58_MCP_RPTB\pom.xml` | 10 792 | 229 | 0 | 无 | False | `5FA8E6EB4323` | 全等 ✓ |
| `application.yml` | 28 360 | 453 | 0 | 无 | True | `4B0BC10CEDEE` | 全等 ✓ |
| `logback-spring.xml` | 2 190 | 46 | 0 | 无 | True | `7139D1987B62` | 全等 ✓ |
| `.gitattributes` | 10 512 | **127** | 0 | 无 | True | `2556AA69B3F6` | 行数一致；D58 字样命中 **0**、D57 命中 **5**（=L123-127，D186 确认） |

pom 两件本代**零 diff** 承诺基线=本表 SHA；yml 为「三键 + A-67 三注释」改前基线；logback 禁碰。

## §四 跨窗口并发处置（§12.1-8）

开工即本件时刻；收工（G-0 终账）再采一次 HEAD/porcelain。若收工时 HEAD≠`fce50a9`，
须 diff 新提交内容并重新对账本件 §一/§二 后再收账，不得沿用本表数字。

## §五 授权改动白名单（G-0 判据，随施工增量维护）

1. `D58/D58_MCP_RPTB/src/main/java/com/zl/d58/mcp/`：新增 2 件 + 改 4 件（§7.1）。
2. `D58/D58_MCP_RPTB/src/test/java/com/zl/d58/mcp/`：新建目录 23 件（§9.2）。
3. `D58/D58_MCP_RPTB/src/main/resources/application.yml`：+三键段 +A-67 三注释行。
4. `.gitattributes`：末尾 +5 行。
5. `docs/evidence/D58/`、`docs/proj_docs/D58/`、`docs/temp_docs/D58/`（追加，不删前件）、`logs/D58/`（新起文件）。
6. **禁区**：pom×2、logback、`D56/`、`D57/`、`docs\evidence\D57\r01\` 既有件、prompt/knowledge/tool 三包既有件、真库写操作。
