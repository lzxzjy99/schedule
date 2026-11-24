#requires -Version 7.2
param([switch]$Offline, [switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$signer = Join-Path $projectRoot 'android-sdk/build-tools/36.0.0/apksigner.bat'
$aapt = Join-Path $projectRoot 'android-sdk/build-tools/36.0.0/aapt2.exe'
$aligner = Join-Path $projectRoot 'android-sdk/build-tools/36.0.0/zipalign.exe'
if (!$env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
$env:GRADLE_USER_HOME = Join-Path $projectRoot '.gradle-user-home'
$previousPassword = $env:QINGKE_TJU_STORE_PASSWORD
function Invoke-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw ('Build operation failed: ' + [IO.Path]::GetFileName($Executable)) }
}
Push-Location $projectRoot
try {
    if (!$SkipBuild) {
        $arguments = @('--no-daemon', '--console=plain')
        if ($Offline) { $arguments += '--offline' }
        $arguments += @(':tju-app:testReleaseUnitTest', ':tju-app:assembleRelease', ':tju-app:lintRelease')
        Invoke-Checked (Join-Path $projectRoot 'gradlew.bat') $arguments
    }
    $unsigned = Join-Path $projectRoot 'tju-app/build/outputs/apk/release/tju-app-release-unsigned.apk'
    $badging = & $aapt dump badging $unsigned
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect lightweight APK.' }
    $package = $badging | Select-String "^package: name='com.lzx21.schedule.tju' versionCode='([0-9]+)' versionName='([0-9.]+)'"
    if (!$package -or $badging -match '^application-debuggable') { throw 'Unexpected package or a debuggable APK.' }
    $version = $package.Matches[0].Groups[2].Value
    $apkName = '天王老子-' + $version + '.apk'
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($unsigned)
    try {
        foreach ($entry in $archive.Entries) {
            if ($entry.FullName -match '(^|/)(qingke-browser|omni\.ja|\.signing|signing\.json)|qingke-signing-backup\.zip|bit-.*\.js$|\.(keystore|jks|p12|lineage)$|libxul|geckoview') {
                throw 'Browser or private material must not be packaged in the lightweight app.'
            }
            if ($entry.FullName -match '^classes[0-9]*\.dex$') {
                $stream = $entry.Open()
                $buffer = [IO.MemoryStream]::new()
                try { $stream.CopyTo($buffer); $dex = [Text.Encoding]::Latin1.GetString($buffer.ToArray()) }
                finally { $stream.Dispose(); $buffer.Dispose() }
                if ($dex -match 'Lorg/mozilla/geckoview/|Lcom/lzx21/schoolbrowser/|Lcom/lzx21/schedule/ui/importer/|Lcom/lzx21/schedule/platform/importer/') {
                    throw 'A browser or school-login class remains in the lightweight APK.'
                }
            }
        }
    } finally { $archive.Dispose() }
    # AndroidX LinkifyCompat references the system WebView.findAddress text helper;
    # that framework method reference is not an embedded browser or a packaged engine.
    foreach ($sourceRoot in @('core/src/main/java', 'tju-app/src/main/java')) {
        $sourceFiles = Get-ChildItem -LiteralPath $sourceRoot -Recurse -File -Filter '*.kt'
        if ($sourceFiles | Select-String -Pattern 'import android\.webkit\.|import org\.mozilla\.geckoview\.|import com\.lzx21\.schoolbrowser\.') {
            throw 'Lightweight application source must not depend on a browser API.'
        }
    }
    $config = Get-Content -LiteralPath (Join-Path $projectRoot '.signing/signing.json') -Raw | ConvertFrom-Json
    $store = Join-Path $projectRoot '.signing/qingke-release.p12'
    $env:QINGKE_TJU_STORE_PASSWORD = $config.releaseStorePassword
    $staging = Join-Path $projectRoot 'tju-app/build/outputs/tju-lite'
    New-Item -ItemType Directory -Path $staging -Force | Out-Null
    $signed = Join-Path $staging $apkName
    Invoke-Checked $signer @('sign', '--in', $unsigned, '--out', $signed,
        '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true',
        '--v4-signing-enabled', 'false', '--debuggable-apk-permitted', 'false',
        '--ks', $store, '--ks-key-alias', 'qingke-release',
        '--ks-pass', 'env:QINGKE_TJU_STORE_PASSWORD', '--key-pass', 'env:QINGKE_TJU_STORE_PASSWORD')
    $verification = & $signer verify --verbose --print-certs --min-sdk-version 26 --max-sdk-version 36 $signed
    if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed.' }
    $fingerprints = @($verification | Select-String '^Signer #[0-9]+ certificate SHA-256 digest: ' | ForEach-Object { ($_.Line -split ': ', 2)[1] })
    if ($fingerprints.Count -ne 1 -or $fingerprints[0] -ne $config.releaseFingerprint) { throw 'Unexpected signing certificate.' }
    Invoke-Checked $aligner @('-c', '-P', '16', '4', $signed)
    $output = Join-Path (Join-Path $projectRoot 'dist') $apkName
    New-Item -ItemType Directory -Path (Split-Path -Parent $output) -Force | Out-Null
    Copy-Item -LiteralPath $signed -Destination $output
    $hash = (Get-FileHash -LiteralPath $signed -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -ne (Get-FileHash -LiteralPath $output -Algorithm SHA256).Hash.ToLowerInvariant()) { throw 'APK copy hash mismatch.' }
    [IO.File]::WriteAllText(($output + '.sha256'), ($hash + '  ' + [IO.Path]::GetFileName($output) + "`n"), [Text.UTF8Encoding]::new($false))
    [pscustomobject]@{Path=$output;Bytes=(Get-Item -LiteralPath $output).Length;SHA256=$hash;Version=$version;BrowserIncluded=$false} | ConvertTo-Json -Compress
} finally { $env:QINGKE_TJU_STORE_PASSWORD = $previousPassword; Pop-Location }
