# D57 实践指南：MCP 设备工具四类负向与授权

> 代际：M5-Java / D57（2026-12）。适用问题：把一个带授权的既有业务工具暴露到 MCP 时，
> **负向怎么测才算测到了根**、授权怎么证明"没被绕过"。全部判据以 run3 全绿测试族为准。

## 一、四类负向总览（每类的"根判据"不同）

| 族 | 触发 | 协议形态 | 根判据（不止于错误码） |
|---|---|---|---|
| A 非法入参 | 缺字段/短值/类型错/未知字段 | `result.isError=true` + payload 4001 | **执行体零调用**（stub 计数桩证 `never().getContextWindow`）——证明拒绝发生在进业务之前 |
| B 权限 DENIED | 无绑定/越可见域/归属不符/身份注入 | 同上，payload 4030 | 三种既有文案**逐字**出现（fail-closed/可见域/归属）——证明判定来自治理面而非门面自判 |
| C 空结果 | 会话投影内无该编号 | `isError=**false**` | `resultCount:0, matched:false` + note 原样——**空结果≠失败**，把它断成 true 是语义破坏 |
| D 服务端异常 | 投影读取抛/表外名 | result 帧 5000（或 -32602 信封） | 异常不升级成协议错误；表外名走既有 UNKNOWN 支——禁第二拒绝面 |

```mermaid
graph TD
    R["tools/call arguments"] --> S1{"schema 校验（治理面唯一入口）"}
    S1 -->|不过| E1["4001 INVALID_ARGS isError=true"]
    S1 -->|过| S2{"身份剥离 :391-397"}
    S2 --> S3{"DeviceStatusTool 判定链"}
    S3 -->|无auth且enabled| E2["4030 fail-closed 文案①"]
    S3 -->|越可见域| E3["4030 文案②"]
    S3 -->|归属不符| E4["4030 文案③"]
    S3 -->|无命中| OK2["EMPTY isError=false"]
    S3 -->|命中| OK1["SUCCESS isError=false"]
    S3 -->|抛错| E5["5000 BACKEND_FAIL"]
```

## 二、授权"不被绕过"的四层证明（KP105，本代最高优先门禁）

1. **来源层**：身份只从装配期 `McpPrincipalBinding` 来；mcp 包对请求属性型上下文 API
   零引用（G-3 静态尺）。对端在 `arguments` 里写 `userId/role/deviceScopes/tenantId`
   不会成为判定输入——它连门面都进不了判定环节。
2. **剥离层**：注入的四个身份键被治理面剥离并记入审计 `ignoredIdentityKeys`（B6 断言四键齐全）。
   剥离发生在判定**之前**（TES :391-397），所以 B6 的结果是 4030（无绑定 fail-closed）
   而不是 4001——若断成 4001 说明剥离没生效，两码不可互洗。
3. **判定层**：DENIED 三文案逐字取自 `DeviceStatusTool`（:75/:89/:106 区），门面侧
   零自造拒绝文案；`isErrorFor` 只做 outcome→isError 的映射，不做任何业务判定。
4. **线路层**（L2）：以上全部经真实 stdio JSON-RPC 帧复证（`transcripts/t3-t5`），
   不是反射调用的自证。

**B5 反向钉**（最易做错的一条）：`access.enabled=false` 时 MCP 线路行为必须与既有链路
恒等（无认证仍可查）。门面不得"顺手更安全"——强加认证=改了授权语义，同违反需求①。

## 三、SDK 不校验入参：D149 的线路级复证方法（t7 echo 臂）

要证明 4001 来自自家校验器而非 SDK 代拦，用**反证夹具**：注册一个 `required:["message"]`
但 handler 零校验的 echo 工具，`tools/call {}` 后 handler 照常收到调用（isError=false）。
同一线路上 echo 臂放行、设备臂拒绝 → 拒绝必属业务层。这类"反向钉"值得入团队规程：
**凡声称"框架会拦"，先造一个不拦的对照件。**

## 四、断言写法纪律（run1 十八条失败的统一教训）

- 对既有系统的字符串断言，取值来源只允许两个：磁盘原文、失败输出的 actual 值。
  本代 14 处漂移全部源于"按任务书/记忆写断言"（"可见域内"多了个"内"、SUCCESS 以为在
  payload 里、one_line 的 required 记成 message）。
- 结构性尺优于全文本尺：schema 七禁断言若扫全文，会撞上 description 自带的 H2 声明
  （S121）；改"JSON 键名 + required 元素"结构面后，尺才是真的。
- 语义键先查注释再造用例：`TOOL_CTX_CHAIN_DEADLINE_MS` 是**剩余量**（TES:355），
  按时间戳注入会让链级闸永不触发（S122）。
- 守卫的"零命中"必须可反证：扫描器跳过不可解码件即假阴（教训①落进
  `GuardSourceScanner` 签名——skipped 列表由断言强制清点）。

## 五、复跑与取证

```powershell
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f D57\pom.xml -pl D57_MCP_Tool_EEQ clean test
```

对应测试类：`DeviceToolNegativePathTest`(8) · `DeviceToolAuthContextTest`(10) ·
`DeviceToolInProcessRoundTripTest`(8) · `DeviceToolContractTest`(6)。
transcript 留痕：`target\d57-l2\`；证据归档：`docs\evidence\D57\r01\`。
