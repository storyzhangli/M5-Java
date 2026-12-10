# D57 运行配置留痕 R01（run-config.md）

> 目的：复现本代全部验证动作；所有命令唯一 Shell=PowerShell 7，绝对路径。

## 一、全量测试（收工锚 run5）

```powershell
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
$env:MYSQL_PASSWORD='123456'   # 本机 ai_db root 口令（yml 默认值位；真库臂 fail-on-missing，禁静默 skip）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B `
  -f D57\pom.xml -pl D57_MCP_Tool_EEQ clean test
# 预期：Tests run: 66, Failures: 0, Errors: 0, Skipped: 0 → BUILD SUCCESS
```

L2 transcript 落 `D57_MCP_Tool_EEQ\target\d57-l2\*.txt`（8 件）；surefire XML 落
`target\surefire-reports\`。逐类等值账见 `logs/surefire-summary-r01.txt`。

## 二、D183 装配形态（生产接线姿势，宿主代码示意）

```java
McpLocalProperties props = McpLocalProperties.fromSystemProperties(); // 或 Spring 注入
ToolExecutionService tes = new ToolExecutionService(chatHistoryService, extractor, auditService, accessService);
DeviceStatusMcpTool deviceTool = new DeviceStatusMcpTool(tes,
        McpPrincipalBinding.of(userId, tenantId, wildcardScope, sessionId, currentMessage));
try (McpLocalServer server = McpLocalServer.start(props, System.in, System.out, deviceTool)) {
    // 四参收已装配件：装配责任在调用方，mcp 包对数据访问类型零引用（G-2 尺）。
    // enabled=true 且缺 deviceTool 的三参调用 → IllegalStateException 拒启（fail-fast）。
}
```

## 三、配置键注入

| 键 | 默认 | 说明 |
|---|---|---|
| `app.mcp.device-tool.enabled` | false | env：`D57_MCP_DEVICE_TOOL_ENABLED` 或 `D57_MCP_DEVICE_ENABLED`（G-6 双形态等值，短键为主；`fromSystemProperties` 独立臂读短键） |
| `app.mcp.device-tool.bind-user-id` | 空 | env：`D57_MCP_DEVICE_TOOL_BIND_USER_ID` / `D57_MCP_BIND_USER_ID`（通道②带外绑定，仅演示） |
| `app.mcp.device-tool.bind-tenant-id` | 空 | env：`..._BIND_TENANT_ID` 双形态 |
| `app.mcp.device-tool.bind-session-id` | 空 | env：`..._BIND_SESSION_ID` 双形态 |

开态缺绑定身份 → `validate()` fail-closed 拒启（文案「本代仅支持」族）。

## 四、双库终态复核（零副作用证据）

```powershell
$env:MYSQL_PASSWORD='123456'
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' -cp "docs\temp_docs\D57;D:\SoftwareInstall\Apache\repository\com\mysql\mysql-connector-j\8.0.33\mysql-connector-j-8.0.33.jar" D57DbFinal
# 收工实测：AI_DB_TABLES=54 DEVICE_TABLES=0 CHAT_SESSION=2604 CHAT_MESSAGE=5168 SPARE=0 PRINCIPAL=8
```

PG：本代零触点，探针 NOT RUN（凭据从未实证，D55 先例同态）——见
`iteration_records/db-reconcile.md`。

## 五、已知环境事实（防再踩）

- MySQL 本机口令=`123456`；run4 操作侧填 `root` 致 SideEffect 4 ERROR（非代码缺陷，run5 复正）。
- surefire 相对路径以模块 basedir 为准；`Out-File -Encoding utf8`（pwsh7）无 BOM。
- `[System.Text.UTF8Encoding]`（非 `System.UTF8Encoding`）。
