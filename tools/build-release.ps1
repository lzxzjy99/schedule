#requires -Version 7.2
param([switch]$Offline, [switch]$SkipBuild)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$privateRoot = Join-Path $projectRoot '.signing'
$configPath = Join-Path $privateRoot 'signing.json'
if (!(Test-Path -LiteralPath $configPath)) { throw 'Release signing material is missing. See docs/RELEASE.md.' }
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
$releaseStore = Join-Path $privateRoot 'qingke-release.p12'
$legacyStore = Join-Path $privateRoot 'qingke-legacy.keystore'
$lineagePath = Join-Path $privateRoot 'qingke.lineage'
foreach ($requiredPath in @($releaseStore, $legacyStore)) {
    if (!(Test-Path -LiteralPath $requiredPath)) { throw 'A required signing key is missing. Restore its backup before building.' }
}

if (!$env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
$env:GRADLE_USER_HOME = Join-Path $projectRoot '.gradle-user-home'
$signer = Join-Path $projectRoot 'android-sdk\build-tools\36.0.0\apksigner.bat'
$aapt = Join-Path $projectRoot 'android-sdk\build-tools\36.0.0\aapt2.exe'
$aligner = Join-Path $projectRoot 'android-sdk\build-tools\36.0.0\zipalign.exe'
$oldReleasePassword = $env:QINGKE_RELEASE_STORE_PASSWORD
$oldLegacyPassword = $env:QINGKE_LEGACY_STORE_PASSWORD

function Run-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw ('Release operation failed: ' + [IO.Path]::GetFileName($Executable)) }
}

function Verify-Signer([string]$Apk, [int]$MinSdk, [int]$MaxSdk, [string]$ExpectedFingerprint) {
    # Capture all output before filtering, so the verifier's stdout is never closed early.
    $verification = & $signer verify --verbose --print-certs --min-sdk-version $MinSdk --max-sdk-version $MaxSdk $Apk
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    $fingerprints = @($verification | Select-String '^Signer #[0-9]+ certificate SHA-256 digest: ' | ForEach-Object { ($_.Line -split ': ', 2)[1] })
    if ($fingerprints.Count -ne 1 -or $fingerprints[0] -ne $ExpectedFingerprint) { throw 'Unexpected signing certificate; do not install this APK.' }
    Write-Output ('Verified signature for Android API ' + $MinSdk + '-' + $MaxSdk + ': ' + $ExpectedFingerprint)
}

function Verify-PackagedContent([string]$Apk) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($Apk)
    try {
        if (@($archive.Entries | Where-Object { $_.FullName -match '(^|/)(\.signing|signing\.json)|qingke-signing-backup\.zip|\.(keystore|jks|p12|lineage)$' }).Count) {
            throw 'Private signing files must not be packaged.'
        }
        foreach ($asset in @('bit-timetable-reader.js', 'bit-semester-labels.js', 'bit-portal-navigation.js', 'bit-login-form.js')) {
            $entry = $archive.GetEntry('assets/' + $asset)
            if (!$entry) { throw 'A required school import asset is missing.' }
            $stream = $entry.Open()
            try {
                $hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream))
                if ($hash -ne (Get-FileHash -LiteralPath (Join-Path $projectRoot ('school-browser/src/main/scripts/' + $asset))).Hash) {
                    throw 'A packaged school import asset differs from the tested source.'
                }
            } finally { $stream.Dispose() }
        }
        foreach ($required in @('assets/qingke-browser/manifest.json', 'assets/qingke-browser/bridge.js',
            'assets/qingke-browser/reader.js', 'assets/qingke-browser/portal.js', 'assets/qingke-browser/semester.js',
            'assets/qingke-browser/login.js', 'assets/third-party/geckoview-MPL-2.0.txt',
            'assets/third-party/geckoview-NOTICE.txt', 'lib/arm64-v8a/libxul.so', 'lib/arm64-v8a/libmozglue.so')) {
            if (!$archive.GetEntry($required)) { throw 'A required browser engine asset or library is missing.' }
        }
        $manifestReader = [IO.StreamReader]::new($archive.GetEntry('assets/qingke-browser/manifest.json').Open())
        try { $extensionManifest = $manifestReader.ReadToEnd() | ConvertFrom-Json }
        finally { $manifestReader.Dispose() }
        foreach ($requiredPermission in @('nativeMessaging', 'nativeMessagingFromContent', 'geckoViewAddons')) {
            if ($requiredPermission -notin $extensionManifest.permissions) {
                throw 'The browser extension is missing a required native messaging permission.'
            }
        }
        foreach ($entry in ($archive.Entries | Where-Object { $_.FullName -match '^lib/(arm64-v8a|x86_64)/.*\.so$' })) {
            $buffer = [IO.MemoryStream]::new()
            $stream = $entry.Open()
            try {
                $stream.CopyTo($buffer)
                $elf = $buffer.ToArray()
                if ($elf[4] -ne 2 -or $elf[5] -ne 1) { throw 'Unsupported 64-bit ELF encoding.' }
                $offset = [BitConverter]::ToUInt64($elf, 32)
                $size = [BitConverter]::ToUInt16($elf, 54)
                $count = [BitConverter]::ToUInt16($elf, 56)
                for ($index = 0; $index -lt $count; $index++) {
                    $position = [int]($offset + $index * $size)
                    if ([BitConverter]::ToUInt32($elf, $position) -ne 1) { continue }
                    $alignment = [BitConverter]::ToUInt64($elf, $position + 48)
                    $fileOffset = [BitConverter]::ToUInt64($elf, $position + 8)
                    $virtualAddress = [BitConverter]::ToUInt64($elf, $position + 16)
                    if ($alignment -lt 16384 -or $fileOffset % 16384 -ne $virtualAddress % 16384) {
                        throw ('64-bit native library does not support 16KB page alignment: ' + $entry.FullName)
                    }
                }
            } finally { $stream.Dispose(); $buffer.Dispose() }
        }
        Write-Output 'Packaged import assets, private-file exclusion and 64-bit ELF alignment verified.'
    } finally { $archive.Dispose() }
}

Push-Location $projectRoot
try {
    if (!$SkipBuild) {
        $buildArguments = @('--no-daemon', '--console=plain')
        if ($Offline) { $buildArguments += '--offline' }
        $buildArguments += @(':app:assembleRelease', ':app:testReleaseUnitTest', ':app:lintRelease')
        Run-Checked (Join-Path $projectRoot 'gradlew.bat') $buildArguments
    }

    $unsignedApk = Join-Path $projectRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
    if (!(Test-Path -LiteralPath $unsignedApk)) { throw 'The unsigned release APK is missing.' }
    $badging = & $aapt dump badging $unsignedApk
    if ($LASTEXITCODE -ne 0) { throw 'Unable to inspect the release APK.' }
    $package = $badging | Select-String "^package: name='com.lzx21.schedule' versionCode='([0-9]+)' versionName='([0-9.]+)'"
    if (!$package -or $badging -match '^application-debuggable') { throw 'APK is not a non-debuggable Qingke release.' }
    $version = $package.Matches[0].Groups[2].Value
    $metadataPath = Join-Path $projectRoot 'app\build\outputs\apk\release\output-metadata.json'
    $metadata = Get-Content -LiteralPath $metadataPath -Raw | ConvertFrom-Json
    if ($metadata.variantName -ne 'release') { throw 'Unexpected build variant.' }
    Verify-PackagedContent $unsignedApk

    $env:QINGKE_RELEASE_STORE_PASSWORD = $config.releaseStorePassword
    $env:QINGKE_LEGACY_STORE_PASSWORD = $config.legacyStorePassword
    if (!(Test-Path -LiteralPath $lineagePath)) {
        Run-Checked $signer @('rotate', '--out', $lineagePath,
            '--old-signer', '--ks', $legacyStore, '--ks-key-alias', 'AndroidDebugKey',
            '--ks-pass', 'env:QINGKE_LEGACY_STORE_PASSWORD', '--key-pass', 'env:QINGKE_LEGACY_STORE_PASSWORD',
            '--new-signer', '--ks', $releaseStore, '--ks-key-alias', 'qingke-release',
            '--ks-pass', 'env:QINGKE_RELEASE_STORE_PASSWORD', '--key-pass', 'env:QINGKE_RELEASE_STORE_PASSWORD')
    }
    $lineageInfo = & $signer lineage --in $lineagePath --print-certs
    if ($LASTEXITCODE -ne 0) { throw 'Signing lineage verification failed.' }
    $lineageFingerprints = @($lineageInfo | Select-String '^Signer #[0-9]+ in lineage certificate SHA-256 digest: ' | ForEach-Object { ($_.Line -split ': ', 2)[1] })
    if ($lineageFingerprints.Count -ne 2 -or $lineageFingerprints[0] -ne $config.legacyFingerprint -or
        $lineageFingerprints[1] -ne $config.releaseFingerprint -or
        @($lineageInfo | Select-String '^Has installed data capability:\s+true$').Count -ne 2 -or
        @($lineageInfo | Select-String '^Has auth capability\s+:\s+true$').Count -ne 2) {
        throw 'The signing lineage does not preserve the expected application identity and data capabilities.'
    }
    Write-Output 'Signing upgrade lineage and installed-data capabilities verified.'

    $staging = Join-Path $projectRoot 'app\build\outputs\qingke-release'
    New-Item -ItemType Directory -Path $staging -Force | Out-Null
    $signedApk = Join-Path $staging ('Qingke-' + $version + '.apk')
    Run-Checked $signer @('sign', '--in', $unsignedApk, '--out', $signedApk,
        '--lineage', $lineagePath, '--rotation-min-sdk-version', '28',
        '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true',
        '--v4-signing-enabled', 'false', '--debuggable-apk-permitted', 'false',
        '--ks', $legacyStore, '--ks-key-alias', 'AndroidDebugKey',
        '--ks-pass', 'env:QINGKE_LEGACY_STORE_PASSWORD', '--key-pass', 'env:QINGKE_LEGACY_STORE_PASSWORD',
        '--next-signer', '--ks', $releaseStore, '--ks-key-alias', 'qingke-release',
        '--ks-pass', 'env:QINGKE_RELEASE_STORE_PASSWORD', '--key-pass', 'env:QINGKE_RELEASE_STORE_PASSWORD')

    Verify-Signer $signedApk 26 27 $config.legacyFingerprint
    Verify-Signer $signedApk 28 36 $config.releaseFingerprint
    Run-Checked $aligner @('-c', '-P', '16', '4', $signedApk)
    Write-Output 'APK alignment verified.'

    $dist = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Path $dist -Force | Out-Null
    $outputPath = Join-Path $dist ('Qingke-' + $version + '.apk')
    Copy-Item -LiteralPath $signedApk -Destination $outputPath
    $sourceHash = (Get-FileHash -LiteralPath $signedApk -Algorithm SHA256).Hash
    $outputHash = (Get-FileHash -LiteralPath $outputPath -Algorithm SHA256).Hash
    if ($sourceHash -ne $outputHash) { throw 'APK copy hash mismatch.' }
    $hashLine = $outputHash.ToLowerInvariant() + '  ' + [IO.Path]::GetFileName($outputPath)
    [IO.File]::WriteAllText(($outputPath + '.sha256'), ($hashLine + "`n"), [Text.UTF8Encoding]::new($false))
    Compress-Archive -LiteralPath @($releaseStore, $legacyStore, $lineagePath, $configPath) -DestinationPath (Join-Path $privateRoot 'qingke-signing-backup.zip') -Force
    Write-Output 'Private signing backup saved under .signing; keep it separate from public APK sharing.'
    [pscustomobject]@{ Path = $outputPath; Bytes = (Get-Item -LiteralPath $outputPath).Length; SHA256 = $outputHash.ToLowerInvariant(); Version = $version } | ConvertTo-Json -Compress
}
finally {
    $env:QINGKE_RELEASE_STORE_PASSWORD = $oldReleasePassword
    $env:QINGKE_LEGACY_STORE_PASSWORD = $oldLegacyPassword
    Pop-Location
}
