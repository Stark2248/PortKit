#!/usr/bin/env pwsh
param([string[]]$Targets)
$ErrorActionPreference = 'Stop'
$onWindows = ($PSVersionTable.PSEdition -eq 'Desktop') -or $IsWindows
$python = if ($onWindows) {
    'python'
} elseif (Get-Command python3 -CommandType Application -ErrorAction SilentlyContinue) {
    'python3'
} else {
    'python'
}

Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force cache | Out-Null
    $pins = Get-Content -Raw (Join-Path $PSScriptRoot 'runtimes.json') | ConvertFrom-Json
    if (-not $Targets) {
        $Targets = @($pins.PSObject.Properties.Name | Where-Object { $onWindows -or $_ -notlike 'windows-*' })
    }
    & (Join-Path $PSScriptRoot 'download.ps1') -Targets $Targets
    & (Join-Path $PSScriptRoot 'compile.ps1')
    Copy-Item cache/monitor-1.0.jar cache/base-1.2.2.jar -Force
    Copy-Item ../PortKit/build/portkit.jar cache/base-cli.jar -Force
    & $python (Join-Path $PSScriptRoot 'build.py') @Targets
    if ($LASTEXITCODE) { throw 'Packaging failed' }
} finally { Pop-Location }
