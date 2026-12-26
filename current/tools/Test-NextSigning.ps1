#requires -Version 7.2
# Local integration check. It never installs an APK or reads the original project's keystore.
param(
    [Parameter(Mandatory)][string]$ToolchainRoot,
    [Parameter(Mandatory)][string]$KeyDirectory,
    [Parameter(Mandatory)][string]$OtherPackageApk
)
$ErrorActionPreference='Stop'
$tool=Join-Path $PSScriptRoot 'Sign-Next.ps1'
$common=@{ToolchainRoot=$ToolchainRoot; KeyDirectory=$KeyDirectory}
if(!(Test-Path -LiteralPath $tool)){throw 'Signing tool unavailable'}
$before=Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $KeyDirectory 'lingxi-next.p12')
function Assert-Rejected([scriptblock]$Command,[string]$Expected) {
    try {& $Command}
    catch {
        if($_.Exception.Message -notlike ('*'+$Expected+'*')){throw}
        Write-Output ('PASS refused '+$Expected)
        return
    }
    throw 'Unsafe command was accepted'
}
Assert-Rejected {& $tool @common -Action Initialize} 'existing directory'
$path=Join-Path $KeyDirectory 'should-not-exist.apk'
Assert-Rejected {& $tool @common -Action Sign -InputApk $OtherPackageApk -OutputApk $path} 'wrong package'
if(Test-Path -LiteralPath $path){throw 'A wrong-identity package was signed'}
& $tool @common -Action Check
if((Get-FileHash -Algorithm SHA256 -LiteralPath $before.Path).Hash -ne $before.Hash){throw 'Unexpected key change'}
Write-Output 'PASS unchanged private store'
