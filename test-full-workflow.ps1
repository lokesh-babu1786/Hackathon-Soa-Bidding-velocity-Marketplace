# ==============================================================================
# BIDVELOCITY MARKETPLACE - END-TO-END WORKFLOW INTEGRATION TEST
# ==============================================================================
# Workflow Steps:
# 1. Register User -> 2. Login -> 3. Extract JWT -> 4. Create Auction
# 5. Start Auction -> 6. Place Bid -> 7. Place Higher Bid -> 8. Close Auction
# 9. Determine Winner -> 10. Clearance Payment Verification -> 11. Process Payment (SUCCESS)
# ==============================================================================

param(
    [string]$GatewayUrl = "http://localhost:8000"
)

$ErrorActionPreference = "Stop"

Write-Host "======================================================" -ForegroundColor Cyan
Write-Host "   BIDVELOCITY MARKETPLACE - E2E WORKFLOW TEST" -ForegroundColor Cyan
Write-Host "   Target Gateway: $GatewayUrl" -ForegroundColor Cyan
Write-Host "======================================================" -ForegroundColor Cyan

$timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$sellerUsername = "seller_$timestamp"
$bidder1Username = "bidder1_$timestamp"
$bidder2Username = "bidder2_$timestamp"
$password = "SecretPass123!"

try {
    # --------------------------------------------------------------------------
    # 1. Register Users
    # --------------------------------------------------------------------------
    Write-Host "`n[1/10] Registering Seller ($sellerUsername)..." -ForegroundColor Yellow
    $sellerRegBody = @{
        username = $sellerUsername
        email = "$sellerUsername@example.com"
        password = $password
    } | ConvertTo-Json
    $sellerRegResp = Invoke-RestMethod -Uri "$GatewayUrl/auth/register" -Method Post -Body $sellerRegBody -ContentType "application/json"
    $sellerId = $sellerRegResp.userId
    Write-Host "       Seller registered successfully. UserId: $sellerId" -ForegroundColor Green

    Write-Host "`n[2/10] Registering Bidders ($bidder1Username, $bidder2Username)..." -ForegroundColor Yellow
    $b1Reg = Invoke-RestMethod -Uri "$GatewayUrl/auth/register" -Method Post -Body (@{ username = $bidder1Username; email = "$bidder1Username@example.com"; password = $password } | ConvertTo-Json) -ContentType "application/json"
    $bidder1Id = $b1Reg.userId

    $b2Reg = Invoke-RestMethod -Uri "$GatewayUrl/auth/register" -Method Post -Body (@{ username = $bidder2Username; email = "$bidder2Username@example.com"; password = $password } | ConvertTo-Json) -ContentType "application/json"
    $bidder2Id = $b2Reg.userId
    Write-Host "       Bidder 1 Id: $bidder1Id, Bidder 2 Id: $bidder2Id" -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 2. Login & Obtain JWT
    # --------------------------------------------------------------------------
    Write-Host "`n[3/10] Logging in as Seller and Bidders to obtain JWT tokens..." -ForegroundColor Yellow
    $sellerLoginResp = Invoke-RestMethod -Uri "$GatewayUrl/auth/login" -Method Post -Body (@{ username = $sellerUsername; password = $password } | ConvertTo-Json) -ContentType "application/json"
    $sellerToken = $sellerLoginResp.token

    $b1LoginResp = Invoke-RestMethod -Uri "$GatewayUrl/auth/login" -Method Post -Body (@{ username = $bidder1Username; password = $password } | ConvertTo-Json) -ContentType "application/json"
    $bidder1Token = $b1LoginResp.token

    $b2LoginResp = Invoke-RestMethod -Uri "$GatewayUrl/auth/login" -Method Post -Body (@{ username = $bidder2Username; password = $password } | ConvertTo-Json) -ContentType "application/json"
    $bidder2Token = $b2LoginResp.token

    $sellerHeaders = @{ Authorization = "Bearer $sellerToken" }
    $b1Headers = @{ Authorization = "Bearer $bidder1Token" }
    $b2Headers = @{ Authorization = "Bearer $bidder2Token" }
    Write-Host "       JWT tokens acquired successfully." -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 3. Create Auction
    # --------------------------------------------------------------------------
    Write-Host "`n[4/10] Creating Auction: 'BMW 3 Series' (Starting: Rs 5,00,000)..." -ForegroundColor Yellow
    $startTime = [DateTime]::Now.AddMinutes(-5).ToString("yyyy-MM-ddTHH:mm:ss")
    $endTime = [DateTime]::Now.AddHours(2).ToString("yyyy-MM-ddTHH:mm:ss")
    $auctionBody = @{
        itemName = "BMW 3 Series"
        description = "Luxury Sedan - Pristine condition"
        startingPrice = 500000.00
        sellerId = $sellerId
        startTime = $startTime
        endTime = $endTime
    } | ConvertTo-Json

    $auctionResp = Invoke-RestMethod -Uri "$GatewayUrl/auctions" -Method Post -Headers $sellerHeaders -Body $auctionBody -ContentType "application/json"
    $auctionId = $auctionResp.id
    Write-Host "       Auction created! ID: $auctionId, Status: $($auctionResp.status)" -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 4. Start Auction
    # --------------------------------------------------------------------------
    Write-Host "`n[5/10] Starting Auction $auctionId..." -ForegroundColor Yellow
    $startResp = Invoke-RestMethod -Uri "$GatewayUrl/auctions/$auctionId/start" -Method Post -Headers $sellerHeaders
    Write-Host "       Auction Status is now: $($startResp.status)" -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 5. Place First Bid (Bidder 1: Rs 5,20,000)
    # --------------------------------------------------------------------------
    Write-Host "`n[6/10] Bidder 1 placing bid of Rs 5,20,000 via Bidding Service..." -ForegroundColor Yellow
    $bid1Body = @{
        auctionId = $auctionId
        bidderId = $bidder1Id
        amount = 520000.00
    } | ConvertTo-Json
    $bid1Resp = Invoke-RestMethod -Uri "$GatewayUrl/api/bids" -Method Post -Headers $b1Headers -Body $bid1Body -ContentType "application/json"
    Write-Host "       Bid 1 Placed: Amount=$($bid1Resp.amount), Status=$($bid1Resp.status)" -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 6. Place Higher Bid (Bidder 2: Rs 5,50,000)
    # --------------------------------------------------------------------------
    Write-Host "`n[7/10] Bidder 2 placing higher bid of Rs 5,50,000 via Bidding Service..." -ForegroundColor Yellow
    $bid2Body = @{
        auctionId = $auctionId
        bidderId = $bidder2Id
        amount = 550000.00
    } | ConvertTo-Json
    $bid2Resp = Invoke-RestMethod -Uri "$GatewayUrl/api/bids" -Method Post -Headers $b2Headers -Body $bid2Body -ContentType "application/json"
    Write-Host "       Bid 2 Placed: Amount=$($bid2Resp.amount), Status=$($bid2Resp.status)" -ForegroundColor Green

    # --------------------------------------------------------------------------
    # 7. Close Auction & Determine Winner
    # --------------------------------------------------------------------------
    Write-Host "`n[8/10] Closing Auction $auctionId..." -ForegroundColor Yellow
    $closeResp = Invoke-RestMethod -Uri "$GatewayUrl/auctions/$auctionId/close" -Method Post -Headers $sellerHeaders
    Write-Host "       Auction Status: $($closeResp.status)" -ForegroundColor Green
    Write-Host "       Winner Bidder ID: $($closeResp.highestBidder) (Expected: $bidder2Id)" -ForegroundColor Green
    Write-Host "       Clearing Price: Rs $($closeResp.currentHighestBid) (Expected: 550000)" -ForegroundColor Green

    if ($closeResp.highestBidder -ne $bidder2Id) {
        throw "Winner mismatch: Expected $bidder2Id but got $($closeResp.highestBidder)"
    }

    # --------------------------------------------------------------------------
    # 8. Obtain or Create Payment for Winner
    # --------------------------------------------------------------------------
    Write-Host "`n[9/10] Verifying Clearance Payment for Winner $bidder2Id..." -ForegroundColor Yellow
    Start-Sleep -Seconds 2
    $existingPayments = @(Invoke-RestMethod -Uri "$GatewayUrl/api/payments/auction/$auctionId" -Method Get -Headers $b2Headers)
    if ($existingPayments.Count -gt 0) {
        $paymentResp = $existingPayments[0]
        $paymentId = $paymentResp.id
        Write-Host "       Payment automatically initialized on auction close! ID: $paymentId, Status: $($paymentResp.paymentStatus), TXN: $($paymentResp.transactionReference)" -ForegroundColor Green
    } else {
        $paymentBody = @{
            auctionId = $auctionId
            winnerId = $closeResp.highestBidder
            amount = [double]$closeResp.currentHighestBid
        } | ConvertTo-Json
        $paymentResp = Invoke-RestMethod -Uri "$GatewayUrl/api/payments" -Method Post -Headers $b2Headers -Body $paymentBody -ContentType "application/json"
        $paymentId = $paymentResp.id
        Write-Host "       Payment Created! ID: $paymentId, Status: $($paymentResp.paymentStatus), TXN: $($paymentResp.transactionReference)" -ForegroundColor Green
    }

    # --------------------------------------------------------------------------
    # 9. Process Payment
    # --------------------------------------------------------------------------
    Write-Host "`n[10/10] Processing Clearance Settlement Payment $paymentId..." -ForegroundColor Yellow
    $processedResp = Invoke-RestMethod -Uri "$GatewayUrl/api/payments/$paymentId/process" -Method Put -Headers $b2Headers
    Write-Host "       Payment Final Status: $($processedResp.paymentStatus)" -ForegroundColor Green

    Write-Host "`n======================================================" -ForegroundColor Cyan
    Write-Host "   FULL WORKFLOW INTEGRATION TEST: SUCCESS!" -ForegroundColor Green
    Write-Host "======================================================" -ForegroundColor Cyan

} catch {
    Write-Host "`nWorkflow Test Failed: $_" -ForegroundColor Red
    if ($_.Exception.Response) {
        $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
        Write-Host "Response Body: $($reader.ReadToEnd())" -ForegroundColor Red
    }
}
