param([string]$GradleExecutable = (Join-Path $PSScriptRoot 'gradlew.bat'))
$ErrorActionPreference = 'Stop'
$nativeRoot = $PSScriptRoot
$projectRoot = $nativeRoot
$taskTemp = Join-Path $projectRoot '.local\tmp'
New-Item -ItemType Directory -Force -Path $taskTemp | Out-Null
$env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { Join-Path $env:USERPROFILE '.gradle/jdks/eclipse_adoptium-21-amd64-windows.2' }
$env:ANDROID_HOME = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$env:TEMP = $taskTemp
$env:TMP = $taskTemp
$env:JAVA_TOOL_OPTIONS = "`"-Djdk.net.unixdomain.tmpdir=$taskTemp`" `"-Djava.io.tmpdir=$taskTemp`""
if (-not (Test-Path -LiteralPath (Join-Path $projectRoot '.local\signing\key.properties'))) {
    throw 'Restore the original signing configuration before building.'
}
$config = Get-Content -LiteralPath (Join-Path $nativeRoot 'app\build.gradle.kts') -Raw
$version = [regex]::Match($config, 'versionName\s*=\s*"([0-9.]+)"').Groups[1].Value
$code = [regex]::Match($config, 'versionCode\s*=\s*(\d+)').Groups[1].Value
if (-not $version -or -not $code) { throw 'Invalid Compose version' }
& $GradleExecutable -p $nativeRoot :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Compose validation/build failed' }
$output = Join-Path $nativeRoot 'app\build\outputs\apk\release'
$metadata = Get-Content -LiteralPath (Join-Path $output 'output-metadata.json') -Raw | ConvertFrom-Json
$elements = @($metadata.elements)
if ($elements.Count -ne 1 -or @($elements[0].filters).Count -ne 1 -or $elements[0].filters[0].filterType -ne 'ABI' -or $elements[0].filters[0].value -ne 'arm64-v8a') {
    throw 'Only the arm64-v8a release variant may be built'
}
$apk = Join-Path $output $elements[0].outputFile
$buildTools = Join-Path $env:ANDROID_HOME 'build-tools\37.0.0'
$badging = & (Join-Path $buildTools 'aapt2.exe') dump badging $apk
if ($LASTEXITCODE -ne 0 -or ($badging -join "`n") -notmatch "package: name='com\.red\.music' versionCode='$code' versionName='$version'") { throw 'Unexpected APK identity' }
$signature = & (Join-Path $buildTools 'apksigner.bat') verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0 -or ($signature -join "`n") -notmatch 'certificate SHA-256 digest: 3eb0f6708904f8ef916c6a2572e394ba981ee25d64861344cf1921ca7ea17975') { throw 'APK signature does not match the established release certificate' }
& (Join-Path $buildTools 'zipalign.exe') -c -P 16 4 $apk
if ($LASTEXITCODE -ne 0) { throw 'APK ZIP alignment failed' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($apk)
$nativeCount = 0
try {
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match 'flutter_assets|libflutter\.so|libapp\.so|key\.properties|\.jks$|\.bks$|\.p12$|\.keystore$|robolectric|test-font') { throw "Unexpected release entry: $($entry.FullName)" }
        if ($entry.FullName -notmatch '^lib/') { continue }
        if ($entry.FullName -notmatch '^lib/arm64-v8a/[^/]+\.so$') { throw 'Non-arm64 native entry' }
        $nativeCount++
        $stream = $entry.Open()
        $memory = [IO.MemoryStream]::new()
        try {
            $stream.CopyTo($memory)
            $bytes = $memory.ToArray()
            if ($bytes.Length -lt 64 -or [BitConverter]::ToUInt32($bytes, 0) -ne 0x464c457f -or $bytes[4] -ne 2 -or $bytes[5] -ne 1 -or [BitConverter]::ToUInt16($bytes, 18) -ne 183) { throw 'Unexpected ELF format or architecture' }
            $programOffset = [BitConverter]::ToUInt64($bytes, 32)
            $entrySize = [BitConverter]::ToUInt16($bytes, 54)
            $count = [BitConverter]::ToUInt16($bytes, 56)
            for ($i = 0; $i -lt $count; $i++) {
                $offset = [int]($programOffset + $i * $entrySize)
                if ($offset + 56 -gt $bytes.Length) { throw 'Truncated ELF headers' }
                if ([BitConverter]::ToUInt32($bytes, $offset) -eq 1 -and [BitConverter]::ToUInt64($bytes, $offset + 48) -lt 16384) { throw "ELF lacks 16KB alignment: $($entry.FullName)" }
            }
        } finally { $stream.Dispose(); $memory.Dispose() }
    }
} finally { $archive.Dispose() }
$delivery = Join-Path $projectRoot "RedMusic_v${version}_arm64-v8a.apk"
$hash = (Get-FileHash -LiteralPath $apk).Hash
if ((Test-Path -LiteralPath $delivery) -and (Get-FileHash -LiteralPath $delivery).Hash -ne $hash) {
    $rollback = Join-Path $projectRoot '.local\rollback'
    New-Item -ItemType Directory -Force -Path $rollback | Out-Null
    $oldHash = (Get-FileHash -LiteralPath $delivery).Hash
    $backup = Join-Path $rollback "Compose-$($oldHash.Substring(0,16)).apk"
    Copy-Item -LiteralPath $delivery -Destination $backup -Force
    if ((Get-FileHash -LiteralPath $backup).Hash -ne $oldHash) { throw 'Compose rollback copy failed' }
}
Copy-Item -LiteralPath $apk -Destination $delivery -Force
if ((Get-FileHash -LiteralPath $delivery).Hash -ne $hash) { throw 'Delivery copy verification failed' }
$badging | Select-String '^package:|^sdkVersion:|^targetSdkVersion:|^native-code:'
$signature | Select-String 'Verified using|certificate SHA-256'
Write-Output "arm64 native libraries: $nativeCount (each checked for 16KB ELF alignment)"
Write-Output "SHA256: $hash"
Write-Output "Verified APK (not installed): $delivery"
