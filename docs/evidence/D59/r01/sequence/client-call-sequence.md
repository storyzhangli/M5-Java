# D59 客户端调用时序（图源逐跳说明）

> DoD-9 口径：仅 `graph TD`、节点英文双引号、无 HTML。帧级对账：transcripts\t1/t3/t5。

## 一、全链时序图

```mermaid
graph TD
    T0["测试或桥发起"] --> T1["McpClientSessionFactory 组 argv(javaExe+cp+UTF8 旗+主类)"]
    T1 --> T2["StdioClientTransport 构造=ProcessBuilder.start spawn 子进程(pid 对账)"]
    T2 --> T3["initialize 请求帧 L2(受 requestTimeout 约束 D223)"]
    T3 --> T4["子进程 McpLocalServer 应答 InitializeResult(2024-11-05+d59-local-server+capabilities)"]
    T4 --> T5["notifications/initialized L2"]
    T5 --> T6["tools/list 集合断言(D203 禁断序)"]
    T6 --> T7["tools/call get_device_status(经 invokers 单源执行)"]
    T7 --> T8["CallToolResult isError 与 ToolOutcome 透传"]
    T8 --> T9["closeGracefully 布尔(硬证一)"]
    T9 --> T10["awaitForExit 退出码(硬证二 S147 恒序)"]
    T10 --> T11["getErrorSink 管道异常收口(硬证三)"]
    T11 --> T12["WMI 命令行尺终扫=0(D231 reap 兜底)"]
```

## 二、逐跳说明

| 跳 | 帧/动作 | 证据 | 备注 |
|---|---|---|---|
| T2 | spawn | process-census pid= 行 | 两个 OS 进程铁证（DoD-2，禁 direct） |
| T3/T4 | initialize | t1-handshake.txt（pid=2288/elapsedMs=3827）+ negotiation L0 元信息 | 握手耗时带 2153..4162ms 跨轮（S150 定标依据） |
| T6 | tools/list | r3.3 实测 2 支（开启态） | 集合 ∈ C1 白名单（DoD-4） |
| T7/T8 | tools/call | t3/t5 帧；未知工具 t4=-32602 信封 | DENIED 原样透出（DoD-6） |
| T9..T11 | 断连三硬证 | #4 6 例 | KP122 |
| T12 | 收口 | process-census-final-r01.txt | EOF 不自退故必须显式收（D230） |

## 三、异常分支

- spawn 失败：T2 即抛 `Failed to start process…CreateProcess error=2`（R3 异步面）。
- 握手慢：T3 超 requestTimeout → R1 ReactiveException（非 R4；R4=显式 API 面 `initialize by explicit API call`）。
- 关闭后再调：T7 于已关会话 → R2 `Client failed to initialize calling tool` + **惰性补连新 spawn**（D231，新进程由 T12 reap 收口）。
