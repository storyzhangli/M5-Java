# D57 开工基线留痕（KP97）
口径：PowerShell 7 + git 全路径 D:\SoftwareInstall\Git\cmd\git.exe（本会话 PATH 未含 Git\cmd，属执行环境形态非仓库缺陷）；时间 2026-12-10（执行窗口开工第一步）。

## git
- HEAD = b17b7bb（D57 项目基础骨架）
- commits = 8
- status --porcelain = 0 行
- log -3: b17b7bb D57 项目基础骨架 / 41ec0ec D56 项目迭代 / 415b457 D56 项目基础骨架

## 关键文件 SHA256（KP100 比对基准）
- DeviceStatusTool.java  12305 B  2DB4B76F7BF8B1B77D88B77F61A0F85147F27157C8BC536F4BA66359C787E627
- ToolExecutionService.java  63997 B  7759A07FC1BECEDA1C32769A760263C0A6862519C9E88183CBE3B1708E29F728
- ToolInputValidator.java  9335 B  31300D932B11FB211E02D715BF3FBCF18324AF803E20B0BF2087DAB3DA1CB937
- D57\pom.xml  10191 B  AEFF84B45010036FA7C3B07F97552FD7A8CBC887B645C8B803B7803E06EA40DA
- D57\D57_MCP_Tool_EEQ\pom.xml  10783 B  2B82EEA86C185A6236E2296CA5B04D413AC4CF4A29EBB060426A885BC8F855F5

## 偏差登记
- 任务书 F-20/§5 记 ToolExecutionService = 55 718 B，开工实测 = 63 997 B（porcelain=0，即 b17b7bb 提交态就是 63 997）→ 出件窗口该数为错值（同 S116 族），执行窗口以实测为准，登记 D181 + S120。
- 其余四件与出件值一致。

## 计数与环境
- main java = 399 / test java = 0 / Controller 文件数 = 21（与 F-02/F-12 相符）
- MYSQL_PASSWORD 已设 len=6 / PG_VECTOR_PASSWORD 已设 len=13 / D57_MCP_* 均未设（走 yml 默认值，与 F-32 相符）
- temp_docs\D57 出件期 15 件在册（禁删，含分段稿）
