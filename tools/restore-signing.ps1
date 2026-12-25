param([string]$RecoveryFile = "$PSScriptRoot\..\.signing\recovery.bin")
$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot '..\.signing'
$key = [IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $RecoveryFile).Path)
try {
    if ($key.Length -ne 32) { throw 'Invalid recovery file' }
    $password = Get-Content "$dir\pass.aes" | ConvertTo-SecureString -Key $key
    $cert = [Security.Cryptography.X509Certificates.X509Certificate2]::new(
        (Resolve-Path "$dir\release.p12").Path, $password,
        [Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet)
    $hash = [Security.Cryptography.SHA256]::Create()
    $fingerprint = [BitConverter]::ToString($hash.ComputeHash($cert.RawData)).Replace('-', '')
    if (!$cert.HasPrivateKey -or $fingerprint -ne 'cc86233830c186859a3e63e53770218e031fa64e965e7b3d3f07adade5c8189f') {
        throw 'Unexpected VMTIS signing certificate'
    }
    $password | ConvertFrom-SecureString | Set-Content "$dir\pass.dpapi" -Encoding ASCII
    "Restored VMTIS signing password for this Windows account. SHA-256 $fingerprint"
} finally {
    [Array]::Clear($key, 0, $key.Length)
    if ($cert) { $cert.Dispose() }
    if ($hash) { $hash.Dispose() }
    if ($password) { $password.Dispose() }
}
