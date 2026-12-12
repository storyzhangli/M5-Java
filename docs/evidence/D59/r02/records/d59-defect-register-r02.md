# D59-R2 缺陷与新发现登记册（生产装配+对话链路+真 E2E 轮）

> 代际：M5-Java / D59 R2；编号承 R01（D220–D232 见 r01 册），本代自 **D233**。
> 状态口径：FIXED=主码已修 ／ TEST-ADJ=测试口径按实测定案 ／ OPEN=待后续轮 ／ DECISION=路线裁决登记。

## D233｜bind 三键声明未兑现 → 本代装配面兑现（FIXED）

- R01 遗留：`McpLocalProperties` L208-210 声明 bind-user-id/bind-tenant-id/bind-session-id 三键但无消费方。
- 本代兑现：`McpServerProductionAssembly` 读三键 → 宿主侧 `ToolExecutionContext` 绑定（任务书⑤：
  可信身份由**宿主侧**注入，模型参数面零身份通道）。守卫 G-5r2 三向互证（yml 行×props 访问器×装配消费）。

## D234｜client.args 悬空键 → splitArgs 消费兑现（FIXED）

- R01 遗留：`McpLocalProperties.args` 键有声明无消费。本代 `McpClientSessionFactory.openRaw` L100-135
  以 `splitArgs(c.getArgs())` 注入 ServerMain argv（`--args k=v` 通道）。G-5r2 PASS。

## D235｜SpringApplicationBuilder.properties() = defaultProperties 被 yml 现值压制（FIXED·本代根因①）

- **实证链**：子进程 stderr 实锤 `production assembly refused: NoSuchBeanDefinitionException:
  AuthPrincipalRepository`（probe-servermain-stderr.txt）；该件 `@ConditionalOnProperty(app.access.enabled=true)`
  而 yml 现值 `${ACCESS_ENABLED:false}`——builder.properties() 落 **defaultProperties（最低优先级）**，
  条件件恒不注册。修复=改 `.run("--app.access.enabled=true", "--logging.config=…", …)` commandLineArgs
  （最高优先级）；装配件+e2e 件（NoSuchBean McpToolTurnRouter 同犯）两处同修。
- **教训**：条件件开闸钉项永远走命令行形，defaultProperties 只配当"无 yml 现值时的兜底"。

## D236｜R01 negotiation 测试件自写 r01 锚路径（OPEN·登记不改）

- `McpClientRoundTripTest#negotiationEvidenceDump` 硬编码写 `docs/evidence/D59/r01/protocol/
  client-negotiation.json`，每次跑批 capturedAt 新时间戳 + Jackson 键序非确定 → 锚文件 " M" 漂移。
- 处置：收工 `git checkout --` 恢复 R01 态（本轮已恢复，G-0 终跑 off-list=0）；R01 测试件**不改**
  （用户约束"保留现有测试实现"）。后续轮若再跑全量，收工统一恢复。

## TEST-ADJ 定案四则（r13/r14/r16 红→定案，非主码缺陷）

1. **p6/e2｜closed schema 带身份键=整包 INVALID_ARGS(4001) 拒收**（非剥离放行）：T1 additionalProperties=false
   校验层比"剥离"更前置，任务书⑤以更严格形态成立。注记已入码。
2. **p7｜跨用户会话读取 DENIED=归属闸正确语义**：wildcard 授权臂须 admin 自有会话（seed 增设
   d59r2e2asess001/DEV-B9 → EMPTY）。
3. **c1｜关闭态桥构造 DISABLED=fail-closed**：off 臂清单对照改走 SDK 原生 listTools。
4. **协议版本手操尺**：2025-06-18 被 server 拒（支持集=2024-11-05 系）；SDK 客户端自动协商无碍——
   手操帧尺与 SDK 尺分列，不互洗。

## S 谱系追加（本代新立）

- **S158** 词界尺纪律：子串尺误报（承 R01 S147 系），码面守卫一律 `\b` 词界或剥注释后测（G-5r2
  首跑假红=`builder.properties()` javadoc 字样被 `-notmatch '.properties('` 命中，修尺=CodeStrip）。
- **S159** PowerShell 裸传 `-D` 参数被切分：surefire 定制参数须全串单引号（r12 命令切分失败实证）。
- **S160** `$sr.Peek()` 在活管道上阻塞：禁用于计时循环（双探针死锁被停+清残留 1 枚实证）。
- **S161** 探针 props 默认 C3 硬闸 client>server（20000>120000 须先 setServer=120000）。
- **S162** 本会话 pwsh 工具进程 PATH 无 docker/无默认 .m2：DB 探针走 `mysql-connector-j` 直连
  `127.0.0.1:3306/ai_db`（one 线 D59 数据源=MySQL；PG pg18-alpine 属 two 线语境，禁互洗），
  maven 本地仓库=D:\SoftwareInstall\Apache\repository。

## A 册清算（R2 裁决按"推荐值定稿"口径登记）

- **A-82** 生产装配件落 `config` 包（非 mcp 包，避 D183 mcp 包禁数据访问约束）→ 定。
- **A-83** ServerMain exit 码四档（2=enabled 关/3=transport 非法/4=AssemblyRefusal/5=装配故障）→ 定。
- **A-84** 桥 holder 常驻单例+懒建 → 定。
- **A-85** Router 挂点=RemoteAiChatService 构造 8 参注入（非字段注入，保测试构造面）→ 定。
- **A-86** 身份绑定=宿主 ctx 三键透传，模型参数零身份面（D233 兑现）→ 定。
- **A-87** stdio 日志信道=新 `logback-mcp-stdio.xml`（CONSOLE→System.err，Stdout 即协议信道）→ 定。
- **A-88** e2e seed 双会话形（user 臂+admin 自有臂）→ 定。
- **A-89** `logback-mcp-stdio.xml` **不入** .gitattributes 册（无字节级契约，与 logback-spring.xml 同类），
  G-9r2 断 R2 追加=0 行恒等（实测 10793B/16E915B3E391 零动 ✓）。

## 已验证死路清单（本代追加）

⑦builder.properties() 钉项被 yml 压制（D235）；⑧Peek 活管道死锁（S160）；⑨手操帧 2025-06-18 被拒；
⑩探针 C3 硬闸先 setServer；⑪裸传 -D 切分（S159）；⑫token-hash 查表弃路（改 user+tenant 表查）；
⑬`device` 表不存在（数据源=chat 投影）；⑭pwsh 工具进程 docker PATH 缺失（S162）。
