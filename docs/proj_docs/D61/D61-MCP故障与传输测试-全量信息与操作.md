# D61 MCP 故障与传输测试 · 全量信息与操作

代际：D61（承 D57 设备 Tool → D58 资源/Prompt → D59 Client 集成 → D60 身份/权限 → **D61 故障与传输**）
仓库：`E:\AI\project\AI-Learning-one\M5-Java`｜模块：`D61\D61_MCP_FATT`｜包根：`com.zl.d61`
基线：`master`／HEAD `123d459`／19 commits（开工前 `git status --porcelain` 0 行）
授权：用户「A-98…A-105 全部采用推荐」＋「优先保证迭代完成与质量，不以 token／mvn 轮次／冒烟次数打断」

---

## 1. 概述

### 1.1 本代要回答的三个问题

1. **传输**：本代只保留 stdio（进程边界即信任边界），第二种传输**只写决策记录不写代码**——这条线是否真的封死了？（C17／G-19／TD 册）
2. **故障**：连接超时、服务端中途死、脏帧、错误输出四类故障，在 SDK `mcp-core 0.18.3` 上**实测**是什么形态？（FT-01…FT-04／C20）
3. **收口**：健康检查与安全关闭能否在无框架（不引 actuator、不开端口）的前提下机检？（C19／C21／A-101／A-102）

### 1.2 交付物与状态

| 交付 | 落点 | 状态 |
|---|---|---|
| 设备侧故障测试报告（交付物一） | `docs\evidence\D61\r01\fault\mcp-fault-test-report.md` | **PASS**（含红项归因与 NOT RUN 清单） |
| 传输决策记录（交付物二） | `docs\evidence\D61\r01\transport\transport-decision-record.md` | **PASS**（TD-01…TD-06） |
| 故障契约增量 C17–C22 | `docs\evidence\D61\r01\contracts\d61-fault-contract.md` | **PASS** |
| 调用时序（三图＋文字） | `docs\evidence\D61\r01\sequence\d61-fault-sequence.md` | **PASS** |
| 重建/重启协商证据 | `docs\evidence\D61\r01\protocol\d61-rebuild-negotiation.json` | **PASS**（r6 运行期再生） |
| 守卫转录 | `docs\evidence\D61\r01\logs\guards-transcript.txt` | **PASS**（G-19…G-25 七尺） |
| 新增主码件 | `McpConnectionHealthProbe.java`（A-101）＋`McpLocalServerMain` 钩子（A-102） | **PASS** |
| 新增测试件 | 5 件（Transport／Rebuild／Restart／Malformed／Graceful） | **PASS**：r6 与 r6b 两次独立全量 **48 执行／0F／0E** |

### 1.3 本代不做清单（显式边界，禁被后续代际当遗漏）

- 不实现第二传输（HTTP/SSE/WebSocket 系）——见 TD-01／TD-02／§8.1 勘误 D277。
- 不引入 `spring-ai-starter-mcp-*`——承 D59 A-74 改判（全链零 starter）。
- 不给主码加自动重连环——恢复一律是「会话重建」（C18／G-22）。
- 不改 pom、不改 `application.yml`、不改冻结契约 C9/C10–C16。
- 不 commit、不 push、不删临时件。

---

## 2. 架构

```mermaid
graph TD
  A["D61 测试 JVM (surefire fork)"] -->|"newSession argv"| B["子进程 McpTestServerMain (stdio)"]
  A -->|"ProcessHandle.of(pid)"| B
  B --> C["McpLocalServer (SDK 0.18.3)"]
  C --> D["StdioServerTransportProvider"]
  D -->|"stdout: 仅 JSON-RPC 帧"| A
  D -->|"stderr: [d61-mcp-test] 诊断行"| E["logs 与转录件"]
  A -->|"内存管道 PipedStream"| F["L1 服务实例 (无进程)"]
  F --> D
  G["McpLocalServerMain (生产入口)"] -->|"addShutdownHook (唯一)"| H["shutdownOnce"]
  H --> I["server.shutdown()"]
  H --> J["assembly.close()"]
  K["McpConnectionHealthProbe"] -->|"describe/isInitialized/result/ping"| A
```

进程边界与故障注入点的关系（本代全部实测都落在这四个口子上）：

| 注入口 | 位置 | 可注入什么 | 不可注入什么 |
|---|---|---|---|
| `newSession(...)` 入参 | Client 侧 | 超时尺度（300 ms／4000 ms／12 s） | 服务端行为 |
| `McpTestServerMain` 注入键 | 子进程内 | `slowms`／`hang-ms`／`die-after-ms`／`bad-frames`／`bind`／`change-delay-ms`／`extra-tool` | 生产主码路径 |
| 内存管道（L1） | 测试 JVM 内 | 任意脏帧、脏帧与握手的**先后序** | 进程级死与 exit 码 |
| transport 的 `OutputStream`（L2） | 真子进程 stdin | 脏帧、撕裂帧、握手前投毒 | `ProcessBuilder`（`getProcessBuilder()` 为 protected，S177） |

---

## 3. 原理（为什么是这样，不是"应该"那样）

### 3.1 脏帧的两个本质不同的面（C20）

实测（FT-04a 五值逐值、每值一个新服务实例）得到的是**两类完全不同的失效**，不能一句"非法输入被拒绝"概括：

1. **非 JSON 族**（`plain`／`empty`／`badid`／`huge`）：入站读环在解析处**终止**，脏帧之后的合法帧**永不再被应答**，且**不回吐任何 error 帧**（`frames=1 sample=<<READER-CLOSED>>`）。服务实例内部 `listTools()` 仍 `size=1`——即"进程活着、信道已死"，这是最容易被误判为"工具没了"的形态。
2. **结构合法但语义残缺族**（`nojsonrpc`，缺 `jsonrpc` 成员）：**被宽松受理并正常应答**（`frames=2`，回 `id=9`），链路存活（`MF6-DUMP lenient=true followup=true`）。

对照面（同一条链路）：未知工具名 → 规范 **error 帧** `-32602`（`MF3-DUMP`）；未知通知 → 无应答且无害（mf4）。**结论：线路层脏帧走"静默断链"，载荷层违规走"显式 error 帧"，二者不可混为一条判据**——这正是本代把 FT-04 拆成 a/b/c 三臂的原因。

### 3.2 L2 真子进程的两条附加结论

- **握手前投毒**使 `initialize` 永不返回（`MF7-DUMP framesBeforeInit=0 alive=true`）→ 结论：**初始化超时窗是必需防线，不是可选优化**。
- 脏帧后子进程**一律不退出**、stdout **0 个 error 帧**（`MF5-DUMP frames=0 alive=true stdoutHasError=false`）→ 客户端不能依赖"进程死了"来发现信道污染；只能依赖超时＋pid＋stderr 三面合看（C22 五层的价值在此）。
- 服务端反向脏输出（`bad-frames=partial`）会把下一合法应答**粘连**成非法行：`RS4-DUMP glued={"jsonrpc":"2.0","id":{"jsonrpc":"2.0","id":4343,…`——无换行即无帧界，这是 stdio 帧协议的硬代价面。

### 3.3 "重连"在本代只有会话重建（C18）

javap 实测 SDK **无 reconnect API**；主码 `McpDialogBridgeHolder` 的 `tried` 位一旦置起即恒 `null`（一次定终态），因此本代的恢复语义只有一条路：**丢弃旧 Session → 工厂重开 → initialize → tools/list 复通**，且新子进程 pid 必不等（`RB1`／`RB5` 实测 pid1≠pid2）。守卫 G-22 用"代码区 `for/while` 紧邻 retry/reconnect 命中 0"把这条约束钉成尺，防止后续代际"顺手"加自动重试。

### 3.4 关闭判据是不对称三证（C19）

Client 侧 `closeGracefully()` 返回 boolean，Server 侧 `shutdown()` **不返回布尔**（S176：`awaitForExit()` 无超时参且返回 void）→ 关闭成立与否只能合取三证：`boolean=true` ∧ `awaitForExit` 有界返回（测试侧以 `Process.waitFor(timeout)` 兜底）∧ `ProcessHandle.of(pid)` 复查为空（`GS8-DUMP pid=29204 goneAfterClientClose=true`）。禁以 Server 侧返回值作证据。

### 3.5 关停钩子与 Windows 语义（A-102）

`McpLocalServerMain` 只在**成功装配之后**注册唯一一个钩子（L114-115），使 exit 2/3/4/5 四档拒启路径不挂钩子；两个调用点（main 中断路径 L129／钩子）经 `SHUTDOWN_ONCE` CAS 合流（`GS6-DUMP begin=1 end=1 skip=1 protocolFail=0 assemblyFail=0`）。

**平台边界（实测，不是常识）**：Windows 下 `Process.destroy()`／`destroyForcibly()` 属 TerminateProcess 形，**不触发 JVM shutdown hook**（`D61KillProbe` 两臂 `hookRan=false`）→ 本代把"钩子真进程触发臂"标 **NOT RUN** 并附该转录为据，改以同包直调 `shutdownOnce` 断言幂等＋顺序。**推论**：在本平台上，关停保证不能依赖外部 kill，必须显式走 `shutdownOnce` 或容器 `@PreDestroy`。

---

## 4. 核心代码

### 4.1 `McpConnectionHealthProbe#snapshot`（A-101，新主码件，90 行／4 128 B）

只用五个在册 API（`McpClientDiagnostics#describe`／`isInitialized()`／`getCurrentInitializationResult()`／`ping()`／`ProcessHandle#of`），零 bean、零端口、零 `System.out`；键序封闭：

```java
// McpConnectionHealthProbe.java:41-64（节选）
public static String snapshot(McpSyncClient client, long childPid) {
    StringBuilder sb = new StringBuilder(LINE_PREFIX).append(' ');   // "[d61-mcp-health]"
    sb.append(McpClientDiagnostics.describe(client));
    sb.append(" childPid=").append(childPid);
    sb.append(" alive=").append(aliveOf(childPid));
    String initFlag = initOk(client);
    sb.append(" initOk=").append(initFlag);
    long rttMs = -1L; String probeFailed = "none";
    if ("true".equals(initFlag)) {                 // 未握手不发 ping：那是"未就绪"而非"链路故障"
        long begin = System.nanoTime();
        try { client.ping(); rttMs = (System.nanoTime() - begin) / 1_000_000L; }
        catch (RuntimeException pingFailure) { probeFailed = pingFailure.getClass().getName(); }
    }
    sb.append(" pingRttMs=").append(rttMs);
    sb.append(" probeFailed=").append(probeFailed);
    return sb.toString();
}
```

实测三形（报告 §2 FT-05c 行）：活会话 `state=INITIALIZED … alive=true pingRttMs=4`；null 客户端 `state=NULL_CLIENT childPid=-1 alive=unknown pingRttMs=-1`；已关会话 `state=NOT_INITIALIZED … alive=false initOk=false`。注意 `pingRttMs=-1` 与 `probeFailed=none` 的组合**不得读成"探测成功"**。

### 4.2 `McpLocalServerMain#shutdownOnce`（A-102，`+48 −5`，现 163 行）

```java
// McpLocalServerMain.java:113-115 钩子只注册一次，且在四档 System.exit 之后
Runtime.getRuntime().addShutdownHook(
        new Thread(() -> shutdownOnce(server, productionAssembly), "d61-mcp-shutdown"));

// McpLocalServerMain.java:139-162（节选）
static void shutdownOnce(McpLocalServer server, McpServerProductionAssembly assembly) {
    if (!SHUTDOWN_ONCE.compareAndSet(false, true)) {
        System.err.println("[d61-mcp] shutdown already performed, skipping"); return;
    }
    System.err.println("[d61-mcp] shutdown begin");
    try { server.shutdown(); }                       // 先协议面
    catch (RuntimeException | Error e) { /* stderr 记类名 */ }
    if (assembly != null) { try { assembly.close(); } catch (RuntimeException | Error e) { } }  // 后容器
    System.err.println("[d61-mcp] shutdown end");
}
```

设计册说"约 +18 行"，实落 **+43 行**（差额来自 javadoc 与失败分支的类名记录）→ 偏差登记入 §18。

### 4.3 测试内起服定式与两处必要防御

```java
// 内存管道（L1）：不起进程，每值一个新实例，避免脏帧污染互相干扰
PipedInputStream in = new PipedInputStream(new PipedOutputStream());
PipedOutputStream out = new PipedOutputStream(new PipedInputStream());
McpLocalServer srv = McpLocalServer.start(props, in, out);   // 注意：返回 McpLocalServer，不是 McpSyncServer

// 真子进程臂：写前判存活，关停后写会抛 IOException: Read end dead
private static boolean tolerantWrite(OutputStream out, String frame) { try { out.write(...); return true; } catch (IOException e) { return false; } }
```

两个定式坑（本代实测）：**未 `initialize` 就 `closeGracefully()` 抛裸 NPE**（S184）；**surefire 下 `@BeforeAll` 跨方法持有真子进程会话不稳定**（S187／D280）→ 本代 Graceful 与 Rebuild 两件一律改为「方法内建会话＋方法内收口」，判据一条不减。

---

## 5. 执行流程（§9.4 编排实录）

| 轮次 | 动作                                                         | 过轮判据                              | 实测结果                                                     |
| ---- | ------------------------------------------------------------ | ------------------------------------- | ------------------------------------------------------------ |
| r1   | 迁入 D60 23 件（168 个 `@Test` + 5 个参数化测试）→ 编译 → 全量测试 | 件数与 `@Test` 数量恒等；红项逐件归因 | **193/0/0/15 SUCCESS**；每件增加 6 行迁入注记（A-103）       |
| r1b  | 门控臂开键实跑                                               | 三态如实记录                          | **12 PASS / 3 FAIL**；FAIL 定性为夹具无数据                  |
| r2   | 主码最小增量（探针件 + 单钩子）                              | 关闭态行为恒等                        | 全量复跑 **193/0/2/15**；双证归因：D61 单类 7/7 绿 + D60 零改动对照 7 run / 1 error |
| r3   | FT-04 脏帧先跑后写 + FT-01/02                                | 逐值转录；禁止按预期填表              | L1 五值、L2 真进程、反向 error 帧，全部实测落册              |
| r4   | FT-03 真进程重启 + 三注入键                                  | PID 对照与耗时入证；进程普查          | `exitCode=7` / `elapsedMs=3705`，复通；本轮残留 killprobe 两进程已按命令行全匹配回收 |
| r5   | 守卫 G-19 至 G-25 + 证据归档                                 | 七尺全 PASS                           | **七尺 PASS**；脚本首跑三坑 S188/S189/S190 修复后复跑        |
| r6   | 终局全量 + 终查                                              | 数字与指纹落册                        | **241/0/2/15**（r6）与 **241/0/4/15**（r6b）；两红同源件     |

```powershell
# PowerShell 7 —— 本代全部命令的实际形态
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
# 全量
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f 'D61\pom.xml' -pl 'D61_MCP_FATT' test *>&1 |
  Out-File 'E:\AI\project\AI-Learning-one\M5-Java\docs\temp_docs\D61\mvn-r6-full.txt' -Encoding utf8
# 单件复跑（禁直调 mvn surefire:test，S180：argLine 占位符不解析）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f 'D61\pom.xml' -pl 'D61_MCP_FATT' test '-Dtest=McpClientTimeoutTest' '-Dsurefire.failIfNoSpecifiedTests=false'
# 免 mvn 独立探针（classpath 取 d61-cp.txt 262 项；参数文件内路径必须写正斜杠，S182）
& 'D:\SoftwareInstall\JDK\JDK21\bin\javac.exe' '@E:\AI\project\AI-Learning-one\M5-Java\docs\temp_docs\D61\javac-probe2.txt'
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe'   '@E:\AI\project\AI-Learning-one\M5-Java\docs\temp_docs\D61\run-probe2.txt'
```

---

## 6. 配置

1. **本代零新增键位**（A-98 推荐：超时尺度走 `newSession` 入参，不进 yml）。守卫 G-25 现测：`app:` 顶级唯一＝1、`spring.ai.mcp` 键位命中 **0**、`health`/`shutdown`/`graceful`/`reconnect` 键位命中 **0**（`application.yml` 476 行；L49 注释里出现 `spring.ai.*` 字样属注释非键位，尺已剥注释，S189）。
2. 在册 mcp 键位面（未改）：`app.mcp.transport`（L71，`${D61_MCP_TRANSPORT:stdio}`）／`app.mcp.server`（L72）／`app.mcp.client`（L80）／`tools-list-changed-enabled`（L96，默认 false）／`dialog-bridge-enabled`（L98，默认 false）。
3. 测试侧注入键全集（`McpTestServerMain`，仅 test 树）：`d61.test.bind=admin|user|none`、`d61.test.slowms`、`d61.test.change-delay-ms`、`d61.test.extra-tool`、`d61.test.hang-ms`、`d61.test.die-after-ms`、`d61.test.bad-frames=plain|partial|nonobj`；ready 行回显全部键。**注意**：注册 `get_device_status` 需 `-Dd61.mcp.device-tool.enabled=true`，仅 `bind=user` 不够（本代 retry1 因此 4 例报 `Mcp Unknown tool`）。
4. 门控键（默认关，故 r6/r6b 为 Skipped）：`-Dd61.r2.process=true`、`-Dd61.r2.e2e=true`。
5. 环境：`JAVA_HOME=D:\SoftwareInstall\JDK\JDK21`（java 21.0.7）；离线仓 `D:\SoftwareInstall\Apache\repository`（**禁传 `-Dmaven.repo.local`**）；`logback-mcp-stdio.xml` 为 Stdio 信道 `logging.config` 钉死件——它已被 A-104 点名为 `-text`（见 §8）。

---

## 7. 验证

### 7.1 判据（怎么看）

```powershell
# 1) 判定行只看 ASCII 形态（中文段可能被 GBK 码页损坏，S166）
Select-String -LiteralPath 'E:\AI\project\AI-Learning-one\M5-Java\docs\temp_docs\D61\mvn-r6-full.txt' -Pattern 'Tests run:|BUILD'
# 2) 单件详情
Get-Content -LiteralPath 'E:\AI\project\AI-Learning-one\M5-Java\D61\D61_MCP_FATT\target\surefire-reports\com.zl.d61.mcp.McpClientTimeoutTest.txt'
# 3) 守卫复跑（七尺）
& pwsh -NoProfile -ExecutionPolicy Bypass -File 'E:\AI\project\AI-Learning-one\M5-Java\docs\temp_docs\D61\d61-guards-r5.ps1'
```

### 7.2 实测结果（全带统计口径）

| 项 | 结果 | 口径 |
|---|---|---|
| 终局全量 | `241 run／0 Failures／2 Errors／15 Skipped`（BUILD FAILURE）；复现轮 `241/0/4/15` | 执行数（含参数化展开）；件数 25 测试类 |
| 本代新建 5 件 | r6 **48 run／0F／0E**，r6b **48 run／0F／0E** | 37 `@Test`＋2 `@ParameterizedTest`，展开 48 |
| 迁入 23 件 | 193 执行；r1 全绿；r6/r6b 红集中在 `McpClientTimeoutTest` 的 `slowChild` 四臂 | 168 `@Test`＋5 参数化 |
| 门控 15 例 | r6/r6b **Skipped**（未开键）；r1b 开键 12 PASS／3 FAIL | 件级 13＋2 |
| 守卫 | G-19…G-25 **七尺全 PASS** | 转录 `evidence\D61\r01\logs\guards-transcript.txt`（1 742 B／CR0／无 BOM） |
| DB 对账 | 前后恒等：`one_auth_principal` 8／usable 4／disabled 2；`chat_session` 2604／`chat_message` 5168／`%r2e2e%` 0；PG 18.7、`*vector_store` 39 张、`d61_vector_store` 存在／**0 行** | 只 SELECT，禁 DML；区分「表存在／有数据／可查询」 |
| 进程普查 | 基线 2（pid 8556 nacos／6756 未留命令行）→ 终查清理本轮 killprobe 残留 2 个后＝**1**（8556）；基线 6756 在本轮期间自然消失（其 pid 号后被 Windows 复用为测试子进程） | 清理前逐条读 `Win32_Process.CommandLine` 全匹配 `temp_docs\D61\killprobe-classes`＋`D61KillProbe` |
| 零写入 | `git status --porcelain --untracked-files=no` 仅 2 项：`.gitattributes`(M，A-104 授权)、`McpLocalServerMain.java`(M，A-102 授权)；未跟踪新增仅 `McpConnectionHealthProbe.java`、`src/test/java/`、`docs/evidence/D61/` | 四件合取另含 `check-ignore`→`.gitignore:40:/docs/temp_docs/`、`git ls-files docs/temp_docs/D61`→**0 行** |
| 关键件指纹 | 两 pom／`application.yml`／`logback-spring.xml` 复算与 §1.5 表逐行相同；`.gitattributes` 追加前 `6D284267B812`／11 811 B／145 LF，追加后 `6E4E8F9BD3E2`／12 774 B／157 LF／CR0／无 BOM | SHA-256 前 12 位；字节数取 `[IO.File]::ReadAllBytes().Length`（S172） |

### 7.3 DoD 自评（逐条，禁空话）

| DoD | 判定 | 依据 |
|---|---|---|
| 1 传输零扩张 | **PASS** | G-19＋td8（`mainFiles=413 forbiddenHits=0 syncSites=1`） |
| 2 TD 册六条五列 | **PASS** | `transport-decision-record.md` |
| 3 FT 五类全覆盖且各含正负向 | **PASS** | 报告 §2（正向 mf2／rb1／rs6／x54；负向 mf1／mf5／td3／rs1…） |
| 4 非法帧逐值实测、无预填 | **PASS** | `MF1-DUMP` 五值＋三条 L2 探针转录 |
| 5 重连＝会话重建、零自动重试 | **PASS** | G-22＋`McpToolTurnRouterR2Test:67,78` |
| 6 关闭三证合取 | **PASS** | gs8＋`GS8-DUMP` |
| 7 健康快照机检 | **PASS** | gs2 键序尺＋G-23 |
| 8 新增全绿或逐项归因 | **PASS**（红项归因另有） | 48/0/0 两次复现 |
| 9 迁入零回归 | **FAIL（部分，已定性）** | `McpClientTimeoutTest` 定标贴边，见报告 §4.1；非本代改动所致 |
| 10 五层分列 | **PASS** | 报告 §3 |
| 11 零降级零第二通道 | **PASS** | G-20（pom diff 0 行）＋C9 原样 |
| 12 守卫全 PASS 且转录落 `logs\` | **PASS** | 七尺 |
| 13 DB 前后恒等 | **PASS** | 两份探针转录 |
| 14 进程终查＝基线 | **部分**（终查 1 个 vs 基线 2；差值原因见 §7.2） | 命令行全匹配回收记录 |
| 15 两件文档落盘且口径一致 | **PASS** | 本件＋实践指南 |
| 16 四段式汇报 | **PASS** | 见交回消息 |

---

## 8. 注意事项与风险

```mermaid
graph TD
  A["看到工具调用无应答"] --> B{"stdout 是否出现 error 帧"}
  B -->|"0 帧"| C["线路层脏帧：读环已终止，进程仍活 → 重建会话"]
  B -->|"有 error 帧"| D{"code 位"}
  D -->|"-32602"| E["载荷层：工具名/参数越界，链路仍存活"]
  D -->|"其他"| F["按 payload 原样上报，禁反推 ToolOutcome"]
  C --> G{"pid 是否存活"}
  G -->|"alive=true"| H["查 stderr 的 JsonParseException / IllegalArgumentException"]
  G -->|"alive=false"| I["查 exit 码（本代实测 7 = die-after 自杀形）"]
```

1. **别把"进程活着"读成"链路活着"**：本代最强的一条实测结论（§3.1）。
2. **快照三态不可压缩**：`pingRttMs=-1`／`probeFailed=none` 只表示"未探测"，不是健康。
3. **迁入件定标贴边是本仓的系统性风险**：`slowChild` 的 4000 ms 与本机冷启 4.09～4.20 s 重叠；后续代际新建件一律取 ≥9000 ms（本代新件用 12 000 ms，S185）。
4. **门控臂全绿需要 DML 授权**（夹具 `chat_session`／`chat_message` 无 `%r2e2e%` 行）——本代未注入、未放宽期望。
5. **Windows 不响应外部 kill 的钩子**：运维关停必须显式路径（§3.5）。
6. `.gitattributes` 本代追加 7 条 `-text`（A-104，12 774 B／157 LF）；只追加末尾未插改既有行，`git check-attr text eol` 对七路径逐条复验得 `text: unset`；未再叠加 `eol=lf`（docs 树与 `*.java` 已由上文覆盖）。
7. 转录件里出现 `REAP-DUMP[...]` 夹带 CLIXML 噪声属预期形态，不是错误。
8. 临时件全量保留在 `docs\temp_docs\D61\`（含探针源码、`probe-classes\`、`staging-classes\`、17 对归一化对照件、各轮 mvn 输出），**未删除**，由用户处置。
