# D56 R02 进程泄漏实测（D166 由文档登记升级为实测确证）

采集时间：2026-12-09 15:5x（本轮 OS 层实测，尺：Win32_Process.CommandLine 匹配 com.zl.d56.mcp.McpLocalServerMain）
采集方式：Get-CimInstance Win32_Process + 两次 CPU 采样（间隔 6 s）判挂起

## 实测结果：仓库闲置期仍驻留 5 个 MCP Server 子进程

| pid | 启动时刻 | 命令行尾部特征 | 来源判定 | 6 s CPU 增量 |
|---|---|---|---|---|
| 24028 | 10:48:29 | -Dd56.mcp.enabled=true -Dd56.mcp.transport=stdio | 手工 Start-Process 探针 | 0 |
| 17796 | 10:55:21 | 同上 | 手工 Start-Process 探针 | 0 |
| 23900 | 11:15:01 | …target\classes（无 d56.mcp.* 参数） | mvn test 的 surefire fork | 0 |
| 29408 | 11:15:17 | 同上 | mvn test 的 surefire fork | 0 |
| 22912 | 11:15:30 | 同上 | mvn test 的 surefire fork | 0.02 |

分类计数：手工探针 2 件 + 测试链路 3 件 = 5 件。

## 结论（定性变更）

原 D166 记述为「stdin EOF 后子进程 main 仍 park 不退出 → 孤儿进程边界」，
语气偏向「手工探针使用不当」。本轮实测推翻该定性：
11:15 的 3 个进程命令行不含 -Dd56.mcp.* 系统属性、且紧接一轮 mvn test 时间戳，
属 surefire fork 出的 JVM 通过 McpLocalClient 拉起的 Server 子进程。
**即 mvn test 正常结束后子进程未被回收 → 每跑一轮测试可能泄漏若干 OS 进程。**
故 D166 严重度从「使用边界」升为「测试链路缺陷」。

## 处置

5 个进程已按命令行精确匹配终止（Stop-Process）。
终止后残留 0；用户环境的 3 个 java 进程（Nacos standalone 2920、
IntelliJ BuildMain 25804、IntelliJ RemoteMavenServer36 4620）**未触碰**——
其中 4620 启动时刻与形态极易误判为本轮 Maven 进程，是靠完整命令行排除的。

## 未修的修复方案（待裁，因涉本代实现文件与已验绿语义）

- 方案 A（最小）：McpLocalClient.Session 实现 AutoCloseable，close() 内在
  closeGracefully() 之后补 process.destroyForcibly() + waitFor 超时兜底。
- 方案 B（测试侧）：McpLocalSubprocessIntegrationTest 加 @AfterAll 扫描并回收
  本测试树启动的子进程（按 pid 登记表，不用全局进程名匹配，避免误杀）。
- 方案 C（实现侧根治）：McpLocalServerMain 主循环在 stdin 读到 EOF 时主动 shutdown 并 return，
  而非 LockSupport.park() 永挂 —— 但这会改变 T-E/T-E2 已钉的关闭语义，须同步改断言。
建议 A+B 同批（C 留下一代，因其牵动 DoD-1 的关闭语义证据链）。