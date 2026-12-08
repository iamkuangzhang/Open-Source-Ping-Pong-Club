<#
Sprint 5 / 负责人：罗锐
用户故事：作为维护人员，我希望验证备份能恢复，以便上线出问题时保留业务数据。

用途：
  Backup  - 只读导出业务库（pg_dump custom 格式）+ 采集核对基线
  Restore - 把备份恢复到一个新建的隔离库，并核对 Flyway 版本与赛事/积分记录数量
  Verify  - 一次完成「备份 -> 隔离库恢复 -> 核对 -> 清理」，即备份恢复演练
  Doctor  - 只检查工具与参数，不连接数据库

安全约束：
  1. 目标库名必须匹配 ^restore_verify_[a-z0-9_]{6,40}$，且不等于源库，且不含生产/模板/保护名。
  2. 只允许本机 host（127.0.0.1 / localhost / ::1），不连接远程或生产实例。
  3. 目标库必须不存在；脚本从不覆盖已有数据库，也从不 drop 非隔离前缀的库。
  4. 恢复后不运行 Flyway migrate、不改写任何已执行的 Migration，只核对 flyway_schema_history。
  5. 密码只从 backend/.env.local 或环境变量读取并经 PGPASSWORD 传递；不打印、不写入报告、不入库。
  6. -DryRun 只做参数与安全校验并输出计划，不连接数据库、不需要 PostgreSQL 客户端。
#>
[CmdletBinding()]
param(
  [ValidateSet('Backup', 'Restore', 'Verify', 'Doctor')][string]$Action = 'Doctor',
  [string]$EnvFile,
  [string]$DbHost = '127.0.0.1',
  [int]$DbPort = 5432,
  [string]$SourceDatabase = 'opensource_pingpong_dev',
  [string]$DbUser,
  [string]$TargetDatabase,
  [int]$TargetPort = 0,
  [string]$BackupFile,
  [string]$ManifestFile,
  [string]$OutputDir,
  [string]$ReportPath,
  [string]$PsqlPath,
  [string]$PgDumpPath,
  [string]$PgRestorePath,
  [switch]$KeepIsolatedDb,
  [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$IsolatedPattern = '^restore_verify_[a-z0-9_]{6,40}$'
$LocalHosts = @('127.0.0.1', 'localhost', '::1')
$CoreTables = @('flyway_schema_history', 'competitions', 'rating_ledger', 'rating_accounts')
$BaselineKeys = @('flywayVersions', 'competitions', 'ratingLedger', 'ratingAccounts')

function Assert-LocalHost {
  if ($DbHost -notin $LocalHosts) {
    throw "REFUSED: only local hosts ($($LocalHosts -join ', ')) are allowed, got '$DbHost'. This script never targets a remote or production database."
  }
}

function Assert-IsolatedTarget([string]$name) {
  if ($name -cnotmatch $IsolatedPattern) {
    throw "REFUSED: target database '$name' is not an isolated restore target. Allowed pattern: $IsolatedPattern"
  }
  if ($name -ieq $SourceDatabase) {
    throw "REFUSED: target database must differ from source database '$SourceDatabase'."
  }
  if ($name -match '(^|_)(prod|production|live|main|master|template|postgres)(_|$)') {
    throw "REFUSED: target database '$name' matches a protected or production name."
  }
}

function Resolve-PgTool([string]$name, [string]$override) {
  if ($override) {
    if (!(Test-Path -LiteralPath $override)) { throw "Tool not found: $override" }
    return $override
  }
  $cmd = Get-Command $name -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  if ($env:PG_BIN_DIR) {
    $candidate = Join-Path $env:PG_BIN_DIR ($name + '.exe')
    if (Test-Path -LiteralPath $candidate) { return $candidate }
  }
  foreach ($v in @('18', '17', '16')) {
    $candidate = "C:/Program Files/PostgreSQL/$v/bin/$name.exe"
    if (Test-Path -LiteralPath $candidate) { return $candidate }
  }
  throw "PostgreSQL tool '$name' was not found. Pass -PsqlPath/-PgDumpPath/-PgRestorePath or set PG_BIN_DIR."
}

function Import-DbCredentials {
  $user = $DbUser
  $password = $null
  $file = $EnvFile
  if (!$file) { $file = Join-Path $root 'backend/.env.local' }
  if (Test-Path -LiteralPath $file) {
    foreach ($line in Get-Content -LiteralPath $file) {
      if ($line -match '^\s*(?:SPRING_DATASOURCE_USERNAME|POSTGRES_USER)\s*=\s*(.*?)\s*$' -and !$DbUser) { $user = $Matches[1] }
      elseif ($line -match '^\s*(?:SPRING_DATASOURCE_PASSWORD|POSTGRES_PASSWORD)\s*=\s*(.*?)\s*$') { $password = $Matches[1] }
    }
  }
  if (!$user) { $user = $env:POSTGRES_USER }
  if (!$user) { $user = $env:SPRING_DATASOURCE_USERNAME }
  if (!$password) { $password = $env:PGPASSWORD }
  if (!$user) { throw 'Database user is missing. Pass -DbUser or configure backend/.env.local (never commit that file).' }
  return @{ User = $user; Password = $password }
}

function Invoke-Pg([string]$exe, [string[]]$arguments) {
  $previous = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'
  try {
    $raw = & $exe @arguments 2>&1
    $code = $LASTEXITCODE
    $lines = @($raw | ForEach-Object { $_.ToString() })
  }
  finally { $ErrorActionPreference = $previous }
  if ($code -ne 0) {
    $detail = ($lines | Select-Object -First 6) -join ' '
    throw "PostgreSQL command failed (exit $code). $detail"
  }
  return $lines
}

function ConnectionArgs([string]$database, [int]$port) {
  return @('-w', '-h', $DbHost, '-p', "$port", '-U', $script:DbUserName, '-d', $database)
}

function Get-Baseline([string]$database, [int]$port) {
  $sql = "select (select coalesce(string_agg(version || ':' || success, ',' order by installed_rank),'') from flyway_schema_history where version is not null), " +
    "(select count(*) from competitions), (select count(*) from rating_ledger), (select count(*) from rating_accounts)"
  $arguments = @('-X') + @(ConnectionArgs $database $port) + @('-A', '-t', '-F', '|', '-v', 'ON_ERROR_STOP=1', '-c', $sql)
  $lines = Invoke-Pg $script:Psql $arguments
  $line = (@($lines) | Where-Object { $_.Trim() -ne '' } | Select-Object -Last 1)
  if (!$line) { throw "Empty baseline result for '$database'." }
  $parts = $line.Trim() -split '\|'
  if ($parts.Count -ne 4) { throw "Unexpected baseline output for '$database': $line" }
  return [ordered]@{
    flywayVersions = $parts[0]
    competitions   = [int]$parts[1]
    ratingLedger   = [int]$parts[2]
    ratingAccounts = [int]$parts[3]
  }
}

function Compare-Baseline($expected, $actual) {
  $diffs = @()
  foreach ($key in $BaselineKeys) {
    if ("$($expected[$key])" -cne "$($actual[$key])") {
      $diffs += "$key expected=$($expected[$key]) actual=$($actual[$key])"
    }
  }
  return ,$diffs
}

function Invoke-Backup {
  $dir = $OutputDir
  if (!$dir) { $dir = Join-Path ([IO.Path]::GetTempPath()) 'opensource-pingpong-backups' }
  if (!$DryRun -and !(Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
  $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
  $dump = $BackupFile
  if (!$dump) { $dump = Join-Path $dir ("$SourceDatabase-$stamp.dump") }
  if ($DryRun) {
    Write-Host "[PLAN] 1 pg_dump (custom, --no-owner --no-privileges) -> $dump"
    Write-Host "[PLAN] 2 baseline: $($CoreTables -join ', ')"
    $baseline = [ordered]@{ flywayVersions = '<dry-run>'; competitions = 0; ratingLedger = 0; ratingAccounts = 0 }
    $sha = '<dry-run>'
  }
  else {
    $arguments = @(ConnectionArgs $SourceDatabase $DbPort) + @('--format=custom', '--no-owner', '--no-privileges', '--file', $dump)
    Invoke-Pg $script:PgDump $arguments | Out-Null
    $baseline = Get-Baseline $SourceDatabase $DbPort
    $sha = (Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash
  }
  $manifest = [ordered]@{
    createdAt  = (Get-Date).ToString('o')
    source     = [ordered]@{ host = $DbHost; port = $DbPort; database = $SourceDatabase }
    dumpFile   = $dump
    dumpSha256 = $sha
    baseline   = $baseline
  }
  $path = $ManifestFile
  if (!$path) { $path = "$dump.manifest.json" }
  if (!$DryRun) {
    [IO.File]::WriteAllText($path, ($manifest | ConvertTo-Json -Depth 6), [Text.UTF8Encoding]::new($false))
  }
  Write-Host "Backup manifest: $path"
  return @{ Dump = $dump; Manifest = $path; Baseline = $baseline; Sha256 = $sha }
}

function Invoke-Restore($dump, $expected, $target) {
  Assert-IsolatedTarget $target
  $port = $TargetPort
  if ($port -le 0) { $port = $DbPort }
  $admin = @('-X') + @(ConnectionArgs 'postgres' $port)
  if ($DryRun) {
    Write-Host "[PLAN] 3 create isolated database $target (refuse if it already exists)"
    Write-Host "[PLAN] 4 pg_restore --exit-on-error -> $target"
    Write-Host "[PLAN] 5 compare $($CoreTables -join ', ')"
    if ($KeepIsolatedDb) { Write-Host '[PLAN] 6 keep isolated database for manual review' }
    else { Write-Host "[PLAN] 6 drop isolated database $target" }
    $placeholder = [ordered]@{ flywayVersions = '<dry-run>'; competitions = 0; ratingLedger = 0; ratingAccounts = 0 }
    return @{ Expected = $expected; Actual = $placeholder; Diffs = @() }
  }
  $check = Invoke-Pg $script:Psql (@($admin) + @('-A', '-t', '-v', 'ON_ERROR_STOP=1', '-c', "select count(*) from pg_database where datname='$target'"))
  $exists = (@($check) | Where-Object { $_ -match '^\d+$' } | Select-Object -Last 1)
  if ("$exists" -eq '1') {
    throw "REFUSED: isolated database '$target' already exists. Choose a fresh name; this script never overwrites an existing database."
  }
  Invoke-Pg $script:Psql (@($admin) + @('-v', 'ON_ERROR_STOP=1', '-c', "create database $target")) | Out-Null
  $created = $true
  try {
    $arguments = @(ConnectionArgs $target $port) + @('--no-owner', '--no-privileges', '--exit-on-error', $dump)
    Invoke-Pg $script:PgRestore $arguments | Out-Null
    $actual = Get-Baseline $target $port
    $diffs = Compare-Baseline $expected $actual
    foreach ($key in $BaselineKeys) {
      Write-Host ("Restore check {0}: expected={1} actual={2}" -f $key, $expected[$key], $actual[$key])
    }
    return @{ Expected = $expected; Actual = $actual; Diffs = $diffs }
  }
  finally {
    if ($created -and !$KeepIsolatedDb) {
      Assert-IsolatedTarget $target
      try {
        Invoke-Pg $script:Psql (@($admin) + @('-v', 'ON_ERROR_STOP=1', '-c', "drop database if exists $target")) | Out-Null
        Write-Host "Dropped isolated database: $target"
      }
      catch { Write-Warning "Could not drop isolated database '$target': $($_.Exception.Message)" }
    }
  }
}

function Write-Report($result) {
  $path = $ReportPath
  if (!$path) {
    $path = Join-Path ([IO.Path]::GetTempPath()) ("backup-restore-report-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')
  }
  $checks = @()
  foreach ($key in $BaselineKeys) {
    $checks += [ordered]@{ name = $key; expected = "$($result.Expected[$key])"; actual = "$($result.Actual[$key])" }
  }
  $state = 'DRY_RUN_ONLY'
  if (!$DryRun) { $state = if ($result.Diffs.Count -eq 0) { 'PASS' } else { 'FAIL' } }
  $report = [ordered]@{
    owner        = '罗锐'
    userStory    = '作为维护人员，我希望验证备份能恢复，以便上线出问题时保留业务数据'
    action       = $Action
    generatedAt  = (Get-Date).ToString('o')
    dryRun       = [bool]$DryRun
    source       = [ordered]@{ host = $DbHost; port = $DbPort; database = $SourceDatabase }
    target       = $result.Target
    keepIsolatedDb = [bool]$KeepIsolatedDb
    tables       = $CoreTables
    checks       = $checks
    diffs        = @($result.Diffs)
    result       = $state
  }
  [IO.File]::WriteAllText($path, ($report | ConvertTo-Json -Depth 8), [Text.UTF8Encoding]::new($false))
  Write-Host "Report: $path"
  Write-Host "Result: $state"
  return $path
}

Assert-LocalHost
$previousPassword = $env:PGPASSWORD
$script:DbUserName = $null
$script:Psql = $null
$script:PgDump = $null
$script:PgRestore = $null
if (!$DryRun) {
  $credentials = Import-DbCredentials
  $script:DbUserName = $credentials.User
  if ($credentials.Password) { $env:PGPASSWORD = $credentials.Password }
  $script:Psql = Resolve-PgTool 'psql' $PsqlPath
  $script:PgDump = Resolve-PgTool 'pg_dump' $PgDumpPath
  $script:PgRestore = Resolve-PgTool 'pg_restore' $PgRestorePath
}

try {
  switch ($Action) {
    'Doctor' {
      if ($TargetDatabase) { Assert-IsolatedTarget $TargetDatabase }
      Write-Host ("Doctor OK: action={0} host={1} port={2} source={3} dryRun={4}" -f $Action, $DbHost, $DbPort, $SourceDatabase, [bool]$DryRun)
      if (!$DryRun) {
        Write-Host "psql=$($script:Psql)"
        Write-Host "pg_dump=$($script:PgDump)"
        Write-Host "pg_restore=$($script:PgRestore)"
      }
    }
    'Backup' {
      $backup = Invoke-Backup
      Write-Host ("Backup complete: dump={0} sha256={1}" -f $backup.Dump, $backup.Sha256)
    }
    'Restore' {
      if (!$TargetDatabase) { throw 'REFUSED: -TargetDatabase is required for Restore.' }
      Assert-IsolatedTarget $TargetDatabase
      if (!$BackupFile) { throw 'REFUSED: -BackupFile is required for Restore (run Backup first).' }
      $path = $ManifestFile
      if (!$path) { $path = "$BackupFile.manifest.json" }
      if ($DryRun) {
        $expected = [ordered]@{ flywayVersions = '<dry-run>'; competitions = 0; ratingLedger = 0; ratingAccounts = 0 }
      }
      else {
        if (!(Test-Path -LiteralPath $path)) { throw "Manifest not found: $path. Run Backup first; refusing to compare against a moving source database." }
        $manifest = [IO.File]::ReadAllText($path) | ConvertFrom-Json
        $b = $manifest.baseline
        $expected = [ordered]@{ flywayVersions = $b.flywayVersions; competitions = [int]$b.competitions; ratingLedger = [int]$b.ratingLedger; ratingAccounts = [int]$b.ratingAccounts }
      }
      $restore = Invoke-Restore $BackupFile $expected $TargetDatabase
      $restore.Target = $TargetDatabase
      Write-Report $restore | Out-Null
      if ($restore.Diffs.Count -gt 0 -and !$DryRun) { throw ('Restore verification failed: ' + ($restore.Diffs -join '; ')) }
    }
    'Verify' {
      $target = $TargetDatabase
      if (!$target) { $target = 'restore_verify_' + (Get-Date -Format 'yyyyMMddHHmmss') + '_' + (Get-Random -Minimum 1000 -Maximum 9999) }
      Assert-IsolatedTarget $target
      Write-Host "[PLAN] source=$SourceDatabase target=$target action=Verify dryRun=$([bool]$DryRun)"
      $backup = Invoke-Backup
      $restore = Invoke-Restore $backup.Dump $backup.Baseline $target
      $restore.Target = $target
      Write-Report $restore | Out-Null
      if (!$DryRun -and $restore.Diffs.Count -gt 0) { throw ('Restore verification failed: ' + ($restore.Diffs -join '; ')) }
      if (!$DryRun) { Write-Host 'VERIFY PASS: backup restored into isolated database with identical Flyway versions and business counts.' }
    }
  }
}
finally {
  $env:PGPASSWORD = $previousPassword
}
