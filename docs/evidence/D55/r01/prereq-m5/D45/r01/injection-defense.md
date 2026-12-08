# 注入与越权防御设计 — D45 R01

> 对齐《OWASP Top 10 for LLM Applications 2026 | OWASP 生成式 AI 应用十大风险》：https://genai.owasp.org/top-10-for-llm-applications-2026/ （编号随版本变动，本表用 2026 版：LLM01/03/06/08；**禁与 2025 版 LLM06 Excessive Agency 混用**）。

## 四面映射到本仓落点

| 风险面 | OWASP 2026 | 本仓落点（既有不变式复用，零新建体系） |
|---|---|---|
| 提示注入（工具描述/参数） | LLM01 | ①工具 `description` 为开发者静态文本（catalog 冻结），运行时不可变；②Schema A8 越权键零容忍+模型同名键一律忽略；③`ChatInvocation` 三段分离不变式（record 注释实扫：「用户消息不可能被拼接进系统提示词位置」）扩展至工具参数位——toolInput 永远不是指令位 |
| 过度代理 | LLM03 | ①工具集只读（H3 副作用矩阵 24 格全 NONE）；②无建单能力（`DisabledFormalTicketPort` @ConditionalOnMissingBean+UOE 实扫+`DeviceChatService` 注入面无 Port）；③权限矩阵 288 格证明「模型无法通过任何参数组合获得 ADMIN 之外能力」——ADMIN 跨租户亦 DENY；④`internalToolExecutionEnabled=false`：执行边界在应用端 |
| 无界消耗 | LLM06 | ①maxToolCallsPerTurn=4；②topK≤5 服务端封顶；③Σdeadline 26s ≤ 30s 工具总预算（B 断言脚本现算）；④重试 ≤maxAttempts=2 且 `retryOnReadTimeout=false`（D 断言）；⑤T4 partKeyword 必填防全库枚举 |
| 隐藏上下文暴露 | LLM08 | ①出参字段白名单（每工具 allowedFields，C06 全表）；②审计六不写+argsDigest 摘要制（B1 断言）；③R2 二次收窄（成本/库存/客户身份不入 Schema）；④`callerUser` 脱敏（LogMaskingUtils 同纪律）；⑤ToolContext 受控类型（禁业务对象入 Map 序列化外溢） |

## 二次注入面（本设计核心新增面）

**工具返回值回流对话 = 不可信数据**：corpus 实测含指令性文本（如「禁止在系统带压状态下拆卸管路」类语句）。规定：

1. 工具输出（excerpt 等）在 D46 实现中**只能进 user/tool-result 数据位**，禁进 system 位/工具指令位——复用 `ChatInvocation` 三段分离不变式的扩展位（该 record 结构实扫为既有防线，工具链沿用不重写）。
2. 出参白名单裁剪在**服务端执行体完成后、返回模型前**（客户端不可见字段=不存在）。
3. 幻觉参数交叉校验：`deviceSerial` 与 `AuthContext.deviceScopes` 归属核验，不匹配即 DENY 4030（模型编造合法格式的不存在编号=无泄漏路径）。
4. 二跳调用面：本轮设计**无工具→工具链式调用**（无状态单跳，多轮循环编排=阶段外），Excessive Agency 面收敛为「4 只读函数」。

## D46 实现期防护清单（设计交付，实现断言）

- [ ] Schema 校验失败 → INVALID_ARGS(4001)，禁回显 Schema 内部约束细节（防探测）
- [ ] ToolContext 判型 fail-closed → PERMISSION_DENIED(4030)
- [ ] excerpt 包装位单测（禁 system 位断言）
- [ ] toolDescription 冻结哈希进 manifest
- [ ] maxToolCallsPerTurn 计数器 per-request 作用域（非 ThreadLocal，SSE 快照）
