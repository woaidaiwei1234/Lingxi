#requires -Version 7.0
param([string]$Config=(Join-Path $PSScriptRoot 'server.local.json'))
$ErrorActionPreference='Stop';Add-Type -AssemblyName System.Security
$actual=(Resolve-Path -LiteralPath $Config).Path;$settings=Get-Content -LiteralPath $actual -Raw|ConvertFrom-Json;$root=Split-Path $PSScriptRoot -Parent
$runtime=if($settings.runtimeRoot){[IO.Path]::GetFullPath([string]$settings.runtimeRoot,(Split-Path $actual -Parent))}else{Join-Path $root 'server\.runtime'};$port=if($settings.localPort){$settings.localPort}else{18092}
$sealed=[Convert]::FromBase64String([IO.File]::ReadAllText((Join-Path $runtime 'admin.dpapi')).Trim())
$capability=[Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect($sealed,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))
$null=Invoke-RestMethod ('http://127.0.0.1:'+$port+'/admin/shutdown') -Method Post -Headers @{Authorization='Bearer '+$capability} -TimeoutSec 3
for($i=0;$i -lt 50;$i++){Start-Sleep -Milliseconds 100;try{$null=Invoke-RestMethod ('http://127.0.0.1:'+$port+'/health') -TimeoutSec 1}catch{Write-Output 'Prepared server stopped.';exit 0}}
throw 'Shutdown requested but port is still open. Do not start another instance yet.'
