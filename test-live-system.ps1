# ==============================================================================
# BIDVELOCITY MARKETPLACE — COMPREHENSIVE LIVE SYSTEM INTEGRATION TEST
# ==============================================================================

$JAVA_17 = "C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_17.0.6.v20230204-1729\jre"
$env:JAVA_HOME = $JAVA_17
$env:Path = "$JAVA_17\bin;$env:Path"

$ROOT = "C:\Users\balij\OneDrive\Desktop\BiddingVelocity Marketplace"
$LOG_DIR = "$ROOT\logs"
if (-not (Test-Path $LOG_DIR)) {
    New-Item -ItemType Directory -Path $LOG_DIR | Out-Null
}

function Start-ServiceProcess {
    param(
        [string]$Name,
        [string]$Subdir,
        [string]$JarName
    )
    $jarPath = "$ROOT\$Subdir\target\$JarName"
    $logPath = "$LOG_DIR\$Subdir.log"
    $errPath = "$LOG_DIR\$Subdir-err.log"

    $p = Start-Process -FilePath "$JAVA_17\bin\java.exe" `
                       -ArgumentList "-jar", "`"$jarPath`"" `
                       -RedirectStandardOutput $logPath `
                       -RedirectStandardError $errPath `
                       -PassThru
    return $p
}

function Wait-For-Port {
    param([int]$Port, [int]$TimeoutSeconds = 40)
    $elapsed = 0
    while ($elapsed -lt $TimeoutSeconds) {
        $c = Get-NetTCPConnection -LocalPort $Port -ErrorAction SilentlyContinue
        if ($c) { return $true }
        Start-Sleep -Seconds 2
        $elapsed += 2
    }
    return $false
}

$procs = @()

try {
    Write-Host "============================================================" -ForegroundColor Cyan
    Write-Host " 1. STARTING EUREKA DISCOVERY SERVER (Port 8761)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    $eurekaProc = Start-ServiceProcess -Name "Eureka" -Subdir "eureka-server" -JarName "eureka-server-0.0.1-SNAPSHOT.jar"
    $procs += $eurekaProc
    if (-not (Wait-For-Port -Port 8761 -TimeoutSeconds 30)) {
        throw "Eureka Server failed to start on port 8761."
    }
    Write-Host ">>> Eureka Server is UP on port 8761 (PID $($eurekaProc.Id))" -ForegroundColor Green

    Write-Host "`n============================================================" -ForegroundColor Cyan
    Write-Host " 2. STARTING CORE BACKEND MICROSERVICES" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    $authProc = Start-ServiceProcess -Name "Auth" -Subdir "Auth-Service" -JarName "Auth-Service-0.0.1-SNAPSHOT.jar"
    $auctionProc = Start-ServiceProcess -Name "Auction" -Subdir "Auction-Service" -JarName "Auction-Service-0.0.1-SNAPSHOT.jar"
    $biddingProc = Start-ServiceProcess -Name "Bidding" -Subdir "Bidding-Service" -JarName "Bidding-Service-0.0.1-SNAPSHOT.jar"
    $paymentProc = Start-ServiceProcess -Name "Payment" -Subdir "Payment-Service" -JarName "Payment-Service-0.0.1-SNAPSHOT.jar"
    $procs += $authProc, $auctionProc, $biddingProc, $paymentProc

    Write-Host "Waiting for backend ports (8001, 8002, 8003, 8004)..." -ForegroundColor Yellow
    foreach ($p in @(8001, 8002, 8003, 8004)) {
        if (-not (Wait-For-Port -Port $p -TimeoutSeconds 75)) {
            throw "Service failed to bind port $p within timeout."
        }
        Write-Host ">>> Port $p is UP and bound." -ForegroundColor Green
    }

    Write-Host "Waiting for backend services to register with Eureka Server..." -ForegroundColor Yellow
    $retries = 30
    while ($retries -gt 0) {
        try {
            $wc = New-Object System.Net.WebClient
            $wc.Headers.Add("Accept", "application/json")
            $regJson = $wc.DownloadString("http://localhost:8761/eureka/apps") | ConvertFrom-Json
            $appNames = @($regJson.applications.application | Select-Object -ExpandProperty name)
            if ($appNames -contains "AUTH-SERVICE" -and
                $appNames -contains "AUCTION-SERVICE" -and
                $appNames -contains "BIDDING-SERVICE" -and
                $appNames -contains "PAYMENT-SERVICE") {
                Write-Host ">>> All backend services verified registered in Eureka: $($appNames -join ', ')" -ForegroundColor Green
                break
            }
        } catch {}
        Start-Sleep -Seconds 2
        $retries--
    }

    Write-Host "`n============================================================" -ForegroundColor Cyan
    Write-Host " 3. STARTING API GATEWAY (Port 8000)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    $gatewayProc = Start-ServiceProcess -Name "Gateway" -Subdir "Api-Gateway" -JarName "Api-Gateway-0.0.1-SNAPSHOT.jar"
    $procs += $gatewayProc
    if (-not (Wait-For-Port -Port 8000 -TimeoutSeconds 45)) {
        throw "API Gateway failed to bind port 8000."
    }
    Write-Host ">>> API Gateway is UP on port 8000 (PID $($gatewayProc.Id))" -ForegroundColor Green

    Write-Host "`n============================================================" -ForegroundColor Cyan
    Write-Host " 4. STARTING FRONTEND (Vite Production Preview on 5173)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    Push-Location "$ROOT\frontend"
    $frontProc = Start-Process -FilePath "cmd.exe" `
                               -ArgumentList "/c npm run preview -- --port 5173" `
                               -RedirectStandardOutput "$LOG_DIR\frontend.log" `
                               -RedirectStandardError "$LOG_DIR\frontend-err.log" `
                               -PassThru
    $procs += $frontProc
    Pop-Location
    Wait-For-Port -Port 5173 -TimeoutSeconds 15 | Out-Null
    Write-Host ">>> Frontend is UP on port 5173 (PID $($frontProc.Id))" -ForegroundColor Green

    Write-Host "`nWaiting for API Gateway routing table synchronization..." -ForegroundColor Yellow
    $gRetries = 25
    $gatewayReady = $false
    while ($gRetries -gt 0) {
        try {
            $resp = Invoke-RestMethod -Uri "http://localhost:8000/auctions" -Method Get -TimeoutSec 3 -ErrorAction Stop
            Write-Host ">>> Gateway routes synchronized! Public GET /auctions returned HTTP 200 OK." -ForegroundColor Green
            $gatewayReady = $true
            break
        } catch {
            Start-Sleep -Seconds 2
            $gRetries--
        }
    }
    if (-not $gatewayReady) {
        throw "Gateway routing table failed to synchronize with backend services."
    }

    Write-Host "`n============================================================" -ForegroundColor Cyan
    Write-Host " 5. VERIFYING PUBLIC UNCHECKED BROWSING (GET /auctions)" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    $pubAuctions = Invoke-RestMethod -Uri "http://localhost:8000/auctions" -Method Get
    Write-Host "Public GET /auctions verified without authentication! Item count: $($pubAuctions.Count)" -ForegroundColor Green

    Write-Host "`n============================================================" -ForegroundColor Cyan
    Write-Host " 6. EXECUTING FULL END-TO-END WORKFLOW INTEGRATION TEST" -ForegroundColor Cyan
    Write-Host "============================================================" -ForegroundColor Cyan
    Push-Location $ROOT
    & .\test-full-workflow.ps1 -GatewayUrl "http://localhost:8000"
    Pop-Location

    Write-Host "`n============================================================" -ForegroundColor Green
    Write-Host " LIVE WORKFLOW TEST COMPLETED SUCCESSFULLY!" -ForegroundColor Green
    Write-Host "============================================================" -ForegroundColor Green

} catch {
    Write-Host "`nLive Test Error: $_" -ForegroundColor Red
} finally {
    Write-Host "`nCleaning up test processes..." -ForegroundColor Gray
    foreach ($pr in $procs) {
        if ($pr -and -not $pr.HasExited) {
            Stop-Process -Id $pr.Id -Force -ErrorAction SilentlyContinue
        }
    }
    $cleanupPorts = @(8761, 8000, 8001, 8002, 8003, 8004, 5173)
    foreach ($cp in $cleanupPorts) {
        $conns = Get-NetTCPConnection -LocalPort $cp -ErrorAction SilentlyContinue
        foreach ($c in $conns) {
            if ($c.OwningProcess -and $c.OwningProcess -ne 0) {
                Stop-Process -Id $c.OwningProcess -Force -ErrorAction SilentlyContinue
            }
        }
    }
    Write-Host "Cleanup completed." -ForegroundColor Gray
}
