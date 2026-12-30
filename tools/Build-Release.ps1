# Run in a private PowerShell session. Supply only public information as parameters.
[CmdletBinding()]
param(
    [string]$Keystore,
    [string]$KeyAlias,
    [string]$ExpectedSha256,
    [string]$PreviousApk,
    [switch]$CheckOnly,
    [switch]$IncludeBundle
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path -LiteralPath "$PSScriptRoot\..").Path
$tools = "$env:ANDROID_HOME\build-tools\35.0.0"
$signer = "$tools\apksigner.bat"
if (!(Test-Path -LiteralPath "$env:JAVA_HOME\bin\keytool.exe")) { throw 'Set JAVA_HOME to JDK 17.' }
if (!(Test-Path -LiteralPath $signer)) { throw 'Set ANDROID_HOME and install build-tools 35.0.0.' }
if ($CheckOnly -and $IncludeBundle) { throw 'Use -CheckOnly without -IncludeBundle.' }

function Get-CamNxReleaseInfo([string]$File) {
    $badging = & "$tools\aapt.exe" dump badging $File
    if ($LASTEXITCODE) { throw 'Invalid APK.' }
    $package = $badging | Where-Object { $_ -match '^package:' } | Select-Object -First 1
    if ($package -notmatch "^package: name='dev\.nmaeda\.nx1camera' versionCode='(\d+)' versionName='([^']+)'") {
        throw 'Expected the CamNX1 Pro application ID.'
    }
    $code = [int]$Matches[1]
    $version = $Matches[2]
    if ($badging -match '^application-debuggable') { throw 'A debuggable APK is not a release reference.' }
    $cert = & $signer verify --print-certs $File
    if ($LASTEXITCODE) { throw 'APK verification failed.' }
    if ($cert -match 'certificate DN:.*CN=Android Debug(,|$)') { throw 'Android Debug certificate rejected.' }
    $hashes = @($cert | Where-Object { $_ -match '^Signer #\d+ certificate SHA-256 digest:' })
    if ($hashes.Count -ne 1 -or $hashes[0] -notmatch 'digest: ([A-Fa-f0-9]{64})$') {
        throw 'Expected exactly one APK signer.'
    }
    [pscustomobject]@{ Code = $code; Version = $version; Fingerprint = $Matches[1].ToLowerInvariant() }
}

$expected = ($ExpectedSha256 -replace '[:\s]','').ToLowerInvariant()
$previous = $null
if ($PreviousApk) {
    $previous = Get-CamNxReleaseInfo (Resolve-Path -LiteralPath $PreviousApk).Path
    if ($expected -and $expected -ne $previous.Fingerprint) { throw 'Previous APK certificate mismatch.' }
    $expected = $previous.Fingerprint
    Write-Host "Reference version $($previous.Version), certificate SHA-256 $expected"
}
if (!$expected) { $expected = (Read-Host 'Trusted signing certificate SHA-256') -replace '[:\s]','' }
if ($expected -notmatch '^[a-f0-9]{64}$') { throw 'Expected a SHA-256 certificate fingerprint.' }
if (!$Keystore) { $Keystore = (Read-Host 'Existing keystore path').Trim('"') }
$path = (Resolve-Path -LiteralPath $Keystore).Path
if ($path.StartsWith("$repo\", [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Store the key outside the repository.'
}
if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw 'A keystore file is required.' }
if (!$KeyAlias) { $KeyAlias = Read-Host 'Signing key alias' }
if ([string]::IsNullOrWhiteSpace($KeyAlias)) { throw 'A key alias is required.' }
$names = 'CAMNX1_KEYSTORE','CAMNX1_KEY_ALIAS','CAMNX1_STORE_PASSWORD','CAMNX1_KEY_PASSWORD','CAMNX1_CERT_SHA256'
foreach ($name in $names) {
    if ([Environment]::GetEnvironmentVariable($name)) { throw 'Run in a fresh shell without signing variables.' }
}
$tasks = @('testReleaseUnitTest','lintRelease','assembleRelease')
if ($IncludeBundle) { $tasks += 'bundleRelease' }
if ($CheckOnly) { $tasks = @(':app:checkReleaseKey') }
Push-Location $repo
try {
    $storeSecret = Read-Host 'Keystore password' -AsSecureString
    $keySecret = Read-Host 'Key password (Enter for same)' -AsSecureString
    if (!$storeSecret.Length) { throw 'A password is required.' }
    $env:CAMNX1_KEYSTORE = $path
    $env:CAMNX1_KEY_ALIAS = $KeyAlias
    $env:CAMNX1_CERT_SHA256 = $expected
    $env:CAMNX1_STORE_PASSWORD = [System.Net.NetworkCredential]::new('', $storeSecret).Password
    $env:CAMNX1_KEY_PASSWORD = if ($keySecret.Length) {
        [System.Net.NetworkCredential]::new('', $keySecret).Password
    } else { $env:CAMNX1_STORE_PASSWORD }
    & .\gradlew.bat --offline --no-daemon --no-configuration-cache @tasks
    if ($LASTEXITCODE) { throw 'Release verification or build failed. Do not distribute.' }
} finally {
    foreach ($name in $names) { Remove-Item -LiteralPath "Env:$name" -ErrorAction SilentlyContinue }
    if ($storeSecret) { $storeSecret.Dispose() }
    if ($keySecret) { $keySecret.Dispose() }
    Pop-Location
}
if ($CheckOnly) { return }
$apk = "$repo\app\build\outputs\apk\release\app-release.apk"
$info = Get-CamNxReleaseInfo $apk
if ($info.Fingerprint -ne $expected) { throw 'APK certificate mismatch. Do not distribute.' }
if ($previous -and $info.Code -le $previous.Code) { throw 'Increment versionCode before distributing an update.' }
if ($IncludeBundle) {
    $aab = "$repo\app\build\outputs\bundle\release\app-release.aab"
    $verified = & "$env:JAVA_HOME\bin\jarsigner.exe" "-J-Duser.language=en" -verify $aab
    if ($LASTEXITCODE -or !($verified -match '^jar verified\.')) { throw 'AAB verification failed.' }
    $bundleCert = & "$env:JAVA_HOME\bin\keytool.exe" "-J-Duser.language=en" -printcert -jarfile $aab
    if ($LASTEXITCODE -or !(($bundleCert -replace '[: ]','') -match "SHA256$expected$")) {
        throw 'Bundle certificate mismatch. Do not distribute.'
    }
    Get-FileHash -Algorithm SHA256 -LiteralPath $aab
}
$dest = Join-Path $repo ("build\direct-apk\" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $dest | Out-Null
$fileName = "CamNX1-Pro-$($info.Version)-$($info.Code).apk"
$copy = Join-Path $dest $fileName
Copy-Item -LiteralPath $apk -Destination $copy
$digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $copy).Hash.ToLowerInvariant()
if ($digest -ne (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash) { throw 'Copy failed.' }
"$digest  $fileName" | Set-Content -LiteralPath "$dest\SHA256SUMS.txt" -Encoding ascii
$info.Fingerprint | Set-Content -LiteralPath "$dest\certificate-sha256.txt" -Encoding ascii
Write-Host "Verified APK $copy"
Write-Host "APK SHA-256 $digest"
