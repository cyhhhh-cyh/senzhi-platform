# 森知平台 - 答辩演示一键启动
# 用法：右键 → 使用 PowerShell 运行；或双击 演示启动.cmd
#      自动化测试可加 -NoWait 参数（不等待按键、不打开浏览器）
#
# 设计目标：不管 3306 端口上坐的是哪个 MySQL，都能把平台拉起来。
# 背景：本机除 D:\senzhi-mysql (8.4) 外还装了系统 MySQL 5.1 服务，
#       重启电脑后 5.1 会抢占 3306，导致 senzhi 库连不上、登录报 1045。
#       本脚本会自动识别并把 senzhi 实例换到 3307。

param([switch]$NoWait)

$ErrorActionPreference = 'Stop'

$PROJECT = 'C:\Users\29578\Desktop\Java web\senzhi-latest'
$MYSQL_HOME = 'D:\senzhi-mysql'
$JAVA = 'C:\Program Files\Java\jdk-21.0.10\bin\java.exe'
$APP_PORT = 18761
$DB_USER = 'senzhi'
$DB_PASS = 'SenZhi2026'

function Write-Step($msg) { Write-Host "[*] $msg" -ForegroundColor Cyan }
function Write-Ok($msg)   { Write-Host "[OK] $msg" -ForegroundColor Green }
function Write-Warn2($m)  { Write-Host "[!] $m" -ForegroundColor Yellow }
function Write-Err($msg)  { Write-Host "[X] $msg" -ForegroundColor Red }

Write-Host ''
Write-Host '==================================================' -ForegroundColor White
Write-Host '  森知野生动植物识别与知识服务平台 - 演示启动' -ForegroundColor White
Write-Host '==================================================' -ForegroundColor White
Write-Host ''

# ---------- 1. 判断某个端口上的 MySQL 是不是我们自己的 senzhi 实例 ----------
# 用参数数组传给 mysql.exe，避免 PS5.1 下 "-p变量" 被错误拆分。
function Test-SenzhiDb($port) {
    $mysql = Join-Path $MYSQL_HOME 'bin\mysql.exe'
    if (!(Test-Path $mysql)) { return $false }
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $myArgs = @(
            '-u', $DB_USER,
            "-p$DB_PASS",
            '-h', '127.0.0.1',
            '-P', "$port",
            '--connect-timeout=3',
            '-N', '-B',
            '-e', 'select count(*) from senzhi.account'
        )
        $out = & $mysql @myArgs 2>$null
        if ($LASTEXITCODE -ne 0) { return $false }
        $clean = ($out | Out-String).Trim()
        return ($clean -match '^\d+$')
    } catch {
        return $false
    } finally {
        $ErrorActionPreference = $prev
    }
}

# ---------- 2. 找一个能用的数据库端口 ----------
Write-Step '检查数据库...'

$dbPort = $null
foreach ($p in 3306, 3307, 3308) {
    if (Test-SenzhiDb $p) { $dbPort = $p; Write-Ok "发现已在运行的 senzhi 数据库（端口 $p）"; break }
}

if (!$dbPort) {
    # 先看我们自己的 mysqld 是否已在跑（可能监听在别的端口，只是没响应或正在初始化）
    $ours = @(Get-Process mysqld -ErrorAction SilentlyContinue |
              Where-Object { $_.Path -like "$MYSQL_HOME*" })
    $myPorts = @(3306, 3307, 3308 | Where-Object {
        [bool](Get-NetTCPConnection -LocalPort $_ -State Listen -ErrorAction SilentlyContinue) })

    if ($ours.Count -gt 0 -and $myPorts.Count -gt 0) {
        # 我们的实例在跑但连不上：数据目录被锁或还在初始化，等一会儿再试
        Write-Warn2 "森知的 MySQL 已在运行但暂时连不上，等待 5 秒重试..."
        for ($i = 0; $i -lt 10; $i++) {
            Start-Sleep -Milliseconds 500
            foreach ($p in $myPorts) {
                if (Test-SenzhiDb $p) { $dbPort = $p; break }
            }
            if ($dbPort) { break }
        }
    }

    if (!$dbPort) {
        if ($ours.Count -gt 0 -and $myPorts.Count -gt 0) {
            throw ("森知的 MySQL 进程已在运行（端口 " + ($myPorts -join ',') + "），但连不上 senzhi 库。" +
                   "`n    常见原因：数据目录 $MYSQL_HOME\data 被锁。" +
                   "`n    处理办法：关掉多余的 mysqld 进程后重跑本脚本，或查看 $MYSQL_HOME\data\mysql.err")
        }

        # 实例完全没跑：选一个空闲端口拉起它
        $free = $null
        foreach ($p in 3306, 3307, 3308) {
            $inUse = [bool](Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue)
            if (!$inUse) { $free = $p; break }
        }
        if (!$free) { throw '3306/3307/3308 都被占用了，请手动释放一个端口。' }

        if ($free -eq 3306) {
            Write-Step "启动 MySQL 8.4（端口 3306）..."
            Start-Process -WindowStyle Hidden -FilePath (Join-Path $MYSQL_HOME 'bin\mysqld.exe') `
                          -ArgumentList "--defaults-file=$MYSQL_HOME\my.ini"
        } else {
            Write-Warn2 "3306 被其他 MySQL 占用，把森知的数据库改到端口 $free"
            Write-Step "启动 MySQL 8.4（端口 $free）..."
            Start-Process -WindowStyle Hidden -FilePath (Join-Path $MYSQL_HOME 'bin\mysqld.exe') `
                          -ArgumentList "--defaults-file=$MYSQL_HOME\my.ini", "--port=$free"
        }

        for ($i = 0; $i -lt 40; $i++) {
            Start-Sleep -Milliseconds 500
            if (Test-SenzhiDb $free) { $dbPort = $free; break }
        }
        if (!$dbPort) { throw "MySQL 启动失败。请查看 $MYSQL_HOME\data\mysql.err" }
    }
}
Write-Ok "数据库就绪（端口 $dbPort，库 senzhi）"

# ---------- 3. 启动应用 ----------
Write-Step '检查应用...'

function Test-App {
    try {
        $r = Invoke-WebRequest -Uri "http://127.0.0.1:$APP_PORT/login" -UseBasicParsing -TimeoutSec 3
        return ($r.StatusCode -eq 200)
    } catch { return $false }
}

if (Test-App) {
    Write-Ok "应用已在运行：http://127.0.0.1:$APP_PORT"
} else {
    # 清掉可能残留的旧进程
    $conn = Get-NetTCPConnection -LocalPort $APP_PORT -State Listen -ErrorAction SilentlyContinue
    if ($conn) {
        Write-Warn2 "端口 $APP_PORT 上有旧进程，正在清理..."
        Stop-Process -Id $conn.OwningProcess -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 2
    }

    $war = Join-Path $PROJECT 'target\senzhi.war'
    if (!(Test-Path $war)) { throw "找不到 $war，请先编译（mvn package）。" }

    $env:SENZHI_URL = "jdbc:mysql://127.0.0.1:$dbPort/senzhi" +
        "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai" +
        "&allowPublicKeyRetrieval=true&useSSL=false"
    $env:SENZHI_DB_USER = $DB_USER
    $env:SENZHI_DB_PASSWORD = $DB_PASS
    $env:SENZHI_PORT = $APP_PORT

    $log = Join-Path $PROJECT 'run.log'
    $err = Join-Path $PROJECT 'run.err'
    Write-Step "启动应用（约 5-15 秒）..."
    Start-Process -WindowStyle Hidden -FilePath $JAVA `
        -ArgumentList '-Dfile.encoding=UTF-8', '-jar', 'target\senzhi.war' `
        -WorkingDirectory $PROJECT `
        -RedirectStandardOutput $log -RedirectStandardError $err | Out-Null

    $ready = $false
    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Milliseconds 700
        if (Test-App) { $ready = $true; break }
    }
    if (!$ready) {
        Write-Err '应用启动失败，run.log 最后 20 行：'
        if (Test-Path $log) { Get-Content $log -Tail 20 | ForEach-Object { Write-Host "    $_" } }
        throw '启动失败'
    }
    Write-Ok "应用已启动：http://127.0.0.1:$APP_PORT"
}

# ---------- 4. 重置演示数据 ----------
Write-Step '把演示数据重置到干净起点...'
$resetSql = Join-Path $PROJECT 'reset_demo.sql'
if (Test-Path $resetSql) {
    $mysql = Join-Path $MYSQL_HOME 'bin\mysql.exe'
    # 用临时文件 + --execute 的方式避免管道与退出码判断相互干扰
    $sqlText = Get-Content $resetSql -Raw -Encoding UTF8
    $tmpSql = Join-Path $env:TEMP ('senzhi_reset_' + [Guid]::NewGuid().ToString('N') + '.sql')
    [System.IO.File]::WriteAllText($tmpSql, $sqlText, (New-Object System.Text.UTF8Encoding($false)))
    $myArgs = @('-u', $DB_USER, "-p$DB_PASS", '-h', '127.0.0.1', '-P', "$dbPort",
                '--default-character-set=utf8mb4')
    $resetOut = & $mysql @myArgs -e "source $($tmpSql -replace '\\','/')" 2>$null
    $code = $LASTEXITCODE
    Remove-Item $tmpSql -Force -ErrorAction SilentlyContinue
    if ($code -eq 0) { Write-Ok '数据已重置：3 个任务全部「待接单」，采集记录 0 条' }
    else { Write-Warn2 '数据重置失败（不影响演示，可手动执行 reset_demo.sql）' }
} else {
    Write-Warn2 "找不到 $resetSql，跳过重置"
}

# ---------- 5. 打开浏览器 ----------
Write-Host ''
Write-Host '==================================================' -ForegroundColor White
Write-Host '  一切就绪，可以开始答辩演示' -ForegroundColor Green
Write-Host '==================================================' -ForegroundColor White
Write-Host ''
Write-Host '  地址：http://127.0.0.1:18761' -ForegroundColor White
Write-Host '  登录页有 6 个一键登录按钮，点一下直接进' -ForegroundColor Gray
Write-Host '  演示步骤见：马越乐_答辩演示操作流程.docx' -ForegroundColor Gray
Write-Host ''
Write-Host '  演示账号（密码统一 SenZhi2026!）：' -ForegroundColor Gray
Write-Host '    manager   何老师      带队人  campus' -ForegroundColor DarkGray
Write-Host '    ranger    陈队员      队员    campus' -ForegroundColor DarkGray
Write-Host '    ranger2   湿地队员    队员    wetland' -ForegroundColor DarkGray
Write-Host '    admin     演示管理员  管理员  campus' -ForegroundColor DarkGray
Write-Host ''

if (!$NoWait) { Start-Process "http://127.0.0.1:$APP_PORT" }

# 非交互模式（-NoWait）下直接退出，方便自动化测试
if (!$NoWait) {
    Write-Host '按任意键关闭此窗口（不影响服务）...' -ForegroundColor DarkGray
    try { $null = $Host.UI.RawUI.ReadKey('NoEcho,IncludeKeyDown') } catch { }
}
