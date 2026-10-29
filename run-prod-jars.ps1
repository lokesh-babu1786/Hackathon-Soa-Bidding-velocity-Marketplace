# ==============================================================================
# BIDVELOCITY MARKETPLACE — HIGH-PERFORMANCE DIRECT RUNNER
# ==============================================================================

$JAVA_17 = "C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_17.0.6.v20230204-1729\jre"
$env:JAVA_HOME = $JAVA_17
$env:Path = "$JAVA_17\bin;$env:Path"

$ROOT = "C:\Users\balij\OneDrive\Desktop\BiddingVelocity Marketplace"
$LOG_DIR = "$ROOT\logs"
if (-not (Test-Path $LOG_DIR)) {
    New-Item -ItemType Directory -Path $LOG_DIR | Out-Null
}

function Start-JarService {
    param(
        [string]$Name,
        [string]$Subdir,
        [string]$JarName,
        [int]$Port
    )

    Write-Host "Starting $Name on port $Port..." -ForegroundColor Cyan
    $jarPath = "$ROOT\$Subdir\target\$JarName"
    $logPath = "$LOG_DIR\$Subdir.log"

    $p = Start-Process -FilePath "$JAVA_17\bin\java.exe" `
                       -ArgumentList "-jar", "`"$jarPath`"" `
                       -RedirectStandardOutput $logPath `
                       -RedirectStandardError "$LOG_DIR\$Subdir-err.log" `
                       -PassThru

    Write-Host "[$Name] Process PID: $($p.Id) | Logs: $logPath" -ForegroundColor Green
    return $p.Id
}

# 1. Eureka Server (8761)
Start-JarService -Name "Eureka Discovery Server" -Subdir "eureka-server" -JarName "eureka-server-0.0.1-SNAPSHOT.jar" -Port 8761
Write-Host "Waiting for Eureka Server (8761)..." -ForegroundColor Yellow
$retries = 20
while ($retries -gt 0) {
    Start-Sleep -Seconds 2
    $conn = Get-NetTCPConnection -LocalPort 8761 -ErrorAction SilentlyContinue
    if ($conn) {
        Write-Host "Eureka Server is UP on port 8761!" -ForegroundColor Green
        break
    }
    $retries--
}

# 2. Start Backend Services
Start-JarService -Name "Auth Service" -Subdir "Auth-Service" -JarName "Auth-Service-0.0.1-SNAPSHOT.jar" -Port 8001
Start-JarService -Name "Auction Service" -Subdir "Auction-Service" -JarName "Auction-Service-0.0.1-SNAPSHOT.jar" -Port 8002
Start-JarService -Name "Bidding Service" -Subdir "Bidding-Service" -JarName "Bidding-Service-0.0.1-SNAPSHOT.jar" -Port 8003
Start-JarService -Name "Payment Service" -Subdir "Payment-Service" -JarName "Payment-Service-0.0.1-SNAPSHOT.jar" -Port 8004

Write-Host "Waiting for backend services to bind ports..." -ForegroundColor Yellow
$backendPorts = @(8001, 8002, 8003, 8004)
foreach ($bp in $backendPorts) {
    $r = 25
    while ($r -gt 0) {
        $c = Get-NetTCPConnection -LocalPort $bp -ErrorAction SilentlyContinue
        if ($c) {
            Write-Host "Port $bp is UP!" -ForegroundColor Green
            break
        }
        Start-Sleep -Seconds 2
        $r--
    }
}

# 3. Start API Gateway (8000)
Start-JarService -Name "API Gateway" -Subdir "Api-Gateway" -JarName "Api-Gateway-0.0.1-SNAPSHOT.jar" -Port 8000
$r = 25
while ($r -gt 0) {
    $c = Get-NetTCPConnection -LocalPort 8000 -ErrorAction SilentlyContinue
    if ($c) {
        Write-Host "API Gateway is UP on port 8000!" -ForegroundColor Green
        break
    }
    Start-Sleep -Seconds 2
    $r--
}

# 4. Start Frontend (5173)
Write-Host "Starting Frontend (Vite) on port 5173..." -ForegroundColor Cyan
Push-Location "$ROOT\frontend"
$frontProc = Start-Process -FilePath "cmd.exe" `
                           -ArgumentList "/c npm run preview -- --port 5173" `
                           -RedirectStandardOutput "$LOG_DIR\frontend.log" `
                           -RedirectStandardError "$LOG_DIR\frontend-err.log" `
                           -PassThru
Pop-Location
Start-Sleep -Seconds 3

Write-Host "`nAll BidVelocity Marketplace services are up!" -ForegroundColor Green
