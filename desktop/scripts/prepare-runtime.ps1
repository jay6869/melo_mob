$ErrorActionPreference = 'Stop'
$desktopRoot = Split-Path -Parent $PSScriptRoot
$workspaceRoot = Split-Path -Parent $desktopRoot
$lockPath = Join-Path $desktopRoot 'resources/runtime-lock.json'
$runtimeLock = Get-Content -LiteralPath $lockPath -Raw | ConvertFrom-Json
$runtimeTarget = Join-Path $desktopRoot 'resources/java'
if (Test-Path -LiteralPath (Join-Path $runtimeTarget 'bin/java.exe')) {
    Write-Output 'Bundled Java runtime is already present.'
    exit 0
}
$cacheDirectory = Join-Path $workspaceRoot '.tools/runtime-download'
New-Item -ItemType Directory -Path $cacheDirectory -Force | Out-Null
$archivePath = Join-Path $cacheDirectory 'runtime.zip'
Invoke-WebRequest -Uri $runtimeLock.url -OutFile $archivePath
if ((Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $runtimeLock.sha256) {
    throw 'Java runtime checksum did not match the pinned release.'
}
Expand-Archive -LiteralPath $archivePath -DestinationPath $cacheDirectory -Force
$extractedRoot = Get-ChildItem -LiteralPath $cacheDirectory -Directory | Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin/java.exe') } | Select-Object -First 1
if (-not $extractedRoot) { throw 'The runtime archive has no Java executable.' }
New-Item -ItemType Directory -Path $runtimeTarget -Force | Out-Null
Get-ChildItem -LiteralPath $extractedRoot.FullName | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $runtimeTarget -Recurse -Force }
Write-Output 'Verified Java runtime is ready.'
