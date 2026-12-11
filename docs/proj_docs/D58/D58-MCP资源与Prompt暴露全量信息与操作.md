# D58｜MCP 资源与 Prompt 暴露全量信息与操作

- 模块：`D58\D58_MCP_RPTB`（one 线 M5-Java）／包根 `com.zl.d58.mcp`／终锚 133/133 绿（R01，2026-12-11）。
- 本件为文档 1（全量信息与操作）；负向验证与设计论证见文档 2《D58-MCP只读暴露边界与负向验证实践指南》。

## 一、概述

D58 在既有 MCP stdio 服务端（D57 的 2 支 Tool 面）上，新增两类只读暴露面：3 支故障手册 **Resource**（H80）与 2 支设备诊断 **Prompt**（H81），并交付三键配置、四条拒启规则、15+1 条协议帧证据链。全程零文件系统原语（G-1）、零 DB 写、pom 零 diff、默认关闭态与 D57 **逐帧恒等**。

## 二、架构

```mermaid
graph TD
    A["StdioClient 帧"] --> B["StdioServerTransportProvider 内存管道/真子进程"]
    B --> C["McpSyncServer 注册表"]
    C --> D["Tool 面 2 支(D57 存量)"]
    C --> E["Resource 面 3 支(H80)"]
    C --> F["Prompt 面 2 支(H81)"]
    E --> G["FaultManualResourceProvider"]
    G --> H["KnowledgeCorpus classpath 快照 Supplier"]
    F --> I["EquipmentPromptProvider"]
    I --> J["PromptTemplateService.render 复用零新正则"]
    K["McpLocalProperties 三键"] --> C
    K --> G
    K --> I
```

分层纪律（C5／D183 沿用）：provider 由调用方构造后入参；mcp 包零 mapper/po/repository 引用（G-2=0）；开关开启而缺件→拒启。

## 三、原理

1. **能力即契约**：`McpServer.SyncSpecification.resources(listChanged=false, subscribe=false)/prompts(false)` 条件拼装——关闭态**不调用**注册臂（D204：曾误写"传空集合"，语义未测即撤）。声明与注册一一对应，未声明的方法线路级 `-32601`（t16 实测）。
2. **SDK 注册表先挡（D202）**：`resources/read` 未注册 URI 与 `prompts/get` 未知 name 由 SDK 在进入 handler 前返回 `-32002 "Resource not found"`／`-32602 "Invalid prompt name"`；provider 的 miss 分支线路不可达，unit 层为唯一验证口径。
3. **清单序=散列序（D203）**：线路 list 序非注册序非字典序；契约承诺收窄为集合恰等+逐支逐字。
4. **精确串比较**：URI 命中=字符串全等，禁 trim/toLowerCase/normalize/URI.create（规范化即攻击面）。

## 四、核心代码

- `FaultManualResourceProvider#resourceDefinitions()`：字典序 builder 五字段（size/annotations 不填=零未实测字段）；`#read()`：命中→H82 八字段 LinkedHashMap 序 JSON（超 maxChars 队尾整段剔除+单段截 excerpt+WARN）；miss→`McpError.RESOURCE_NOT_FOUND.apply("Resource not found")`（D200：无 (int,String) 构造）。
- `EquipmentPromptProvider#promptDefinitions()`：ENABLED 过滤 skip+WARN；`Prompt/PromptArgument` 一律 4 参显式 title=null（未填序列化无该键，t13 实证）。
- `McpLocalServer#start(...)` 六参：三条拒启=resource 开缺件／prompt 开缺件／**子开总关**；stderr 计数行 `tools=N resources=N prompts=N`。

## 五、执行流程

装配（Properties.validate 值域兜底 D201）→ `McpLocalServer.start`（开关三态判定）→ SyncSpecification 注册 → 帧往返（tools/*、resources/list|read、prompts/list|get）。子进程形态：`McpLocalServerMain`+`-Dd58.mcp.*` 三级回落（系统属性→env→默认）；guard 将全部 logback appender 离绑改道 stderr（D206），stdout 仅协议帧。

## 六、配置（§6.2 三键，默认全 false）

| 键 | env 长/短 | 默认 |
|---|---|---|
| `app.mcp.resource.enabled` | `D58_MCP_RESOURCE_ENABLED`／`D58_MCP_RES_ENABLED` | false |
| `app.mcp.resource.max-chars` | `D58_MCP_RESOURCE_MAX_CHARS`／`D58_MCP_RES_MAX_CHARS` | 6000（与 `RESULT_BYTES_CAP` 同源；≤0 拒启） |
| `app.mcp.prompt.enabled` | `D58_MCP_PROMPT_ENABLED`／`D58_MCP_PRMT_ENABLED` | false |

## 七、操作（复现）

```powershell
Set-Location 'E:\AI\project\AI-Learning-one\M5-Java'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'; $env:MAVEN_OPTS='-Dfile.encoding=UTF-8'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B -f 'D58\pom.xml' -pl D58_MCP_RPTB clean test   # 133/133
```

真子进程冒烟：见 `docs\temp_docs\D58\p7-smoke.ps1`（关态：stdout 4 纯帧+双面 -32601）。客户端帧样例与逐字信封以 `docs\evidence\D58\r01\transcripts\` 为准；契约细节全在 `contract\mcp-resource-prompt-contract.md`。

## 八、验证与风险

验证：DoD-1..14 全判（质量报告三态分列）；t15 关闭态五项恒等；t1/t2/t6 与 D57 字节恒等（2009/867/679）。风险与注意（详见文档 2 §八）：D205 尺盲区、D203 集合尺、D206 子进程日志离绑、max-chars 真实语料不触发（合成夹具已验）。

引用：《MCP Specification 2025-06-18 Resources | 中文：资源——模型上下文协议规范》：https://modelcontextprotocol.io/specification/2025-06-18/server/resources ；《MCP Specification 2025-06-18 Prompts | 中文：提示——模型上下文协议规范》：https://modelcontextprotocol.io/specification/2025-06-18/server/prompts （两页本代 fetch 验证在案；规范对缺参推荐 -32602，本仓实测 IAE 透出为 -32603，差异见文档 2）；《MCP Java SDK latest overview | 中文：MCP Java SDK 最新概览》：https://java.sdk.modelcontextprotocol.io/latest/overview/ （仅版本分界，禁作 0.18.3 依据）。
