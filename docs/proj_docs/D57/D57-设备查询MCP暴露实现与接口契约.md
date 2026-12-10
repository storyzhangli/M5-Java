# D57 设备查询 MCP Tool：暴露实现与接口契约

> 代际：M5-Java / D57（2026-12）。主题：**暴露设备查询 MCP Tool**——把既有 `DeviceStatusTool` 经
> MCP 委派暴露，业务逻辑零改动、授权链零绕过。锚 `b17b7bb`，测试 66/66 全绿。
> 机检契约全文见 `docs\evidence\D57\r01\contract\device-mcp-tool-contract.md`，本文为工程解读。

## 一、是什么与为什么

MCP（Model Context Protocol，模型上下文协议）工具暴露=让协议对端（IDE/Client/模型网关）
能 `tools/list` 发现并 `tools/call` 调用设备查询。本代的核心工程约束不是"能不能调通"，而是
**暴露面扩大时治理面不许稀释**：REST/Chat 线路上已有的 4001/4030/5000/5002 判定、身份剥离、
审计链，必须原样成为 MCP 线路的判定——MCP 侧只许是"门面"，不许长出第二套业务。

```mermaid
graph TD
    subgraph MCP_FACE ["MCP 门面（com.zl.d57.mcp，本代 +2 件）"]
        A["McpLocalServer.start 四参装配"] --> B["DeviceStatusMcpTool.handle"]
        C["McpPrincipalBinding 装配期身份快照"] --> B
    end
    subgraph GOV ["既有治理面（零改动，KP100 SHA 等值）"]
        D["ToolExecutionService.execute"] --> E["ToolInputValidator 4001"]
        D --> F["身份剥离 :391-397 唯一声明点"]
        D --> G["executeDeviceStatus → DeviceStatusTool.query 4030/EMPTY/SUCCESS"]
    end
    B --> D
    G --> H["outcome→CallToolResult(isError) 七值映射"]
```

## 二、四个关键决策（为什么这样写）

1. **schema 三点同源**（KP101）：MCP 侧 `schemaJson()` = classpath 资源逐字 =
   `ToolDefinitionFactory.T1_SCHEMA_RESOURCE` 所指。资源路径以**常量引用**而非重打字面；
   D56 曾把一版 schema 内联进 `McpLocalSpec` 文本块（自造工具可行，业务工具即分叉起点）。
   机检：`DeviceToolSchemaSingleSourceTest` 5 例，含"反内联"方向钉。

2. **身份唯一入口=装配期 `McpPrincipalBinding`**（通道①，A-56）：MCP stdio 帧的
   `arguments` 由对端全权构造，天然不可信。绑定对象携带 userId/tenant/scope/sessionId/
   当前消息，由 `PermissionScope.of(auth, wildcard)` 派生（禁手拼 scope）。请求属性型
   上下文 API（`ServerTransportContextExtractor` 等）在 mcp 包零出现——G-3 尺。

3. **七值映射无 default**（D182）：`isErrorFor(ToolOutcome)` 用穷尽 switch——枚举新增
   `DISABLED` 时编译期即炸，测试期 `assertEquals(7, values().length)` 二次拦截。
   "六值/七值"之争的答案永远在磁盘上，不在任务书里。

4. **装配责任外移**（D183）：`McpLocalServer.start` 收**已装配的委派件**而不是
   `ToolExecutionService`。若在装配类内 new `DeviceStatusTool(history, extractor, ...)`，
   mcp 包代码区必出现数据访问类型引用，与"10 件零命中"纯度尺冲突。装配点外移后，
   **依赖方向 = 调用方知道一切、门面知道工具名**，这正是 G-2 想钉的东西。

## 三、开关与 fail-fast 语义

`app.mcp.device-tool.{enabled|bind-user-id|bind-tenant-id|bind-session-id}` 四键，
env 双形态等值注入（`D57_MCP_DEVICE_TOOL_*` 与主形态 `D57_MCP_*`，G-6），默认全关。
两个入口（三参/四参）在 `enabled=true` 且缺委派件时
**一律拒启**——比"静默不注册"好：后者制造"配置说开了、线路里没有"的排障黑洞。

关态行为与 D56 逐帧恒等（tools/list 恰 1 件，L2 t8 线路级复证）；开态恰 2 件（DoD-10 逐字名单）。

## 四、验证入口（怎么复跑）

```powershell
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
# MYSQL_PASSWORD 必须已注入（真库臂 fail-on-missing，禁静默 skip）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f D57\pom.xml -pl D57_MCP_Tool_EEQ clean test
```

预期 `Tests run: 66, Failures: 0, Errors: 0, Skipped: 0`；L2 transcript 落
`target\d57-l2\*.txt`（8 件，逐帧 C→S/S→C 原文）。

## 五、工程实践注记

- **件型超标不是缺陷，隐瞒超标才是**：`DeviceStatusMcpTool` 11433B（目标 ≤9000B）源于
  每段判定理由入注——质量报告如实登记，不回删注释凑数。
- **测试抄记忆是本代 14 处 run1 失败的统一根因**：文案"设备不在调用方可见域"（无"内"）、
  `required=["scope"]`（非 message）、chain 键=剩余量（非时间戳）——凡断言既有系统的
  字符串/结构，先从磁盘或失败输出取真值再落码。
- 下一步（D58 候选）：Spring 容器装配位接线（D183 外移后的生产闭环）、M2 子进程真链路、
  PG 凭据探针、`DISABLED` 真触发臂。
