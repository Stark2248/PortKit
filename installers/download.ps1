#!/usr/bin/env pwsh
param([string[]]$Targets)
$ErrorActionPreference = 'Stop'
$onWindows = ($PSVersionTable.PSEdition -eq 'Desktop') -or $IsWindows
$curl = if ($onWindows) { 'curl.exe' } else { 'curl' }
$cache = Join-Path $PSScriptRoot 'cache'
New-Item -ItemType Directory -Force $cache | Out-Null
$pins = Get-Content -Raw (Join-Path $PSScriptRoot 'runtimes.json') | ConvertFrom-Json
$names = if ($Targets) { $Targets } else { @($pins.PSObject.Properties.Name) }
if (@($names | Where-Object { $_ -like 'windows-*' }).Count -gt 0) {
    $wix = Join-Path $cache 'wix.zip'
    if (!(Test-Path -LiteralPath $wix)) {
        & $curl -fsSL --retry 2 -o $wix https://api.nuget.org/v3-flatcontainer/wix/3.14.1/wix.3.14.1.nupkg
        if ($LASTEXITCODE) { throw 'WiX download failed.' }
    }
    if ((Get-FileHash -LiteralPath $wix).Hash -ne '15D50463C73DCE31FBEA5440AC33AF47E92D54D4188166D207E9E39577B8FE0F') {
        throw 'WiX package checksum failed.'
    }
}
foreach ($name in $names) {
    $entry = $pins.PSObject.Properties[$name]
    if (-not $entry) { throw "Unknown runtime target: $name" }
    $os, $arch = $name.Split('-')
    $version = if ($name -eq 'windows-aarch64') { '21.0.12.1_1' } else { '21.0.13.1_2' }
    $ext = if ($os -eq 'windows') { 'zip' } else { 'tar.gz' }
    $release = $version.Replace('_','%2B')
    $url = "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-$release/OpenJDK21U-jre_${arch}_${os}_hotspot_$version.$ext"
    $dest = Join-Path $cache "$name.$ext"
    if (!(Test-Path -LiteralPath $dest) -or (Get-FileHash -LiteralPath $dest).Hash -ne $entry.Value) {
        & $curl --fail --silent --show-error --location --retry 2 --max-time 180 --output $dest $url
        if ($LASTEXITCODE -or (Get-FileHash -LiteralPath $dest).Hash -ne $entry.Value) { throw "Runtime download or checksum failed for $os $arch" }
    }
    Write-Output "Verified $os $arch"
}
