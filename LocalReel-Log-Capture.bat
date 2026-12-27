@echo off
title LocalReel Log Capture
powershell -NoProfile -ExecutionPolicy Bypass -Command "$parts = (Get-Content -Raw -Encoding UTF8 '%~f0') -split '(?m)^#__POWERSHELL__#\r?\n', 2; Invoke-Expression $parts[1]"
exit /b
#__POWERSHELL__#
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
        "C:\Android\platform-tools\adb.exe",
        "C:\platform-tools\adb.exe"
    )
    foreach ($p in $candidates) {
        if (Test-Path $p) { return $p }
    }
    return $null
}

$adb = Find-Adb
if (-not $adb) {
    Write-Host "ERROR: Could not find adb.exe." -ForegroundColor Red
    Write-Host "Make sure Android SDK Platform-Tools is installed."
    Read-Host "Press Enter to exit"
    exit 1
}

$targetAddress = '192.168.1.134:5555'

function Get-ConnectedDevice {
    param([string]$TargetAddress)
    $lines = & $adb devices 2>$null | Select-Object -Skip 1
    $fallback = $null
    foreach ($line in $lines) {
        if ($line -match '^(\S+)\s+device\s*$') {
            if ($Matches[1] -eq $TargetAddress) {
                return $Matches[1]
            }
            if (-not $fallback) {
                $fallback = $Matches[1]
            }
        }
    }
    return $fallback
}

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "       LocalReel Phone Log Capture        " -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

$device = Get-ConnectedDevice $targetAddress
while (-not $device) {
    Write-Host "Connecting to configured phone at $targetAddress..." -ForegroundColor Yellow
    & $adb connect $targetAddress | Out-Null
    Start-Sleep -Seconds 1
    $device = Get-ConnectedDevice $targetAddress
    if (-not $device) {
        Write-Host "Could not connect to $targetAddress." -ForegroundColor Yellow
        Write-Host "Check that the phone is reachable (Wi-Fi ADB or USB), then press Enter to retry."
        Read-Host
    }
}

Write-Host "Connected device: $device" -ForegroundColor Green
Write-Host ""

$appChoices = @(
    [pscustomobject]@{ Key = '1'; Name = 'LocalReel (Release)'; Package = 'com.localreel.app'; Label = 'release' }
    [pscustomobject]@{ Key = '2'; Name = 'LocalReel Dev (Debug)'; Package = 'com.localreel.app.debug'; Label = 'dev' }
)

$installedPackages = @(& $adb -s $device shell pm list packages 2>$null | ForEach-Object {
    if ($_ -match '^package:(\S+)$') { $Matches[1] }
})
$installedChoices = @($appChoices | Where-Object { $installedPackages -contains $_.Package })
if ($installedChoices.Count -eq 0) {
    Write-Host "ERROR: Neither LocalReel Release nor Debug is installed on this phone." -ForegroundColor Red
    Read-Host "Press Enter to exit"
    exit 1
}

$defaultChoice = '1'
if ($installedPackages -notcontains 'com.localreel.app') {
    $defaultChoice = $installedChoices[0].Key
}

Write-Host "Which installed app do you want to record?"
foreach ($app in $appChoices) {
    $status = if ($installedPackages -contains $app.Package) { 'installed' } else { 'not installed' }
    Write-Host "  [$($app.Key)] $($app.Name) ($($app.Package)) - $status"
}
$choice = Read-Host "Enter 1-2 (or press Enter for installed option $defaultChoice)"
if ([string]::IsNullOrWhiteSpace($choice)) { $choice = $defaultChoice }
$selectedApp = $null
while (-not $selectedApp) {
    $candidate = $appChoices | Where-Object { $_.Key -eq $choice.Trim() } | Select-Object -First 1
    if ($candidate -and ($installedPackages -contains $candidate.Package)) {
        $selectedApp = $candidate
    } else {
        Write-Host "That choice is not installed. Choose one of the options marked installed." -ForegroundColor Yellow
        $choice = Read-Host 'Enter an installed option number'
    }
}
$pkg = $selectedApp.Package
$label = $selectedApp.Label

Write-Host ""
Write-Host "Preparing clean capture for $pkg..." -ForegroundColor Cyan
& $adb -s $device shell am force-stop $pkg | Out-Null
& $adb -s $device shell dumpsys gfxinfo $pkg reset 2>$null | Out-Null
& $adb -s $device logcat -G 16M 2>$null | Out-Null
& $adb -s $device logcat -c
& $adb -s $device shell am start -n "$pkg/com.localreel.app.MainActivity" | Out-Null

Start-Sleep -Seconds 2
$startPid = (& $adb -s $device shell pidof $pkg 2>$null).Trim()

Write-Host ""
Write-Host "RECORDING STARTED! ($pkg, PID=$startPid)" -ForegroundColor Green
Write-Host "Use LocalReel on your phone now (scroll library, test player, gestures, WebDAV/TorBox, EQ, etc.)."
Write-Host ""
Read-Host "Press ENTER here when you are done to save the logs"

$latestPid = (& $adb -s $device shell pidof $pkg 2>$null).Trim()
$appPid = if ($latestPid) { $latestPid } else { $startPid }
$crashedOrRestarted = (-not $latestPid) -or ($startPid -and $latestPid -and $startPid -ne $latestPid)
if ($crashedOrRestarted) {
    Write-Host "Notice: App stopped or restarted during recording; saving package & crash logs from full buffer." -ForegroundColor Yellow
}

$downloads = Join-Path $env:USERPROFILE "Downloads"
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$outFile = Join-Path $downloads "localreel_${label}_${stamp}.txt"

if (-not $crashedOrRestarted -and ($appPid -match '^\d+$')) {
    & $adb -s $device logcat -d --pid=$appPid | Out-File -FilePath $outFile -Encoding utf8
} else {
    $filterPattern = ([regex]::Escape($pkg) + "|LocalReel|AndroidRuntime|FATAL EXCEPTION|ExoPlayer|MediaCodec|AudioSink|AudioTrack|NextLib|libass|WebDAV|SMBJ|StrictMode|OutOfMemoryError|ANR in|localreel_search")
    & $adb -s $device logcat -d | Select-String -Pattern $filterPattern | ForEach-Object { $_.Line } | Out-File -FilePath $outFile -Encoding utf8
}

# Capture frame-timing / jank stats snapshot and append to the saved log
$gfxLines = @(& $adb -s $device shell dumpsys gfxinfo $pkg 2>$null | Select-String -Pattern "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile")
if ($gfxLines.Count -gt 0) {
    Add-Content -Path $outFile -Value "" -Encoding utf8
    Add-Content -Path $outFile -Value "=== GFXINFO FRAME TIMING SUMMARY ===" -Encoding utf8
    foreach ($g in $gfxLines) {
        Add-Content -Path $outFile -Value $g.Line -Encoding utf8
    }
}

$lineCount = (Get-Content $outFile -ErrorAction SilentlyContinue | Measure-Object -Line).Lines
Write-Host ""
Write-Host "Saved $lineCount lines to:" -ForegroundColor Green
Write-Host "  $outFile" -ForegroundColor White

$crashes = (Select-String -Path $outFile -Pattern "FATAL EXCEPTION|AndroidRuntime" | Measure-Object).Count
$strictMode = (Select-String -Path $outFile -Pattern "StrictMode policy violation" | Measure-Object).Count
$playerErrors = (Select-String -Path $outFile -Pattern "ExoPlayerImplInternal.*Playback error|AudioSink.*Exception|DecoderException|MediaCodecVideoRenderer.*error|MediaCodecAudioRenderer.*error" | Measure-Object).Count
$networkErrors = (Select-String -Path $outFile -Pattern "WebDAV HTTP|HTTP 429|rate limit|PROPFIND|SMBJ|SMBException|HttpDataSourceException|SocketTimeoutException|ConnectException" | Measure-Object).Count
$nativeErrors = (Select-String -Path $outFile -Pattern "UnsatisfiedLinkError|localreel_search" | Measure-Object).Count
$anrOom = (Select-String -Path $outFile -Pattern "OutOfMemoryError|ANR in|Input dispatching timed out" | Measure-Object).Count
$compLimits = (Select-String -Path $outFile -Pattern "exceeds compiler instruction limit" | Measure-Object).Count
$davey = (Select-String -Path $outFile -Pattern "Davey!|Skipped \d+ frames" | Measure-Object).Count
$bitmaps = (Select-String -Path $outFile -Pattern "GraphicBufferAllocator" | Measure-Object).Count

$jankSummary = "N/A"
$jankMatch = $gfxLines | Where-Object { $_.Line -match 'Janky frames:' } | Select-Object -First 1
if ($jankMatch) { $jankSummary = $jankMatch.Line.Trim() }
$p99Match = $gfxLines | Where-Object { $_.Line -match '99th percentile:' } | Select-Object -First 1
if ($p99Match) { $jankSummary = "$jankSummary | $($p99Match.Line.Trim())" }

Write-Host ""
Write-Host "Quick Summary:" -ForegroundColor Cyan
Write-Host "  Crashes:                $crashes"
Write-Host "  ANR / OOM alerts:       $anrOom"
Write-Host "  StrictMode warnings:    $strictMode"
Write-Host "  Player/Decoder errors:  $playerErrors"
Write-Host "  WebDAV/SMB net errors:  $networkErrors"
Write-Host "  Native search events:   $nativeErrors"
Write-Host "  Slow/skipped frames:    $davey"
Write-Host "  Frame timing (gfxinfo): $jankSummary"
Write-Host "  Compiler limit alerts:  $compLimits"
Write-Host "  Large bitmap warnings:  $bitmaps"
Write-Host ""
Read-Host "Press Enter to close"
