# Regenerate the annotated code images and the offline guide with PowerShell 7 on Windows.
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
Add-Type -AssemblyName System.Drawing
$java='PortKitMonitor/src/main/java/local/portkit'
$ui='PortKitMonitor/ui/src'
$snippets=@{}
function New-CodeFigure($name,$path,$first,$last,$focus,$caption) {
    $source=Get-Content -LiteralPath $path
    $lines=$source[($first-1)..($last-1)]
    $indent=($lines | Where-Object {$_.Trim()} | ForEach-Object {$_.Length-$_.TrimStart().Length} | Measure-Object -Minimum).Minimum
    $lines=@($lines | ForEach-Object {if($_.Trim()){$_.Substring($indent)}else{''}})
    $length=($lines | ForEach-Object {$_.Length} | Measure-Object -Maximum).Maximum
    $width=1680
    $size=[math]::Min(31,[math]::Floor(1510/($length*0.55)))
    $row=[int]($size*1.55)
    $height=187+$lines.Count*$row
    $bmp=[Drawing.Bitmap]::new($width,$height)
    $g=[Drawing.Graphics]::FromImage($bmp)
    $g.TextRenderingHint='AntiAliasGridFit'
    $fmt=[Drawing.StringFormat]::GenericTypographic
    $mono=[Drawing.Font]::new('Consolas',$size,0,2)
    $head=[Drawing.Font]::new('Segoe UI',29,1,2)
    $label=[Drawing.Font]::new('Consolas',24,0,2)
    $brush=@{}
    foreach($c in '101C2E','192B43','284664','62E5CD','ADBFD6','EBF3FF','F5BD7A','C9ADFF','8AD1FF','A8E3A3'){
       $brush[$c]=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#'+$c))
    }
    $g.Clear($brush['101C2E'].Color)
    $g.FillRectangle($brush['192B43'],0,0,$width,75)
    $g.DrawString($name.Substring(0,2),$head,$brush['62E5CD'],34,16,$fmt)
    $g.DrawString((Split-Path $path -Leaf),$head,$brush['EBF3FF'],112,16,$fmt)
    $g.DrawString("LINES  $first – $last",$label,$brush['ADBFD6'],1430,24,$fmt)
    $cell=$g.MeasureString('0000000000',$mono,2000,$fmt).Width/10
    $pattern='//.*$|"[^"]*"|''[^'']*''|@[a-zA-Z]+|\b(?:var|private|public|boolean|static|void|if|else|try|catch|finally|return|new|throw|throws|function|async|await|const|let|true|false|int|long|for|case|switch|null)\b|\b\d+\b|\b\w+(?=\()'
    for($i=0;$i -lt $lines.Count;$i++){
        $line=$lines[$i]; $y=93+$i*$row; $no=$first+$i
        $color='ADBFD6'
        if($focus -contains $no){
            $g.FillRectangle($brush['284664'],0,$y-5,$width,$row)
            $g.FillRectangle($brush['62E5CD'],0,$y-5,7,$row)
            $color='62E5CD'
        }
        $g.DrawString(('{0,3}' -f $no),$mono,$brush[$color],24,$y,$fmt)
        $pos=0
        foreach($m in [regex]::Matches($line,$pattern)){
            if($m.Index -gt $pos){$g.DrawString($line.Substring($pos,$m.Index-$pos),$mono,$brush['EBF3FF'],(112+$pos*$cell),$y,$fmt)}
            $ink=switch -Regex ($m.Value){
                '^["'']' {'A8E3A3';break}
                '^//' {'ADBFD6';break}
                '^[0-9@]' {'F5BD7A';break}
                default {if($line.Substring($m.Index+$m.Length).StartsWith('(')){'8AD1FF'}else{'C9ADFF'}}
            }
            $g.DrawString($m.Value,$mono,$brush[$ink],(112+$m.Index*$cell),$y,$fmt)
            $pos=$m.Index+$m.Length
        }
        if($pos -lt $line.Length){$g.DrawString($line.Substring($pos),$mono,$brush['EBF3FF'],(112+$pos*$cell),$y,$fmt)}
    }
    $g.DrawString('READ  /',$label,$brush['62E5CD'],34,($height-57),$fmt)
    $g.DrawString($caption,$head,$brush['EBF3FF'],167,($height-65),$fmt)
    $file="docs/code/$name.png"
    $bmp.Save((Join-Path $PWD $file),[Drawing.Imaging.ImageFormat]::Png)
    $snippets[$file]=[Net.WebUtility]::HtmlEncode(($lines -join "`n"))
    $g.Dispose();$bmp.Dispose();$mono.Dispose();$head.Dispose();$label.Dispose()
    foreach($b in $brush.Values){$b.Dispose()}
}
New-CodeFigure '01-start' "$java/Application.java" 21 26 @(21,25) 'The launcher starts or reuses a process. Spring Boot serves the app.'
New-CodeFigure '02-react' "$ui/hooks/useServerSetup.js" 42 60 @(48,50,53) 'Send the request, show the kit and refresh the dashboard.'
New-CodeFigure '03-controller' "$java/rest/ServerController.java" 40 58 @(42,52,57) 'Create starts a service. Kit only builds the preview.'
New-CodeFigure '04-provision' "$java/service/ProvisioningService.java" 120 127 @(122,125,126) 'Check the host port before asking Docker to start the server.'
New-CodeFigure '05-postgres' 'PortKitMonitor/src/main/resources/templates/postgres/compose.json' 7 13 @(9,12) 'Line 9 maps the port. Line 12 mounts the database files.'
New-CodeFigure '06-docker' "$java/integration/DockerClient.java" 31 43 @(34,38,40) 'Compose reads the generated configuration through standard input.'
New-CodeFigure '07-yaml' "$java/service/Templates.java" 76 88 @(80,84,85) 'Each dotted property becomes a path in the YAML tree.'
New-CodeFigure '08-cli' 'PortKit/src/PortKit.java' 25 33 @(26,29,32) 'The Java CLI sends HTTP requests to the same local API.'
New-CodeFigure '09-idle' "$java/service/IdleTimer.java" 14 22 @(17,19,20) 'An open connection or a changed receive counter resets the timer.'
New-CodeFigure '10-drop' "$java/service/ServerService.java" 180 194 @(185,191,194) 'Only a verified volume can reach the separate volume removal step.'
New-CodeFigure '11-update' "$java/service/UpdateService.java" 78 87 @(81,82,83,84) 'Verify the signature before reading the release metadata.'
New-CodeFigure '12-rollback' "$java/launcher/MonitorLauncher.java" 99 110 @(101,104,108) 'Start the trial before selecting it as the active release.'
if (Test-Path docs/render.ps1) { . ./docs/render.ps1 }
} finally { Pop-Location }
