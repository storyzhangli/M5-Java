# D59-R2 真 E2E 全链时序（e1 实跑形，r17 转录在册）

双轨：主进程（Spring 容器 P1）× 子进程（生产装配 P2）。每步均为实测发生序，非设计图。

```mermaid
graph TD
    subgraph HOST["主进程 P1（e2e 容器，run --args 开闸）"]
        A["用户请求入 chatWithTools（含设备语义指令）"] --> B["deepseek 真外呼：返回 toolCalls=get_device_status"]
        B --> C["RemoteAiChatService 循环：turnRouter 取一次（ObjectProvider 软依赖）"]
        C --> D["McpToolTurnRouter.route：目标=桥工具名 → 走桥分支"]
        D --> E["McpDialogBridgeHolder 懒建常驻桥（首触 spawn）"]
        E --> F["McpClientSessionFactory.open：argv 含 client.args 分词后 bind 三键"]
        F --> G["tools/call 过桥（宿主 ctx 受控键不进 arguments）"]
        G --> H["模型二轮收敛：最终回答 1288 字符含 DEV-A1/振动语义"]
    end
    subgraph CHILD["子进程 P2（McpLocalServerMain 生产装配分支）"]
        I["channel guard 重绑日志到 stderr"] --> J["props 三级回落装载 enabled/transport/bind 键"]
        J --> K["McpServerProductionAssembly：bind 键闸 → run --args 最小非 Web 容器"]
        K --> L["one_auth_principal 表查 d55e2eUser/D55E2E 可用行 → AuthContext"]
        L --> M["容器单例 ToolExecutionService + 绑定快照 → DeviceStatusMcpTool"]
        M --> N["McpLocalServer.start 四参：tools=2 上信道"]
        N --> O["tools/call 收单 → 校验(closed schema) → 授权(scopes) → 投影查询(真 MySQL) → 审计"]
        O --> G
    end
```

## 关键实锤行（stderr，r14/r17 在册）

- P2：`production-assembled pid=… bindTrace=d59-prod-…`
- P2：`server started transport=stdio tools=2 resources=0 prompts=0`
- e1：`E1-DUMP answerLength=1288`（工具结果语义入答案）
- e2：`E2-DUMP outcome=INVALID_ARGS keys=[]`（伪造键校验层整包拒收，剥离器零放行记录）
- 收口：`REAP-DUMP[e2e-final] REAPED=0`（子进程随桥/容器正常收口，无孤儿）

## 与需求对照

- ①生产 Server 装配：K→M 全链（委派件内部只持容器单例执行服务，无第二通道）。
- ②对话链路接入：C→D→E（ToolCallback 声明面不动，执行面经 router 分流）。
- ③真实生产 E2E：A→H 整圈闭合（真模型外呼 2 次/回合，计费声明在册）。
- ④异常族：process 臂 a1 断连/a2 握手超时/a3 不可用/c1 清单差（r14 全绿）。
- ⑤身份传播：bind 带外 + e2/p6 双拒收证 + 跨用户会话 DENIED（p7 定案注记）。
