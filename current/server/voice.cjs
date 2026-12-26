'use strict';
const {spawn}=require('node:child_process'),path=require('node:path'),crypto=require('node:crypto');
class Voice {
 constructor({onDiagnostic,spawnWorker=spawn}={}){
  this.onDiagnostic=onDiagnostic;
  this.pending=new Map();this.ready=false;this.closed=false;const root=path.join(__dirname,'../voice');
  this.child=spawnWorker(process.env.LINGXI_PYTHON||path.join(root,'.venv',process.platform==='win32'?'Scripts/python.exe':'bin/python'),['-u','worker.py'],{cwd:root,windowsHide:true,env:{...process.env,PYTHONUTF8:'1',TEMP:path.join(root,'../temp'),TMP:path.join(root,'../temp')},stdio:['pipe','pipe','ignore']});
  this.started=new Promise((resolve,reject)=>{this.resolve=resolve;this.reject=reject;});
  this.started.catch(()=>{});this.timer=setTimeout(()=>this.fail(),45000);let buffer='';
  this.child.stdout.setEncoding('utf8');this.child.stdout.on('data',part=>{buffer+=part;if(buffer.length>2000000)return this.fail();for(let at;(at=buffer.indexOf('\n'))>=0;){const line=buffer.slice(0,at);buffer=buffer.slice(at+1);try{this.message(JSON.parse(line));}catch{this.fail();}}});
  this.child.on('error',()=>this.fail());this.child.on('exit',()=>this.fail());this.child.stdin.on('error',()=>this.fail());
 }
 message(data){if(data.type==='ready'){clearTimeout(this.timer);this.ready=true;this.tts=data.tts;this.resolve();return;}const job=this.pending.get(data.id);if(!job)return;if(data.type==='pcm'){if(!job.onPcm||data.rate!==16000||data.sequence!==job.sequence++||typeof data.pcm!=='string'||data.pcm.length>16000)throw Error('worker_stream_protocol');const pcm=Buffer.from(data.pcm,'base64');if(!pcm.length||pcm.length%2||pcm.length>8192)throw Error('worker_pcm_format');try{job.onPcm(pcm);}catch(error){job.clean();this.child.stdin.write(JSON.stringify({type:'cancel',id:data.id})+'\n');job.reject(error);}return;}job.clean();if(data.ok){job.resolve(data);return;}const error=Error(data.error==='online_voice_failed'?'online_voice_failed':'offline_voice_failed');if(/^[A-Za-z0-9_]{1,64}$/.test(data.error_kind||''))error.kind=data.error_kind;if(Number.isInteger(data.http_status)&&data.http_status>=100&&data.http_status<=599)error.httpStatus=data.http_status;try{this.onDiagnostic?.({type:'speech-error',code:error.message,kind:error.kind||'unknown',httpStatus:error.httpStatus||null});}catch{}job.reject(error);}
 async run(type,input,signal,onPcm){await this.started;if(this.closed||signal?.aborted)throw Error('cancelled');if(this.pending.size>=8)throw Error('offline_queue_full');const id=crypto.randomUUID();return new Promise((resolve,reject)=>{
  const abort=()=>{if(!this.pending.has(id))return;this.child.stdin.write(JSON.stringify({type:'cancel',id})+'\n');clean();reject(Error('cancelled'));};
  const timer=setTimeout(()=>{clean();reject(Error('offline_voice_timeout'));this.fail();},20000);
  const clean=()=>{clearTimeout(timer);this.pending.delete(id);signal?.removeEventListener('abort',abort);};
  this.pending.set(id,{resolve,reject,clean,onPcm,sequence:0});signal?.addEventListener('abort',abort,{once:true});this.child.stdin.write(JSON.stringify({id,type,...input})+'\n');
 });}
 transcribe(pcm,signal){return this.run('asr',{pcm:pcm.toString('base64')},signal);}
 synthesize(text,speaker,signal,speed=1){return this.run('tts',{text,speaker,speed},signal);}
 synthesizeStream(text,speaker,signal,speed,onPcm){return this.run('tts.stream',{text,speaker,speed},signal,onPcm);}
 async recognition(signal,partial,endpoint){
  const stream=crypto.randomUUID();let disposed=false,chain=Promise.resolve();
  const dispose=()=>{
   if(disposed)return;disposed=true;signal?.removeEventListener('abort',dispose);
   // Stream ownership outlives individual feed jobs. Queue exact-ID cleanup even
   // when no job is pending; the worker must never clear a newer stream here.
   if(!this.closed)this.child.stdin.write(JSON.stringify({id:crypto.randomUUID(),type:'asr.dispose',stream})+'\n');
  };
  signal?.addEventListener('abort',dispose,{once:true});
  try{await this.run('asr.begin',{stream},signal);if(signal?.aborted){dispose();throw Error('cancelled');}}
  catch(error){dispose();throw error;}
  return {
   feed:pcm=>{chain=chain.then(()=>{if(disposed)throw Error('cancelled');return this.run('asr.feed',{stream,pcm:pcm.toString('base64')},signal);}).then(r=>{if(disposed||signal?.aborted)return;if(r.partial)partial(r.partial);if(r.endpoint)endpoint?.();});chain.catch(()=>dispose());},
   end:async pcm=>{try{await chain;if(disposed)throw Error('cancelled');return await this.run('asr.end',{stream,pcm:pcm.toString('base64')},signal);}finally{dispose();}},
   dispose
  };
 }
 fail(){if(this.closed)return;this.closed=true;this.ready=false;clearTimeout(this.timer);this.reject(Error('offline_voice_unavailable'));for(const job of [...this.pending.values()]){job.clean();job.reject(Error('offline_voice_unavailable'));}this.child.kill();}
 close(){this.fail();}
}
module.exports={Voice};
