#requires -Version 7.2
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$env:ANDROID_USER_HOME = Join-Path $projectRoot '.android-user'
$env:ANDROID_AVD_HOME = Join-Path $projectRoot '.local-research/android-avd'
$emulator = Join-Path $projectRoot 'android-sdk/emulator/emulator.exe'
$adb = Join-Path $projectRoot 'android-sdk/platform-tools/adb.exe'
$reportRoot = Join-Path $projectRoot '.local-research/emulator'
if (!(Test-Path -LiteralPath (Join-Path $env:ANDROID_AVD_HOME 'qingke_api36.ini'))) {
    throw 'The project Android 16 virtual device has not been created.'
}
$devices = & $adb devices
if ($devices -match '^emulator-5562\s') { Write-Output 'The Qingke emulator is already running.'; return }
New-Item -ItemType Directory -Force -Path $reportRoot | Out-Null
# This is an interactive emulator: the user completes school authentication in its window.
$process = Start-Process -FilePath $emulator -ArgumentList @('-avd','qingke_api36','-port','5562',
    '-gpu','swiftshader','-memory','4096','-cores','4','-no-snapshot-load','-no-boot-anim','-no-audio') `
    -WorkingDirectory $projectRoot -WindowStyle Normal -PassThru `
    -RedirectStandardOutput (Join-Path $reportRoot 'emulator-host.log') `
    -RedirectStandardError (Join-Path $reportRoot 'emulator-host-error.log')
Write-Output ('Started the interactive Android 16 emulator. Process: ' + $process.Id)
