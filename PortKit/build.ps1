$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force -Path build/classes | Out-Null
    javac --release 21 -encoding UTF-8 -d build/classes src/PortKit.java
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    $jar = Get-Command jar -ErrorAction SilentlyContinue
    if ($jar) { $jarPath = $jar.Source }
    else {
        $homeLine = java -XshowSettings:properties -version 2>&1 | Select-String 'java.home = '
        $jarPath = Join-Path ($homeLine.ToString().Split('=',2)[1].Trim()) 'bin/jar.exe'
    }
    & $jarPath --create --file build/portkit.jar --main-class PortKit -C build/classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR creation failed' }
} finally { Pop-Location }
