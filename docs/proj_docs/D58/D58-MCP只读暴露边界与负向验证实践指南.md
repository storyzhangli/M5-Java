# D58｜MCP 只读暴露边界与负向验证实践指南（含设计说明）

- 本件为文档 2（技术文档说明与操作实践指南，R-12）；全量信息见文档 1。设计说明=§三／§四，实测数字全部现算于 `docs\evidence\D58\r01\`。

## 一、概述

本代把"暴露什么、拒绝什么、以什么信封拒绝"三件事全部钉在实测上：3+2 支白名单（H80/H81）、四类负向（DISABLED／deleted=1／越界 scene／写意图不入 MCP 面）、四类错误信封逐字（H83 定稿）。指南给出可复用的负向验证方法与设计取舍论证。

## 二、架构位置

Resource/Prompt 面与 Tool 面共享 `McpSyncServer` 注册表与 stdio 信道；provider 是纯内存装配（无 Spring、无 DB、无 FS），唯一外部数据来源是 classpath 语料快照与 DB seed 模板（经既有 service 委派）。

## 三、设计说明（一）：边界依据与白名单推导

1. **为什么 3 支 Resource**：恰等于 `FaultManualSearchTool.DOCUMENT_ID_ENUM` 全集（3 文档），零自造标识——表里有且不等于该暴露的东西一律不出面（记忆简语句三）。
2. **为什么 2 支 Prompt 而不是 4/8/12**：`CHAT_ROLE_SCENES` 有 4 值、`ALL_SCENES` 有 8 值、DB 活跃模板 12 行（deleted=0）；本代需求限定"设备诊断"语义，仅 `technical_engineer` 与 `device_customer_service` 对应。取全集会把 `customer_service`（DB 内 17 行）与两个越界 scene 脏数据一并暴露，违反最小暴露。越界 scene（`equipment_customer_service`/`equipment_technical_engineer` 各 1 行，D192）**刻意保留在库中**作为负向断言数据源——白名单是 `listEnabledRoles` 的**超集方向**测试（白名单 ⊆ 过滤结果），脏数据被结构性吸收。
3. **C2 拒用 ResourceTemplate**：`DefaultMcpUriTemplateManager` 的"不匹配错误码"本仓无实测数据；引入会让负向④同时混入"未注册固定 URI"与"模板不匹配"两种语义，契约无法逐字冻结。固定白名单使范围类与标识类负向各自单一化。DEF-AC 延期确认（A-69）。
4. **单条 Role.USER（C4／D190／A-70）**：SDK `Role` 枚举无 SYSTEM；系统提示词语义以 `description` 声明+USER 消息承载，禁伪造角色。

## 四、设计说明（二）：错误码实测与"不做"

| 场景 | 实测码/message（定稿） | 教训 |
|---|---|---|
| 未注册 URI（含 traversal／`file:`／`classpath:`） | `-32002`／`"Resource not found"`（t11/t12 四帧同码同串） | D202：SDK 先挡，provider miss 分支线路不可达——**"handler 写了"不等于"线路能测"** |
| 未知 Prompt name | `-32602`／`"Invalid prompt name"`（t14①） | 任务书预测 D188"待实测禁凭猜"执行到位 |
| 未声明变量／缺必填 | `-32603`／IAE message 逐字透出（t14②③） | 择一理由：请求缺陷走协议错误而非 isError 载荷；注意规范页对缺参推荐 -32602，本仓因 IAE 原样透出落 -32603，**差异已注记禁互洗** |
| 能力未声明调用 list | `-32601`／`"Method not found: resources/list"`（t16 真子进程） | unit 与线路双口径闭环 |

不做清单：`size`/`annotations` 不填（零未实测字段）；`McpSyncServer.listResources()/listPrompts()` 公共面不扩；`fromSystemProperties` 之外不加新 env 通道；本代不 commit（A-71）。

## 五、核心机制

精确串命中判定（禁规范化）→ 快照 Supplier 延迟装载（保装配序）→ H82 LinkedHashMap 八字段序 → maxChars 预算（真实语料 excerpt 最长 79 字符**不触发**，生效性由合成夹具三事断言：队尾剔除/单段截/WARN）。

## 六、执行流程（负向验证方法，可复用）

1. 先写"白名单 ⊆ 既有过滤"方向断言，再写恰等断言——防 DB 脏数据把面撑大仍全绿（风险 4）。
2. 每条线路断言配**计数桩**：证明未命中分支零下游触达（零 FS/零 repo 调用）。
3. transcript 失败即取证：dump 前置到断言之前（S134）。
4. 恒等承诺用**字节数+逐节点 diff**双尺，禁"看起来一样"。

## 七、配置操作

三键见文档 1 §六；开启态冒烟推荐经测试域（`ResourcePromptAssemblyFixture` 四开关组合）而非手工装配——缺件拒启三条各有专例。

## 八、注意事项与风险

- **D205**：`new java.io.File(` 全限定名绕过 G-1 正则（迁入件实况在案）；后续代建议扩尺 `new\s+(java\.io\.)?File\(` 并裁决豁免注记。
- **D206**：真子进程内 guard 离绑全部 logback appender——stdio 模式下"落盘日志"预期须重开装配议题。
- **D203**：下游禁按 list 序消费（散列序）。
- 语料/seed 漂移即白名单失效：`McpResourcePermissionTest`/`McpSpecSingleSourceTest` 为回归哨兵；prompt_template 26 行与越界 2 支收工复测在案（禁写禁删）。
- 跨窗口并发（风险 8）：本代开工/收工 HEAD 均 `fce50a9`，零漂移。

引用：《MCP Specification 2025-06-18 Resources | 中文：资源》：https://modelcontextprotocol.io/specification/2025-06-18/server/resources ；《MCP Specification 2025-06-18 Prompts | 中文：提示》：https://modelcontextprotocol.io/specification/2025-06-18/server/prompts ；《Spring AI MCP Server Boot Starter reference/1.1 | 中文：Spring AI MCP 服务端启动器参考》：https://docs.spring.io/spring-ai/reference/1.1/api/mcp/mcp-server-boot-starter-docs.html （本仓未用 starter，仅边界对照）。
