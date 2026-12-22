$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
& ./download.ps1
& ./compile.ps1
Copy-Item cache/monitor-1.0.jar cache/base-1.2.2.jar
Copy-Item ../PortKit/build/portkit.jar cache/base-cli.jar
python build.py
if ($LASTEXITCODE) { throw 'Packaging failed' }
