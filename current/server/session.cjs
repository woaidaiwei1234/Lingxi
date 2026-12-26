'use strict';
const crypto=require('node:crypto');
const {frame,decode,energy,PCM_BYTES}=require('./protocol.cjs');
class Session {
 constructor(ws,fixture,options={}){
  this.ws=ws;this.fixture=fixture;this.options={processingMs:120,frameMs:20,maxMs:600000,ackMs:15000,heartbeatMs:5000,...options};
  this.id=crypto.randomUUID();this.generation=1;this.state='LISTENING';this.muted=false;this.closed=false;this.totalFrames=0;this.staleFrames=0;this.bucket=100;this.bucketAt=Date.now();this.resetInput();this.alive=true;
  this.duration=setTimeout(()=>this.fail('duration_limit'),this.options.maxMs);this.heartbeat=setInterval(()=>{if(!this.alive)return this.fail('heartbeat_timeout');this.alive=false;this.pingAt=performance.now();ws.ping();},this.options.heartbeatMs);
  ws.on('pong',()=>{this.alive=true;if(this.pingAt)this.rttMs=Math.round(performance.now()-this.pingAt)});ws.on('message',(data,binary)=>{if(this.closed)return;try{binary?this.audio(data):this.command(data)}catch(e){this.fail(e.message==='rate_limit'?'rate_limit':'protocol_error')}});ws.on('close',()=>this.dispose());ws.on('error',()=>this.dispose());
  if(!this.options.deferReady)this.send('session.ready',{session_id:this.id,mock:true,input_rate:16000,output_rate:16000});
 }
 resetInput(){this.inputSequence=0;this.inputFrames=0;this.voiceFrames=0;this.inputBytes=0;this.inputEnergyMax=0;}
 hasInputSpeech(){return this.voiceFrames>=4;}
 send(type,extra={}){if(!this.closed&&this.ws.readyState===1){if(this.ws.bufferedAmount>262144)return this.fail('send_backlog');this.ws.send(JSON.stringify({type,generation:this.generation,muted:this.muted,...extra}));}}
 rate(){const now=Date.now();this.bucket=Math.min(100,this.bucket+(now-this.bucketAt)*.06);this.bucketAt=now;if(this.bucket<1)throw Error('rate_limit');this.bucket--;}
 audio(data){
  this.rate();const packet=decode(data,1);if(packet.generation<this.generation){this.staleFrames++;return;}if(packet.generation!==this.generation||this.state!=='LISTENING'||packet.sequence!==this.inputSequence++)throw Error('audio_state');
  if(packet.pcm.length!==PCM_BYTES||++this.inputFrames>600)throw Error('audio_limit');this.inputBytes+=packet.pcm.length;this.totalFrames++;const level=energy(packet.pcm);this.inputEnergyMax=Math.max(this.inputEnergyMax,level);if(level>(this.options.energyThreshold||500))this.voiceFrames++;
 }
 cancelWork(){clearTimeout(this.processing);clearInterval(this.output);clearTimeout(this.ack);this.processing=this.output=this.ack=null;}
 listen(){this.cancelWork();this.generation++;this.resetInput();this.state=this.muted?'MUTED':'LISTENING';this.send(this.muted?'session.muted':'listen');}
 command(bytes){
  if(bytes.length>1024)throw Error('command_limit');this.rate();const c=JSON.parse(bytes.toString('utf8'));if(!c||Array.isArray(c)||typeof c.type!=='string')throw Error('command');
  if(c.type==='session.close'){this.ws.close(1000,'hangup');this.dispose();return;}
  if(c.type==='mute'){
   if(typeof c.value!=='boolean')throw Error('mute');this.muted=c.value;
   if(this.state==='LISTENING'&&this.muted||this.state==='MUTED'&&!this.muted)this.listen();else this.send('mute.changed');return;
  }
  if(!Number.isInteger(c.generation)||c.generation<1)throw Error('generation');if(c.generation<this.generation)return;if(c.generation!==this.generation)throw Error('generation');
  if(c.type==='interrupt'){this.listen();return;}
  if(c.type==='turn.commit'){
   if(this.state!=='LISTENING')throw Error('commit_state');const accepted=this.hasInputSpeech();this.lastInput={frames:this.inputFrames,voiced_frames:this.voiceFrames,max_frame_energy:Math.round(this.inputEnergyMax),accepted};if(!accepted){this.listen();return;}
   this.state='PROCESSING';this.send('turn.processing',{received_frames:this.inputFrames,received_bytes:this.inputBytes});this.processing=setTimeout(()=>this.reply(),this.options.processingMs);return;
  }
  if(c.type==='reply.played'){if(this.state!=='WAIT_PLAYED')throw Error('played_state');this.listen();return;}
  throw Error('unknown_command');
 }
 reply(){
  if(this.closed||this.state!=='PROCESSING')return;this.state='PLAYING';const generation=this.generation;let offset=0,sequence=0;this.send('reply.start',{mock:true,caption:'固定测试样音，尚未接入 AI 理解',bytes:this.fixture.length});
  this.output=setInterval(()=>{
   if(this.closed||generation!==this.generation)return;
   if(this.ws.bufferedAmount>262144)return this.fail('send_backlog');
   const pcm=this.fixture.subarray(offset,offset+PCM_BYTES);offset+=pcm.length;this.ws.send(frame(2,generation,sequence++,pcm));
   if(offset>=this.fixture.length){clearInterval(this.output);this.output=null;this.state='WAIT_PLAYED';this.send('reply.end',{frames:sequence});this.ack=setTimeout(()=>this.fail('playback_timeout'),this.options.ackMs);}
  },this.options.frameMs);
 }
 fail(code){if(this.closed)return;this.sendError(code);this.ws.close(1008,code);this.dispose();}
 sendError(code){if(this.ws.readyState===1)this.ws.send(JSON.stringify({type:'error',code}));}
 dispose(){if(this.closed)return;this.closed=true;this.cancelWork();clearTimeout(this.duration);clearInterval(this.heartbeat);this.ws.terminate();this.options.onClose?.(this);}
}
module.exports={Session};
