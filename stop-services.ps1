# ==============================================================================
# BIDVELOCITY MARKETPLACE — MICROSERVICES SHUTDOWN SCRIPT
# ==============================================================================

$ports = @(8761, 8000, 8001, 8002, 8003, 8004, 5173)

Write-Host "Stopping all BidVelocity Marketplace processes on ports $($ports -join ', ')..." -ForegroundColor Yellow

foreach ($port in $ports) {
    $processes = Get-NetTCPConnection -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique
    foreach ($pidToKill in $processes) {
        if ($pidToKill -and $pidToKill -ne 0) {
            Write-Host "Killing PID $pidToKill listening on port $port..." -ForegroundColor Gray
            Stop-Process -Id $pidToKill -Force -ErrorAction SilentlyContinue
        }
    }
}

Write-Host "All BidVelocity Marketplace processes stopped." -ForegroundColor Green
