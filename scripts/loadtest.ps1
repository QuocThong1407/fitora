# scripts/loadtest.ps1
param(
  [int]$Requests = 200,
  [int]$Distinct = 10,
  [string]$A = "http://127.0.0.1:8080",
  [string]$B = "http://127.0.0.1:8081"
)
$ErrorActionPreference = "Stop"

function Post($base, $path, $obj, $token) {
  $bytes = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Compress))
  $h = @{}
  if ($token) { $h["Authorization"] = "Bearer $token" }
  Invoke-RestMethod -Uri "$base$path" -Method Post -Body $bytes `
    -ContentType "application/json; charset=utf-8" -Headers $h -TimeoutSec 70
}

function Pct($values, $p) {
  if ($values.Count -eq 0) { return "n/a" }
  $s = $values | Sort-Object
  $i = [math]::Max(0, [math]::Ceiling($p * $s.Count) - 1)
  return [math]::Round($s[$i])
}

foreach ($base in $A, $B) {
  $r = Invoke-RestMethod -Uri "$base/actuator/health/readiness" -TimeoutSec 10
  if ($r.status -ne "UP") { throw "$base chua san sang: $($r.status)" }
}

$email = "load-" + [guid]::NewGuid().ToString("N") + "@test.invalid"
$tokens = Post $A "/api/auth/register" @{ email = $email; password = "LoadTest-12345" } $null
$token = $tokens.accessToken

$lat = @{ A = @(); B = @() }
$status = @{}
for ($i = 0; $i -lt $Requests; $i++) {
  $name = if ($i % 2 -eq 0) { "A" } else { "B" }
  $base = if ($name -eq "A") { $A } else { $B }
  $text = "goi y phoi do di lam so " + ($i % $Distinct)
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $code = 200
  try { $null = Post $base "/api/chat" @{ message = $text } $token }
  catch { $code = [int]$_.Exception.Response.StatusCode }
  $sw.Stop()
  $status["$name-$code"] = 1 + [int]$status["$name-$code"]
  if ($code -eq 200) { $lat[$name] += $sw.Elapsed.TotalMilliseconds }
}

"requests=$Requests distinct=$Distinct"
"ma HTTP:"
$status.GetEnumerator() | Sort-Object Name | ForEach-Object { "  $($_.Name): $($_.Value)" }
foreach ($n in "A", "B") {
  "backend-$($n.ToLower()) (chi tinh 200): n=$($lat[$n].Count) p50=$(Pct $lat[$n] 0.5)ms p95=$(Pct $lat[$n] 0.95)ms"
}