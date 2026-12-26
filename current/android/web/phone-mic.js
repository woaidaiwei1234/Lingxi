(function(){
  var byId=function(id){return document.getElementById(id);},button=byId('mic'),cancelButton=byId('mic-cancel'),status=byId('mic-status'),state='idle',draft='',heard='',clock,tick=0;
  function chatBusy(){return !!(window.lingxiChatPending || (window.lingxiPhoneCapabilities&&window.lingxiPhoneCapabilities().voicePhase==='thinking'));}
  function controls(next){status.dataset.quiet="false";state=next;var active=['starting','recording','processing'].indexOf(next)>=0;button.setAttribute('aria-pressed',String(active));button.textContent=next==='recording'?'结束录音':next==='starting'?'准备录音…':next==='processing'?'正在识别…':'🎙 语音输入';button.setAttribute('aria-label',next==='recording'?'结束录音':next==='starting'?'正在打开麦克风':next==='processing'?'正在识别':'语音输入');button.disabled=next==='starting'||next==='processing'||(next==='idle'&&chatBusy());cancelButton.hidden=!active;status.dataset.state=next;}
  function cancel(){clearInterval(clock);LingxiAndroid.stopRecognition();controls('idle');heard='';status.textContent='';status.dataset.quiet='true';}
  function ready(){status.dataset.quiet="true";var capabilities=window.lingxiPhoneCapabilities();button.disabled=!capabilities.asr||chatBusy();if(capabilities.asr)status.textContent=capabilities.asrMode==='offline'?'语音转文字后，可检查再发送。':capabilities.asrOnlineConfigured?'语音转文字后，可检查再发送。':'语音输入可用，可在设置中调整识别方式。';else status.textContent=capabilities.asrState==='loading'?'正在准备离线语音…':'识别暂未就绪，请重新打开应用';}
  window.lingxiMic={cancel:cancel,get state(){return state;},refresh:ready};
  document.querySelector('.mic-help').hidden=true;ready();
  button.onclick=function(){
    if(state==='recording'){clearInterval(clock);controls('processing');status.textContent='正在整理识别结果…';LingxiAndroid.finishRecognition();return;}
    if(state!=='idle')return;
    if(chatBusy()){status.textContent='正在生成回复，请稍后再录音';return;}
    // Serial: stop TTS before opening the mic.
    window.lingxiSpeech&&window.lingxiSpeech.stop();draft=byId('message').value;heard='';LingxiAndroid.startRecognition();
  };
  cancelButton.onclick=cancel;
  window.addEventListener('lingxi-native-recognition',function(event){
    var detail=event.detail;
    if(detail.state==='ready'){ready();return;}
    if(detail.state==='unavailable'){controls('idle');ready();return;}
    if(detail.state==='partial'){heard=detail.text||'';status.textContent=heard?'听到：'+heard:'正在听 · '+tick+' / 30秒';return;}
    if(detail.state!=='recording')clearInterval(clock);
    if(detail.state==='starting'){controls('starting');status.textContent='正在打开麦克风…';return;}
    if(detail.state==='recording'){controls('recording');tick=0;status.textContent='正在听 · 0 / 30秒';clock=setInterval(function(){tick++;if(!heard)status.textContent='正在听 · '+tick+' / 30秒';},1000);return;}
    if(detail.state==='processing'){controls('processing');status.textContent=detail.text||(detail.engine==='online'?'正在联网识别…':'正在整理识别结果…');return;}
    controls('idle');
    if(detail.state==='result'&&detail.text){var current=byId('message').value;byId('message').value=current+(current?'\n':'')+detail.text;status.textContent=(detail.engine==='online'?'联网识别完成':detail.engine==='offline-fallback'?'已使用离线备用':'离线识别完成')+'，检查文字后点发送';heard='';}
    else status.textContent=detail.state==='error'?detail.text||'没有听清，请重试':'离线识别已停止，未发送对话';
  });
  window.addEventListener('lingxi-thinking',function(){cancel();ready();});
  window.addEventListener('lingxi-reply',function(){ready();});
  window.addEventListener('lingxi-avatar-changed',cancel);window.addEventListener('lingxi-visitor-leaving',cancel);window.addEventListener('pagehide',cancel);
  document.addEventListener('visibilitychange',function(){if(document.hidden)cancel();});
  window.addEventListener('lingxi-speech-settings',function(){cancel();ready();});
})();
