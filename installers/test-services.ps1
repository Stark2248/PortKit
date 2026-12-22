param([Parameter(Mandatory)][ValidateSet('mongodb','mysql','rabbitmq','elasticsearch','minio','keycloak','mailpit','localstack','prometheus','grafana')][string[]]$Names)
$ErrorActionPreference='Stop'
$root=Join-Path (Split-Path $PSScriptRoot) 'PortKitMonitor/src/main/resources/templates'
$Names | ForEach-Object -Parallel {
  $id=$_
  $dir=$using:root
  $config=(Get-Content (Join-Path $dir "$id/compose.json") -Raw).Replace('{{port}}','')
  $model=$config | ConvertFrom-Json -AsHashtable
  # Test data is RAM-only. Never attach or delete named Docker volumes.
  $primary=$model.services[$id]
  $path=$primary.volumes[0].Split(':')[1]
  $primary.tmpfs=@($primary.tmpfs | Where-Object {$_}) + @("${path}:mode=1777,size=1g")
  $primary.Remove('volumes')
  $model.Remove('volumes')
  $config=$model | ConvertTo-Json -Depth 20 -Compress
  $project="pktcheck-$id-$([guid]::NewGuid().ToString('N').Substring(0,8))"
  $command=@('compose','-p',$project,'-f','-')
  try {
    $out=$config | docker @command up -d --pull never --wait --wait-timeout 165 2>&1
    if ($LASTEXITCODE) {
      "$id failed: $($out | Select-Object -Last 2)"
      $config | docker @command logs --no-color --tail 15 2>&1 | Select-String 'ERROR|denied|permission|not found|failed|exception|invalid|unknown|fatal' | ForEach-Object { "$_" -replace 'https?://\S+','[URL]' } | Select-Object -Last 3
      return
    }
    $uis=@{mongodb='8081';mysql='80';rabbitmq='15672';elasticsearch='5601';minio='9001';keycloak='8080';mailpit='8025';localstack='4566';prometheus='9090';grafana='3000'}
    $name=if($id -in 'mongodb','mysql','elasticsearch'){"$id-ui"}else{$id}
    $addr=($config | docker @command port $name $uis[$id])
    $path=if($id -eq 'localstack'){'/_localstack/health'}else{'/'}
    $status=0
    for($i=0;$i -lt 36;$i++){
      try { $res=Invoke-WebRequest "http://$addr$path" -SkipHttpErrorCheck -TimeoutSec 4; $status=$res.StatusCode; if($status -in 200,401,403) {break} } catch {}
      Start-Sleep -Seconds 2
    }
    "$id healthy, UI HTTP $status"
  } finally {
    $config | docker @command down --timeout 10 2>&1 | Out-Null
    if($LASTEXITCODE){"Cleanup failed $project"}
  }
} -ThrottleLimit 2
