[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://host.docker.internal:8082',
    [ValidateSet('smoke', 'baseline', 'ramp', 'overload')]
    [string]$Scenario = 'smoke',
    [ValidateSet('sync', 'stream', 'mixed')]
    [string]$Mode = 'mixed',
    [int]$DistinctUsers = 25,
    [int]$RateRps = 5,
    [string]$Duration = '60s',
    [int]$OverloadVus = 30,
    [string]$Network = '',
    [string]$SummaryExport = ''
)

$ErrorActionPreference = 'Stop'
$scriptDir = $PSScriptRoot

$dockerArgs = @('run', '--rm', '-v', "${scriptDir}:/scripts:ro")
if ($Network) {
    $dockerArgs += @('--network', $Network)
}
$dockerArgs += @(
    '-e', "BASE_URL=$BaseUrl",
    '-e', "SCENARIO=$Scenario",
    '-e', "MODE=$Mode",
    '-e', "DISTINCT_USERS=$DistinctUsers",
    '-e', "RATE_RPS=$RateRps",
    '-e', "DURATION=$Duration",
    '-e', "OVERLOAD_VUS=$OverloadVus"
)

if ($SummaryExport) {
    $exportDir = Split-Path -Parent $SummaryExport
    $exportName = Split-Path -Leaf $SummaryExport
    if ($exportDir -and -not (Test-Path -LiteralPath $exportDir)) {
        New-Item -ItemType Directory -Path $exportDir -Force | Out-Null
    }
    $targetDir = if ($exportDir) { $exportDir } else { '.' }
    $resolvedDir = (Resolve-Path -LiteralPath $targetDir).Path
    $dockerArgs += @('-v', "${resolvedDir}:/out")
    $dockerArgs += @('grafana/k6:0.57.0', 'run', "--summary-export=/out/$exportName", '/scripts/chat-workload.js')
} else {
    $dockerArgs += @('grafana/k6:0.57.0', 'run', '/scripts/chat-workload.js')
}

& docker @dockerArgs
if ($LASTEXITCODE -ne 0) {
    throw "k6 run failed with exit code $LASTEXITCODE"
}
