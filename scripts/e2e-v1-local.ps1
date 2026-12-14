param(
  [string]$BaseUrl = "http://127.0.0.1:8080/api/v1",
  [string]$EnvFile = "backend/.env.local",
  [int]$Seed = 202601,
  [switch]$UiDemo,
  [switch]$Sprint2Gate,
  [switch]$HardeningGate,
  [string]$BrowserFixturePath
)

$ErrorActionPreference = "Stop"
if ($BrowserFixturePath) {
  $fixtureDirectory = [IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($BrowserFixturePath))
  if ($fixtureDirectory -ne [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd([IO.Path]::DirectorySeparatorChar) -or
      [IO.Path]::GetFileName($BrowserFixturePath) -notmatch '^qa_hardening_[0-9a-f]{32}\.json$' -or
      $BaseUrl -notmatch '^http://127\.0\.0\.1:([0-9]{1,5})/api/v1$' -or
      $env:PGOPTIONS -ne "-c search_path=$([IO.Path]::GetFileNameWithoutExtension($BrowserFixturePath))" -or
      (Test-Path -LiteralPath $BrowserFixturePath)) { throw 'Browser fixtures require a fresh isolated loopback QA run.' }
}
$demo = if ($UiDemo) { Get-Content -LiteralPath (Join-Path $PSScriptRoot "ui-demo-v22-data.json") -Raw -Encoding UTF8 | ConvertFrom-Json } else { $null }

function Read-LocalEnv([string]$Path) {
  if (-not (Test-Path -LiteralPath $Path)) {
    throw "Local env file not found: $Path"
  }
  $values = @{}
  Get-Content -LiteralPath $Path | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line -match "^([^=]+)=(.*)$") {
      $values[$matches[1].Trim()] = $matches[2].Trim()
    }
  }
  return $values
}

function Invoke-Api([string]$Method, [string]$Path, $Body = $null, [string]$Token = $null) {
  $headers = @{}
  if ($Token) { $headers["Authorization"] = "Bearer $Token" }
  $options = @{
    Method = $Method
    Uri = "$BaseUrl$Path"
    Headers = $headers
    ContentType = "application/json"
  }
  if ($null -ne $Body) {
    $json = $Body | ConvertTo-Json -Depth 20
    $options.Body = [System.Text.Encoding]::UTF8.GetBytes($json)
  }
  try {
    $response = Invoke-RestMethod @options
  } catch {
    $payload = $null
    $raw = $null
    try { $payload = $_.ErrorDetails.Message | ConvertFrom-Json } catch {}
    if (-not $payload -and $_.Exception.Response) {
      try {
        $reader = [System.IO.StreamReader]::new($_.Exception.Response.GetResponseStream())
        $raw = $reader.ReadToEnd()
        $reader.Dispose()
        if ($raw) { $payload = $raw | ConvertFrom-Json }
      } catch {}
    }
    if ($payload -and $payload.code) {
      throw "$Method $Path failed: $($payload.code) $($payload.message)"
    }
    if ($raw) { throw "$Method $Path failed: $raw" }
    throw
  }
  if (-not $response.success) {
    throw "$Method $Path failed: $($response.code) $($response.message)"
  }
  return $response.data
}

function Assert-True([bool]$Condition, [string]$Message) {
  if (-not $Condition) { throw $Message }
}

function Assert-ApiError([string]$Expected, [scriptblock]$Call) {
  try { & $Call | Out-Null } catch {
    if ($_.Exception.Message -match ([regex]::Escape("failed: $Expected "))) { return }
    throw
  }
  throw "Expected API error $Expected."
}

function Find-Psql {
  $cmd = Get-Command psql -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  $candidates = @(
    "C:\Program Files\PostgreSQL\18\bin\psql.exe",
    "C:\Program Files\PostgreSQL\17\bin\psql.exe",
    "C:\Program Files\PostgreSQL\16\bin\psql.exe"
  )
  foreach ($candidate in $candidates) {
    if (Test-Path -LiteralPath $candidate) { return $candidate }
  }
  throw "psql was not found"
}

function Invoke-ProjectSql([string]$Sql) {
  $env = Read-LocalEnv $EnvFile
  $url = $env["SPRING_DATASOURCE_URL"]
  if (-not $url -or $url -notmatch "^jdbc:postgresql://([^:/]+):([0-9]+)/([^?]+)") {
    throw "SPRING_DATASOURCE_URL is missing or unsupported"
  }
  $psql = Find-Psql
  $dbHost = $matches[1]
  $dbPort = $matches[2]
  $dbName = $matches[3]
  $dbUser = $env["SPRING_DATASOURCE_USERNAME"]
  $dbPassword = $env["SPRING_DATASOURCE_PASSWORD"]
  if (-not $dbUser -or -not $dbPassword) { throw "Datasource username/password missing in local env" }
  $previousPgPassword = $env:PGPASSWORD
  $env:PGPASSWORD = $dbPassword
  $sqlFile = Join-Path ([System.IO.Path]::GetTempPath()) "opensource-pingpong-$([guid]::NewGuid().ToString('N')).sql"
  try {
    [System.IO.File]::WriteAllText($sqlFile, $Sql, [System.Text.UTF8Encoding]::new($false))
    & $psql -w -h $dbHost -p $dbPort -U $dbUser -d $dbName -v "ON_ERROR_STOP=1" -q -f $sqlFile | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "psql failed with exit code $LASTEXITCODE" }
  } finally {
    Remove-Item -LiteralPath $sqlFile -ErrorAction SilentlyContinue
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPgPassword, 'Process')
  }
}

function Register-User([string]$Account, [string]$Password, [string]$Nickname) {
  try {
    $tokens = Invoke-Api "POST" "/auth/register" @{ account = $Account; password = $Password; nickname = $Nickname }
  } catch {
    $tokens = Invoke-Api "POST" "/auth/login" @{ account = $Account; password = $Password }
  }
  $me = Invoke-Api "GET" "/users/me" $null $tokens.accessToken
  return [pscustomobject]@{ account = $Account; id = $me.id; accessToken = $tokens.accessToken; refreshToken = $tokens.refreshToken }
}

function Submit-Membership([object]$User, [int]$Index) {
  Invoke-Api "POST" "/membership/applications" @{
    realName = $(if ($UiDemo) { $demo.members[$Index - 1] } else { "E2E User $Index" })
    studentNumber = $(if ($UiDemo) { "UIDEMO$Index" } else { "E2E$Index" })
    college = $(if ($UiDemo) { $demo.college } else { "E2E College" })
    major = $(if ($UiDemo) { $demo.major } else { "Pingpong" })
    grade = "2026"
    phone = "130000000$Index"
    reason = $(if ($UiDemo) { $demo.reason } else { "V1 local e2e" })
  } $User.accessToken
}

function Approve-Membership([object]$Manager, [string]$ApplicationId) {
  Invoke-Api "POST" "/admin/membership/applications/$ApplicationId/approve" @{ comment = "e2e approve" } $Manager.accessToken | Out-Null
}

function Create-Competition([object]$Manager, [string]$Title, [string]$Format, [string]$Type, [int]$MaxParticipants) {
  $now = [DateTimeOffset]::UtcNow
  return Invoke-Api "POST" "/admin/competitions" @{
    title = $Title
    description = $(if ($UiDemo) { $demo.competitionDescription } else { "Local E2E competition" })
    type = $Type
    format = $Format
    scope = "PUBLIC"
    review = $false
    maxParticipants = $MaxParticipants
    bestOf = 3
    location = $(if ($UiDemo) { $demo.defaultLocation } else { "E2E Table" })
    registrationStart = $now.AddMinutes(-5).ToString("o")
    registrationEnd = $now.AddMinutes(30).ToString("o")
    startTime = $now.AddMinutes(60).ToString("o")
  } $Manager.accessToken
}

function Run-All-Matches([object]$Manager, [string]$CompetitionId, [switch]$AvoidRoundRobinTies, [object[]]$Players) {
  for ($round = 0; $round -lt 20; $round++) {
    $schedule = @(Invoke-Api "GET" "/competitions/$CompetitionId/schedule")
    $ready = @($schedule | Where-Object { $_.status -eq "READY" -and $_.player_a_user_id -and $_.player_b_user_id })
    if ($ready.Count -eq 0) { break }
    foreach ($match in $ready) {
      if ($Players) {
        $first = $round -eq 0 -and $match.match_number -eq 1
        $a = $Players | Where-Object { $_.id -eq $match.player_a_user_id } | Select-Object -First 1
        $b = $Players | Where-Object { $_.id -eq $match.player_b_user_id } | Select-Object -First 1
        Assert-True ($null -ne $a -and $null -ne $b) 'Both sides must be able to report'
        $result = if ($first) { @{version = $match.version; aGames = 0; bGames = 2} } else {
          @{version = $match.version; aGames = 2; bGames = 0; games = @(@{a=12;b=10}, @{a=11;b=9})}
        }
        $reporter = if ($first) { $b } else { $a }
        $endpoint = "/matches/$($match.id)/score"
        if ($first) {
          $invalid = @{version=$match.version; aGames=0; bGames=2; games=@(@{a=10;b=13}, @{a=9;b=11})}
          Assert-ApiError 'MATCH_INVALID_SCORE' { Invoke-Api 'PUT' $endpoint $invalid $reporter.accessToken }
        }
        Invoke-Api 'PUT' $endpoint $result $reporter.accessToken | Out-Null
        if ($first) {
          Assert-ApiError 'MATCH_VERSION_CONFLICT' { Invoke-Api 'PUT' $endpoint $result $a.accessToken }
          $saved = Invoke-Api 'GET' "/matches/$($match.id)"
          Assert-True ($saved.winner_user_id -eq $b.id -and @($saved.games).Count -eq 0) 'Aggregate-only score must not fabricate games'
        }
        continue
      }
      Invoke-Api "POST" "/admin/matches/$($match.id)/start" $null $Manager.accessToken | Out-Null
      $fresh = Invoke-Api "GET" "/matches/$($match.id)"
      $games = @(@{ a = 11; b = 8 }, @{ a = 11; b = 9 })
      if ($AvoidRoundRobinTies -and [string]::CompareOrdinal($match.player_a_user_id, $match.player_b_user_id) -gt 0) {
        $games = @(@{ a = 8; b = 11 }, @{ a = 9; b = 11 })
      }
      Invoke-Api "PUT" "/admin/matches/$($match.id)/score" @{
        version = [int64]$fresh.version
        games = $games
      } $Manager.accessToken | Out-Null
    }
  }
}

$runId = Get-Date -Format "yyyyMMddHHmmss"
$password = if ($BrowserFixturePath) { "Qa!$([guid]::NewGuid().ToString('N'))" } else { "E2eLocal!$runId" }
$prefix = $(if ($UiDemo) { "ui_demo_$runId" } else { "e2e_v1_$runId" })

Invoke-Api "GET" "/competitions" | Out-Null

$users = @()
for ($i = 1; $i -le 8; $i++) {
  $nickname = $(if ($UiDemo) { $demo.members[$i - 1] } else { "E2E P$i" })
  $users += Register-User "$prefix`_p$i" $password $nickname
}
$manager = $users[0]

if ($Sprint2Gate) {
  $ordinaryAccess = Invoke-Api "GET" "/membership/me/access" $null $users[1].accessToken
  Assert-True ($null -eq $ordinaryAccess.membership -and @($ordinaryAccess.roles).Count -eq 0) "New ordinary account must not have an enrolled identity"
}

Invoke-ProjectSql @"
insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
select gen_random_uuid(), u.id, r.id, null, current_timestamp
from users u, organization_roles r
where u.id = '$($manager.id)' and r.code = 'PRESIDENT'
on conflict (user_id, role_id) do nothing;
"@

$applications = @()
for ($i = 0; $i -lt $users.Count; $i++) {
  $applications += Submit-Membership $users[$i] ($i + 1)
}
foreach ($application in $applications) {
  Approve-Membership $manager $application.id
}

if ($Sprint2Gate) {
  $managerAccess = Invoke-Api "GET" "/membership/me/access" $null $manager.accessToken
  $memberAccess = Invoke-Api "GET" "/membership/me/access" $null $users[1].accessToken
  Assert-True ($managerAccess.membership.status -eq "ACTIVE" -and $managerAccess.roles -contains "PRESIDENT" -and $managerAccess.permissions -contains "ROLE_MANAGE") "President should have both active membership and role administration"
  Assert-True ($memberAccess.membership.status -eq "ACTIVE" -and $memberAccess.roles -contains "MEMBER" -and $memberAccess.permissions -notcontains "ROLE_MANAGE") "Ordinary member must not be able to manage roles"
  $roster = Invoke-Api "GET" "/admin/members" $null $manager.accessToken
  Assert-True ($roster.canManageRoles -and @($roster.items | Where-Object { $_.userId -eq $manager.id -and $_.roles -contains "PRESIDENT" }).Count -eq 1) "President cannot load own row in the management roster"
}

foreach ($user in $users) {
  $rating = Invoke-Api "GET" "/ratings/me" $null $user.accessToken
  Assert-True ($rating.current_rating -eq 1400) "Initial rating was not 1400 for $($user.account)"
}

$qr = Invoke-Api "POST" "/membership/me/qr" $null $manager.accessToken
$verification = Invoke-Api "GET" "/public/member-verifications/$($qr.token)"
Assert-True ($verification.status -eq "ACTIVE") "QR verification did not return ACTIVE"

if ($HardeningGate) {
  $post = Invoke-Api "POST" "/play-posts" @{
    title="$prefix Play"; content="QA"; visibility="PUBLIC"; maxParticipants=1
    location="QA table"; eventTime=[DateTimeOffset]::UtcNow.AddHours(2).ToString("o"); contact="QA-only contact"
  } $manager.accessToken
  $detail = "/play-posts/$($post.id)"
  $join = "$detail/participants"
  $list = @(Invoke-Api "GET" "/play-posts" | Where-Object { $_.id -eq $post.id })
  Assert-True ($list.Count -eq 1 -and !$list[0].contact) "Public list must not disclose play contact"
  Invoke-Api "POST" $join $null $users[1].accessToken | Out-Null
  Assert-ApiError "PLAY_ALREADY_JOINED" { Invoke-Api "POST" $join $null $users[1].accessToken }
  Assert-ApiError "PLAY_POST_FULL" { Invoke-Api "POST" $join $null $users[2].accessToken }
  Invoke-Api "DELETE" "$join/me" $null $users[1].accessToken | Out-Null
  Invoke-Api "POST" $join $null $users[2].accessToken | Out-Null
  $participant = Invoke-Api "GET" $detail $null $users[2].accessToken
  Assert-True ($participant.joined -and $participant.contact -eq "QA-only contact") "Current participant cannot read play contact"
  $former = Invoke-Api "GET" $detail $null $users[1].accessToken
  Assert-True (!$former.joined -and !$former.contact) "Former participant can still read play contact"
  Write-Output "Play: create, list, join, duplicate, capacity, leave, contact privacy PASS"
}

$se = Create-Competition $manager $(if ($UiDemo) { $demo.finishedCompetitions[0] } else { "$prefix Rated Single Elimination" }) "SINGLE_ELIMINATION" "RATED" 8
Invoke-Api "POST" "/admin/competitions/$($se.id)/publish" $null $manager.accessToken | Out-Null
foreach ($user in $users) {
  Invoke-Api "POST" "/competitions/$($se.id)/entries" $null $user.accessToken | Out-Null
}
if ($Sprint2Gate) {
  $myCompetitions = Invoke-Api "GET" "/users/me/activity/competitions" $null $users[1].accessToken
  Assert-True (@($myCompetitions.items | Where-Object { $_.id -eq $se.id -and $_.relation -eq "APPROVED" }).Count -eq 1) "Registered event should appear in personal activity"
}
Invoke-Api "POST" "/admin/competitions/$($se.id)/close-registration" $null $manager.accessToken | Out-Null
$sePreview = Invoke-Api "GET" "/admin/competitions/$($se.id)/arrangement-preview?seed=$Seed" $null $manager.accessToken
Assert-True (@($sePreview.matches).Count -eq 7) "8-player knockout preview must contain 7 matches"
Assert-True ((Invoke-Api "GET" "/competitions/$($se.id)/schedule").Count -eq 0) "Preview must not persist matches"
Invoke-Api "POST" "/admin/competitions/$($se.id)/arrange" @{ seed = $Seed } $manager.accessToken | Out-Null
Invoke-Api "POST" "/admin/competitions/$($se.id)/start" $null $manager.accessToken | Out-Null
Run-All-Matches $manager $se.id -Players $users
Write-Output 'Match scoring: player self-report, aggregate-only result, duplicate lock and automatic knockout advancement PASS'
Assert-True ((Invoke-Api 'GET' "/competitions/$($se.id)").status -eq 'RESULT_CONFIRMING') 'The final must automatically open result confirmation'
if ($HardeningGate) {
  $resultPreview = Invoke-Api "GET" "/admin/competitions/$($se.id)/result-preview" $null $manager.accessToken
  Assert-True ($resultPreview.completed -eq 7 -and $resultPreview.status -eq "RESULT_CONFIRMING") "Final settlement preview did not include seven completed matches"
}
Invoke-Api "POST" "/admin/competitions/$($se.id)/finalize" $null $manager.accessToken | Out-Null
for ($i = 0; $i -lt 9; $i++) {
  Invoke-Api "POST" "/admin/competitions/$($se.id)/finalize" $null $manager.accessToken | Out-Null
}

$finished = Invoke-Api "GET" "/competitions/$($se.id)"
Assert-True ($finished.status -eq "FINISHED") "Single elimination competition did not finish"
$ledger = Invoke-Api "GET" "/ratings/me/history" $null $manager.accessToken
Assert-True (@($ledger | Where-Object { $_.source_type -eq "MATCH" }).Count -gt 0) "Rating ledger did not contain MATCH rows"
if ($HardeningGate) {
  foreach ($user in $users) {
    $history = @(Invoke-Api "GET" "/ratings/me/history" $null $user.accessToken)
    $matchRows = @($history | Where-Object { $_.source_type -eq "MATCH" })
    Assert-True ($matchRows.Count -gt 0) "Every entrant should have at least one ledger row"
    $replayed = 1400 + ($matchRows | Measure-Object -Property rating_delta -Sum).Sum
    $account = Invoke-Api "GET" "/ratings/me" $null $user.accessToken
    Assert-True ($replayed -eq $account.current_rating) "Rating ledger replay disagrees with the current rating"
  }
  Write-Output "Rating: preview, 10 finalizations, ledger recreation PASS"
}

$rr = Create-Competition $manager $(if ($UiDemo) { $demo.finishedCompetitions[1] } else { "$prefix Daily Round Robin" }) "ROUND_ROBIN" "DAILY" 4
Invoke-Api "POST" "/admin/competitions/$($rr.id)/publish" $null $manager.accessToken | Out-Null
foreach ($user in @($users | Select-Object -First 4)) {
  Invoke-Api "POST" "/competitions/$($rr.id)/entries" $null $user.accessToken | Out-Null
}
Invoke-Api "POST" "/admin/competitions/$($rr.id)/close-registration" $null $manager.accessToken | Out-Null
$rrPreview = Invoke-Api "GET" "/admin/competitions/$($rr.id)/arrangement-preview?seed=$Seed" $null $manager.accessToken
Assert-True (@($rrPreview.matches).Count -eq 6) "4-player round-robin preview must contain 6 matches"
Invoke-Api "POST" "/admin/competitions/$($rr.id)/arrange" @{ seed = $Seed } $manager.accessToken | Out-Null
$rrSchedule = @(Invoke-Api "GET" "/competitions/$($rr.id)/schedule")
Assert-True ($rrSchedule.Count -eq 6) "Round robin did not create 6 matches for 4 players"
Invoke-Api "POST" "/admin/competitions/$($rr.id)/start" $null $manager.accessToken | Out-Null
Run-All-Matches $manager $rr.id -AvoidRoundRobinTies
Invoke-Api "POST" "/admin/competitions/$($rr.id)/enter-result-confirming" $null $manager.accessToken | Out-Null
Invoke-Api "POST" "/admin/competitions/$($rr.id)/finalize" $null $manager.accessToken | Out-Null
$rrFinished = Invoke-Api "GET" "/competitions/$($rr.id)"
Assert-True ($rrFinished.status -eq "FINISHED") "Round-robin competition did not finish"
$standings = @(Invoke-Api "GET" "/competitions/$($rr.id)/group-standings")
Assert-True ($standings.Count -eq 1 -and $standings[0].completed) "Round-robin standings were not completed"
Assert-True ((@($standings[0].rows | ForEach-Object wins) -join ',') -eq '3,2,1,0') "Round-robin did not rank by actual results"

if ($HardeningGate) {
  $fixture = Create-Competition $manager "$prefix Multi-group" "ROUND_ROBIN" "DAILY" 8
  Invoke-Api "POST" "/admin/competitions/$($fixture.id)/publish" $null $manager.accessToken | Out-Null
  foreach ($user in @($users | Select-Object -First 8)) {
    Invoke-Api "POST" "/competitions/$($fixture.id)/entries" $null $user.accessToken | Out-Null
  }
  Invoke-ProjectSql @"
update competitions set registration_start=now()-interval '1 hour',registration_end=now()-interval '1 minute' where id='$($fixture.id)'
"@
  for ($attempt = 0; $attempt -lt 12; $attempt++) {
    $live = Invoke-Api "GET" "/competitions/$($fixture.id)"
    if ($live.status -eq "ARRANGING") { break }
    Start-Sleep -Milliseconds 500
  }
  Assert-True ($live.status -eq "ARRANGING") "Expired registration did not automatically close"
  $options = "seed=$Seed&groupCount=2&method=RATING_BALANCED"
  $draftPlan = Invoke-Api "GET" "/admin/competitions/$($fixture.id)/arrangement-preview?$options" $null $manager.accessToken
  Assert-True (@($draftPlan.matches).Count -eq 12) "Two groups of four should produce 12 matches"
  $confirmBody = @{ seed=$Seed; groupCount=2; method="RATING_BALANCED"; fingerprint="invalid" }
  Assert-ApiError "ARRANGEMENT_CHANGED" { Invoke-Api "POST" "/admin/competitions/$($fixture.id)/arrange" $confirmBody $manager.accessToken }
  $confirmBody.fingerprint = $draftPlan.fingerprint
  Invoke-Api "POST" "/admin/competitions/$($fixture.id)/arrange" $confirmBody $manager.accessToken | Out-Null
  $groups = @(Invoke-Api "GET" "/competitions/$($fixture.id)/groups" | Group-Object group_order)
  Assert-True ($groups.Count -eq 2 -and $groups[0].Count -eq 4 -and $groups[1].Count -eq 4) "Confirmed multi-group plan disagrees with preview"
  $member = $users[7]
  $oldQr = Invoke-Api "POST" "/membership/me/qr" $null $member.accessToken
  Invoke-Api "POST" "/admin/members/$($member.id)/remove" @{reason="Local acceptance"} $manager.accessToken | Out-Null
  Assert-ApiError "QR_TOKEN_INVALID" { Invoke-Api "GET" "/public/member-verifications/$($oldQr.token)" }
  Invoke-Api "POST" "/admin/members/$($member.id)/restore" @{reason="Local acceptance"} $manager.accessToken | Out-Null
  Assert-ApiError "QR_TOKEN_EXPIRED" { Invoke-Api "GET" "/public/member-verifications/$($oldQr.token)" }
  $freshQr = Invoke-Api "POST" "/membership/me/qr" $null $member.accessToken
  Assert-True ((Invoke-Api "GET" "/public/member-verifications/$($freshQr.token)").status -eq "ACTIVE") "Restored member cannot obtain a fresh identity QR"
  Write-Output "Deadline, arrangement fingerprint, multi-group, member restore, QR revocation PASS"

  $timed = Create-Competition $manager "$prefix Auto Start" 'SINGLE_ELIMINATION' 'DAILY' 2
  Invoke-Api 'POST' "/admin/competitions/$($timed.id)/publish" $null $manager.accessToken | Out-Null
  foreach ($user in @($users | Select-Object -First 2)) {
    Invoke-Api 'POST' "/competitions/$($timed.id)/entries" $null $user.accessToken | Out-Null
  }
  Invoke-Api 'POST' "/admin/competitions/$($timed.id)/close-registration" $null $manager.accessToken | Out-Null
  Invoke-Api 'POST' "/admin/competitions/$($timed.id)/arrange" @{seed=$Seed} $manager.accessToken | Out-Null
  Assert-True ((Invoke-Api 'GET' "/competitions/$($timed.id)").status -eq 'READY') 'A future competition must still be ready'
  Invoke-ProjectSql "update competitions set start_time=now()+interval '2 seconds' where id='$($timed.id)'"
  for ($attempt = 0; $attempt -lt 20; $attempt++) {
    $live = Invoke-Api 'GET' "/competitions/$($timed.id)"
    if ($live.status -eq 'RUNNING') { break }
    Start-Sleep -Milliseconds 400
  }
  Assert-True ($live.status -eq 'RUNNING') 'The scheduler did not start the competition at the scheduled time'
  Run-All-Matches $manager $timed.id -Players @($users | Select-Object -First 2)
  $timedMatches = @(Invoke-Api 'GET' "/competitions/$($timed.id)/schedule")
  Assert-True ($timedMatches.Count -eq 1 -and $timedMatches[0].status -eq 'COMPLETED') 'The automatically started event did not accept player scores'
  Write-Output 'Scheduled start: future event stays ready, starts without admin, then accepts player scores PASS'
}

if ($Sprint2Gate) {
  for ($i = 9; $i -le 13; $i++) {
    $users += Register-User "$prefix`_p$i" $password "E2E P$i"
  }
  $thirteen = Create-Competition $manager "$prefix 13 Player Bracket" "SINGLE_ELIMINATION" "DAILY" 13
  Invoke-Api "POST" "/admin/competitions/$($thirteen.id)/publish" $null $manager.accessToken | Out-Null
  foreach ($user in $users) { Invoke-Api "POST" "/competitions/$($thirteen.id)/entries" $null $user.accessToken | Out-Null }
  Invoke-Api "POST" "/admin/competitions/$($thirteen.id)/close-registration" $null $manager.accessToken | Out-Null
  $preview13 = Invoke-Api "GET" "/admin/competitions/$($thirteen.id)/arrangement-preview?seed=$Seed" $null $manager.accessToken
  Assert-True (@($preview13.matches).Count -eq 15) "13-player preview must contain 15 matches"
  Assert-True (@($preview13.matches | Where-Object { $_.bye }).Count -eq 3) "13-player preview must contain 3 BYEs"
  Invoke-Api "POST" "/admin/competitions/$($thirteen.id)/arrange" @{ seed = $Seed } $manager.accessToken | Out-Null
  $schedule13 = @(Invoke-Api "GET" "/competitions/$($thirteen.id)/schedule")
  Assert-True ($schedule13.Count -eq 15) "13-player confirmed schedule must contain 15 matches"
  Assert-True (@($schedule13 | Where-Object { $_.result_type -eq 'BYE' }).Count -eq 3) "13-player confirmed schedule must contain 3 BYEs"
}

if ($UiDemo) {
  foreach ($demoCompetition in $demo.openCompetitions) {
    $competition = Create-Competition $manager $demoCompetition.title $demoCompetition.format $demoCompetition.type $demoCompetition.max
    Invoke-Api "POST" "/admin/competitions/$($competition.id)/publish" $null $manager.accessToken | Out-Null
  }

  $demo.announcements | ForEach-Object {
    Invoke-Api "POST" "/admin/announcements" @{ title = $_.title; content = $_.content; visibility = "PUBLIC" } $manager.accessToken | Out-Null
  }

  $demo.playPosts | ForEach-Object {
    $playPost = $_
    $eventTime = [DateTimeOffset]::UtcNow.AddDays(2).ToString("o")
    Invoke-Api "POST" "/play-posts" @{ title = $playPost.title; content = $demo.playDescription; visibility = "PUBLIC"; maxParticipants = $playPost.max; location = $playPost.location; contact = $demo.contact; eventTime = $eventTime } $manager.accessToken | Out-Null
  }

  $demo.marketPosts | ForEach-Object {
    $marketPost = $_
    Invoke-Api "POST" "/market-posts" @{ title = $marketPost.title; content = $marketPost.content; visibility = "PUBLIC"; price = $marketPost.price; contact = $demo.contact } $manager.accessToken | Out-Null
  }
}

$leaderboard = Invoke-Api "GET" "/ratings/leaderboard"
Assert-True (@($leaderboard).Count -ge 8) "Leaderboard did not include E2E members"

if ($BrowserFixturePath) {
  [IO.File]::WriteAllText($BrowserFixturePath, (@{
    baseUrl = $BaseUrl; manager = $manager.account; member = $users[1].account
    password = $password; knockout = $se.id; roundRobin = $rr.id
  } | ConvertTo-Json -Compress))
}

[pscustomobject]@{
  runId = $runId
  users = $users.Count
  ratedSingleElimination = $se.id
  dailyRoundRobin = $rr.id
  qrStatus = $verification.status
  singleEliminationStatus = $finished.status
  result = "PASS"
} | ConvertTo-Json -Depth 5
