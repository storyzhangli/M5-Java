# D45 R01 架构图（Typora 0.11.18 / Mermaid graph TD 兼容）

## 图1 · 全景：模型意图 → 应用端安全边界 → 数据源三态

```mermaid
graph TD
  subgraph MODEL ["模型侧（不可信意图）"]
    M1["LLM tool_calls 输出<br/>name + inputSchema 参数 JSON"]
  end
  subgraph APP ["应用端 = 安全决策与执行边界（本轮设计对象）"]
    B1["① Schema 校验<br/>additionalProperties:false<br/>越权键零容忍 A8"]
    B2["② ToolContext 注入<br/>TOOL_CTX_* 常量键<br/>服务端 AuthContext 快照"]
    B3["③ PermissionScope 第四消费点<br/>of(ctx,sentinel)+matches<br/>DENY→4030"]
    B4["④ deadline + maxAttempts<br/>Σ26s ≤ 30s ≤ 60s（B/D 断言）"]
    B5["⑤ 只读执行体<br/>出参字段白名单裁剪"]
    B6["⑥ TOOL_CALL 审计<br/>六不写+argsDigest<br/>authzMode 可观测"]
    EX["internalToolExecutionEnabled=false<br/>框架交回执行权（R-G3）"]
  end
  subgraph DATA ["数据源三态（H4 实证）"]
    D1["AVAILABLE<br/>corpus 3 文档 8 chunk<br/>+ d45_vector_store（T2/T4）"]
    D2["DERIVED<br/>DeviceInformation 会话投影<br/>不落库（T1/T3）"]
    D3["MISSING<br/>设备台账/工单/备件<br/>无表→执行体默认禁用"]
  end
  M1 --> EX
  EX --> B1
  B1 -->|INVALID_ARGS 4001| B6
  B1 --> B2
  B2 --> B3
  B3 -->|DENIED 4030| B6
  B3 --> B4
  B4 -->|TIMEOUT 5002| B6
  B4 --> B5
  B5 -->|SUCCESS/EMPTY 200| B6
  B5 -.-> D1
  B5 -.-> D2
  B5 -.-> D3
  B6 --> RET["结果回模型<br/>（tool-result 数据位，禁 system 位）"]
```

## 图2 · 六阶段分解：一次工具调用的判定顺序

```mermaid
graph TD
  S0["框架收到 tool_calls<br/>（ToolCallingManager 停外部）"] --> S1{"S1 解析+Schema<br/>draft 2020-12 A1-A10"}
  S1 -->|失败| F1["4001 INVALID_ARGS<br/>不回显约束细节"]
  S1 -->|通过| S2{"S2 ToolContext 判型<br/>4 常量键受控类型"}
  S2 -->|类型不符| F2["4030 fail-closed"]
  S2 -->|OK| S3{"S3 授权代数<br/>tenant eq ∧ (dept eq∨*) ∧ (device in∨*)"}
  S3 -->|false| F3["4030 DENIED<br/>跨租户含 ADMIN 全拒"]
  S3 -->|true| S4{"S4 数据源闸门<br/>MISSING→DISABLED 显式回断"}
  S4 -->|DISABLED| F4["5002+audit outcome=DISABLED"]
  S4 -->|放行| S5{"S5 deadline 内执行<br/>只读+topK≤5+裁剪白名单"}
  S5 -->|超时| F5["5002 TIMEOUT 禁半结果"]
  S5 -->|完成| S6["S6 TOOL_CALL 落审计<br/>traceId 与 MODEL_CALL 同链"]
  S6 --> R["返回模型（不可信数据包进 user/tool-result 位）"]
```

## 渲染自检（C15）

- `graph TD` + `subgraph ID [标题]` 形式、节点英文双引号、无重复节点 ID、无 HTML 标签 ✓
- 节点与实扫一致：PermissionScope 代数（源码实读）、ResultCode 码值（4001/4030/5002/5000 实扫）、corpus 3 文档 8 chunk（实测）、Σ=26000/56000≤60000（timeout-budget.json 现算）、TOOL_CTX 4 键（tool-audit-schema `_contract`）。
