$body=(ConvertFrom-Markdown -Path README.md).Html
$body=$body.Replace('<a href="PortKit-guide.html">illustrated HTML edition</a>','HTML edition')
$nav=foreach($match in [regex]::Matches($body,'<h2 id="([^"]+)">([^<]+)</h2>')){
    '<a href="#'+$match.Groups[1].Value+'">'+$match.Groups[2].Value+'</a>'
}
foreach($match in [regex]::Matches($body,'href="([^"]+)"')){
    $target=$match.Groups[1].Value
    if ($target.StartsWith('http') -or $target.StartsWith('#')) {continue}
    $file,$ln=$target.Split('#')
    if(!(Test-Path -LiteralPath $file)){throw "Missing link $target"}
    if($ln -and [int]$ln.Substring(1) -gt (Get-Content $file).Count){throw "Bad line $target"}
}
foreach($file in $snippets.Keys){
    $png=[Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $PWD $file)))
    $pattern='<p><img src="'+[regex]::Escape($file)+'" alt="([^"]+)" /></p>'
    $match=[regex]::Match($body,$pattern)
    if(!$match.Success){throw "Missing figure $file"}
    $alt=$match.Groups[1].Value
    $figure='<figure><img alt="'+$alt+'" src="data:image/png;base64,'+$png+'"><details><summary>View selectable code</summary><pre><code>'+$snippets[$file]+'</code></pre></details></figure>'
    $body=$body.Replace($match.Value,$figure)
}
$body=$body.Replace('<table>','<div class="table"><table>').Replace('</table>','</table></div>')
$page=@"
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>PortKit · A guided code tour</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#fff;color:#21344a;font:17px/1.66 "Segoe UI",Arial,sans-serif}
nav{position:fixed;inset:0 auto 0 0;width:270px;background:#101c2e;color:#e3eaf6;padding:38px 20px;overflow-y:auto}
nav strong{display:block;font-size:24px;letter-spacing:-.6px;padding-left:10px}
nav small{display:block;color:#62e5cd;letter-spacing:2px;font-weight:700;margin:2px 0 22px 10px}
a{color:#006b71;text-underline-offset:3px;overflow-wrap:anywhere}nav a{display:block;padding:9px 10px;line-height:1.45;color:#c8d7e8;font-size:14px;text-decoration:none;border-radius:6px}
nav a:hover,nav a:focus,nav a.active{background:#243d5a;color:white}
main{margin-left:270px;padding:52px clamp(22px,5vw,100px) 90px}article{max-width:990px;margin:auto}
h1,h2,h3{line-height:1.2;color:#101c2e;letter-spacing:-.025em;text-wrap:balance}
h1{font-size:clamp(36px,4.7vw,62px);margin:0 0 25px}h2{margin:60px 0 22px;padding-top:30px;border-top:2px solid #d9e5ec;font-size:31px;scroll-margin-top:8px}
h3{font-size:22px;margin-top:34px}h1+p{font-size:20px}p,li{max-width:84ch}li{margin:9px 0}code{font: .92em/1.5 Consolas,monospace;background:#eaf1f5;border-radius:4px;padding:1px 4px;overflow-wrap:anywhere}
pre{background:#101c2e;color:#e9f3ff;padding:20px;overflow:auto;border-radius:9px;font-size:15px}pre code{color:inherit;background:none;padding:0}
figure{margin:28px 0 22px;overflow:hidden;border:1px solid #dce6ea;border-radius:10px;break-inside:avoid}
img{width:100%;height:auto;display:block}summary{cursor:pointer;padding:10px 16px;font-weight:600;font-size:14px;color:#006b71;background:#f0f7f8}
details pre{margin:0;border-radius:0}blockquote{margin:24px 0;padding:1px 22px;background:#eaf8f6;border-left:4px solid #008e84}
.table{overflow-x:auto}table{width:100%;border-collapse:collapse;font-size:15px;text-align:left}td,th{padding:11px;border-bottom:1px solid #dce6ea;vertical-align:top}th{background:#eaf1f5}tr:nth-child(even){background:#f7fafc}
@media(max-width:900px){nav{position:static;width:auto;padding:20px;columns:2;column-gap:10px}nav a{break-inside:avoid}nav strong,nav small{column-span:all}main{margin:0;padding:28px 18px}h2{font-size:26px}figure{overflow:auto}img{min-width:690px}}
@media print{nav,details{display:none}main{margin:0;padding:0}body{font-size:11pt}h2,h3{break-after:avoid}h2{margin:20px 0 12px}pre{white-space:pre-wrap}img{min-width:0}figure{break-inside:avoid}tr{break-inside:avoid}}
</style></head>
<body><nav aria-label="Chapters"><strong>PortKit</strong><small>CODE TOUR / 1.2</small>%%NAV%%</nav><main><article>%%CONTENT%%</article></main>
<script>
const links=Array.from(document.querySelectorAll('nav a'))
function markChapter(){
  const current=links.filter(a=>document.getElementById(a.hash.slice(1)).getBoundingClientRect().top<120).pop()||links[0]
  for(const a of links)a.classList.toggle('active',a===current)
}
addEventListener('scroll',markChapter,{passive:true})
markChapter()
</script></body></html>
"@
$page.Replace('%%NAV%%',($nav -join "`n")).Replace('%%CONTENT%%',$body) | Set-Content -Encoding utf8 PortKit-guide.html
