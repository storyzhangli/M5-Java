# 失败语义 — D45 R01（五类封闭映射，禁新增码段）

> 机器码权威=`ResultCode`（实扫：SUCCESS 200 / PARAM_INVALID 4001 / AI_CONFIG_ERROR 5001 / AI_UNAVAILABLE 5002 / SYSTEM_ERROR 5000）+ `AccessProperties.denyCode=4030`（实扫）。模型侧分类=`ModelErrorCategory` 11 族值（retryable 标记在册）。

## 五类 × 映射表

| 工具失败类 | 触发条件 | ModelErrorCategory 对应 | 对外机读码 | audit outcome | 重试 | 用户面语义 |
|---|---|---|---|---|---|---|
| **INVALID_ARGS** | toolInput 不过 Schema（类型/长度/pattern/枚举/越权键） | `PARAM_ERROR`(retryable=false) | **4001** | INVALID_ARGS | 禁 | 「参数不合法」，模型可自纠重发（计入 maxToolCallsPerTurn） |
| **PERMISSION_DENIED** | PermissionScope.matches=false / 跨租户 / ToolContext 判型失败 fail-closed | —（非模型域，access 拒绝面） | **4030** | DENIED | 禁 | 对齐 D39 denyCode；O12 贯通项，**禁为工具另立码** |
| **TIMEOUT** | 超 deadline（R1 5s/R2 8s）或 totalDeadline 60s 耗尽 | `READ_TIMEOUT`(false) / `RATE_LIMIT_RECOVERABLE`(true) | **5002** | TIMEOUT | 仅幂等只读 ≤maxAttempts=2；`retryOnReadTimeout=false` 时读超时不重试 | 「暂不可用」；禁静默返回半截结果 |
| **BACKEND_FAIL** | 向量库不可达 / 数据源异常（MISSING 工具被误启用亦归此类显式失败） | `UPSTREAM_UNAVAILABLE`/`CONNECT_FAILURE`(true)、`RESPONSE_PARSE_ERROR`/`UNKNOWN`(false) | **5002/5000 族**（沿用既有分类映射，不扩列） | BACKEND_FAIL | 按 retryable 标记 | 禁降级全表扫描 |
| **EMPTY_RESULT** | 检索零命中 / 会话内无投影 | **非失败** | **200** | EMPTY | 不适用 | 「查无对应条目」——**空结果≠失败**（用户硬契约），模型据此继续澄清而非重试轰炸 |

## 附加显式态（契约新增语义位，非新增码段）

- **DISABLED**（T3/T4 执行体默认禁用）：对外仍 5002 族 + audit `outcome=DISABLED` 显式回断，**禁静默空结果冒充 EMPTY**（防止实现轮把禁用路径当生产路径——H4 日志面防线，`dataOrigin=MISSING`+`outcome=DISABLED` 双指标可发现）。

## 封闭性断言（C11）

1. 五类全部映射到既有 `ResultCode` 码集：{4001, 4030, 5000, 5002} + EMPTY=200 —— **新增码段=0**。
2. `ModelErrorCategory` 11 值零扩列；`ModelResilienceSupport` errorCode 族沿用不扩（D6）。
3. 拒绝面统一 4030（含 ToolContext 判型 fail-closed），O12 拒绝面机器码统一列为工具面依赖项（贯通轮次=D46，评审例外清单空）。
4. 失败类↔outcome 枚举封闭于 audit schema B 系（7 值 SUCCESS/EMPTY/DENIED/TIMEOUT/INVALID_ARGS/BACKEND_FAIL/DISABLED），实现轮加值=改契约过评审。
