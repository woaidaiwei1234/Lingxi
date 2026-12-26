(function(){
  var byId=function(id){return document.getElementById(id);},player=byId('chinese-audio-player'),stage=byId('character'),sequence=0,lastText='',activeId='',speed=1,follow=true,profile='girl',overrides={};
  var speechPlan=window.lingxiSpoken.make(),early=true,firstId='';
  try{early=localStorage.getItem('lingxi-early-v1')!=='off';}catch(ignore){}
  byId('early-voice').checked=early;
  byId('early-voice').onchange=function(){
    early=this.checked;refresh();
    if(!early)stop();
    try{localStorage.setItem('lingxi-early-v1',early?'on':'off');}catch(ignore){}
  };
  var names={girl:'傲娇少女',gentle:'温柔陪伴',soft:'轻软女声',meow:'合成猫叫'};
  var defaults={cyannyan:'girl',hiyori:'soft',haru:'gentle',tororo:'meow'};
  try{var saved=JSON.parse(localStorage.getItem('lingxi-phone-voice-v1')||'{}');speed=[0.95,1,1.1,1.2].indexOf(saved.speed)>=0?saved.speed:1;follow=saved.follow!==false;overrides=saved.overrides||{};if(names[saved.profile])profile=saved.profile;}catch(error){}
  function persist(){try{localStorage.setItem('lingxi-phone-voice-v1',JSON.stringify({speed:speed,follow:follow,overrides:overrides,profile:profile}));}catch(error){}}
  function cat(){return window.lingxiCharacter&&window.lingxiCharacter.responseMode==='meow';}
  function announce(text){byId('voice-result').textContent=text;byId('voice-feedback').textContent=text;byId('voice-feedback').hidden=false;}
  function compact(){byId('voice-player-box').hidden=byId('resume-voice').hidden&&byId('replay-reply').hidden&&byId('stop-reply').hidden;}
  function stop(){speechPlan.cancel();firstId="";sequence++;activeId='';LingxiAndroid.stopSpeech();player.pause();player.removeAttribute('src');player.load();stage.classList.remove('speaking');window.lingxiAudioLevel=undefined;byId('resume-voice').hidden=true;byId('stop-reply').hidden=true;compact();}
  function forget(){stop();lastText='';byId('replay-reply').hidden=true;byId('voice-feedback').hidden=true;compact();}
  function refresh(){
    var capabilities=window.lingxiPhoneCapabilities(),canSpeak=capabilities.tts,online=capabilities.ttsOnline!==false;
    if(!cat()&&profile==='meow')profile='girl';var meowOption=byId('voice-preset').querySelector('option[value="meow"]');if(meowOption)meowOption.hidden=!cat();
    byId('voice-preset').disabled=cat();byId('voice-preset').value=cat()?'meow':profile;byId('voice-speed').value=String(speed);byId('follow-avatar-voice').checked=follow;
    byId('early-voice').disabled=cat()||!online;
    byId('online-voice').checked=online;byId('online-voice').disabled=cat();
    byId('online-voice').closest('label').hidden=false;
    byId('voice-summary').textContent=cat()?'合成喵叫 · 喵喵':online?'在线中文 · '+names[profile]+(early?' · 首句先说':' · 整段朗读'):canSpeak?'离线中文 · '+names[profile]+' · 与推理错开':capabilities.ttsState==='loading'?'正在准备离线声音…':'角色试听可用';
    var rolePreview=window.lingxiCharacter&&window.lingxiCharacter.previewAudio;
    byId('avatar-model-note').textContent=rolePreview?'角色音色样音':('角色试听：'+names[cat()?'meow':profile]+(follow?' · 随角色切换':''));
    byId('voice-try-current').textContent=rolePreview?'试听角色样音':'试听当前设置';
    byId('chinese-voice-setup').hidden=true;
    byId('local-voice').replaceChildren(new Option(online?'微软晓伊 / 晓晓 · 手机直连':canSpeak?'Kokoro · 本机离线中文':'正在准备离线备用',''));byId('local-voice').disabled=true;
  }
  async function play(url){player.src=url;player.playbackRate=speed;byId('stop-reply').hidden=false;compact();try{await player.play();}catch(error){byId('resume-voice').hidden=false;announce('点“播放声音”开始试听。');compact();}}
  async function speak(text,force,source){if(!source||source==='reply'){lastText=text;byId('replay-reply').hidden=false;compact();}if(!force&&!byId('voice').checked)return;if(window.lingxiMic)window.lingxiMic.cancel();stop();compact();
    if(cat()){announce('合成猫叫，不朗读喵语翻译。');await play(window.lingxiCharacter.sampleAudio||'/audio/tororo.wav');return;}
    if(!window.lingxiPhoneCapabilities().tts){announce(window.lingxiPhoneCapabilities().ttsState==='loading'?'离线声音正在准备，稍后点重播即可。':'离线声音未能载入，请重新打开灵犀。');return;}
    byId('voice-feedback').hidden=true;activeId=String(sequence);LingxiAndroid.speak(window.lingxiSpoken.text(text),profile,speed,activeId);byId('stop-reply').hidden=false;compact();
  }
  function launch(part){
    activeId=String(++sequence);
    byId('voice-feedback').hidden=true;
    byId('stop-reply').hidden=false;compact();
    LingxiAndroid.speak(part,profile,speed,activeId);
  }
  function offer(raw){
    if(!early||cat()||!byId('voice').checked||document.hidden)return;
    var part=speechPlan.offer(raw);
    if(!part)return;
    launch(part);firstId=activeId;
    if(typeof LingxiAndroid.prepareSpeech==='function')LingxiAndroid.prepareSpeech();
  }
  function finish(raw){
    if(cat())return speak(raw,false,'reply');
    lastText=raw;byId('replay-reply').hidden=false;compact();
    if(!byId('voice').checked||document.hidden){stop();return;}
    var step=speechPlan.finish(raw);
    if(step.changed){announce('回答已调整，可点重播听完整内容。');return;}
    if(step.prime&&typeof LingxiAndroid.primeSpeech==='function'&&firstId===activeId){
      LingxiAndroid.primeSpeech(step.prime,profile,speed,firstId);
    }
    if(step.speak){
      if(firstId)launch(step.speak);
      else speak(raw,false,'reply');
    }
  }
  async function previewCurrent(presetOnly){
    stop();
    refresh();
    var character=window.lingxiCharacter;
    if(presetOnly!==true&&character&&character.previewAudio){
      announce('正在播放角色样音。');
      await play(character.previewAudio);
      return;
    }
    if(!cat()&&window.lingxiPhoneCapabilities().tts){
      await speak(character&&character.sampleText||'你好，我是灵犀，今天也陪你慢慢聊。',true,'preview');
      return;
    }
    var url=cat()?character.sampleAudio:character&&character.voicePreset===profile?character.sampleAudio:'/audio/'+profile+'.mp3';
    announce(cat()?'试听合成喵叫。':'离线声音准备期间，先播放固定角色样音。');
    await play(url);
  }
  function apply(entry){if(!entry)return;forget();if(follow)profile=overrides[entry.id]||entry.voicePreset||defaults[entry.id]||'girl';persist();refresh();}
  player.onplay=function(){stage.classList.add('speaking');byId('resume-voice').hidden=true;compact();};player.onended=function(){stage.classList.remove('speaking');byId('stop-reply').hidden=true;compact();};player.onerror=function(){stage.classList.remove('speaking');announce('声音未能播放，请重新试听。');};
  window.addEventListener('lingxi-native-speech',function(event){var detail=event.detail;if(detail.state==='ready'||detail.state==='unavailable'){refresh();return;}if(detail.id!==activeId||!activeId)return;
    if(detail.state==='cancelled'||detail.state==='error')speechPlan.cancel();
    if(detail.state==='end'&&activeId===firstId){
      var tail=speechPlan.end();
      if(tail&&byId('voice').checked&&!document.hidden){
        stage.classList.remove('speaking');window.lingxiAudioLevel=undefined;launch(tail);return;
      }
    }
    if(detail.state==='level'){window.lingxiAudioLevel=detail.level;return;}if(detail.state==='preparing'){return;}if(detail.state==='fallback'){announce('在线声音暂未接通，正在使用离线备用…');return;}stage.classList.toggle('speaking',detail.state==='start');if(detail.state==='start'){byId('voice-feedback').hidden=true;return;}window.lingxiAudioLevel=undefined;byId('stop-reply').hidden=true;compact();if(detail.state==='error')announce('朗读未能完成，请检查网络或缩短文本后重试。');});
  window.addEventListener('lingxi-thinking',function(){
    stop();speechPlan=window.lingxiSpoken.make();
    var cap=window.lingxiPhoneCapabilities();
    if(!cat()&&byId('voice').checked&&cap.ttsOnline!==false&&cap.tts){
      if(early)speechPlan.arm();
      if(typeof LingxiAndroid.prepareSpeech==='function')LingxiAndroid.prepareSpeech();
    }
  });
  window.addEventListener('lingxi-auth-locked',forget);
  document.addEventListener('visibilitychange',function(){if(document.hidden&&firstId)stop();});
  window.lingxiSpeech={offer:offer,finish:finish,speak:speak,stop:stop,previewCurrent:previewCurrent,configuration:function(){return {profile:cat()?'meow':profile,speed:speed,online:window.lingxiPhoneCapabilities().ttsOnline!==false,follow:follow};}};
  byId('voice-settings').onclick=function(){refresh();var dlg=byId('voice-dialog');if(window.lingxiDialog&&typeof window.lingxiDialog.open==='function')window.lingxiDialog.open(dlg);else if(dlg&&!dlg.open)dlg.showModal();};byId('voice-close').onclick=function(){byId('voice-dialog').close();};
  byId('voice-preset').onchange=function(){if(!names[this.value])return;stop();profile=this.value;var entry=window.lingxiAvatar&&window.lingxiAvatar.activeModel;if(entry&&follow)overrides[entry.id]=profile;persist();refresh();};
  byId('follow-avatar-voice').onchange=function(){follow=this.checked;apply(window.lingxiAvatar&&window.lingxiAvatar.activeModel);persist();};
  byId('voice-speed').onchange=function(){speed=Number(this.value);stop();persist();};
  byId('online-voice').onchange=function(){stop();LingxiAndroid.setOnlineVoice(this.checked);refresh();};
  byId('voice-try-current').onclick=previewCurrent;byId('avatar-voice-preview').onclick=previewCurrent;byId('enable-chinese-voice').onclick=previewCurrent;
  byId('voice-stop').onclick=stop;byId('stop-reply').onclick=stop;byId('replay-reply').onclick=function(){if(lastText)speak(lastText,true);};byId('resume-voice').onclick=function(){player.play().catch(function(){announce('播放未能启动，请重新试听。');});};
  document.querySelectorAll('[data-voice-preview]').forEach(function(button){button.onclick=function(){if(cat()){previewCurrent();return;}stop();profile=button.dataset.voicePreview;var entry=window.lingxiAvatar&&window.lingxiAvatar.activeModel;if(entry&&follow)overrides[entry.id]=profile;persist();refresh();previewCurrent(true);};});
  window.addEventListener('lingxi-avatar-changed',function(event){apply(event.detail);});window.addEventListener('lingxi-conversation-cleared',forget);window.addEventListener('lingxi-visitor-leaving',forget);window.addEventListener('pagehide',stop);refresh();
})();
