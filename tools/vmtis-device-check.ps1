param([switch]$Headless)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$env:ANDROID_HOME = 'D:\Android\SDK'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = 'D:\Android\Config'
$env:ANDROID_EMULATOR_HOME = 'D:\Android\Config'
$env:ANDROID_AVD_HOME = 'D:\Android\AVD'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$devices = & $adb devices
if ($devices -notmatch 'emulator-\d+\s+device') {
    $argsList = @('-avd', 'VMTIS_Pixel_8_API_37', '-gpu', 'auto')
    if ($Headless) { $argsList += @('-no-window', '-no-audio') }
    $process = Start-Process -FilePath $emulator -ArgumentList $argsList -PassThru
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        if ($process.HasExited) { throw "Android Emulator exited with code $($process.ExitCode)." }
        if ((& $adb devices) -match 'emulator-\d+\s+device') { break }
        Start-Sleep -Seconds 2
    }
    if ((& $adb devices) -notmatch 'emulator-\d+\s+device') { throw 'Timed out waiting for ADB device.' }
    & $adb wait-for-device
}
while ((& $adb shell getprop sys.boot_completed).Trim() -ne '1') { Start-Sleep -Seconds 2 }
Push-Location $projectRoot
try {
    & .\gradlew.bat --no-daemon assembleDebug
    if ($LASTEXITCODE -ne 0) { throw 'Gradle assembleDebug failed.' }
    & $adb install -r 'app\build\outputs\apk\debug\app-debug.apk'
    if ($LASTEXITCODE -ne 0) { throw 'adb install failed.' }
    & $adb shell monkey -p ru.vibemoments.vmtis 1
    Start-Sleep -Seconds 4
    $outDir = Join-Path $projectRoot '.refs\screenshots'
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $size = (& $adb shell wm size) -replace '.*: ', ''
    $width, $height = $size -split 'x' | ForEach-Object { [int]$_ }
    $densityText = (& $adb shell wm density) -replace '.*: ', ''
    $density = [int]$densityText
    $y = $height - [int](64 * $density / 160)
    $labels = @('home', 'other-sources', 'updates', 'settings')
    for ($i = 0; $i -lt 4; $i++) {
        $x = [int]($width * ($i + 0.5) / 4)
        & $adb shell input tap $x $y
        Start-Sleep -Milliseconds 700
        $remote = "/sdcard/vmtis-$($labels[$i]).png"
        & $adb shell screencap -p $remote
        & $adb pull $remote (Join-Path $outDir "$($labels[$i]).png") | Out-Null
    }
    & $adb shell uiautomator dump /sdcard/vmtis-ui.xml | Out-Null
    & $adb pull /sdcard/vmtis-ui.xml (Join-Path $outDir 'ui.xml') | Out-Null
    & $adb logcat -d -t 3000 | Set-Content (Join-Path $outDir 'logcat.txt')
    Write-Host "Screenshots and UI/logcat dumps saved to $outDir"
} finally { Pop-Location }
