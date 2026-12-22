param(
    [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
    [Parameter(Mandatory)][ValidateLength(1,2000)][string]$Notes,
    [string]$PublishTo,
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
if ($PublishTo) {
    $PublishTo = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($PublishTo)
}
Push-Location $PSScriptRoot
try {
    if ([version]$Version -le [version]'1.2.2') { throw 'Use a version newer than the 1.2.2 installer.' }
    if (Test-Path "dist/PortKit-$Version.portkit") { throw 'Release already exists. Choose a new version.' }
    & ./compile.ps1 -Offline:$Offline
    node ./sign.mjs $Version $Notes
    if ($LASTEXITCODE) { throw 'Release signing failed.' }
    $artifact = Get-Item "dist/PortKit-$Version.portkit"
    if ($PublishTo) {
        [IO.Directory]::CreateDirectory($PublishTo) | Out-Null
        $destination = Join-Path $PublishTo $artifact.Name
        $temporary = "$destination.$([guid]::NewGuid()).part"
        [IO.File]::Copy($artifact.FullName, $temporary, $false)
        [IO.File]::Move($temporary, $destination)
        Write-Output "Published $destination"
    }
    $artifact
} finally { Pop-Location }
