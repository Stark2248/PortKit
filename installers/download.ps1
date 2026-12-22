$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force "$PSScriptRoot/cache" | Out-Null
$wix = "$PSScriptRoot/cache/wix.zip"
if (!(Test-Path $wix)) {
    curl.exe -fsSL --retry 2 -o $wix https://api.nuget.org/v3-flatcontainer/wix/3.14.1/wix.3.14.1.nupkg
}
if ((Get-FileHash $wix).Hash -ne '15D50463C73DCE31FBEA5440AC33AF47E92D54D4188166D207E9E39577B8FE0F') {
    throw 'WiX package checksum failed.'
}
$pins = Get-Content -Raw "$PSScriptRoot/runtimes.json" | ConvertFrom-Json
foreach ($entry in $pins.PSObject.Properties) {
    $os, $arch = $entry.Name.Split('-')
    $version = if ($entry.Name -eq 'windows-aarch64') { '21.0.12.1_1' } else { '21.0.13.1_2' }
    $ext = if ($os -eq 'windows') { 'zip' } else { 'tar.gz' }
    $release = $version.Replace('_','%2B')
    $url = "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-$release/OpenJDK21U-jre_${arch}_${os}_hotspot_$version.$ext"
    $dest = "$PSScriptRoot/cache/$($entry.Name).$ext"
    if (!(Test-Path -LiteralPath $dest) -or (Get-FileHash $dest).Hash -ne $entry.Value) {
        curl.exe --fail --silent --show-error --location --retry 2 --max-time 180 --output $dest $url
        if ($LASTEXITCODE -or (Get-FileHash $dest).Hash -ne $entry.Value) { throw "Runtime download or checksum failed for $os $arch" }
    }
    Write-Output "Verified $os $arch"
}
