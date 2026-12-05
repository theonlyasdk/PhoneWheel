param(
    [int]$Port = 5555
)

$ruleName = "Phone Wheel UDP $Port"
$cmd = "netsh advfirewall firewall add rule name=`"$ruleName`" dir=in action=allow protocol=UDP localport=$Port profile=private,public"

Write-Host "This helper adds an inbound Windows Firewall rule for Private and Public (hotspot) profiles."
Write-Host "Exact command to run (requires Administrator privileges):"
Write-Host ""
Write-Host "  $cmd" -ForegroundColor Cyan
Write-Host ""

$answer = Read-Host "Run this command now? (y/N)"
if ($answer -notmatch "^[yY]") {
    Write-Host "Cancelled. No firewall changes were made."
    exit 0
}

Invoke-Expression $cmd
if ($LASTEXITCODE -eq 0) {
    Write-Host "Firewall rule '$ruleName' added for Private and Public profiles." -ForegroundColor Green
} else {
    Write-Host "Failed (exit code $LASTEXITCODE). Re-run PowerShell as Administrator." -ForegroundColor Red
    exit $LASTEXITCODE
}
