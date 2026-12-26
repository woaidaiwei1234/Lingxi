param([string]$AndroidRoot=(Join-Path $PSScriptRoot 'android'))
$ErrorActionPreference='Stop'
$manifest=Join-Path $AndroidRoot 'AndroidManifest.xml'
$version=& (Join-Path $PSScriptRoot 'Get-AppVersion.ps1') -ManifestPath $manifest
# Preparation is synchronization, not a migration from a historical release.
# Manifest metadata and Java sources must never be rewritten by this step.
$web=Join-Path $AndroidRoot 'web'
$www=Join-Path $AndroidRoot 'assets\www'
$mapping=[ordered]@{
    'ui-shell.js'='ui-shell.js'; 'call-ui.js'='call-ui.js'; 'call-ui.css'='call-ui.css'
    'iot-panel.js'='iot-panel.js'; 'iot-panel.css'='iot-panel.css'
    'hand-tracker.js'='hand-tracker.js'; 'phone-bootstrap.js'='phone-bootstrap.js'
    'phone-mic.js'='mic.js'; 'phone-voice.js'='voice.js'
    'phone.css'='phone.css'; 'ui-v062.css'='ui-v062.css'
    'experience.css'='experience.css'; 'experience.js'='experience.js'
    'appearance.css'='appearance.css'; 'appearance.js'='appearance.js'
    'native-ime.js'='native-ime.js'
    'oobe-auth.css'='oobe-auth.css'; 'oobe-auth.js'='oobe-auth.js'
    'interaction-engine.css'='interaction-engine.css'; 'interaction-engine.js'='interaction-engine.js'
    'landscape.css'='landscape.css'; 'landscape.js'='landscape.js'
    'button-themes.css'='button-themes.css'; 'button-themes.js'='button-themes.js'
}
# Preflight everything before copying; do not leave a partially synced UI.
foreach($name in $mapping.Keys){if(-not (Test-Path -LiteralPath (Join-Path $web $name) -PathType Leaf)){throw "Missing Web source: $name"}}
if(-not (Test-Path -LiteralPath $www -PathType Container)){throw 'Missing packaged Web directory.'}
$index=[System.IO.File]::ReadAllText((Join-Path $www 'index.html'))
if(-not $index.Contains('/call-ui.css') -or -not $index.Contains('/call-ui.js')){throw 'Packaged index must include call-ui.css and call-ui.js; review markup before building.'}
foreach($name in $mapping.Keys){Copy-Item -LiteralPath (Join-Path $web $name) -Destination (Join-Path $www $mapping[$name]) -Force}
Write-Output ('Call UI synchronized; Manifest preserved at '+$version.Name+' / code'+$version.Code+'.')
