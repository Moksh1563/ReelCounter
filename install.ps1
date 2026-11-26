# Builds the release APK and installs it on a phone connected over USB (USB debugging on).
# Installing over USB is not blocked by Play Protect's sideloading protection.
#
#   .\install.ps1            build + install
#   .\install.ps1 -NoBuild   install the last build

param([switch]$NoBuild)
$ErrorActionPreference = 'Stop'

$tools = Join-Path $env:USERPROFILE 'android-build'
$env:JAVA_HOME = Join-Path $tools 'jdk'
$adb = Join-Path $tools 'sdk\platform-tools\adb.exe'
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'

if (-not $NoBuild) {
    & (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot assembleRelease --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
}
if (-not (Test-Path $apk)) { throw "No APK at $apk; run without -NoBuild" }

$devices = & $adb devices | Select-String -Pattern "`tdevice$"
if (-not $devices) {
    throw 'No phone found. Plug it in, turn on USB debugging (Settings > Developer options), and tap Allow on the phone.'
}

& $adb install -r $apk
if ($LASTEXITCODE -ne 0) {
    throw 'Install failed. If the phone has a version signed with a different key, export your data in the app, uninstall it, and run this again.'
}
Write-Output 'Installed. Open Reel Counter on the phone.'
