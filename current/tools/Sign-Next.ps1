#requires -Version 7.2
# Local release signing for the independent Android application only.
# Use the original Windows login. Do not put signing files inside a checkout.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Initialize','Check','Sign','Backup','Export','Restore')][string]$Action,
    [Parameter(Mandatory)][string]$ToolchainRoot,
    [Parameter(Mandatory)][string]$KeyDirectory,
    [string]$InputApk, [string]$OutputApk, [string]$BackupDirectory,
    [string]$PortableStore, [string]$ExpectedCertificate,
    [SecureString]$PortablePassword
)
$ErrorActionPreference='Stop'
if(!$IsWindows){throw 'Use a Windows account with DPAPI'}
function Absolute([string]$Path) {
    if([string]::IsNullOrWhiteSpace($Path)){throw 'A required path is empty'}
    return $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Path)
}
function New-PrivateDirectory([string]$Path) {
    if(Test-Path -LiteralPath $Path){throw 'Refusing existing directory'}
    $item=New-Item -ItemType Directory -Path $Path -ErrorAction Stop
    $acl=Get-Acl -LiteralPath $item.FullName
    $acl.SetAccessRuleProtection($true,$false)
    foreach($sid in @([Security.Principal.WindowsIdentity]::GetCurrent().User,[Security.Principal.SecurityIdentifier]::new('S-1-5-18'))){
        $rule=[Security.AccessControl.FileSystemAccessRule]::new($sid,'FullControl','ContainerInherit, ObjectInherit','None','Allow')
        $acl.AddAccessRule($rule)
    }
    Set-Acl -LiteralPath $item.FullName -AclObject $acl
    if(!(Get-Acl -LiteralPath $item.FullName).AreAccessRulesProtected){throw 'Private ACL unavailable'}
}
function Confirm-Result([string]$Label) {
    if($LASTEXITCODE -ne 0){throw ($Label+' failed')}
}
function Read-CertificateDigest([string]$Store,[string]$Variable) {
    $lines=& $keytool -exportcert -rfc -keystore $Store -storetype PKCS12 -storepass:env $Variable -alias $aliasName
    Confirm-Result 'Read certificate'
    $body=($lines | Where-Object {$_ -notmatch '^---'}) -join ''
    $der=[Convert]::FromBase64String($body)
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($der))
}
function Copy-ProtectedStore([string]$Source,[string]$Destination,[string]$FromVariable,[string]$ToVariable){
    if(Test-Path -LiteralPath $Destination){throw 'Refusing an existing store'}
    & $keytool -importkeystore -srckeystore $Source -srcstoretype PKCS12 -srcalias $aliasName -srcstorepass:env $FromVariable -srckeypass:env $FromVariable -destkeystore $Destination -deststoretype PKCS12 -destalias $aliasName -deststorepass:env $ToVariable -destkeypass:env $ToVariable -noprompt
    Confirm-Result 'Re-encrypt portable store'
    $a=Read-CertificateDigest $Source $FromVariable
    $b=Read-CertificateDigest $Destination $ToVariable
    if($a -ne $b){throw 'Backup certificate mismatch'}
}
$cfg=Get-Content -LiteralPath (Join-Path $ToolchainRoot 'tools.json') -Raw | ConvertFrom-Json
$keytool=Join-Path $cfg.jdk 'bin\keytool.exe'
$javaExe=Join-Path $cfg.jdk 'bin\java.exe'
$signer=Join-Path $cfg.buildTools 'lib\apksigner.jar'
$aliasName='lingxi-next'
$keyRoot=Absolute $KeyDirectory
$storePath=Join-Path $keyRoot 'lingxi-next.p12'
$passPath=Join-Path $keyRoot 'password.dpapi'
$pinPath=Join-Path $keyRoot 'certificate.sha256'
$scope=[Security.Cryptography.DataProtectionScope]::CurrentUser
if($Action -eq 'Sign'){
    $inFile=Absolute $InputApk
    $outFile=Absolute $OutputApk
    if(Test-Path -LiteralPath $outFile){throw 'Refusing an existing signed APK'}
    $info=& (Join-Path $cfg.buildTools 'aapt2.exe') dump badging $inFile
    Confirm-Result 'Inspect APK'
    if($info[0] -notmatch "^package: name='cn\.lingxi\.companion\.next' "){throw 'Refusing wrong package'}
    if($info -match '^application-debuggable' -or $info -match '^instrumentation:'){throw 'Expected a release build'}
    & (Join-Path $cfg.buildTools 'zipalign.exe') -c -p 4 $inFile
    Confirm-Result 'Input alignment'
}
if($Action -eq 'Backup'){
    $backupRoot=Absolute $BackupDirectory
    if(Test-Path -LiteralPath $backupRoot){throw 'Refusing existing directory'}
}
if($env:LX_NEXT_KEY_PASSWORD -or $env:LX_PORTABLE_PASSWORD){throw 'Temporary signing environment is in use'}
try {
    if($Action -in 'Export','Restore'){
        $portable=Absolute $PortableStore
        if($Action -eq 'Export' -and (Test-Path -LiteralPath $portable)){throw 'Refusing an existing store'}
        if($Action -eq 'Restore' -and $ExpectedCertificate -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Provide the published certificate SHA-256'}
        if(!$PortablePassword){
            $PortablePassword=Read-Host 'Offline backup password, at least 16 ASCII characters' -AsSecureString
            if($Action -eq 'Export'){
                $repeat=Read-Host 'Repeat the backup password' -AsSecureString
                if((ConvertFrom-SecureString -SecureString $repeat -AsPlainText) -cne (ConvertFrom-SecureString -SecureString $PortablePassword -AsPlainText)){throw 'Passwords differ'}
            }
        }
        $env:LX_PORTABLE_PASSWORD=ConvertFrom-SecureString -SecureString $PortablePassword -AsPlainText
        if($env:LX_PORTABLE_PASSWORD -notmatch '^[\x21-\x7e]{16,128}$'){throw 'Use 16-128 printable ASCII characters without spaces'}
        if($Action -eq 'Restore' -and (Read-CertificateDigest $portable 'LX_PORTABLE_PASSWORD') -ne $ExpectedCertificate){
            throw 'Wrong portable certificate'
        }
    }
    $fresh=$Action -in 'Initialize','Restore'
    if($fresh){
        New-PrivateDirectory $keyRoot
        $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        $protected=[Security.Cryptography.ProtectedData]::Protect($bytes,$null,$scope)
        [IO.File]::WriteAllBytes($passPath,$protected)
        [Array]::Clear($bytes,0,$bytes.Length)
    }
    $bytes=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($passPath),$null,$scope)
    $env:LX_NEXT_KEY_PASSWORD=[Convert]::ToBase64String($bytes)
    [Array]::Clear($bytes,0,$bytes.Length)
    if($Action -eq 'Initialize'){
        & $keytool -genkeypair -alias $aliasName -keystore $storePath -storetype PKCS12 -storepass:env LX_NEXT_KEY_PASSWORD -keypass:env LX_NEXT_KEY_PASSWORD -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 14610 -dname 'CN=Lingxi Companion Next, O=Lingxi, C=CN' -noprompt
        Confirm-Result 'Generate next application key'
    }elseif($Action -eq 'Restore'){
        Copy-ProtectedStore $portable $storePath 'LX_PORTABLE_PASSWORD' 'LX_NEXT_KEY_PASSWORD'
    }
    $cert=Read-CertificateDigest $storePath 'LX_NEXT_KEY_PASSWORD'
    if($fresh){[IO.File]::WriteAllText($pinPath,$cert+[Environment]::NewLine)}
    if([IO.File]::ReadAllText($pinPath).Trim() -ne $cert){throw 'Signing certificate changed'}
    if($ExpectedCertificate -and $cert -ne $ExpectedCertificate){throw 'Unexpected signing certificate'}
    if($Action -eq 'Sign'){
        & $javaExe -jar $signer sign --ks $storePath --ks-type PKCS12 --ks-key-alias $aliasName --ks-pass env:LX_NEXT_KEY_PASSWORD --key-pass env:LX_NEXT_KEY_PASSWORD --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out $outFile --in $inFile
        Confirm-Result 'Sign release'
        $env:LX_NEXT_KEY_PASSWORD=$null
        $report=& $javaExe -jar $signer verify --verbose --print-certs $outFile
        Confirm-Result 'Verify signed APK'
        $report
        if(!($report -match ('certificate SHA-256 digest: '+$cert+'$')) -or !($report -match '^Verified using v2 .*: true') -or !($report -match '^Verified using v3 .*: true')){throw 'Signing verification mismatch'}
        & (Join-Path $cfg.buildTools 'zipalign.exe') -c -p 4 $outFile
        Confirm-Result 'Signed APK alignment'
        Get-FileHash -Algorithm SHA256 -LiteralPath $outFile
    }elseif($Action -eq 'Backup'){
        New-PrivateDirectory $backupRoot
        foreach($file in @($storePath,$pinPath,$passPath)){
            $target=Join-Path $backupRoot ([IO.Path]::GetFileName($file))
            [IO.File]::Copy($file,$target,$false)
            if((Get-FileHash -LiteralPath $file).Hash -ne (Get-FileHash -LiteralPath $target).Hash){throw 'Copy mismatch'}
        }
    }elseif($Action -eq 'Export'){
        Copy-ProtectedStore $storePath $portable 'LX_NEXT_KEY_PASSWORD' 'LX_PORTABLE_PASSWORD'
    }
    Write-Output ('Verified certificate SHA256 '+$cert)
}finally{
    $env:LX_NEXT_KEY_PASSWORD=$null
    $env:LX_PORTABLE_PASSWORD=$null
    if($bytes){[Array]::Clear($bytes,0,$bytes.Length)}
}
