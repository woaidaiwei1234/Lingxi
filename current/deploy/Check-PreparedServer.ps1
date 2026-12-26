#requires -Version 7.0
param([string]$Config=(Join-Path $PSScriptRoot 'server.local.json'))
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
if(!(Test-Path -LiteralPath $Config)){throw 'Copy server.example.json to server.local.json and set the target server runtimes first.'}
$configPath=(Resolve-Path -LiteralPath $Config).Path;$settings=Get-Content -LiteralPath $configPath -Raw|ConvertFrom-Json
$base=Split-Path $configPath -Parent
$node=if($settings.nodeExecutable){[IO.Path]::GetFullPath([string]$settings.nodeExecutable,$base)}else{(Get-Command node -ErrorAction Stop).Source}
$python=if($settings.pythonExecutable){[IO.Path]::GetFullPath([string]$settings.pythonExecutable,$base)}else{Join-Path $root 'voice\.venv\Scripts\python.exe'}
$models=if($settings.modelRoot){[IO.Path]::GetFullPath([string]$settings.modelRoot,$base)}else{Join-Path $root 'voice\models'}
if(!(Test-Path -LiteralPath $node)-or !(Test-Path -LiteralPath $python)){throw 'Configured Node or Python executable is missing.'}
if(!(Test-Path -LiteralPath (Join-Path $models 'vosk-model-small-cn-0.22'))){throw 'Base ASR program model is missing.'}
$env:LINGXI_CONFIG=$configPath;$env:PYTHONPATH=Join-Path $root 'voice\deps';$env:PYTHONUTF8='1'
$null=& $node -e "require(process.argv[1]).load()" (Join-Path $root 'server\runtime-config.cjs');if($LASTEXITCODE -ne 0){throw 'Server configuration validation failed.'}
& $python -c 'import importlib.metadata as m, json; print(json.dumps({x:m.version(x) for x in ["av","edge-tts","vosk","sherpa-onnx","soundfile","numpy"]}))'
if($LASTEXITCODE -ne 0){throw 'Voice runtime dependencies are incomplete.'}
Write-Output 'Prepared Windows server dependencies and configuration checked. This does not test LAN, credentials or real speech.'
