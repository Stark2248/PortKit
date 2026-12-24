#!/usr/bin/env pwsh
param([switch]$Offline)
$ErrorActionPreference = 'Stop'
$onWindows = ($PSVersionTable.PSEdition -eq 'Desktop') -or $IsWindows
$npm = if ($onWindows) { 'npm.cmd' } else { 'npm' }
$mvn = if ($onWindows) { 'mvn.cmd' } else { 'mvn' }

Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force cache,dist | Out-Null
    $root = Split-Path -Parent $PSScriptRoot
    $ui = Join-Path $root 'PortKitMonitor/ui'
    & (Join-Path $root 'PortKit/build.ps1')
    & $npm --prefix $ui test
    if ($LASTEXITCODE) { throw 'React tests failed' }
    & $npm --prefix $ui run build
    if ($LASTEXITCODE) { throw 'Dashboard build failed' }
    # Use a fresh staging project so an open development monitor can keep running.
    $build = Join-Path 'cache' "build-$([guid]::NewGuid())"
    New-Item -ItemType Directory -Path $build | Out-Null
    Copy-Item (Join-Path $root 'PortKitMonitor/pom.xml') (Join-Path $build 'pom.xml')
    Copy-Item -Recurse (Join-Path $root 'PortKitMonitor/src') (Join-Path $build 'src')
    $mavenOptions = @()
    if ($Offline) { $mavenOptions += '-o' }
    & $mvn @mavenOptions -q -f (Join-Path $build 'pom.xml') package
    if ($LASTEXITCODE) { throw 'Monitor build failed' }
    Copy-Item (Join-Path $build 'target/monitor-1.0.jar') cache/monitor-1.0.jar
} finally { Pop-Location }
