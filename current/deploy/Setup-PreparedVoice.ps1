#requires -Version 7.0
param([string]$Config=(Join-Path $PSScriptRoot 'server.local.json'),[switch]$EnhancedAsr)
$ErrorActionPreference='Stop';$root=Split-Path $PSScriptRoot -Parent
$settings=Get-Content -LiteralPath $Config -Raw|ConvertFrom-Json
if(!$settings.basePythonExecutable){throw 'Set basePythonExecutable to a Python3.12+ runtime on the target server.'}
$env:TEMP=Join-Path $root 'temp';$env:TMP=$env:TEMP;$env:PIP_CACHE_DIR=Join-Path $root 'cache\pip'
New-Item -ItemType Directory -Path $env:TEMP,$env:PIP_CACHE_DIR -Force|Out-Null
$venv=Join-Path $root 'voice\.venv';if(!(Test-Path -LiteralPath $venv)){& $settings.basePythonExecutable -m venv $venv;if($LASTEXITCODE -ne 0){throw 'Voice environment creation failed'}}
$python=Join-Path $venv 'Scripts\python.exe'; & $python -m pip install --index-url https://pypi.org/simple -r (Join-Path $root 'voice\requirements.txt') --disable-pip-version-check
if($LASTEXITCODE -ne 0){throw 'Voice dependency installation failed'}
& $python (Join-Path $root 'voice\prepare.py');if($LASTEXITCODE -ne 0){throw 'Base program model preparation failed'}
if($EnhancedAsr){& $python (Join-Path $root 'voice\install_sensevoice.py');if($LASTEXITCODE -ne 0){throw 'Enhanced ASR model preparation failed'}}
Write-Output 'Voice setup finished. Set pythonExecutable/modelRoot to these prepared locations.'
