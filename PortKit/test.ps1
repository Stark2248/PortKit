param([switch]$DropOnly)
$ErrorActionPreference = 'Stop'
$cli = if ($IsWindows) { Join-Path $PSScriptRoot 'portkit.cmd' } else { Join-Path $PSScriptRoot 'portkit' }
$jar = Join-Path $PSScriptRoot 'build/portkit.jar'
$classes = Join-Path $PSScriptRoot 'build/test-classes'
$separator = [IO.Path]::PathSeparator
javac --release 21 -cp $jar -d $classes (Join-Path $PSScriptRoot 'tests/DropTest.java')
if ($LASTEXITCODE -ne 0) { throw 'Drop test compilation failed' }
java -cp "$jar$separator$classes" DropTest | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Drop confirmation checks failed' }
if ($DropOnly) { return }
$project = New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ("PortKit test " + [guid]::NewGuid()))
$manifest = Join-Path $project.FullName 'portkit.json'
$file = Join-Path $project.FullName 'application-portkit.properties'
try {
    [IO.File]::WriteAllText($manifest,'["postgres:15432","redis","kafka:19092"]')
    & $cli kit --framework spring-boot --project $project.FullName --save
    if ($LASTEXITCODE -ne 0) { throw 'Export failed' }
    $content = Get-Content -Raw $file
    foreach ($port in 15432,6379,19092) {
        if (!$content.Contains("$port")) { throw "Missing port $port" }
    }
    $redis = & $cli kit redis --project $project.FullName
    if ($LASTEXITCODE -ne 0 -or $redis -notcontains 'REDIS_PORT=6379' -or ($redis -match 'PGPASSWORD')) { throw 'Service filtering failed' }
    & $cli kit redis --framework spring-boot --project $project.FullName --save 2>$null
    if ($LASTEXITCODE -eq 0 -or (Get-Content -Raw $file) -ne $content) { throw 'Export overwrote an existing kit' }
    Write-Output 'CLI integration tests passed.'
} finally {
    if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    Remove-Item -LiteralPath $manifest
    [IO.Directory]::Delete($project.FullName)
}
