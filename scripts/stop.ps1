$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dir = if ($env:SENZHI_RUN_DIR) { $env:SENZHI_RUN_DIR } else { Join-Path $root 'var' }
$info = Join-Path $dir 'service.json'
if (!(Test-Path -LiteralPath $info)) {
    Write-Output 'No running Senzhi instance was recorded.'
    exit 0
}
$service = [IO.File]::ReadAllText($info) | ConvertFrom-Json
$url = 'http://127.0.0.1:' + $service.port + '/api/local/stop'
Invoke-RestMethod -Method Post -Uri $url -Headers @{'X-Senzhi-Stop'=$service.token} -TimeoutSec 6 | Out-Null
$process = Get-Process -Id $service.pid -ErrorAction SilentlyContinue
if ($process) {
    if (!$process.WaitForExit(12000)) { throw 'Shutdown is still in progress.' }
}
if ($service.drive -match '^[F-Z]:$' -and $service.marker -match '^senzhi-drive-[a-f0-9]{32}$') {
    $markerPath = 'var\' + $service.marker
    $local = Join-Path $root $markerPath
    $mapped = $service.drive + '\' + $markerPath
    if ((Test-Path -LiteralPath $local) -and (Test-Path -LiteralPath $mapped) -and
        [IO.File]::ReadAllText($mapped) -eq $service.drive) {
        & subst.exe $service.drive /D | Out-Null
    }
    if (Test-Path -LiteralPath $local) { Remove-Item -LiteralPath $local }
}
Remove-Item -LiteralPath $info
Write-Output 'Senzhi has stopped. Observations are saved.'
