# D59 run-config（执行参数与命令台账）

- JDK=D:\SoftwareInstall\JDK\JDK21（21.0.7）；mvn=D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd；git=D:\SoftwareInstall\Git\cmd\git.exe（--git-dir/--work-tree 定仓）；Shell=PowerShell 7 唯一
- MAVEN_OPTS=-Dfile.encoding=UTF-8（全程）
- 构建命令：mvn -o -B -f E:\AI\project\AI-Learning-one\M5-Java\D59\pom.xml -pl D59_MCP_CI clean test
- 单类：同上 test -Dtest=类名（禁 clean）；surefire:test 直调不可用（argLine 占位不展开）
- boot：spring-boot:run "-Dspring-boot.run.arguments=--server.port=8159 [--app.mcp.client.dialog-bridge-enabled=true --app.mcp.device-tool.enabled=true]"（整串引号，S156 键面）
- DB 探针：java -cp "temp_docs\D59;$(d59-cp.txt)" D59DbProbe（只读 16 SQL）
- WMI 尺：C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe -EncodedCommand <UTF16LE>（S123/S124）
- 帧探针：temp_docs\D59\D59FrameProbe.ps1（ProcessStartInfo 手工 stdio，argv 与测试装配同源）
- 轮次：run1..11 台账见 state §三；日志件=logs\mvn-test-r0N*.txt
