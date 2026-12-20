# scripts/failover-check.ps1
param(
  [string]$A = "http://127.0.0.1:8080",
  [string]$B = "http://127.0.0.1:8081",
  [int]$Requests = 10
)
$ErrorActionPreference = "Stop"

function Post($base, $path, $obj, $token) {
  $bytes = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Compress))
  $h = @{}
  if ($token) { $h["Authorization"] = "Bearer $token" }
  Invoke-RestMethod -Uri "$base$path" -Method Post -Body $bytes `
    -ContentType "application/json; charset=utf-8" -Headers $h -TimeoutSec 70
}

$email = "fo-" + [guid]::NewGuid().ToString("N") + "@test.invalid"
$token = (Post $A "/api/auth/register" @{ email = $email; password = "LoadTest-12345" } $null).accessToken

foreach ($t in @(@{ n = "A"; u = $A }, @{ n = "B"; u = $B })) {
  $ok = 0; $fail = 0
  for ($i = 0; $i -lt $Requests; $i++) {
    try { $null = Post $t.u "/api/chat" @{ message = "goi y phoi do di lam so $i" } $token; $ok++ }
    catch { $fail++ }
  }
  "backend $($t.n): 200=$ok loi=$fail"
}