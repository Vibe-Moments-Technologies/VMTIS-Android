param([switch]$Headless)
$ErrorActionPreference = 'Stop'
$env:ANDROID_HOME = 'D:\Android\SDK'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = 'D:\Android\Config'
$env:ANDROID_EMULATOR_HOME = 'D:\Android\Config'
$env:ANDROID_AVD_HOME = 'D:\Android\AVD'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$argsList = @('-avd', 'VMTIS_Pixel_8_API_37', '-gpu', 'auto')
if ($Headless) { $argsList += @('-no-window', '-no-audio') }
$process = Start-Process -FilePath $emulator -ArgumentList $argsList -PassThru
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$deadline = (Get-Date).AddSeconds(60)
while ((Get-Date) -lt $deadline) {
    if ($process.HasExited) { throw "Android Emulator exited with code $($process.ExitCode). Check emulator prerequisites and Windows application logs." }
    if ((& $adb devices) -match 'emulator-\d+\s+device') { break }
    Start-Sleep -Seconds 2
}
if ((& $adb devices) -notmatch 'emulator-\d+\s+device') { throw 'Timed out waiting for ADB device.' }
& $adb wait-for-device
Write-Host 'Waiting for Android boot completion...'
while ((& (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') shell getprop sys.boot_completed).Trim() -ne '1') { Start-Sleep -Seconds 2 }
Write-Host 'VMTIS_Pixel_8_API_37 is ready.'
