param([string]$ManifestPath=(Join-Path $PSScriptRoot 'android\AndroidManifest.xml'))
$ErrorActionPreference='Stop'
[xml]$manifest=[System.IO.File]::ReadAllText($ManifestPath)
$ns='http://schemas.android.com/apk/res/android'
$name=$manifest.DocumentElement.GetAttribute('versionName',$ns)
$code=$manifest.DocumentElement.GetAttribute('versionCode',$ns)
if($name -notmatch '^\d+\.\d+\.\d+(?:[-.][A-Za-z0-9]+)*$' -or $code -notmatch '^[1-9]\d*$' -or [long]$code -gt [int]::MaxValue){throw 'Manifest must have a safe versionName and positive Android versionCode.'}
[pscustomobject]@{Name=$name;Code=[int]$code}
