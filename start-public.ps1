param([int]$Port = 8000)
# Starts the local Java server and exposes it through Tailscale Funnel (free, permanent https URL).
# Same URL works for the APK, any browser and iPhone: https://desktop-pi67gp5.tailc1ea73.ts.net
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$ts = 'C:\Program Files\Tailscale\tailscale.exe'
if (-not (Test-Path -LiteralPath $ts)) { throw 'Tailscale not installed. Run: winget install Tailscale.Tailscale' }

$listening = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if (-not $listening) {
    Start-Process powershell -ArgumentList '-NoExit', '-ExecutionPolicy', 'Bypass', '-File', (Join-Path $PSScriptRoot 'run-server.ps1'), '-Port', $Port
}
Write-Host 'Waiting for server...'
$ok = $false
for ($i = 0; $i -lt 60 -and -not $ok; $i++) {
    try { $ok = (Invoke-WebRequest "http://localhost:$Port/api/health" -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200 } catch { Start-Sleep 1 }
}
if (-not $ok) { throw "Server did not answer on port $Port." }

& $ts funnel --bg $Port
& $ts funnel status
Write-Host 'Public URL: https://desktop-pi67gp5.tailc1ea73.ts.net' -ForegroundColor Green
