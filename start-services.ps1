# ==============================================================================
# BIDVELOCITY MARKETPLACE — MICROSERVICES STARTUP SCRIPT
# ==============================================================================

$JAVA_17 = "C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_17.0.6.v20230204-1729\jre"
$PROJECT_ROOT = "C:\Users\balij\OneDrive\Desktop\BiddingVelocity Marketplace"

Write-Host "======================================================" -ForegroundColor Cyan
Write-Host "   Starting BidVelocity Marketplace Services (Java 17)" -ForegroundColor Cyan
Write-Host "======================================================" -ForegroundColor Cyan

function Start-Microservice {
    param(
        [string]$ServiceName,
        [string]$Path,
        [int]$Port
    )

    Write-Host "Starting $ServiceName on port $Port..." -ForegroundColor Yellow
    $script = @"
`$env:JAVA_HOME = '$JAVA_17'
`$env:Path = "`$env:JAVA_HOME\bin;`$env:Path"
cd '$PROJECT_ROOT\$Path'
Write-Host "=== $ServiceName (Port $Port) ===" -ForegroundColor Green
.\mvnw.cmd spring-boot:run
"@
    Start-Process powershell -ArgumentList "-NoExit", "-Command", $script
}

# 1. Eureka Server (8761)
Start-Microservice -ServiceName "Eureka Discovery Server" -Path "eureka-server" -Port 8761
Write-Host "Waiting 12 seconds for Eureka Server to initialize..." -ForegroundColor Gray
Start-Sleep -Seconds 12

# 2. Auth Service (8001)
Start-Microservice -ServiceName "Auth Service" -Path "Auth-Service" -Port 8001

# 3. Auction Service (8002)
Start-Microservice -ServiceName "Auction Service" -Path "Auction-Service" -Port 8002

# 4. Bidding Service (8003)
Start-Microservice -ServiceName "Bidding Service" -Path "Bidding-Service" -Port 8003

# 5. Payment Service (8004)
Start-Microservice -ServiceName "Payment Service" -Path "Payment-Service" -Port 8004

Write-Host "Waiting 10 seconds for backend microservices to register with Eureka..." -ForegroundColor Gray
Start-Sleep -Seconds 10

# 6. API Gateway (8000)
Start-Microservice -ServiceName "API Gateway" -Path "Api-Gateway" -Port 8000

# 7. Frontend (5173)
Write-Host "Starting Frontend (Vite) on port 5173..." -ForegroundColor Yellow
$frontendScript = @"
cd '$PROJECT_ROOT\frontend'
Write-Host "=== BidVelocity React Frontend (Port 5173) ===" -ForegroundColor Green
npm run dev
"@
Start-Process powershell -ArgumentList "-NoExit", "-Command", $frontendScript

Write-Host "`nAll services have been launched in separate terminal windows." -ForegroundColor Green
Write-Host "Eureka Dashboard: http://localhost:8761" -ForegroundColor Cyan
Write-Host "API Gateway:      http://localhost:8000" -ForegroundColor Cyan
Write-Host "React Frontend:   http://localhost:5173" -ForegroundColor Cyan
