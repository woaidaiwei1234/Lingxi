#requires -Version 7.0
param([string]$Config=(Join-Path $PSScriptRoot 'server.local.json'))
$ErrorActionPreference='Stop'
& (Join-Path $PSScriptRoot 'Check-PreparedServer.ps1') -Config $Config
$root=Split-Path $PSScriptRoot -Parent;$actual=(Resolve-Path -LiteralPath $Config).Path;$settings=Get-Content -LiteralPath $actual -Raw|ConvertFrom-Json
$base=Split-Path $actual -Parent;$node=if($settings.nodeExecutable){[IO.Path]::GetFullPath([string]$settings.nodeExecutable,$base)}else{(Get-Command node).Source}
$runtime=if($settings.runtimeRoot){[IO.Path]::GetFullPath([string]$settings.runtimeRoot,$base)}else{Join-Path $root 'server\.runtime'}
$port=if($settings.localPort){$settings.localPort}else{18092}
if(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue){throw 'The configured local port is occupied. Stop the current version before switching releases.'}
New-Item -ItemType Directory -Path $runtime,(Join-Path $root 'temp') -Force|Out-Null
$env:LINGXI_CONFIG=$actual;$env:PYTHONUTF8='1';$env:TEMP=Join-Path $root 'temp';$env:TMP=$env:TEMP
$process=Start-Process -FilePath $node -ArgumentList @(('"'+(Join-Path $root 'server\main.cjs')+'"')) -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtime 'server.log') -RedirectStandardError (Join-Path $runtime 'server-error.log')
for($i=0;$i -lt 90;$i++){$process.Refresh();if($process.HasExited){throw 'Server startup failed; inspect project runtime logs locally.'};try{$health=Invoke-RestMethod ('http://127.0.0.1:'+$port+'/health') -TimeoutSec 1;if($health.mode -eq 'generative'){Write-Output 'Prepared server ready. No phone microphone was started.';exit 0}}catch{};Start-Sleep -Milliseconds 500}
throw 'Speech models did not become ready in time. Check dependency and model paths.'
