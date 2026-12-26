param([string]$BuildDirectory='build',[string]$OutputDirectory='outputs',
 [string]$ToolchainRoot=$env:LINGXI_ANDROID_TOOLS,
 [string]$SigningKeyStore='', [switch]$Release, [string]$PythonExecutable='', [switch]$SideBySide)
$ErrorActionPreference='Stop'
if($SideBySide -and !$Release){throw 'SideBySide requires -Release'}
$uiRoot=$PSScriptRoot
if(!$ToolchainRoot){$ToolchainRoot=Join-Path $PSScriptRoot '..\..\toolchain'}
$ToolchainRoot=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($ToolchainRoot)
if(!(Test-Path -LiteralPath (Join-Path $ToolchainRoot 'tools.json') -PathType Leaf)){
 throw 'Missing Android tools.json. Set -ToolchainRoot or LINGXI_ANDROID_TOOLS. See docs/1.0.33.md.'
}
Set-Location -LiteralPath $PSScriptRoot
$projectRoot='android'
$appVersion=& (Join-Path $PSScriptRoot 'Get-AppVersion.ps1')
& (Join-Path $PSScriptRoot 'Prepare-Call.ps1')
$tools=Get-Content -LiteralPath (Join-Path $ToolchainRoot 'tools.json') -Raw | ConvertFrom-Json
if(!$Release -and !$SigningKeyStore){$SigningKeyStore=Join-Path $ToolchainRoot 'lingxi-development.keystore'}
$env:TEMP=Join-Path $uiRoot 'temp';$env:TMP=$env:TEMP
New-Item -ItemType Directory -Path $env:TEMP -Force|Out-Null
$env:JAVA_TOOL_OPTIONS='-Djava.io.tmpdir=temp'
$env:JAVA_HOME=$tools.jdk
$env:PATH=(Join-Path $tools.jdk 'bin')+';'+$env:PATH
function CheckUiBuild($name){if($LASTEXITCODE -ne 0){throw ($name+' failed')}}
$build=$BuildDirectory
$outputLabel=''
$manifest=Join-Path $projectRoot 'AndroidManifest.xml'
$excludedClasses=@()
if($Release){
 $outputLabel='-release'
 $build=Join-Path $BuildDirectory ('release-'+[Guid]::NewGuid().ToString('N'))
 New-Item -ItemType Directory -Path $build -Force | Out-Null
 $manifest=(Join-Path $build 'AndroidManifest.xml')
 $androidNs='http://schemas.android.com/apk/res/android'
 $manifestDocument=[xml](Get-Content -LiteralPath (Join-Path $projectRoot 'AndroidManifest.xml') -Raw -Encoding utf8)
 [void]$manifestDocument.manifest.application.SetAttribute('debuggable',$androidNs,'false')
 foreach($instrumentation in @($manifestDocument.SelectNodes('/manifest/instrumentation'))){
   $component=$instrumentation.GetAttribute('name',$androidNs)
   $excludedClasses+=($component.Split('.')[-1]+'.java')
   [void]$manifestDocument.manifest.RemoveChild($instrumentation)
 }
 if($SideBySide){
   $outputLabel='-next-release'
   $sourceId=$manifestDocument.DocumentElement.GetAttribute('package')
   if($sourceId -ne 'cn.lingxi.companion'){throw 'Unexpected base application ID'}
   $nextId=$sourceId+'.next'
   # Preserve Java and JNI names while using independent app data and Android actions.
   $manifestDocument.DocumentElement.SetAttribute('package',$nextId)
   $app=$manifestDocument.SelectSingleNode('/manifest/application')
   [void]$app.SetAttribute('label',$androidNs,'灵犀新版')
   foreach($node in $app.SelectNodes('activity | receiver | service | provider')){
     $name=$node.GetAttribute('name',$androidNs)
     if($name.StartsWith('.')){[void]$node.SetAttribute('name',$androidNs,($sourceId+$name))}
     if($node.HasAttribute('label',$androidNs)){
       [void]$node.SetAttribute('label',$androidNs,($node.GetAttribute('label',$androidNs)+'（新版）'))
     }
   }
   # The USB-managed edition is never a launcher or an automatic boot guard.
   foreach($node in $app.SelectNodes('receiver | service')){
     if($node.GetAttribute('name',$androidNs) -in @(($sourceId+'.KioskGuardService'),($sourceId+'.KioskBootReceiver'))){
       [void]$node.SetAttribute('enabled',$androidNs,'false')
       [void]$node.SetAttribute('exported',$androidNs,'false')
     }
   }
   foreach($category in @($app.SelectNodes('activity/intent-filter/category'))){
     if($category.GetAttribute('name',$androidNs) -eq 'android.intent.category.HOME'){
       [void]$category.ParentNode.ParentNode.RemoveChild($category.ParentNode)
     }
   }
   foreach($action in $app.SelectNodes('receiver/intent-filter/action')){
     if($action.GetAttribute('name',$androidNs) -eq 'cn.lingxi.MAINTENANCE'){
       [void]$action.SetAttribute('name',$androidNs,($nextId+'.MAINTENANCE'))
     }
   }
 }
 $manifestDocument.Save($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($manifest))
}
$classes=Join-Path $build 'classes'
$dex=Join-Path $build 'dex'
New-Item -ItemType Directory -Path $build,$classes,$dex -Force | Out-Null
$resources=Join-Path $build 'resources.zip'
& (Join-Path $tools.buildTools 'aapt2.exe') compile --dir (Join-Path $projectRoot 'res') -o $resources
CheckUiBuild 'Compile resources'
$base=Join-Path $build 'base.apk'
& (Join-Path $tools.buildTools 'aapt2.exe') link --auto-add-overlay -I $tools.androidJar --manifest $manifest -A (Join-Path $projectRoot 'assets') -R $resources -o $base
CheckUiBuild 'Link resources and assets'
$portable=Join-Path $build 'portable.apk'
if(!$PythonExecutable){$PythonExecutable=$tools.python}
if(!$PythonExecutable){$PythonExecutable=(Get-Command python.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source}
& $PythonExecutable (Join-Path $uiRoot 'tools\normalize_apk.py') $base $portable
CheckUiBuild 'Normalize Android asset names'
$libs=foreach($libFolder in @('android-asr','android-tts','android-online-tts')){Get-ChildItem -LiteralPath (Join-Path $uiRoot ('android\deps\'+$libFolder)) -Filter '*.jar' | Select-Object -ExpandProperty FullName}
$sources=Get-ChildItem -LiteralPath (Join-Path $projectRoot 'src') -Filter '*.java' -Recurse |
 Where-Object { $_.Name -notin $excludedClasses } | Select-Object -ExpandProperty FullName
& (Join-Path $tools.jdk 'bin\javac.exe') '-J-Duser.language=en' '-J-Duser.country=US' -proc:none -encoding UTF-8 --release 8 -classpath ((@($tools.androidJar)+$libs)-join ';') -d $classes @sources
CheckUiBuild 'Compile Java'
$classJar=Join-Path $build 'classes.jar'
$jar=Join-Path $tools.jdk 'bin\jar.exe'
$pack=Join-Path $uiRoot 'tools\package_android.py'
if(Test-Path -LiteralPath $jar -PathType Leaf){
 & $jar --create --file $classJar -C $classes .
}else{
 & $PythonExecutable $pack classes $classJar $classes
}
CheckUiBuild 'Package Java classes'
# Windows PowerShell treats redirected native stderr as ErrorRecords. D8/JVM
# writes successful warnings there too; use the native exit code for failure.
try{
 $ErrorActionPreference='Continue'
 & (Join-Path $tools.buildTools 'd8.bat') --lib $tools.androidJar --min-api 26 --output $dex $classJar @libs 2>&1 | Out-File -LiteralPath (Join-Path $build 'd8.log') -Encoding utf8
}finally{$ErrorActionPreference='Stop'}
CheckUiBuild 'Compile Android bytecode'
if(Test-Path -LiteralPath $jar -PathType Leaf){
 & $jar --update --file $portable -C $dex . -C $projectRoot lib
}else{
 & $PythonExecutable $pack apk $portable $dex (Join-Path $projectRoot 'lib')
}
CheckUiBuild 'Package bytecode and existing native libraries'
$aligned=Join-Path $build 'aligned.apk'
& (Join-Path $tools.buildTools 'zipalign.exe') -f -p 4 $portable $aligned
CheckUiBuild 'Align APK'
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$apkName='lingxi-android-v'+$appVersion.Name+$outputLabel
if($Release -and !$SigningKeyStore){
 $output=Join-Path $OutputDirectory ($apkName+'-unsigned.apk')
 Copy-Item -LiteralPath $aligned -Destination $output -Force
 & (Join-Path $tools.buildTools 'zipalign.exe') -c -p 4 $output
 CheckUiBuild 'Verify unsigned APK alignment'
 Get-FileHash -LiteralPath $output -Algorithm SHA256 | Select-Object Hash,Path
 return
}
$output=Join-Path $OutputDirectory ($apkName+'.apk')
$signingOptions=@('--ks-key-alias','lingxi','--ks-pass','pass:android','--key-pass','pass:android')
if($Release){$signingOptions=@()}
& (Join-Path $tools.buildTools 'apksigner.bat') sign --ks $SigningKeyStore @signingOptions --out $output $aligned
CheckUiBuild 'Sign APK'
& (Join-Path $tools.buildTools 'apksigner.bat') verify --verbose $output
CheckUiBuild 'Verify APK signature'
Get-FileHash -LiteralPath $output -Algorithm SHA256 | Select-Object Hash,Path
