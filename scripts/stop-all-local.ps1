$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$stateFile = Join-Path $root '.localrun\services.json'

if (-not (Test-Path -LiteralPath $stateFile)) {
    Write-Host '没有找到本脚本记录的运行状态，未停止任何进程。' -ForegroundColor Yellow
    exit 0
}

$state = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json

function Stop-ProcessTree([int]$processId) {
    if (-not $processId) { return }
    $process = Get-Process -Id $processId -ErrorAction SilentlyContinue
    if (-not $process) { return }
    if ($process.ProcessName -notin @('cmd', 'node', 'java', 'redis-server', 'postgres')) {
        Write-Host "跳过非本脚本服务进程：PID $processId ($($process.ProcessName))" -ForegroundColor Yellow
        return
    }
    & taskkill.exe /PID $processId /T /F 2>&1 | Out-Null
    Write-Host "已停止 PID $processId ($($process.ProcessName))" -ForegroundColor Green
}

Stop-ProcessTree $state.frontend.pid
Stop-ProcessTree $state.backend.pid
Stop-ProcessTree $state.redis.pid

if ($state.postgres.started -and $state.postgres.bin -and $state.postgres.data) {
    $pgCtl = Join-Path $state.postgres.bin 'pg_ctl.exe'
    if (Test-Path -LiteralPath $pgCtl) {
        & $pgCtl stop -D $state.postgres.data -m fast -w | Out-Null
        if ($LASTEXITCODE -eq 0) {
            Write-Host '已停止 PostgreSQL' -ForegroundColor Green
        } else {
            Write-Host 'PostgreSQL 已不在运行' -ForegroundColor Yellow
        }
    }
}

Remove-Item -LiteralPath $stateFile -Force
Write-Host '本地服务已停止。' -ForegroundColor Green
