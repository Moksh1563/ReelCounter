# Builds the sideload release APK (the build with the adb-only extras; the Google Play build is
# bundlePlayRelease) and installs it on a phone connected over USB (USB debugging on).
# Installing over USB is not blocked by Play Protect's sideloading protection.
#
#   .\install.ps1            build + install
#   .\install.ps1 -NoBuild   install the last build
#   .\install.ps1 -GrantOnly only grant the payment-app permissions (no build, no install)
#
# After installing it grants two permissions only adb can give, so Reel Counter can switch itself
# off while a payment (UPI) app is open and back on when you leave it:
#   WRITE_SECURE_SETTINGS  turn its own accessibility service off and on
#   GET_USAGE_STATS        see which app is in front (only app names), to turn back on at once
# The same two permissions run the "Only on in Instagram & YouTube" mode (on by default), which
# keeps the accessibility service off everywhere except Instagram and YouTube. After granting, the
# script opens the app once so that mode starts right away.

param([switch]$NoBuild, [switch]$GrantOnly)
$ErrorActionPreference = 'Stop'

$tools = Join-Path $env:USERPROFILE 'android-build'
$env:JAVA_HOME = Join-Path $tools 'jdk'
$adb = Join-Path $tools 'sdk\platform-tools\adb.exe'
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\sideload\release\app-sideload-release.apk'

$package = 'com.reelcounter.app'

function Grant-PaymentPause {
    # A failed grant is a warning, not an error: adb writing to stderr must not stop the script.
    $ErrorActionPreference = 'Continue'
    $secureOk = $false
    $usageOk = $false
    & $adb shell pm grant $package android.permission.WRITE_SECURE_SETTINGS
    if ($LASTEXITCODE -eq 0) {
        $secureOk = $true
        Write-Output 'Granted WRITE_SECURE_SETTINGS (automatic pause in payment apps).'
    } else {
        Write-Warning 'Could not grant WRITE_SECURE_SETTINGS. Automatic pause stays off; use the Quick Settings tile. (Some phones, e.g. Xiaomi, need "USB debugging (Security settings)" turned on.)'
    }
    & $adb shell appops set $package GET_USAGE_STATS allow
    if ($LASTEXITCODE -eq 0) {
        $usageOk = $true
        Write-Output 'Granted usage access (turns back on as soon as you leave the payment app).'
    } else {
        Write-Warning 'Could not grant usage access. Tracking turns back on 5 minutes after a payment app instead; you can allow Usage access in the app settings.'
    }
    if ($secureOk -and $usageOk) {
        Start-Watcher
    } else {
        Write-Warning '"Only on in Instagram & YouTube" is NOT active: it needs both grants above. Fix the failed grant and run .\install.ps1 -GrantOnly again. Until then Google Pay may keep blocking while accessibility is on.'
    }
}

function Start-Watcher {
    # Opening the app starts the "Only on in Instagram & YouTube" watcher (it needs both grants).
    $ErrorActionPreference = 'Continue'
    & $adb shell am start -n "$package/.ui.MainActivity" | Out-Null
    if ($LASTEXITCODE -eq 0) {
        Write-Output '"Only on in Instagram & YouTube" mode is now ready: Reel Counter''s accessibility stays off except while Instagram or YouTube is open.'
        Write-Output 'If Google Pay already showed "Payments blocked for safety", restart the phone once.'
    } else {
        Write-Warning 'Could not open Reel Counter; open it once on the phone to start the "Only on in Instagram & YouTube" mode.'
    }
}

function Assert-Phone {
    $devices = & $adb devices | Select-String -Pattern "`tdevice$"
    if (-not $devices) {
        throw 'No phone found. Plug it in, turn on USB debugging (Settings > Developer options), and tap Allow on the phone.'
    }
}

if ($GrantOnly) {
    Assert-Phone
    Grant-PaymentPause
    return
}

if (-not $NoBuild) {
    & (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot assembleSideloadRelease --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
}
if (-not (Test-Path $apk)) { throw "No APK at $apk; run without -NoBuild" }

Assert-Phone

& $adb install -r $apk
if ($LASTEXITCODE -ne 0) {
    throw 'Install failed. If the phone has a version signed with a different key, export your data in the app, uninstall it, and run this again.'
}
Grant-PaymentPause
Write-Output 'Installed. Open Reel Counter on the phone.'
