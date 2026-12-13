param([switch]$NoBrowser)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$port = if ($env:SENZHI_PORT) { [int]$env:SENZHI_PORT } else { 18761 }
$url = "http://127.0.0.1:$port"

# ---- 课程环境：MySQL 8.4 数据库 ----
# 数据库默认连接 jdbc:mysql://127.0.0.1:3306/senzhi，账号 senzhi / SenZhi2026（见 application.properties）。
# 数据目录与配置放在 D:\senzhi-mysql（纯英文路径），未运行时自动拉起 mysqld。
$mysqlIni = 'D:\senzhi-mysql\my.ini'
$mysqlRunning = [bool](Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue)
if (!$mysqlRunning) {
    $mysqld = Join-Path ${env:ProgramFiles} 'MySQL\MySQL Server 8.4\bin\mysqld.exe'
    if (!(Test-Path -LiteralPath $mysqld)) {
        $cmd = Get-Command mysqld.exe -ErrorAction SilentlyContinue
        if ($cmd) { $mysqld = $cmd.Source } else { throw '未找到 MySQL Server 8.4（mysqld.exe），请先安装 MySQL 8.4。' }
    }
    if (!(Test-Path -LiteralPath $mysqlIni)) { throw "MySQL 配置文件不存在：$mysqlIni" }
    Start-Process -WindowStyle Hidden -FilePath $mysqld -ArgumentList "--defaults-file=$mysqlIni"
    $tries = 0
    while ($tries -lt 50) {
        Start-Sleep -Milliseconds 500
        if (Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue) { $mysqlRunning = $true; break }
        $tries++
    }
    if (!$mysqlRunning) { throw 'MySQL 启动失败，请查看 D:\senzhi-mysql\data\mysql.err' }
}
Write-Output "MySQL is ready at 127.0.0.1:3306"

function Test-Senzhi {
    try {
        $status = Invoke-RestMethod -Uri "$url/api/bootstrap" -TimeoutSec 2
        return $status.model -like 'CLIP*' -and $status.species -gt 0
    } catch { return $false }
}

if (Test-Senzhi) {
    if (!$NoBrowser) { Start-Process $url }
    Write-Output "Senzhi is running at $url"
    exit 0
}
if (!(Test-Path -LiteralPath (Join-Path $root 'dist\senzhi.war'))) {
    throw 'dist\senzhi.war was not found. See README.md for the build command.'
}
if (!(Test-Path -LiteralPath (Join-Path $root 'models\clip-vision-int8.onnx'))) {
    throw 'The local CLIP model was not found.'
}
$runDir = if ($env:SENZHI_RUN_DIR) { $env:SENZHI_RUN_DIR } else { Join-Path $root 'var' }
[void][IO.Directory]::CreateDirectory($runDir)
$token = [Guid]::NewGuid().ToString('N')
$env:SENZHI_STOP_TOKEN = $token
$driveAlias = ''
$marker = ''
$appRoot = $root
$process = $null

try {
    # Give each local instance its own ASCII path for the Windows JVM and native model libraries.
    if ($root -match '[^\u0020-\u007E]') {
        $occupied = [IO.DriveInfo]::GetDrives().Name
        foreach ($code in (90..70)) {
            $drive = ([char]$code).ToString() + ':'
            if ($occupied -contains ($drive + '\')) { continue }
            & subst.exe $drive $root
            if ($LASTEXITCODE -eq 0) {
                $driveAlias = $drive
                $appRoot = $drive + '\'
                break
            }
        }
        if (!$driveAlias) { throw 'No free drive alias for the bundled Windows runtime.' }
        [void][IO.Directory]::CreateDirectory((Join-Path $root 'var'))
        $marker = 'senzhi-drive-' + $token
        [IO.File]::WriteAllText((Join-Path $root ('var\' + $marker)), $driveAlias)
    }
    $jvm = Join-Path $appRoot 'runtime\bin\java.exe'
    if (!(Test-Path -LiteralPath $jvm)) {
        if ($env:JAVA_HOME) { $jvm = Join-Path $env:JAVA_HOME 'bin\java.exe' }
        else { $jvm = (Get-Command java.exe -ErrorAction Stop).Source }
    }
    $outLog = Join-Path $runDir 'server.log'
    $errLog = Join-Path $runDir 'server-error.log'
    $jvmTmp = Join-Path $appRoot ('var\jvm-tmp-' + $port)
    [void][IO.Directory]::CreateDirectory($jvmTmp)
    $arguments = @(('"-Djava.io.tmpdir=' + $jvmTmp + '"'), '-Dfile.encoding=UTF-8', '-Djava.awt.headless=true', '-Xmx768m', '-jar', 'dist/senzhi.war')
    $process = Start-Process -WindowStyle Hidden -FilePath $jvm -WorkingDirectory $appRoot -ArgumentList $arguments -RedirectStandardOutput $outLog -RedirectStandardError $errLog -PassThru
    $ready = $false
    for ($i = 0; $i -lt 90; $i++) {
        if ($process.HasExited) { break }
        if (Test-Senzhi) { $ready = $true; break }
        Start-Sleep -Milliseconds 700
    }
    if (!$ready) {
        if (Test-Path -LiteralPath $outLog) { Get-Content -LiteralPath $outLog -Tail 24 }
        if (Test-Path -LiteralPath $errLog) { Get-Content -LiteralPath $errLog -Tail 16 }
        throw "Senzhi did not start. Logs: $runDir"
    }
    $service = @{ pid=$process.Id; port=$port; token=$token; drive=$driveAlias; marker=$marker } | ConvertTo-Json
    [IO.File]::WriteAllText((Join-Path $runDir 'service.json'), $service, [Text.UTF8Encoding]::new($false))
} catch {
    if ($process -and !$process.HasExited) {
        $process.Kill()
        [void]$process.WaitForExit(5000)
    }
    if ($driveAlias) {
        & subst.exe $driveAlias /D | Out-Null
        if ($marker) { Remove-Item -LiteralPath (Join-Path $root ('var\' + $marker)) -ErrorAction SilentlyContinue }
    }
    throw
}
Write-Output "Senzhi is ready at $url"
if (!$NoBrowser) { Start-Process $url }
