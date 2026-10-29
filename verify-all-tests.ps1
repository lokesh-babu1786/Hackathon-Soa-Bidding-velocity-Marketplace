# Verify all microservices Maven tests under Java 17
$JAVA_17 = "C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_17.0.6.v20230204-1729\jre"
$env:JAVA_HOME = $JAVA_17
$env:Path = "$JAVA_17\bin;$env:Path"

$services = @("eureka-server", "Api-Gateway", "Auth-Service", "Auction-Service", "Bidding-Service", "Payment-Service")
$results = @{}

foreach ($s in $services) {
    Write-Host "`n>>> Running tests for $s..." -ForegroundColor Cyan
    $path = "C:\Users\balij\OneDrive\Desktop\BiddingVelocity Marketplace\$s"
    Push-Location $path
    $output = & .\mvnw.cmd test 2>&1
    Pop-Location

    $testsLine = $output | Where-Object { $_ -match "Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+" } | Select-Object -Last 1
    $success = ($output | Where-Object { $_ -match "BUILD SUCCESS" }) -ne $null

    $results[$s] = @{
        Success = $success
        Summary = $testsLine
    }
    Write-Host "[$s] Result: $(if ($success) {'SUCCESS'} else {'FAILED'}) - $testsLine" -ForegroundColor $(if ($success) {'Green'} else {'Red'})
}

Write-Host "`n=================== TEST MATRIX SUMMARY ===================" -ForegroundColor Yellow
$results.GetEnumerator() | ForEach-Object {
    Write-Host "$($_.Key): Success=$($_.Value.Success) | $($_.Value.Summary)"
}
