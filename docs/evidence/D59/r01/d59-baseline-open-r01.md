# D59 基线（R01 开工现采）｜Spring AI MCP Client 集成

- 仓 `E:\AI\project\AI-Learning-one\M5-Java`；模块 `D59\D59_MCP_CI`；包根 `com.zl.d59`
- 锚：**HEAD `a2ff506`（master，13 commits；`3a92cf8`=D58 收工提交、`e0ba93d`+`a2ff506`=D59 骨架构建）**｜porcelain **0**｜本代不 commit/push（A-81 推荐=不授权）
- 任务书 §1.3 快照与本代现采**逐项比对全一致**（四关键件 SHA12、mcp 12 件逐件字节、d59=126、d58 残留 0、main 403、CTRL 21、RES 28、test 0/12、logs 19 615 B）——骨架自出件期后零漂移
- 基线现采复测（S143 双时点尺）：HEAD1 采集后 P3 前再采一次，无变化即登记
- git 命令全程绝对路径；PowerShell 7 唯一（pwsh）

## 1. 锚与关键件

```
HEAD=a2ff506  COMMITS=13  PORCELAIN=0
D59/pom.xml                     10185 B LF=180  SHA12=D72470D1DBBA
D59/D59_MCP_CI/pom.xml          10776 B LF=229  SHA12=CD6DE0994139
…/application.yml               29129 B LF=461  SHA12=18CB40543ED7
…/logback-spring.xml             2190 B LF=46   SHA12=91169FC8CCD3
.gitattributes                  10731 B LF=132  SHA12=957345BB0BD8
```

## 2. mcp 包基线（12 件 / 106 763 B / d59 字面量 126 / d58 残留 0）

| 件 | 字节 | d59(ci) |
|---|---|---|
| DeviceStatusMcpTool.java | 11 472 | 8 |
| EquipmentPromptProvider.java | 6 702 | 7 |
| FaultManualResourceProvider.java | 11 680 | 7 |
| McpLocalClient.java | 8 310 | 5 |
| McpLocalConfigurationValidator.java | 2 799 | 3 |
| McpLocalProperties.java | 16 054 | 45 |
| McpLocalServer.java | 15 358 | 10 |
| McpLocalServerMain.java | 4 382 | 12 |
| McpLocalSpec.java | 7 898 | 7 |
| McpPrincipalBinding.java | 3 534 | 4 |
| McpStdioChannelGuard.java | 4 777 | 4 |
| OneLineRuntimeStatusTool.java | 13 797 | 14 |

## 3. 规模与结构

main java **403**、Controller **21**、main resources **28**（yml 461 LF 29 129 B＋logback＋sql 等）、test.java **0**（全新建，D211）、test.resources **12**（d59-table-fixtures 11＋application-test.yml 335 B 零引用）、`logs\D59\D59-access.log` **19 615 B**（D215 只读，本代新日志一律 `-r01` 后缀）。

## 4. DB 开工值（D59DbProbe 16 条全只读；jar 钉版本 9.7.0/42.7.11，S138）

- MySQL **9.7.0**｜`ai_db` BASE TABLE **54**｜`prompt_template` **26／12／26 三值并列**（COUNT(*)／deleted=0／status='ENABLED'，D217）｜`one_auth_principal` **8**（全 `d54e2e*/d55e2e*`，夹具必须全内存 D216）｜`knowledge_document` **18**
- PG **18.7**｜public 表 **44**｜**`d59_vector_store` EXISTS=true／ROWS=0**（骨架已建表；本代禁写）、`one_d59_vector_store` EXISTS=false
- scene 全集 10 值与 D57/D58 终态同集

## 5. 编号水位与门控

D 号：出件期 D207–D219 已分配（执行轮禁重编号），执行轮新号自 **D220**。S 号：S137–S146 已占，新号自 **S147**。A 号：A-74…A-81 待裁册（本轮未拍板按推荐值执行并登记）。F- 号：出件期 F-01…F-66（本代执行轮证据另用 G/t/R 系，F 不扩用）。门控 flag：**`d59.mcp.enabled`**（D212 改名核实完成：`McpLocalServerMain` 引用该 flag；既有注释残留 `d58.mcp.enabled` 字面量计数=0 复核通过）。KP 水位 KP123；H 水位 H84；DEF 水位 DEF-AE。

## 6. 路线与既有事实承接

- 主路线=自研 `McpLocalClient` 为骨；A-74 推荐=引 `spring-ai-starter-mcp-client` 双闸关闭（实测净增 7 构件、零冲突、WARNING 恒 1 mysql relocated D219）——执行轮复核 resolve 后按推荐执行并登记。
- 对话路径非 ChatClient 全自动（D209）：`ToolTurnRequest.callbacks()` 显式供给→接线落点=经 `ToolExecutionService.invokers` 单源（A-75 推荐落法：桥接件复用既有名 `get_device_status`，schema 单源，执行仍走 invokers，后端换真实 MCP 回环）。
- D206 承接入册：guard detach 任意 appender→子进程文件日志不作证据通道，stderr 件为主证据。
- D205 实况在码：`McpLocalClient:47-49` 以 `java.io.File.separator`+全限定 `new java.io.File(` 绕过 G-1 裸尺——A-80 推荐=扩尺 `new\s+(java\.io\.)?File\(` 并给该件豁免注记，执行轮落地。
- 骨架 yml L60–61 含已被证伪的"0/14"断言注释——§7.4 第 3 条改写（D207）。
- 夹具目录 `d59-table-fixtures` 缺 `.gitattributes` `-text` 点名（D218）→ G-12 本代补。

## 7. 本代边界

- 只碰 D59 模块＋`.gitattributes` 追加＋本代新目录（evidence/proj_docs\D59）；D57/D58/temp_docs 前代树与既有探针件零动（G-9；temp_docs\D59 出件期件只读）。
- 主码改动面锁定：`McpLocalClient`（重载）、`McpLocalProperties`（Client 5 键+validate）、`McpLocalConfigurationValidator`（诊断行）、`McpLocalSpec`（3 常量）、yml（client 5 键+注释修正+可选 starter 块）、新增 `McpClientSessionFactory`/`McpDialogToolBridge`/`McpClientDiagnostics`/`McpToolChangeWatcher`；业务与数据访问层零动（§6.1）。
- pom 条件修改仅 A-74 通过形态：`<dependencies>` 首块加 1 dependency（无 version）。
- `invokers.put` 必须仍 6 处（G-3）；工具名集合零扩大（H84）。
