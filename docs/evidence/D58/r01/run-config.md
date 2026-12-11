# D58 run-config R01（运行配置与复现命令；口令一律"取自 env"，禁落明文）

## 工具链锚

| 项 | 值 |
|---|---|
| Shell | PowerShell 7（唯一） |
| JDK | `D:\SoftwareInstall\JDK\JDK21`（`JAVA_HOME`） |
| Maven | `D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd` |
| Git | `D:\SoftwareInstall\Git\cmd\git.exe` |
| MCP SDK | `io.modelcontextprotocol.sdk:mcp-core:0.18.3`（local repo `D:\SoftwareInstall\Apache\repository\io\modelcontextprotocol\sdk\mcp-core\0.18.3\`） |
| 依赖库 jdbc | mysql-connector-j 9.7.0；postgresql 42.7.11（42.7.8 不存在，S135） |

## 复现命令

```powershell
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8'   # 必带：javac 中文错误可读
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f 'D58\pom.xml' -pl D58_MCP_RPTB clean test
```

L2 帧复跑：同命令（t1–t15 均在 surefire 域内），产物落 `D58\D58_MCP_RPTB\target\d58-l2\`。

DB 只读探针复现：

```powershell
$env:MYSQL_PASSWORD=<取自 env>          # 本机 root 口令，本件禁落明文
$env:PG_VECTOR_PASSWORD=<取自 env>
& 'D:\SoftwareInstall\JDK\JDK21\bin\java.exe' -cp "docs\temp_docs\D58;<mysql-jar>;<pg-jar>" D58DbProbe
```

## 三新键运行形态（§6.2 / G-5）

| 键 | 长 env | 短 env | 默认 | 语义 |
|---|---|---|---|---|
| `app.mcp.resource.enabled` | `D58_MCP_RESOURCE_ENABLED` | `D58_MCP_RES_ENABLED` | `false` | 资源面开关（关→不注册、不声明） |
| `app.mcp.resource.max-chars` | `D58_MCP_RESOURCE_MAX_CHARS` | `D58_MCP_RES_MAX_CHARS` | `6000` | H82 正文预算（≤0 拒启，D201） |
| `app.mcp.prompt.enabled` | `D58_MCP_PROMPT_ENABLED` | `D58_MCP_PRMT_ENABLED` | `false` | Prompt 面开关 |

前置：`app.mcp.enabled=true`（子开总关=拒启，三条拒启规则之一）。开启态需委派件在位（C5／D183），缺件拒启。

## 凭据与禁则

- MySQL `127.0.0.1:3306/ai_db`（root，口令取自 env；本代**只读**，收工复测=26/8 行零变化）。
- PG `192.168.200.153:5432/spring_ai`（postgres，口令取自 env `PG_VECTOR_PASSWORD`；本代零触点，`d58_vector_store` 0 行）。
- 禁：硬编码密钥（API Key 走 env）、写库、commit/push（A-71）。
