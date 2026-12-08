# 超时与资源预算 — D45 R01（H5 唯一超时体系 = `app.ai.resilience`）

> 机器证据=`timeout-budget.json`（脚本 `docs\temp_docs\D45\d45_gen-timeout-budget.ps1` 现算，非手填）。参数源=`ModelResilienceProperties` 实测默认值（javap/源码双证）：connect 3s / read 30s / **totalDeadline 60s** / streamIdle 30s / maxAttempts 2 / retryOnReadTimeout=false / backoff 200ms×2.0≤5s jitter0.2。

## 工具预算表

| 工具 | 风险 | deadlineMs | 上界 | A 断言 |
|---|---|---:|---:|---|
| get_device_status | R1 | 5000 | ≤30000 | PASS |
| search_fault_manual | R1 | 5000 | ≤30000 | PASS |
| query_maintenance_ticket | R2 | 8000 | ≤10000 | PASS |
| query_spare_part | R2 | 8000 | ≤10000 | PASS |

## 四断言代入

- **A**（单工具）：∀T `deadline ≤ readTimeout(30s)` ∧ R2 `≤10s` → 4/4 PASS。
- **B**（一轮嵌套）：`modelTurnReserved(≥30000) + Σdeadline(5000+5000+8000+8000=26000) = 56000 ≤ 60000` → PASS（余量 4000ms）。
- **C**（无界消费，LLM06）：`maxToolCallsPerTurn=4`；`topK≤5` 服务端封顶（Schema maximum=5，A10 断言）→ PASS。
- **D**（重试放大）：重试仅幂等只读 ≤ maxAttempts=2；backoff 首次 200ms；读超时不重试（`retryOnReadTimeout=false` 防放大）。最坏单工具放大 `2×8000+200=16200 ≤ 30000` → PASS。

## 最坏情况算例（一轮全调 4 工具）

```
totalDeadline 60s
├─ 模型轮预留 ≥30s（首发意图 + 工具结果二次生成）
└─ 工具总预算 26s（=Σ deadline，含 R2 各自 8s + R1 各 5s）
   └─ 若发生重试（仅幂等只读）：单工具最坏 16.2s；
      预算耗尽路径 → TIMEOUT 显式失败语义，禁静默截半结果
```

## 禁则复核

零新增超时配置键（本轮仅引用 `app.ai.resilience` 既有键值）；工具级 deadline 是**契约值**（catalog），D46 落地时以执行体内部计时器消费，不回写 resilience 配置域。
