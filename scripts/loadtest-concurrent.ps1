# scripts/loadtest-concurrent.ps1
param(
  [int]$Workers = 20,
  [int]$PerWorker = 10,
  [int]$Distinct = 10,
  [string]$A = "http://127.0.0.1:8080",
  [string]$B = "http://127.0.0.1:8081"
)
$ErrorActionPreference = "Stop"

foreach ($base in $A, $B) {
  $r = Invoke-RestMethod -Uri "$base/actuator/health/readiness" -TimeoutSec 10
  if ($r.status -ne "UP") { throw "$base chua san sang: $($r.status)" }
}

$work = {
  param($baseA, $baseB, $id, $per, $distinct)
  function Post($base, $path, $obj, $token) {
    $bytes = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Compress))
    $h = @{}
    if ($token) { $h["Authorization"] = "Bearer $token" }
    Invoke-RestMethod -Uri "$base$path" -Method Post -Body $bytes `
      -ContentType "application/json; charset=utf-8" -Headers $h -TimeoutSec 70
  }
  function BodyCode($ex) {
    try {
      $s = $ex.Response.GetResponseStream()
      $s.Position = 0
      $t = (New-Object IO.StreamReader($s)).ReadToEnd()
      $c = ($t | ConvertFrom-Json).code
      if ($c) { return $c } else { return "nocode" }
    } catch { return "unreadable" }
  }
  $email = "conc-" + [guid]::NewGuid().ToString("N") + "@test.invalid"
  $baseReg = if ($id % 2 -eq 0) { $baseA } else { $baseB }
  $token = (Post $baseReg "/api/auth/register" @{ email = $email; password = "LoadTest-12345" } $null).accessToken
  for ($i = 0; $i -lt $per; $i++) {
    $useA = (($id + $i) % 2 -eq 0)
    $base = if ($useA) { $baseA } else { $baseB }
    $name = if ($useA) { "A" } else { "B" }
        $text = "goi y phoi do di lam so " + (($id * $per + $i) % $distinct)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $code = 200
    $reason = "-"
    try { $null = Post $base "/api/chat" @{ message = $text } $token }
        catch {
      $code = 0
      if ($_.Exception.Response) { $code = [int]$_.Exception.Response.StatusCode }
      $reason = BodyCode $_.Exception
    }
    $sw.Stop()
    "$name,$code,$([math]::Round($sw.Elapsed.TotalMilliseconds)),$reason"
  }
}

function Pct($values, $p) {
  if ($values.Count -eq 0) { return "n/a" }
  $s = $values | Sort-Object
  $i = [math]::Max(0, [math]::Ceiling($p * $s.Count) - 1)
  return $s[$i]
}

$wall = [Diagnostics.Stopwatch]::StartNew()
$jobs = 0..($Workers - 1) | ForEach-Object {
  Start-Job -ScriptBlock $work -ArgumentList $A, $B, $_, $PerWorker, $Distinct
}
$null = $jobs | Wait-Job
$wall.Stop()
$lines = $jobs | Receive-Job -ErrorAction SilentlyContinue | Where-Object { $_ -match "^[AB],\d+,\d+,\S+$" }
$failedJobs = ($jobs | Where-Object { $_.State -ne "Completed" }).Count
$jobs | Remove-Job -Force

$rows = $lines | ForEach-Object { $p = $_.Split(","); [pscustomobject]@{ B = $p[0]; Code = [int]$p[1]; Ms = [int]$p[2]; Reason = $p[3] } }
"workers=$Workers perWorker=$PerWorker distinct=$Distinct"
"request ghi nhan=$($rows.Count) job loi=$failedJobs thoi gian=$([math]::Round($wall.Elapsed.TotalSeconds,1))s rps=$([math]::Round($rows.Count / $wall.Elapsed.TotalSeconds,1))"
"ma HTTP:"
$rows | Group-Object Code | Sort-Object Name | ForEach-Object { "  $($_.Name): $($_.Count)" }
"ly do loi:"
$rows | Where-Object { $_.Code -ne 200 } | Group-Object Reason | ForEach-Object { "  $($_.Name): $($_.Count)" }
$ok = $rows | Where-Object { $_.Code -eq 200 } | ForEach-Object { $_.Ms }
"chi tinh 200: n=$($ok.Count) p50=$(Pct $ok 0.5)ms p95=$(Pct $ok 0.95)ms p99=$(Pct $ok 0.99)ms"