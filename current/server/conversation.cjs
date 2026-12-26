'use strict';
const {Session}=require('./session.cjs'),{decode,frame}=require('./protocol.cjs'),{generate}=require('./deepseek.cjs');
const {AudioWindow}=require('./audio-window.cjs');
const {displayText}=require('./display-text.cjs');
const {catReply,catHistory,boundary}=require('./call-reply.cjs');
class Conversation extends Session {
 constructor(ws,voice,options={}){
  super(ws,Buffer.alloc(2),{maxMs:3600000,...options,deferReady:true,processingMs:0,energyThreshold:140});this.voice=voice;this.history=[];this.state='CONFIGURING';this.config=null;this.provider=options.generate||generate;this.mock=false;
  this.configureTimer=setTimeout(()=>this.fail('configure_timeout'),5000);this.send('session.configure_required');
 }
 resetInput(){super.resetInput();this.input=[];this.asrTail=Buffer.alloc(0);this.recognition=null;this.endpointSent=false;this.listenAbort=new AbortController();}
 // The phone already endpoints speech. A second absolute-volume veto loses quiet
 // but intelligible input; final ASR decides whether there is text to answer.
 hasInputSpeech(){return this.inputFrames>=4&&this.inputEnergyMax>0;}
 audio(data){const before=this.totalFrames;super.audio(data);if(this.totalFrames!==before){const pcm=decode(data,1).pcm;this.input.push(pcm);if(this.voice?.recognition){if(!this.recognition){const gen=this.generation;this.recognition=this.voice.recognition(this.listenAbort.signal,text=>{if(!this.closed&&gen===this.generation&&this.state==='LISTENING')this.send('transcript.partial',{text})},()=>{if(!this.closed&&gen===this.generation&&this.state==='LISTENING'&&!this.endpointSent){this.endpointSent=true;this.send('input.endpoint');}});this.recognition.catch(()=>{});}this.asrTail=Buffer.concat([this.asrTail,pcm]);if(this.asrTail.length>=6400){const chunk=this.asrTail;this.asrTail=Buffer.alloc(0);this.recognition.then(r=>r.feed(chunk)).catch(()=>{});}}}}
 command(bytes){
  const c=JSON.parse(bytes.toString('utf8'));
  if(this.state==='CONFIGURING'){
   if(c?.type==='session.close')return super.command(bytes);
   if(bytes.length>32000||c?.type!=='session.configure'||typeof c.key!=='string'||!/^[-_A-Za-z0-9]{16,256}$/.test(c.key)||!['deepseek-flash','deepseek-v4-pro'].includes(c.model)||typeof c.persona!=='string'||c.persona.length>4000||![-1,3,9,14].includes(c.speaker))throw Error('configuration');
   const history=Array.isArray(c.history)?c.history:[];if(history.length>12||history.some(x=>!['user','assistant'].includes(x.role)||typeof x.content!=='string'||x.content.length>2000))throw Error('history');
   this.history=c.response_mode==='meow'?catHistory(history):history;
   this.completedTurns=0;this.recoveries=0;
   this.config={cleanSpeech:c.clean_speech===true,key:c.key,model:c.model,persona:c.persona,speaker:c.speaker,speed:Math.max(.85,Math.min(1.3,Number(c.speed)||1)),feedback:c.playback_feedback===true,responseMode:c.response_mode==='meow'?'meow':'text'};clearTimeout(this.configureTimer);this.state='LISTENING';this.send('session.ready',{session_id:this.id,mock:false,input_rate:16000,output_rate:16000,asr:'pc-local',tts:'microsoft-online',model:c.model,voice_actual:c.speaker===-1?'existing-cat-sample':c.speaker===3?'zh-CN-XiaoyiNeural':'zh-CN-XiaoxiaoNeural'});return;
  }
  if(c?.type==='playback.progress'){this.rate();if(c.generation<this.generation)return;if(c.generation!==this.generation||!this.window||!['PLAYING','WAIT_PLAYED'].includes(this.state))throw Error('playback_progress');this.window.progress(c.samples,c.underruns);return;}
  if(c?.type==='reply.played'&&c.generation===this.generation&&this.state==='WAIT_PLAYED'&&this.pendingPair){this.send('turn.complete',{id:this.id+':'+this.generation,user:this.pendingPair[0].content,reply:this.pendingCaption});this.completedTurns++;this.history.push(...this.pendingPair);this.history=this.history.slice(-12);this.pendingPair=null;}
  super.command(bytes);
 }
 cancelWork(){super.cancelWork();this.abort?.abort();this.listenAbort?.abort();this.abort=null;clearTimeout(this.pipelineDeadline);this.pcm=Buffer.alloc(0);this.produced=false;this.pendingPair=null;this.pendingCaption=null;}
 async reply(){
  if(this.closed||this.state!=='PROCESSING'||!this.config)return;const generation=this.generation,abort=new AbortController();this.abort=abort;const signal=abort.signal,valid=()=>!this.closed&&!signal.aborted&&generation===this.generation;
  this.pipelineDeadline=setTimeout(()=>{if(valid())this.fail('response_timeout');},60000);
  const pipelineAt=performance.now();this.timings={};this.stage='asr';
  try{
   const recognition=this.recognition?await (await this.recognition).end(this.asrTail):await this.voice.transcribe(Buffer.concat(this.input),signal);if(!valid())return;this.input=[];this.asrTail=Buffer.alloc(0);const text=recognition.text.trim();
   this.timings.asr_after_commit_ms=Math.round(performance.now()-pipelineAt);
   if(!text){this.send('turn.notice',{message:'没有听清，请再说一句。'});this.listen();return;}
   this.send('transcript',{text,asr_ms:recognition.elapsed_ms});
   const cat=this.config.responseMode==='meow';const system=this.config.persona+'\n现在进行语音通话。保持以上角色、称呼与记忆规则。回答简短，不使用工具或操作设备。'+(cat?'继续严格遵守猫咪JSON格式。':'用自然口语，不使用Markdown或JSON，通常一两句，不超过100字。');
   let carry='',reply='',chain=Promise.resolve();this.pcm=Buffer.alloc(0);this.outputBytes=0;this.outputSequence=0;this.produced=false;let outputStarted=false;
   const enqueue=part=>{if(!part.trim())return;chain=chain.then(async()=>{
    if(!valid())return;this.stage='voice';const ttsAt=performance.now();const accept=pcm=>{if(!valid())return;if(!pcm.length||pcm.length%2||this.pcm.length+pcm.length>1120000||this.outputBytes+this.pcm.length+pcm.length>1120000)throw Error('speech_limit');
    this.pcm=Buffer.concat([this.pcm,pcm]);if(!outputStarted){this.timings.first_tts_job_ms=Math.round(performance.now()-ttsAt);this.timings.first_audio_ready_ms=Math.round(performance.now()-pipelineAt);}
    if(!outputStarted){this.stage='playback';outputStarted=true;this.state='PLAYING';this.window=new AudioWindow();const begun=performance.now();this.send('reply.start',{mock:false,streaming:true,output_rate:16000,feedback:this.config.feedback});
     this.output=setInterval(()=>{if(!valid())return;if(!this.config.feedback)this.window.progress(Math.min(this.window.sent,Math.floor((performance.now()-begun)*16)),0);if(this.ws.bufferedAmount>262144)return this.fail('send_backlog');for(let credit=this.window.available();credit>0&&(this.pcm.length>=640||this.produced&&this.pcm.length);credit--){const piece=this.pcm.subarray(0,640);this.pcm=this.pcm.subarray(piece.length);this.ws.send(frame(2,generation,this.outputSequence++,piece));this.outputBytes+=piece.length;this.window.written(piece.length);}
      if(this.produced&&!this.pcm.length){clearInterval(this.output);this.output=null;clearTimeout(this.pipelineDeadline);this.state='WAIT_PLAYED';this.send('reply.end',{frames:this.outputSequence,bytes:this.outputBytes});this.ack=setTimeout(()=>this.fail('playback_timeout'),15000);}
     },10);
    }};
    if(this.voice.synthesizeStream&&this.config.speaker!==-1){await this.voice.synthesizeStream(part,this.config.speaker,signal,this.config.speed,accept);}
    else{const audio=await this.voice.synthesize(part,this.config.speaker,signal,this.config.speed);if(!valid())return;if(audio.rate!==16000)throw Error('speech_format');accept(Buffer.from(audio.pcm,'base64'));}
   });chain.catch(()=>{});};
   this.stage='model';const clean=this.config.cleanSpeech;let spokenOffset=0;
   const cloudAt=performance.now();await this.provider({key:this.config.key,model:this.config.model,maxChars:cat?400:140,messages:[{role:'system',content:system},...this.history,{role:'user',content:text}],signal,onDelta:delta=>{
    if(!valid())return;
    if(this.timings.model_first_delta_ms===undefined)this.timings.model_first_delta_ms=Math.round(performance.now()-cloudAt);
    reply+=delta;
    if(cat)return;
    const caption=displayText(reply);
    this.send('reply.text',{text:caption});
    if(clean){
      carry=caption.slice(spokenOffset);
      for(let cut=boundary(carry);cut;cut=boundary(carry)){
        enqueue(carry.slice(0,cut));
        spokenOffset+=cut;
        carry=carry.slice(cut);
      }
    }else{
      // Old clients keep their original raw TTS contract.
      carry+=delta;
      while(carry.length){
        let cut=-1;
        for(let i=7;i<carry.length;i++)if(/[。！？!?；;]/.test(carry[i])){cut=i+1;break;}
        if(cut<0&&carry.length>=24)cut=24;
        if(cut<0)break;
        enqueue(carry.slice(0,cut));carry=carry.slice(cut);
      }
    }
   }});
   if(!valid())return;
   let caption;
   if(cat){
     const parsed=catReply(reply);
     if(!parsed){
       this.stage='cat_format';this.recoveries++;
       this.send('turn.notice',{message:'米团这次没答好，请再说一句。'});
       this.listen();
       return;
     }
     reply=parsed.content;
     caption=parsed.caption;
     this.send('reply.text',{text:caption});
     enqueue(parsed.meow);
   }else{
     caption=displayText(reply,true);
     this.send('reply.text',{text:caption});
     enqueue(clean?caption.slice(spokenOffset):carry);
   }
   await chain;
   if(!valid())return;
   if(!outputStarted)throw Error('empty_speech');
   this.pendingCaption=caption;
   this.pendingPair=[{role:'user',content:text},{role:'assistant',content:reply}];
   this.produced=true;
  }catch(error){
   if(!valid())return;
   const known=['deepseek_auth','deepseek_rate','deepseek_timeout','deepseek_redirect','deepseek_empty_response','offline_voice_timeout','online_voice_failed'];
   if(this.config.responseMode==='meow'&&this.stage==='voice'&&!this.outputSequence){
     this.recoveries++;
     this.send('turn.notice',{message:'米团这次没发出声音，请再说一句。'});
     this.listen();
     return;
   }
   this.fail(known.includes(error?.message)?error.message:'response_failed');
  }
 }
 fail(code){
   if(!this.closed)this.failureCode=code;
   super.fail(code);
 }

 dispose(){clearTimeout(this.configureTimer);this.config=null;this.history=[];super.dispose();}
}
module.exports={Conversation};
