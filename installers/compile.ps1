param([switch]$Offline)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force cache,dist | Out-Null
& ../PortKit/build.ps1
npm.cmd --prefix ../PortKitMonitor/ui test
if ($LASTEXITCODE) { throw 'React tests failed' }
npm.cmd --prefix ../PortKitMonitor/ui run build
if ($LASTEXITCODE) { throw 'Dashboard build failed' }
# Use a fresh staging project so an open development monitor can keep running.
$build = New-Item -ItemType Directory -Path "cache/build-$([guid]::NewGuid())"
Copy-Item ../PortKitMonitor/pom.xml $build.FullName
Copy-Item -Recurse ../PortKitMonitor/src $build.FullName
$mavenOptions = @()
if ($Offline) { $mavenOptions += '-o' }
mvn.cmd @mavenOptions -q -f "$($build.FullName)/pom.xml" package
if ($LASTEXITCODE) { throw 'Monitor build failed' }
Copy-Item "$($build.FullName)/target/monitor-1.0.jar" cache/monitor-1.0.jar
