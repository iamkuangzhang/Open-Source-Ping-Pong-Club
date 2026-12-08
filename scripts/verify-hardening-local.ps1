param([int]$Port = 18088, [switch]$BrowserQa, [switch]$Build)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jar = Join-Path $root 'backend/target/backend-1.0.0.jar'
$envFile = Join-Path $root 'backend/.env.local'
if ((!$Build -and !(Test-Path -LiteralPath $jar)) -or !(Test-Path -LiteralPath $envFile)) {
  throw 'Build the backend and configure backend/.env.local first.'
}
$allowed = '^(SPRING_DATASOURCE_URL|SPRING_DATASOURCE_USERNAME|SPRING_DATASOURCE_PASSWORD|SPRING_DATA_REDIS_HOST|SPRING_DATA_REDIS_PORT|SPRING_DATA_REDIS_PASSWORD|APP_JWT_SECRET)=(.*)$'
$previous = @{}
Get-Content -LiteralPath $envFile | ForEach-Object {
  if ($_ -match $allowed) {
    $previous[$Matches[1]] = [Environment]::GetEnvironmentVariable($Matches[1],'Process')
    [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')
  }
}
$previous['PGPASSWORD'] = $env:PGPASSWORD
$previous['PGOPTIONS'] = $env:PGOPTIONS
$schema = 'qa_hardening_' + [guid]::NewGuid().ToString('N')
$process = $null
$logPath = Join-Path ([IO.Path]::GetTempPath()) ($schema + '.log')
$errorPath = Join-Path ([IO.Path]::GetTempPath()) ($schema + '.err')
$fixturePath = Join-Path ([IO.Path]::GetTempPath()) ($schema + '.json')
$ownsSchema = $false

try {
  $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$Port)
  try { $listener.Start() } catch { throw 'The requested verification port is already in use.' } finally { $listener.Stop() }
  if ($env:SPRING_DATASOURCE_URL -notmatch '^jdbc:postgresql://(127\.0\.0\.1|localhost):(\d+)/opensource_pingpong_dev$') {
    throw 'This script only targets the local opensource_pingpong_dev database.'
  }
  $dbHost = $Matches[1]
  $dbPort = $Matches[2]
  if ($env:SPRING_DATA_REDIS_HOST -notin @('127.0.0.1','localhost')) { throw 'Redis must be local.' }
  $postgres = Get-Command psql -ErrorAction SilentlyContinue
  $psql = if ($postgres) { $postgres.Source } else { 'C:/Program Files/PostgreSQL/18/bin/psql.exe' }
  if (!(Test-Path -LiteralPath $psql)) { throw 'psql was not found.' }
  $java = (Get-Command java).Source
  $pgArgs = @('-X','-w','-At','-h',$dbHost,'-p',$dbPort,'-U',$env:SPRING_DATASOURCE_USERNAME,'-d','opensource_pingpong_dev','-v','ON_ERROR_STOP=1')
  $env:PGPASSWORD = $env:SPRING_DATASOURCE_PASSWORD
  $env:PGOPTIONS = ''
  $exists = & $psql @pgArgs -c "select count(*) from pg_namespace where nspname='$schema'"
  if ($LASTEXITCODE -ne 0 -or "$exists" -ne '0' -or $schema -notmatch '^qa_hardening_[0-9a-f]{32}$') { throw 'Cannot reserve an isolated test schema.' }
  & $psql @pgArgs -q -c "create schema $schema"
  if ($LASTEXITCODE -ne 0) { throw 'Cannot create the isolated test schema.' }
  $ownsSchema = $true

  $url = "$($env:SPRING_DATASOURCE_URL)?currentSchema=$schema"
  if ($Build) {
    $mavenLog = Join-Path ([IO.Path]::GetTempPath()) ($schema + '.maven.log')
    $testKeys = @{
      SPRING_DATASOURCE_URL = $url
      SPRING_FLYWAY_SCHEMAS = $schema
      SPRING_FLYWAY_DEFAULT_SCHEMA = $schema
    }
    $testPrevious = @{}
    Push-Location (Join-Path $root 'backend')
    try {
      foreach ($key in $testKeys.Keys) {
        $testPrevious[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
        [Environment]::SetEnvironmentVariable($key,$testKeys[$key],'Process')
      }
      & .\mvnw.cmd -B -l $mavenLog package
      if ($LASTEXITCODE -ne 0) { throw "Maven package failed; check the local log at $mavenLog." }
      Select-String -LiteralPath $mavenLog -Pattern '^\[INFO\] (Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+$|BUILD SUCCESS)' | ForEach-Object Line
    } finally {
      foreach ($key in $testPrevious.Keys) { [Environment]::SetEnvironmentVariable($key,$testPrevious[$key],'Process') }
      Pop-Location
    }
  }
  $launchArgs = @('-jar',('"{0}"' -f $jar), "--server.address=127.0.0.1","--server.port=$Port","--spring.datasource.url=$url",
    "--spring.flyway.schemas=$schema","--spring.flyway.default-schema=$schema",'--management.endpoint.health.show-components=always',
    '--app.competitions.deadline-scan-ms=1000','--app.competitions.auto-close=true')
  $process = Start-Process -FilePath $java -ArgumentList $launchArgs -WindowStyle Hidden -PassThru -RedirectStandardOutput $logPath -RedirectStandardError $errorPath
  $base = "http://127.0.0.1:$Port"
  $health = $null
  for ($attempt = 0; $attempt -lt 35; $attempt++) {
    if ($process.HasExited) { throw "Local backend exited; check the log at $logPath." }
    try {
      $health = Invoke-RestMethod "$base/actuator/health" -TimeoutSec 2
      if ($health.status -eq 'UP' -and (Select-String -LiteralPath $logPath -Pattern 'Started Application in' -Quiet)) { break }
    } catch { }
    Start-Sleep -Milliseconds 700
  }
  if ($process.HasExited -or $health.status -ne 'UP' -or
      $health.components.db.status -ne 'UP' -or $health.components.redis.status -ne 'UP' -or
      !(Select-String -LiteralPath $logPath -Pattern 'Started Application in' -Quiet)) {
    throw "Database, Redis or Spring Boot health failed; check $logPath."
  }
  $history = @(& $psql @pgArgs -c "select version || ':' || success from $schema.flyway_schema_history where version is not null order by installed_rank")
  $historyCode = $LASTEXITCODE
  $migrationPath = Join-Path $root 'backend/src/main/resources/db/migration'
  $versions = @(Get-ChildItem -LiteralPath $migrationPath -File -Filter 'V*__*.sql' | ForEach-Object {
    if ($_.BaseName -match '^V([0-9]+)__') { $Matches[1] + ':true' }
  })
  if ($historyCode -ne 0 -or !$history.Count -or (Compare-Object $versions $history)) {
    throw 'Flyway history is incomplete or contains a failed migration.'
  }
  Write-Output ("Health: app={0}, PostgreSQL={1}, Redis={2}" -f $health.status,$health.components.db.status,$health.components.redis.status)
  Write-Output ('Flyway: ' + ($history -join ', '))
  $env:PGOPTIONS = "-c search_path=$schema"
  if ($BrowserQa) {
    & (Join-Path $PSScriptRoot 'e2e-v1-local.ps1') -BaseUrl "$base/api/v1" -EnvFile $envFile -Sprint2Gate -HardeningGate -UiDemo -BrowserFixturePath $fixturePath
    Write-Output "Browser QA ready at $base; fixture: $fixturePath"
    $deadline = [DateTimeOffset]::UtcNow.AddMinutes(12)
    while (!(Test-Path -LiteralPath "$fixturePath.done") -and [DateTimeOffset]::UtcNow -lt $deadline -and !$process.HasExited) {
      Start-Sleep -Seconds 1
    }
  } else {
    & (Join-Path $PSScriptRoot 'e2e-v1-local.ps1') -BaseUrl "$base/api/v1" -EnvFile $envFile -Sprint2Gate -HardeningGate
  }
} finally {
  try {
    if ($process -and !$process.HasExited) {
      Stop-Process -Id $process.Id
      $null = $process.WaitForExit(4000)
    }
    if ($ownsSchema -and $schema -match '^qa_hardening_[0-9a-f]{32}$') {
      $env:PGOPTIONS = '-c client_min_messages=warning'
      $env:PGPASSWORD = $env:SPRING_DATASOURCE_PASSWORD
      & $psql @pgArgs -q -c "drop schema $schema cascade"
      if ($LASTEXITCODE -ne 0) { throw "Could not clean up the isolated schema $schema." }
      Write-Output 'Isolated schema cleaned up.'
    }
  } finally {
    foreach ($scratch in @($fixturePath, "$fixturePath.done")) {
      if (Test-Path -LiteralPath $scratch) { Remove-Item -LiteralPath $scratch }
    }
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
  }
}
