'use strict';
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto'),{execFileSync}=require('node:child_process');
const {createService}=require('./service.cjs'),{Auth}=require('./auth.cjs');
const {Voice}=require('./voice.cjs');
async function main(){
 const config=require('./runtime-config.cjs').load();if(process.platform!=='win32')throw Error('WINDOWS_IDENTITY_BACKEND_REQUIRED');
 process.env.LINGXI_PYTHON=config.python;process.env.LINGXI_MODEL_ROOT=config.modelRoot;
 const runtime=config.runtimeRoot;fs.mkdirSync(runtime,{recursive:true});
 const token=crypto.randomBytes(32).toString('base64url');
 const script="$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; $o=([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::In.ReadToEnd())))|ConvertFrom-Json; $acl=New-Object Security.AccessControl.DirectorySecurity; $acl.SetAccessRuleProtection($true,$false); foreach($sid in @([Security.Principal.WindowsIdentity]::GetCurrent().User,[Security.Principal.SecurityIdentifier]::new('S-1-5-18'))){$rule=New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow');$acl.AddAccessRule($rule)}; [IO.Directory]::SetAccessControl($o.path,$acl); [Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::UTF8.GetBytes($o.token),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))";
 const sealed=execFileSync('powershell.exe',['-NoProfile','-NonInteractive','-Command',script],{input:Buffer.from(JSON.stringify({path:runtime,token})).toString('base64'),encoding:'utf8',windowsHide:true}).trim();
 let lan;const configFile=path.join(runtime,'lan.json');
 if(fs.existsSync(configFile)){
  const config=JSON.parse(fs.readFileSync(configFile,'utf8').replace(/^\uFEFF/,''));
  const unseal="Add-Type -AssemblyName System.Security;[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String([Console]::In.ReadToEnd().Trim()),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))";
  const pfx=Buffer.from(execFileSync('powershell.exe',['-NoProfile','-NonInteractive','-Command',unseal],{input:fs.readFileSync(path.join(runtime,'tls.dpapi'),'utf8'),encoding:'utf8',windowsHide:true}).trim(),'base64');
  lan={address:config.address,prefixLength:config.prefixLength,pfx,certDer:fs.readFileSync(path.join(runtime,'tls-cert.der'))};
 }
 const voice=new Voice();const service=await createService({port:config.port,adminToken:token,auth:new Auth({file:path.join(runtime,'devices.json')}),fixture:fs.readFileSync(path.join(__dirname,'fixtures/reply.pcm')),lan,voice,onShutdown:()=>process.emit('SIGTERM')}).catch(e=>{voice.close();throw e;});
 // Publish control identity only after this process owns both listeners.
 // A losing simultaneous startup must not overwrite the running owner's key.
 const identityFile=path.join(runtime,'admin.dpapi'),pendingIdentity=identityFile+'.'+process.pid+'.pending';
 try{fs.writeFileSync(pendingIdentity,sealed,{mode:0o600});fs.renameSync(pendingIdentity,identityFile);fs.writeFileSync(path.join(runtime,'server.pid'),String(process.pid));}
 catch(error){try{fs.rmSync(pendingIdentity,{force:true});}catch{}await service.close();voice.close();throw error;}
 console.log('Lingxi call server ready; local speech models are loading.');
 let exitCode=0;voice.started.then(()=>console.log('Local ASR and Microsoft online TTS adapter ready; generative calls enabled.')).catch(()=>{exitCode=1;console.error('Local speech unavailable; check configured model/runtime paths before restarting.');process.emit('SIGTERM');});
 for(const signal of ['SIGINT','SIGTERM'])process.once(signal,async()=>{await service.close();voice.close();process.exit(exitCode);});
}
main().catch(error=>{const code=/^[A-Z0-9_]+$/.test(error?.code||'')?error.code:'STARTUP_FAILED';console.error('Call server startup failed: '+code+'. Check port and project runtime permissions.');process.exit(1);});
