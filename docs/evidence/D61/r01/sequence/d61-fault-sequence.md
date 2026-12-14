# D61 故障调用时序（FT-02／FT-04／FT-05 三图）

版本：1.0（2026-12-14）　适用范围：`D61/D61_MCP_FATT`
依据：任务书 §5.2（帧序纪律）、§7 FT-02／FT-04／FT-05、§10.1（本目录＝时序图源码＋渲染说明）
取数：〔T2〕`docs\temp_docs\D61\mvn-r3-r4-retry2.txt`、〔P2〕`d61-l2-probe-transcript-v2.txt`、〔P7〕`d61-kill-semantics-transcript.txt`

**渲染说明**：三图均为 Mermaid `graph TD`（线级规范唯一允许的方向），节点文本用英文半角双引号，
不含 HTML 标签；在飞书/豆包文档、GitHub、VS Code Mermaid 插件中可直接渲染。若渲染器不支持
Mermaid，按各图下方"文字时序"逐行读，判据一致。

---

## 图 1　FT-02 断连后重建（本代实测序，S1→S9）

```mermaid
graph TD
  A["Session#1 initialize 成功: protocolVersion=2024-11-05, childPid 由工具 payload 自报"] --> B{"断开方式"}
  B -->|"closeGracefully() 返回 true"| C["transport.awaitForExit() 返回"]
  B -->|"ProcessHandle.of(pid).destroy()"| C
  C --> D["旧 pid 复查: ProcessHandle.of(pid) 为空或 isAlive=false"]
  D --> E["主码零重试环: mcp 包 retry/reconnect/backoff 命中 0 (G-22 PASS)"]
  E --> F["上层决策: McpLocalClient.newSession 或 factory.openManaged 新建 Session#2"]
  F --> G["client.initialize() 新握手 (重新取证, 不复用旧 InitializeResult)"]
  G --> H["tools/list 复通 AND 新旧 childPid 不等 AND 探针 state=INITIALIZED"]
  H --> I["守卫回归: 越权 DENIED 4030 与伪造身份零回显仍在 (rb6/rb7)"]
  I --> J["Holder 对照: tried=true 后 acquire 恒 null (A-99 未授权改动, 现状固格)"]
```

**实测值对位**（〔T2〕）：S4 残留尺 `rb4 pids=[21872, 24084, 31388, 5088]` 逐 pid 复查全部退出；
S8 新进程尺 `rb5 pid1=16128 → pid2=17092`；重建次数尺 `rb3` 落盘事件 `delta=2`（文件
`docs\evidence\D61\r01\protocol\d61-rebuild-negotiation.json`，非手编）；S9 `rb6 afterOutcome=DENIED
afterCode=4030`、`rb7 afterHasError=true afterHasForgedValue=false`。

**帧序纪律**：上图 S1→S4 顺序即 FT-02 断言顺序；任何"跳帧"结论（例如不取 pid 消失即称进程已退）
一律判 FAIL。本代 `rb4`/`gs8` 均先取 pid 复查再断退出，无跳帧。

---

## 图 2　FT-04 脏帧分层判定（线路层 vs 载荷层，C20）

```mermaid
graph TD
  A["输入异常"] --> B{"异常发生在哪一层"}
  B -->|"线路层: 入站脏帧"| C{"是否为结构合法的 JSON-RPC 消息"}
  C -->|"非 JSON / 空行 / id 类型错 / 超长行"| D["入站读环终止: 后续合法帧永不再被应答"]
  D --> E["不回吐 error 帧; 子进程不退出"]
  E --> F["服务端 stderr: StdioServerTransportProvider Error processing inbound message"]
  C -->|"缺 jsonrpc 成员但结构合法"| G["宽松受理: 正常应答且链路存活 (实测 id=9)"]
  B -->|"线路层: 出站脏输出"| H["垃圾行原样出现在 stdout; 服务端继续应答合法帧 (rs3/mf5)"]
  B -->|"载荷层: 信封残缺"| I["桥件归 BACKEND_FAIL (承 C14, 不在 transport 面判)"]
  H --> J{"是否撕帧不换行"}
  J -->|"是"| K["后续合法应答被粘连成单行非法帧 (rs4), 客户端 ReactiveException 包 TimeoutException"]
  J -->|"否"| L["客户端按行读取: 垃圾行被跳过或入 errorSink"]
  F --> M["结论只能来自实测帧序/errorSink/stderr, 禁预填 (C20)"]
  G --> M
  I --> M
  K --> M
  L --> M
```

**实测值对位**：`D→E→F`＝〔P1〕〔P2〕（非 JSON 四值 `answer1/answer2=<NONE>`、全轮 stdout
0 个 `"error"` 帧、`childAliveRightAfter=true`）；`G`＝`nojsonrpc` 被应答 `id=9`〔T1〕MF1-DUMP；
`H`＝〔T1〕`mf5 frames=0 alive=true stdoutHasError=false`；`K`＝〔T1〕RS4-DUMP 粘连行
`{"jsonrpc":"2.0","id":{"jsonrpc":"2.0","id":4343,...`。

---

## 图 3　FT-05 关停与 A-102 幂等（本代实测序）

```mermaid
graph TD
  A["main: 四档拒启 System.exit 之后"] --> B["Runtime.addShutdownHook 注册唯一钩子线程 d61-mcp-shutdown"]
  B --> C["服务正常提供 (stdio)"]
  C --> D{"关停触发点"}
  D -->|"main 线程被 interrupt"| E["shutdownOnce(server, productionAssembly)"]
  D -->|"shutdown hook (JVM 正常退出)"| E
  D -->|"Process.destroy / destroyForcibly (Windows)"| F["TerminateProcess 型终止: 钩子不执行 (实测 hookRan=false)"]
  E --> G{"SHUTDOWN_ONCE CAS"}
  G -->|"成功"| H["stderr: d61-mcp shutdown begin"]
  H --> I["server.shutdown() 协议面先关"]
  I --> J["stderr: d61-mcp server closed gracefully"]
  J --> K{"assembly 是否为 null"}
  K -->|"非 null"| L["assembly.close() 容器后关 (DB/Redis 连接池)"]
  K -->|"null"| M["跳过容器关闭并继续"]
  L --> N["stderr: d61-mcp shutdown end"]
  M --> N
  G -->|"失败 (重复调用)"| O["stderr: d61-mcp shutdown already performed, skipping 一行即返"]
  F --> P["钩子触发臂标 NOT RUN: 改由同包直调 shutdownOnce 断幂等与顺序 (gs6) + 源码尺 (gs7)"]
```

**实测值对位**：〔T1〕〔T2〕两次 `GS6-DUMP begin=1 end=1 skip=1 protocolFail=0 assemblyFail=0`；
行序实测为 `begin →(server closed gracefully)→ end → skipping`（首版预期"begin→skip→end"与实测不符，
已按实测改尺并登记 **D285**）；源码尺〔T2〕`GS7-DUMP hookCount=1 protoIdx=3373 containerIdx=3660
lastExitIdx=1933 bodyLen=904`；`F` 节点＝〔P7〕（A-destroy／B-forcible 均 `hookRan=false`；
C-taskkill 形态 `taskkillExit=128` 未取得结论）。

---

## 文字时序（无渲染器时的等价读法）

1. **FT-02**：`initialize → (断开) → awaitForExit → pid 复查为空 → 零重试 → 新建会话 →
   重新 initialize → tools/list 复通 → pid 不等 → 守卫回归 → Holder 对照`
2. **FT-04**：`脏帧 → 分层（线路/载荷）→ 线路层再看结构合法性 → 非 JSON 即终止入站读环且不回吐
   error 帧、进程不退、stderr 留证；缺 jsonrpc 被宽松受理；出站垃圾原样可见、撕帧致粘连`
3. **FT-05**：`四档 exit → 注册唯一钩子 → 触发（interrupt 或 JVM 正常退出）→ CAS 一次 →
   begin → server.shutdown → assembly.close（非 null 时）→ end；重复调用只留 skipping 一行`
