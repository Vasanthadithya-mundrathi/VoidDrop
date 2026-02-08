# VoidDrop TURN Server Startup Script
# Run this script to start your local TURN server

Write-Host ""
Write-Host "========================================" -ForegroundColor Cyan
Write-Host "   VoidDrop TURN Server" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan
Write-Host ""

# Get local IP address
$localIP = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object {
    $_.InterfaceAlias -notmatch "Loopback" -and 
    $_.IPAddress -notmatch "^169\." -and
    $_.IPAddress -ne "127.0.0.1"
} | Select-Object -First 1).IPAddress

if (-not $localIP) {
    Write-Host "[ERROR] Could not detect local IP address!" -ForegroundColor Red
    Write-Host "Please check your network connection." -ForegroundColor Red
    exit 1
}

Write-Host "[INFO] Your Local IP: $localIP" -ForegroundColor Green
Write-Host ""

# Check if Docker is running
$dockerRunning = docker info 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] Docker is not running!" -ForegroundColor Red
    Write-Host "Please start Docker Desktop and try again." -ForegroundColor Yellow
    exit 1
}

Write-Host "[INFO] Docker is running" -ForegroundColor Green

# Build and start the container
Write-Host ""
Write-Host "[INFO] Building TURN server image..." -ForegroundColor Yellow
docker-compose build

if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] Failed to build Docker image!" -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "[INFO] Starting TURN server..." -ForegroundColor Yellow
docker-compose up -d

if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] Failed to start container!" -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "========================================" -ForegroundColor Green
Write-Host "   TURN Server Started!" -ForegroundColor Green
Write-Host "========================================" -ForegroundColor Green
Write-Host ""
Write-Host "TURN Server URL: turn:${localIP}:3478" -ForegroundColor Cyan
Write-Host "Username:        voiddrop" -ForegroundColor Cyan
Write-Host "Password:        voiddrop123" -ForegroundColor Cyan
Write-Host ""
Write-Host "Update WebRTCEngineImpl.kt with:" -ForegroundColor Yellow
Write-Host ""
Write-Host '  PeerConnection.IceServer.builder("turn:' + $localIP + ':3478")' -ForegroundColor White
Write-Host '      .setUsername("voiddrop")' -ForegroundColor White
Write-Host '      .setPassword("voiddrop123")' -ForegroundColor White
Write-Host '      .createIceServer()' -ForegroundColor White
Write-Host ""
Write-Host "To view logs:  docker logs -f voiddrop-turn" -ForegroundColor Gray
Write-Host "To stop:       docker-compose down" -ForegroundColor Gray
Write-Host ""
