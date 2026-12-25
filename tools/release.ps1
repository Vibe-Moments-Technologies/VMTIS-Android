$ErrorActionPreference = 'Stop'
$keyDir = Join-Path $PSScriptRoot '..\.signing'
$signer = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0\apksigner.bat'
Push-Location "$PSScriptRoot\.."
try {
    & .\gradlew.bat :app:assembleRelease --quiet
    if ($LASTEXITCODE) { throw 'Release build failed' }
    $dir = 'app\build\outputs\apk\release'
    $version = (Get-Content "$dir\output-metadata.json" -Raw | ConvertFrom-Json).elements[0].versionName
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Expected release version X.Y.Z' }
    $apk = "$dir\VMT-Insider-Store-$version.apk"
    $secret = Get-Content "$keyDir\pass.dpapi" | ConvertTo-SecureString
    try {
        $env:VMTIS_KEY_PASS = [Net.NetworkCredential]::new('', $secret).Password
        & $signer sign --ks "$keyDir\release.p12" --ks-key-alias vmtis --ks-pass env:VMTIS_KEY_PASS --out $apk "$dir\app-release-unsigned.apk"
        if ($LASTEXITCODE) { throw 'Signing failed' }
    } finally { Remove-Item Env:VMTIS_KEY_PASS -ErrorAction SilentlyContinue }
    & $signer verify --print-certs $apk
    if ($LASTEXITCODE) { throw 'Signature verification failed' }
    (Resolve-Path $apk).Path
} finally { Pop-Location }
