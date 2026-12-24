$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force -Path build/classes | Out-Null
    javac --release 21 -encoding UTF-8 -d build/classes src/PortKit.java
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    $jar = Get-Command jar -CommandType Application -ErrorAction SilentlyContinue
    if ($jar) { $jarPath = $jar.Source }
    else {
        # Oracle's javapath may expose javac but omit jar. Read the compiler's
        # JDK settings directly: Windows PowerShell 5.1 treats 2>&1 as errors.
        $probe = New-Object System.Diagnostics.ProcessStartInfo
        $probe.FileName = (Get-Command javac -CommandType Application).Source
        $probe.Arguments = '-J-XshowSettings:properties -version'
        $probe.UseShellExecute = $false
        $probe.RedirectStandardError = $true
        $probe.CreateNoWindow = $true
        $process = [System.Diagnostics.Process]::Start($probe)
        try {
            $settings = $process.StandardError.ReadToEnd()
            $process.WaitForExit()
            if ($process.ExitCode -ne 0 -or $settings -notmatch '(?m)^\s*java\.home = (.+)$') {
                throw 'Cannot locate the compiler JDK. Add the JDK 21 bin directory to PATH.'
            }
            $jarName = if ($env:OS -eq 'Windows_NT') { 'jar.exe' } else { 'jar' }
            $jarPath = Join-Path $Matches[1].Trim() "bin/$jarName"
            if (!(Test-Path -LiteralPath $jarPath -PathType Leaf)) { throw "JDK packaging tool missing: $jarPath" }
        } finally { $process.Dispose() }
    }
    & $jarPath --create --file build/portkit.jar --main-class PortKit -C build/classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR creation failed' }
} finally { Pop-Location }
