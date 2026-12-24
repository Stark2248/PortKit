#!/usr/bin/env pwsh
$ErrorActionPreference = 'Stop'
$onWindows = ($PSVersionTable.PSEdition -eq 'Desktop') -or $IsWindows
$exe = if ($onWindows) { '.exe' } else { '' }

function Find-JdkTool([string]$name) {
    $fileName = "$name$exe"
    if ($env:JAVA_HOME) {
        $candidate = Join-Path (Join-Path $env:JAVA_HOME 'bin') $fileName
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }
    $tool = Get-Command $fileName -CommandType Application -ErrorAction SilentlyContinue
    if ($tool) { return $tool.Source }
    return $null
}

Push-Location $PSScriptRoot
try {
    $javac = Find-JdkTool 'javac'
    if (-not $javac) { throw 'Cannot locate javac. Install JDK 21 or set JAVA_HOME.' }
    $jarPath = Find-JdkTool 'jar'
    if (-not $jarPath) {
        # Oracle's Windows javapath may expose javac but omit jar. Read the
        # compiler's JDK settings directly: Windows PowerShell 5.1 treats
        # 2>&1 as errors.
        $probe = New-Object System.Diagnostics.ProcessStartInfo
        $probe.FileName = $javac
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
            $jarPath = Join-Path (Join-Path $Matches[1].Trim() 'bin') "jar$exe"
            if (!(Test-Path -LiteralPath $jarPath -PathType Leaf)) { throw "JDK packaging tool missing: $jarPath" }
        } finally { $process.Dispose() }
    }
    New-Item -ItemType Directory -Force -Path build/classes | Out-Null
    & $javac --release 21 -encoding UTF-8 -d build/classes src/PortKit.java
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    & $jarPath --create --file build/portkit.jar --main-class PortKit -C build/classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR creation failed' }
} finally { Pop-Location }
