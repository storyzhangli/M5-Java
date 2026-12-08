#requires -Version 7.0
# D54 demo-preflight.ps1 —— 演示前置体检（只读；任一项不过即 exit 1，禁带病演示）
# 用途：录屏/演示前一次性确认「环境真的能满足端到端前提」，避免演示中途失败。
# 本脚本不写库、不建表、不改配置，仅查询与探测。
$ErrorActionPreference = 'Continue'
$fail = New-Object Collections.ArrayList
function Chk([string]$name, [bool]$ok, [string]$detail) {
    $tag = if ($ok) { 'PASS' } else { 'FAIL' }
    Write-Host ('[' + $tag + '] ' + $name + '  ' + $detail)
    if (-not $ok) { $fail.Add($name) > $null }
}
$repo = 'E:\AI\project\AI-Learning-one\M4-Java'

# 1 工具链
$jh = 'D:\SoftwareInstall\JDK\JDK21'
Chk 'JAVA_HOME 目录在盘' (Test-Path -LiteralPath $jh) $jh
$mvn = 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd'
Chk 'mvn 可执行件在盘' (Test-Path -LiteralPath $mvn) $mvn
$ver = ''
if (Test-Path -LiteralPath $mvn) {
    $env:JAVA_HOME = $jh
    $ver = (& $mvn -v 2>&1 | Select-Object -First 1)
}
Chk 'mvn 版本行可取' ($ver -match 'Maven 3\.9') ('"' + $ver + '"')

# 2 端口与旧容器
$listeners = @(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue)
Chk '8080 未被占用' ($listeners.Count -eq 0) ('监听数 = ' + $listeners.Count + '（如有残留请先停旧容器）')

# 3 模块骨架
$mod = Join-Path $repo 'D54\D54_ToolCalling_SA'
Chk '子模块目录在盘' (Test-Path -LiteralPath $mod) $mod
Chk '启动类在盘' (Test-Path -LiteralPath (Join-Path $mod 'src\main\java\com\zl\d54\D54SpringAiApplication.java')) 'D54SpringAiApplication.java'
$yml = Join-Path $mod 'src\main\resources\application.yml'
$yt = ''
if (Test-Path -LiteralPath $yml) { $yt = [IO.File]::ReadAllText($yml) }
Chk 'yml 含 access 开关锚' ($yt -match '\$\{ACCESS_ENABLED:false\}') 'L377 形态存在'
Chk 'yml 含审批 TTL 锚' ($yt -match 'TICKET_APPROVAL_TTL_SECONDS') 'L296 形态存在'
Chk 'yml 含草稿开关锚' ($yt -match '\$\{TICKET_DRAFT_ENABLED:false\}') 'L285 形态存在'

# 4 演示开关（缺失只告警：演示态需显式注入，见 probe/demo-matrix.md）
$need = [ordered]@{ ACCESS_ENABLED = 'true'; AI_MODE = 'mock'; TICKET_DRAFT_ENABLED = 'true'; D54_TOOL_T3_ENABLED = 'true'; TOOL_T4_ENABLED = 'true'; TOOL_T5_ENABLED = 'true' }
foreach ($k in $need.Keys) {
    $v = (Get-Item "Env:$k" -ErrorAction SilentlyContinue).Value
    Chk ('演示开关 ' + $k) ($v -eq $need[$k]) ('期望 ' + $need[$k] + '，实得 "' + $v + '"')
}

# 5 真库与 PG（只读探测；执行器仅放行 SELECT/SHOW）
$d = Join-Path $repo 'docs\temp_docs\D54'
$mysqlJar = 'D:\SoftwareInstall\Apache\repository\com\mysql\mysql-connector-j\8.0.33\mysql-connector-j-8.0.33.jar'
$pgJar = 'D:\SoftwareInstall\Apache\repository\org\postgresql\postgresql\42.7.11\postgresql-42.7.11.jar'
Chk 'MySQL 驱动在盘' (Test-Path -LiteralPath $mysqlJar) $mysqlJar
Chk 'PG 驱动在盘' (Test-Path -LiteralPath $pgJar) $pgJar
Chk '只读执行器在盘' (Test-Path -LiteralPath (Join-Path $d 'D54Sql.class')) 'D54Sql.class（缺失则先 javac D54Sql.java）'
if ((Test-Path -LiteralPath (Join-Path $d 'D54Sql.class')) -and (Test-Path -LiteralPath $mysqlJar)) {
    $out = (cmd /c "java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp `"$d;$mysqlJar`" D54Sql `"SELECT DATABASE() AS db, VERSION() AS ver`" 2>&1") -join ' / '
    Chk '真库可连且为 ai_db' ($out -match 'ai_db') ($out -replace '\s+', ' ')
    $aud = (cmd /c "java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp `"$d;$mysqlJar`" D54Sql `"SELECT COUNT(*) AS n FROM one_auth_principal`" 2>&1") -join "`n"
    Chk '夹具主体已就位（4 行）' ($aud -match '(?m)^\s+4\s*$') (($aud -split "`n" | Where-Object { $_ -match '\S' } | Select-Object -Last 2) -join ' / ')
    $dr = (cmd /c "java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp `"$d;$mysqlJar`" D54Sql `"SELECT COUNT(*) AS n FROM one_ticket_draft`" 2>&1") -join "`n"
    Chk '夹具草稿已就位（3 行）' ($dr -match '(?m)^\s+3\s*$') (($dr -split "`n" | Where-Object { $_ -match '\S' } | Select-Object -Last 2) -join ' / ')
}
if (Test-Path -LiteralPath (Join-Path $d 'D54PgProbe2.class')) {
    Write-Host '[INFO] PG 面探测件在盘：D54PgProbe2.class（可选执行，PG 非演示必需）'
}

# 5b 模型密钥存在性（只判「是否已设」，绝不在日志里回显值）
foreach ($k in 'AI_API_KEY', 'DASHSCOPE_API_KEY') {
    $v = (Get-Item "Env:$k" -ErrorAction SilentlyContinue).Value
    Chk ('模型密钥已注入 ' + $k) ($v -ne $null -and $v.Length -gt 0) ('已设=' + [bool]$v + '（长度 ' + ($v | ForEach-Object { $_.Length }) + '，值不回显）')
}
# 演示态走 AI_MODE=mock，密钥缺失不阻断演示，但真模型轮次（A-35）必须具备，故仍列为校验项
Chk 'AI_MODE 为 mock（演示态零密钥依赖）' ($env:AI_MODE -eq 'mock') ('实得 "' + $env:AI_MODE + '"')

# 6 证据件在位（缺件说明上一环节没做完）
foreach ($rel in 'docs\evidence\D54\r01\api-tool-catalog.md', 'docs\evidence\D54\r01\matrix-selftest.md', 'docs\evidence\D54\probe\demo-matrix.md') {
    Chk ('证据件在盘 ' + $rel) (Test-Path -LiteralPath (Join-Path $repo $rel)) $rel
}

Write-Host ''
if ($fail.Count -gt 0) {
    Write-Host ('结论：FAIL —— ' + $fail.Count + ' 项未过：' + ($fail -join '; '))
    Write-Host '处置：先补齐前提再演示；禁在前提缺失时以「部分通过」冒充端到端通过。'
    exit 1
}
Write-Host '结论：PASS —— 全部前置满足，可进入演示（见 demo-script.md）'
exit 0