# D57 双库收工对账（db-reconcile.md）

## MySQL（ai_db，127.0.0.1:3306，root + MYSQL_PASSWORD 环境变量注入）

| 判据 | 开工值 | 收工值 | 取证方式 |
|---|---|---|---|
| 表总数 | 54 | 54（未新增） | information_schema 现算 |
| `%device%` 表命中 | 0 | **0** | DeviceToolSideEffectGuardTest（run5 收工锚绿）+ JDBC 脚本双查；终态复测 AI_DB_TABLES=54/CHAT_SESSION=2604/CHAT_MESSAGE=5168/SPARE=0/PRINCIPAL=8 与登记逐值等 |
| chat_session / chat_message 行数 | 2604 / 5168 | 逐值等（before==after） | 测试内快照对账臂 |
| one_spare_stock / one_auth_principal 行数 | 0 / 8 | 逐值等（before==after） | 同上 |
| d54e2e*/d55e2e* distinct user_id | 8 | **8** | 测试内 SQL（列名实测=user_id，D178） |
| chat_session/chat_message tenant_id 列 | 无 | 无 | information_schema.columns（D178 钉） |
| 全程 DML | 无（A-62 未批） | 无——测试仅 SELECT | 代码评审 + 行数等式 |

注：`device_info_ledger`/`device_alert` 表在 ai_db **不存在**（设备投影=会话内存重建不落库）；
run1 测试按任务书 F-29 记忆列该两表致 SQLSyntaxError，属**测试抄记忆漂移**，run2 修正为现值四表。

## PostgreSQL（spring_ai）

| 判据 | 结论 |
|---|---|
| 本代代码路径 | 零 PG 触点（mcp 包+application.yml 追加不含 PG；测试族不连 PG） |
| 探针臂 | NOT RUN：42.7.2 驱动实测 `password authentication failed for user "public"`——该用户/口令组合在 M5 线从未实证（D55 先例即全 FAIL），登记为跨代既有观测，不阻塞本代 DoD（本代 PG 侧写操作=零，无可对账增量） |
| 待办移交 | D58 候选：PG 正确凭据核实后补探针件（不影响 D57 收工判据） |
