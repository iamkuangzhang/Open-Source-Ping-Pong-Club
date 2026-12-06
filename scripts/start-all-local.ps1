param(
    [string]$PostgresBin = "",
    [string]$PostgresData = "",
    [string]$RedisHome = "",
    [int]$BackendPort = 8080,
    [int]$FrontendPort = 5176,
    [switch]$SkipBackend,
    [switch]$SkipFrontend,
    [switch]$NoBrowser
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

# Git Bash 等终端可能同时注入 HTTPS_PROXY / https_proxy，PowerShell 5.1 启动子进程时会因键重复报错。
$proxyValues = @{}
foreach ($name in @('HTTP_PROXY', 'HTTPS_PROXY', 'ALL_PROXY', 'NO_PROXY')) {
    $proxyValues[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
foreach ($name in @('http_proxy', 'https_proxy', 'all_proxy', 'no_proxy')) {
    [Environment]::SetEnvironmentVariable($name, $null, 'Process')
}
foreach ($name in $proxyValues.Keys) {
    if ($proxyValues[$name] -and -not [Environment]::GetEnvironmentVariable($name, 'Process')) {
        Set-Item -Path "Env:$name" -Value $proxyValues[$name]
    }
}

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$backend = Join-Path $root 'backend'
$frontend = Join-Path $root 'frontend'
$envFile = Join-Path $backend '.env.local'
$runDir = Join-Path $root '.localrun'
$logDir = Join-Path $runDir 'logs'
$stateFile = Join-Path $runDir 'services.json'
New-Item -ItemType Directory -Path $logDir -Force | Out-Null

function Write-Step([string]$message) { Write-Host "[local] $message" -ForegroundColor Cyan }
function Write-Ok([string]$message) { Write-Host "[ok] $message" -ForegroundColor Green }
function Write-Warn([string]$message) { Write-Host "[skip] $message" -ForegroundColor Yellow }

function Test-Port([int]$port) {
    return [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
}

function Wait-Port([int]$port, [int]$seconds) {
    for ($i = 0; $i -lt $seconds; $i++) {
        if (Test-Port $port) { return $true }
        Start-Sleep -Seconds 1
    }
    return $false
}

function Wait-Http([string]$url, [int]$seconds) {
    for ($i = 0; $i -lt $seconds; $i++) {
        try {
            $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 2
            if ($response.StatusCode -ge 200 -and $response.StatusCode -lt 500) { return $true }
        } catch { }
        Start-Sleep -Seconds 1
    }
    return $false
}

function Show-LogTail([string]$path) {
    if (Test-Path -LiteralPath $path) {
        Write-Host "----- $path (last 20 lines) -----" -ForegroundColor DarkGray
        Get-Content -LiteralPath $path -Tail 20
    }
}

function Find-PostgresBin {
    if ($PostgresBin) {
        if (Test-Path (Join-Path $PostgresBin 'pg_ctl.exe')) { return (Resolve-Path $PostgresBin).Path }
        throw "PostgresBin 中找不到 pg_ctl.exe：$PostgresBin"
    }
    $command = Get-Command pg_ctl.exe -ErrorAction SilentlyContinue
    if ($command) { return (Split-Path $command.Source -Parent) }
    $candidates = @(
        'D:\pg_local\pg17\pgsql\bin',
        'C:\Program Files\PostgreSQL\18\bin',
        'C:\Program Files\PostgreSQL\17\bin',
        'C:\Program Files\PostgreSQL\16\bin'
    )
    $found = $candidates | Where-Object { Test-Path (Join-Path $_ 'pg_ctl.exe') } | Select-Object -First 1
    if ($found) { return (Resolve-Path $found).Path }
    throw '找不到 PostgreSQL。请通过 -PostgresBin 指定包含 pg_ctl.exe 的 bin 目录。'
}

function Find-PostgresData {
    if ($PostgresData) {
        if (Test-Path (Join-Path $PostgresData 'PG_VERSION')) { return (Resolve-Path $PostgresData).Path }
        throw "PostgresData 不是有效的数据目录：$PostgresData"
    }
    $candidates = @(
        'D:\pg_local\data',
        (Join-Path (Split-Path (Find-PostgresBin) -Parent) 'data')
    )
    $found = $candidates | Where-Object { Test-Path (Join-Path $_ 'PG_VERSION') } | Select-Object -First 1
    if ($found) { return (Resolve-Path $found).Path }
    throw '找不到 PostgreSQL 数据目录。请通过 -PostgresData 指定包含 PG_VERSION 的目录。'
}

function Find-RedisServer {
    if ($RedisHome) {
        $candidate = Join-Path $RedisHome 'redis-server.exe'
        if (Test-Path $candidate) { return (Resolve-Path $candidate).Path }
        throw "RedisHome 中找不到 redis-server.exe：$RedisHome"
    }
    $command = Get-Command redis-server.exe -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    $candidates = @(
        'D:\redis\redis5.0\redis-server.exe',
        'C:\Program Files\Redis\redis-server.exe'
    )
    $found = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
    if ($found) { return (Resolve-Path $found).Path }
    throw '找不到 Redis。请通过 -RedisHome 指定包含 redis-server.exe 的目录。'
}

if (-not (Get-Command java.exe -ErrorAction SilentlyContinue)) { throw '未找到 Java。请安装 JDK 21 并配置 JAVA_HOME。' }
if (-not $SkipFrontend) {
    if (-not (Get-Command npm.cmd -ErrorAction SilentlyContinue)) { throw '未找到 npm。请安装 Node.js 20+。' }
}
if (-not (Test-Path -LiteralPath $envFile)) {
    throw '缺少 backend/.env.local。请先按 docs/LOCAL_DEVELOPMENT.md 创建数据库与本地环境变量。'
}

$previous = $null
if (Test-Path -LiteralPath $stateFile) {
    try { $previous = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json } catch { $previous = $null }
}

$state = [ordered]@{
    startedAt = (Get-Date).ToString('s')
    postgres = @{ started = $false; data = ''; bin = '' }
    redis = @{ started = $false; pid = 0 }
    backend = @{ started = $false; pid = 0; port = $BackendPort }
    frontend = @{ started = $false; pid = 0; port = $FrontendPort }
}

# PostgreSQL
if (Test-Port 5432) {
    Write-Warn 'PostgreSQL 5432 已在运行，直接复用。'
    $state.postgres.data = Find-PostgresData
    $state.postgres.bin = Find-PostgresBin
    if ($previous -and $previous.postgres.started) { $state.postgres.started = $true }
} else {
    $pgBin = Find-PostgresBin
    $pgData = Find-PostgresData
    $pgLog = Join-Path $logDir 'postgres.log'
    $pgCtl = Join-Path $pgBin 'pg_ctl.exe'
    Write-Step "启动 PostgreSQL：$pgData"
    # 使用 pg_ctl 管理服务进程；-l 让 PostgreSQL 自己持有日志句柄，日志不会随脚本退出而失效。
    Start-Process -FilePath $pgCtl -ArgumentList @('start', '-D', $pgData, '-l', $pgLog, '-w') -WindowStyle Hidden | Out-Null
    if (-not (Wait-Port 5432 60)) {
        Show-LogTail $pgLog
        throw 'PostgreSQL 启动失败，请查看 .localrun/logs/postgres.log。'
    }
    Write-Ok 'PostgreSQL 已启动。'
    $state.postgres.started = $true
    $state.postgres.data = $pgData
    $state.postgres.bin = $pgBin
}

# Redis
if (Test-Port 6379) {
    Write-Warn 'Redis 6379 已在运行，直接复用。'
    if ($previous -and $previous.redis.started -and $previous.redis.pid -and (Get-Process -Id $previous.redis.pid -ErrorAction SilentlyContinue)) {
        $state.redis.started = $true
        $state.redis.pid = $previous.redis.pid
    }
} else {
    $redisServer = Find-RedisServer
    $redisDir = Split-Path $redisServer -Parent
    $redisConf = Join-Path $runDir 'redis-local.conf'
    $redisOut = Join-Path $logDir 'redis.log'
    $redisErr = Join-Path $logDir 'redis-error.log'
    # 本地 Redis 只保存登录令牌和临时二维码，关闭 RDB/AOF 可避免 Windows fork 失败导致写入被拒绝。
    $redisDirConfig = $redisDir.Replace('\', '/')
    @(
        'bind 127.0.0.1',
        'port 6379',
        "dir $redisDirConfig",
        'save ""',
        'appendonly no',
        'stop-writes-on-bgsave-error no',
        'loglevel notice'
    ) | Set-Content -LiteralPath $redisConf -Encoding Ascii
    $redisArgs = @($redisConf)
    Write-Step "启动 Redis：$redisDir"
    $redisProcess = Start-Process -FilePath $redisServer -ArgumentList $redisArgs -WorkingDirectory $redisDir `
        -RedirectStandardOutput $redisOut -RedirectStandardError $redisErr -WindowStyle Hidden -PassThru
    if (-not (Wait-Port 6379 20)) {
        Show-LogTail $redisOut
        Show-LogTail $redisErr
        throw 'Redis 启动失败，请查看 .localrun/logs/redis*.log。'
    }
    Write-Ok "Redis 已启动（PID $($redisProcess.Id)）。"
    $state.redis.started = $true
    $state.redis.pid = $redisProcess.Id
}

# Backend
if ($SkipBackend) {
    Write-Warn 'SkipBackend 已指定，后端留给 IDEA 启动。'
} elseif (Test-Port $BackendPort) {
    Write-Warn "后端 $BackendPort 已在运行，直接复用。"
    if ($previous -and $previous.backend.started -and $previous.backend.pid -and (Get-Process -Id $previous.backend.pid -ErrorAction SilentlyContinue)) {
        $state.backend.started = $true
        $state.backend.pid = $previous.backend.pid
    }
} else {
    Get-Content -LiteralPath $envFile | Where-Object { $_ -and -not $_.TrimStart().StartsWith('#') } | ForEach-Object {
        $name, $value = $_ -split '=', 2
        if ($name -and $value -ne $null) { Set-Item -Path "Env:$($name.Trim())" -Value $value.Trim() }
    }
    $backendOut = Join-Path $logDir 'backend.log'
    $backendErr = Join-Path $logDir 'backend-error.log'
    $mvnw = Join-Path $backend 'mvnw.cmd'
    Write-Step "启动后端：http://127.0.0.1:$BackendPort"
    $backendProcess = Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', "`"$mvnw`" spring-boot:run") `
        -WorkingDirectory $backend -RedirectStandardOutput $backendOut -RedirectStandardError $backendErr `
        -WindowStyle Hidden -PassThru
    if (-not (Wait-Http "http://127.0.0.1:$BackendPort/actuator/health" 150)) {
        Show-LogTail $backendOut
        Show-LogTail $backendErr
        throw '后端未能通过健康检查，请查看 .localrun/logs/backend*.log。'
    }
    Write-Ok "后端已启动（PID $($backendProcess.Id)）。"
    $state.backend.started = $true
    $state.backend.pid = $backendProcess.Id
}

# Frontend
if ($SkipFrontend) {
    Write-Warn 'SkipFrontend 已指定，前端留给 VS Code 启动。'
} elseif (Test-Port $FrontendPort) {
    Write-Warn "前端 $FrontendPort 已在运行，直接复用。"
    if ($previous -and $previous.frontend.started -and $previous.frontend.pid -and (Get-Process -Id $previous.frontend.pid -ErrorAction SilentlyContinue)) {
        $state.frontend.started = $true
        $state.frontend.pid = $previous.frontend.pid
    }
} else {
    $frontendOut = Join-Path $logDir 'frontend.log'
    $frontendErr = Join-Path $logDir 'frontend-error.log'
    Write-Step "启动 H5 前端：http://127.0.0.1:$FrontendPort"
    $frontendProcess = Start-Process -FilePath 'cmd.exe' `
        -ArgumentList @('/c', "npm run dev:h5 -- --host 127.0.0.1 --port $FrontendPort") `
        -WorkingDirectory $frontend -RedirectStandardOutput $frontendOut -RedirectStandardError $frontendErr `
        -WindowStyle Hidden -PassThru
    if (-not (Wait-Http "http://127.0.0.1:$FrontendPort/" 150)) {
        Show-LogTail $frontendOut
        Show-LogTail $frontendErr
        throw 'H5 前端未能启动，请查看 .localrun/logs/frontend*.log。'
    }
    Write-Ok "前端已启动（PID $($frontendProcess.Id)）。"
    $state.frontend.started = $true
    $state.frontend.pid = $frontendProcess.Id
}

$state | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $stateFile -Encoding UTF8

$url = "http://127.0.0.1:$FrontendPort"
Write-Host ''
Write-Ok "本地环境已就绪：$url"
Write-Host "后端健康检查：http://127.0.0.1:$BackendPort/actuator/health"
Write-Host "运行日志目录：$logDir"
Write-Host "停止本次启动的服务：powershell -ExecutionPolicy Bypass -File scripts\stop-all-local.ps1"
if (-not $SkipFrontend -and -not $NoBrowser) { Start-Process $url }
