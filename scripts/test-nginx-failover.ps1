[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
Push-Location $projectRoot

$projectName = 'fitora-nginx-failover'
$env:POSTGRES_PORT = '15433'
$env:FITORA_BACKEND_A_PORT = '18180'
$env:FITORA_BACKEND_B_PORT = '18181'
$env:FITORA_NGINX_PORT = '18182'
$env:FITORA_DB_PASSWORD = 'failover-db-pass-123'
$env:FITORA_JWT_SECRET = [Convert]::ToBase64String((1..32 | ForEach-Object { [byte]$_ }))
$env:FITORA_LLM_PROVIDER = 'mock'
$env:FITORA_TOOLS_CATALOG_ENABLED = 'false'
$env:FITORA_RATE_LIMIT_CHAT_PER_MINUTE = '60'
$env:FITORA_RATE_LIMIT_AUTH_PER_MINUTE = '60'

$nginxBase = "http://127.0.0.1:$($env:FITORA_NGINX_PORT)"
$backendABase = "http://127.0.0.1:$($env:FITORA_BACKEND_A_PORT)"
$composeArgs = @('-p', $projectName, '-f', 'compose.yaml', '-f', 'compose.multi-instance.yaml')

function Get-HttpStatus([string]$Url, [hashtable]$Headers = @{}) {
    try {
        $resp = Invoke-WebRequest -UseBasicParsing -Uri $Url -Headers $Headers -Method GET -TimeoutSec 15
        return @{ Code = [int]$resp.StatusCode; Content = $resp.Content }
    } catch {
        if ($_.Exception.Response) {
            return @{ Code = [int]$_.Exception.Response.StatusCode; Content = '' }
        }
        throw
    }
}

function Get-RunCounts {
    $sql = "SELECT instance_id || '=' || count(*) FROM agent.runs WHERE status = 'COMPLETED' GROUP BY instance_id ORDER BY instance_id;"
    $raw = $sql | docker compose @composeArgs exec -T postgres sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -t -A'
    if ($LASTEXITCODE -ne 0) { throw "Failed to query agent.runs ($LASTEXITCODE)" }
    $counts = @{ 'backend-a' = 0; 'backend-b' = 0 }
    foreach ($line in ($raw -split "`r?`n")) {
        $trimmed = $line.Trim()
        if ($trimmed -match '^(backend-[ab])=(\d+)$') {
            $counts[$Matches[1]] = [int]$Matches[2]
        }
    }
    return $counts
}

function Wait-ForHealthy([string]$Url, [int]$MaxAttempts = 40) {
    for ($i = 1; $i -le $MaxAttempts; $i++) {
        try {
            $res = Invoke-WebRequest -UseBasicParsing -Uri $Url -Method GET -TimeoutSec 5
            if ([int]$res.StatusCode -eq 200) { return }
        } catch {
            # Keep polling until healthy or timeout.
        }
        Start-Sleep -Seconds 2
    }
    throw "Timed out waiting for $Url to become healthy."
}

try {
    docker info --format '{{.ServerVersion}}' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop with the Linux containers engine, then retry.' }

    Write-Output '=== Phase 1: Startup and security checks ==='
    docker compose @composeArgs up -d --build --wait --wait-timeout 240
    if ($LASTEXITCODE -ne 0) { throw "docker compose up failed ($LASTEXITCODE)" }

    $nginxHealth = Get-HttpStatus "$nginxBase/nginx-health"
    $readiness = Get-HttpStatus "$nginxBase/actuator/health/readiness"
    $promBlocked = Get-HttpStatus "$nginxBase/actuator/prometheus"
    Write-Output "nginx_health=$($nginxHealth.Code) readiness=$($readiness.Code) prometheus=$($promBlocked.Code)"
    if ($nginxHealth.Code -ne 200 -or $readiness.Code -ne 200 -or $promBlocked.Code -ne 403) {
        throw "Unexpected Phase 1 status codes: nginx=$($nginxHealth.Code) readiness=$($readiness.Code) prometheus=$($promBlocked.Code)"
    }

    Write-Output '=== Phase 2: Normal distribution and SSE streaming ==='
    $regBody = '{"email":"nginx-failover@example.invalid","password":"failover-password-123"}'
    $reg = Invoke-RestMethod -Uri "$nginxBase/api/auth/register" -Method POST -ContentType 'application/json' -Body $regBody -TimeoutSec 15
    $authHeaders = @{ Authorization = "Bearer $($reg.accessToken)" }

    $firstChat = Invoke-RestMethod -Uri "$nginxBase/api/chat" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body '{"message":"before-failover-1"}' -TimeoutSec 30
    $sessionId = $firstChat.sessionId
    if (-not $sessionId) { throw 'Initial chat response missing sessionId' }

    for ($i = 2; $i -le 5; $i++) {
        $turnBody = "{`"sessionId`":`"$sessionId`",`"message`":`"before-failover-$i`"}"
        $null = Invoke-RestMethod -Uri "$nginxBase/api/chat" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body $turnBody -TimeoutSec 30
    }

    $streamResp = Invoke-WebRequest -UseBasicParsing -Uri "$nginxBase/api/chat/stream" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body '{"message":"outfit stream before failover"}' -TimeoutSec 30
    $streamType = [string]$streamResp.Headers['Content-Type']
    $streamBody = $streamResp.Content
    if ([int]$streamResp.StatusCode -ne 200 -or -not $streamType.StartsWith('text/event-stream') `
        -or -not $streamBody.Contains('run_started') -or -not $streamBody.Contains('content') -or -not $streamBody.Contains('completed')) {
        throw "Unexpected SSE response before failover: status=$($streamResp.StatusCode) type=$streamType"
    }

    $beforeCounts = Get-RunCounts
    Write-Output "before_failover: backend-a=$($beforeCounts['backend-a']) backend-b=$($beforeCounts['backend-b'])"
    if ($beforeCounts['backend-a'] -lt 1 -or $beforeCounts['backend-b'] -lt 1) {
        throw "Expected traffic on both backends before failover, got A=$($beforeCounts['backend-a']) B=$($beforeCounts['backend-b'])"
    }

    Write-Output '=== Phase 3: Failover when backend-a is stopped ==='
    docker compose @composeArgs stop backend-a
    if ($LASTEXITCODE -ne 0) { throw "Failed to stop backend-a ($LASTEXITCODE)" }

    $failoverChat = Invoke-RestMethod -Uri "$nginxBase/api/chat" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body "{`"sessionId`":`"$sessionId`",`"message`":`"during-failover-chat`"}" -TimeoutSec 30
    if ($failoverChat.sessionId -ne $sessionId) { throw 'Failover chat did not preserve sessionId' }

    $failoverStream = Invoke-WebRequest -UseBasicParsing -Uri "$nginxBase/api/chat/stream" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body '{"message":"outfit stream during failover"}' -TimeoutSec 30
    if ([int]$failoverStream.StatusCode -ne 200 -or -not $failoverStream.Content.Contains('completed')) {
        throw "Failover SSE stream failed: status=$($failoverStream.StatusCode)"
    }

    $history = Invoke-RestMethod -Uri "$nginxBase/api/conversations/$sessionId/messages" -Method GET -Headers $authHeaders -TimeoutSec 15
    $contents = @($history.items | ForEach-Object { $_.content })
    if (-not ($contents -contains 'before-failover-1') -or -not ($contents -contains 'during-failover-chat')) {
        throw 'Conversation history after failover is missing expected messages'
    }

    $duringCounts = Get-RunCounts
    $duringDeltaA = $duringCounts['backend-a'] - $beforeCounts['backend-a']
    $duringDeltaB = $duringCounts['backend-b'] - $beforeCounts['backend-b']
    Write-Output "during_failover_delta: backend-a=$duringDeltaA backend-b=$duringDeltaB"
    if ($duringDeltaA -ne 0 -or $duringDeltaB -lt 2) {
        throw "Expected all failover runs on backend-b, got delta A=$duringDeltaA B=$duringDeltaB"
    }

    Write-Output '=== Phase 4: Recovery when backend-a restarts ==='
    docker compose @composeArgs start backend-a
    if ($LASTEXITCODE -ne 0) { throw "Failed to start backend-a ($LASTEXITCODE)" }

    Wait-ForHealthy "$backendABase/actuator/health/readiness"
    Write-Output 'backend-a is healthy; waiting 11s past Nginx fail_timeout=10s...'
    Start-Sleep -Seconds 11

    $recovered = $false
    $afterCounts = $null
    for ($attempt = 1; $attempt -le 8; $attempt++) {
        $null = Invoke-RestMethod -Uri "$nginxBase/api/chat" -Method POST -Headers $authHeaders -ContentType 'application/json' -Body "{`"message`":`"after-recovery-$attempt`"}" -TimeoutSec 30
        $afterCounts = Get-RunCounts
        if (($afterCounts['backend-a'] - $duringCounts['backend-a']) -ge 1) {
            $recovered = $true
            break
        }
    }

    $recoveryDeltaA = $afterCounts['backend-a'] - $duringCounts['backend-a']
    $recoveryDeltaB = $afterCounts['backend-b'] - $duringCounts['backend-b']
    Write-Output "after_recovery_delta: backend-a=$recoveryDeltaA backend-b=$recoveryDeltaB"
    if (-not $recovered) {
        throw 'backend-a did not rejoin Nginx upstream rotation after recovery'
    }

    Write-Output '=== NGINX FAILOVER TEST PASSED ==='
} finally {
    Write-Output "=== Phase 5: Tearing down $projectName ==="
    docker compose @composeArgs down -v --remove-orphans
    Pop-Location
}
