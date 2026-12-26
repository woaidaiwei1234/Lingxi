(function(){'use strict';function init(){
 var $=function(id){return document.getElementById(id);},app=$('lingxi-app');if(!app||!window.lingxiUi)return;
 var page=document.createElement('section');page.id='call-page';page.className='lx-page lx-call-page';page.hidden=true;
 page.innerHTML='<div class="call-top"><button id="call-back" type="button" aria-label="返回陪伴">← 返回</button><span>语音通话</span><div class="call-live-pill" aria-live="polite"><span class="call-live-dot" aria-hidden="true"></span><span id="call-status" role="status">准备就绪</span><span id="call-timer" hidden>00:00</span></div><button id="call-config" type="button" aria-label="通话设置">设置</button></div><div class="call-center"><span class="call-test-tag">手机直连</span><div class="call-orbit" aria-hidden="true"><span>✳</span></div><h1>和灵犀，连上线</h1><small id="call-stats"></small></div><div class="call-actions"><button id="call-mute" type="button" disabled aria-pressed="false"><span>◎</span>静音</button><button id="call-interrupt" type="button" disabled><span>Ⅱ</span>打断</button><button id="call-start" type="button" class="call-primary"><span>↗</span>开始通话</button><button id="call-hangup" type="button" class="call-hangup" hidden><span>↙</span>挂断</button></div><p class="call-note">联网通话，随时可以打断。</p>';
 app.appendChild(page);
 function roleDisplayName(){return (window.lingxiCharacter&&window.lingxiCharacter.name)||'灵犀';}
 var entry=document.createElement('button');entry.id='open-call';entry.type='button';entry.textContent='通话 ↗';entry.setAttribute('aria-label','与灵犀通话');entry.onclick=function(){window.lingxiUi.navigate('call');refresh();};document.querySelector('.lx-chat-title').appendChild(entry);
 var noticeUntil=0,noticeText='',noticeTimer=0;
 var data={},started=0,timerHandle=0,savedChatScroll=0,savedDraft='';
 var stage=$('character'),home=stage.parentNode,after=stage.nextSibling,avatarOrigin=null,avatarAnimation=null,mounted=false,wasActive=false,finished={},lastCommitted='',framePending=false;
 var slot=document.createElement('div');slot.className='call-model-slot';page.prepend(slot);
 function avatarPose(){
  var model=window.lingxiAvatar&&window.lingxiAvatar.instance;
  var canvas=$('live-canvas'),rect=canvas.getBoundingClientRect();
  if(!model||!rect.width||!rect.height||!canvas.clientWidth||!canvas.clientHeight)return null;
  var xRatio=rect.width/canvas.clientWidth,yRatio=rect.height/canvas.clientHeight;
  return {x:rect.left+model.x*xRatio,y:rect.top+model.y*yRatio,scale:model.scale.x*xRatio};
 }
 function slideAvatar(from){
  if(avatarAnimation){avatarAnimation.cancel();avatarAnimation=null;}
  if(!from||!stage.animate||matchMedia('(prefers-reduced-motion: reduce)').matches)return;
  var to=avatarPose(),rect=stage.getBoundingClientRect();
  if(!to||to.scale<=0)return;
  var origin=(to.x-rect.left)+'px '+(to.y-rect.top)+'px';
  avatarAnimation=stage.animate([
    {transform:'translate('+(from.x-to.x)+'px,'+(from.y-to.y)+'px) scale('+(from.scale/to.scale)+')',transformOrigin:origin},
    {transform:'none',transformOrigin:origin}
  ],{duration:440,easing:'cubic-bezier(.32,0,.2,1)'});
 }
 function mount(){
  if(mounted)return;
  mounted=true;
  var msgEl=$('messages'),draftEl=$('message');
  if(msgEl)savedChatScroll=msgEl.scrollTop;
  if(draftEl)savedDraft=draftEl.value;
  if(window.lingxiIme)window.lingxiIme.close();
  document.body.classList.add('call-immersive');
  slot.appendChild(stage);
  if(window.lingxiAvatar)window.lingxiAvatar.callMode(true);
  slideAvatar(avatarOrigin);
 }
 function restore(to){
  if(!mounted)return;
  mounted=false;
  document.body.classList.remove('call-immersive');
  home.insertBefore(stage,after);
  stage.classList.remove('speaking');
  window.lingxiAudioLevel=undefined;
  if(window.lingxiAvatar){
    window.lingxiAvatar.callState('ENDED',0);
    window.lingxiAvatar.callMode(false);
  }
  slideAvatar(to==='companion'?avatarOrigin:null);
  requestAnimationFrame(function(){
    var msgEl=$('messages'),draftEl=$('message');
    if(draftEl&&savedDraft&&!draftEl.value)draftEl.value=savedDraft;
    if(msgEl)msgEl.scrollTop=savedChatScroll;
  });
 }
 window.addEventListener('lingxi-ui-before-page',function(e){
  var d=e.detail;
  var movesAvatar=(d.from==='companion'&&d.to==='call')||(d.from==='call'&&d.to==='companion');
  avatarOrigin=movesAvatar?avatarPose():null;
 });
 entry.onclick=function(){window.lingxiUi.navigate('call');};
 page.querySelector('.call-test-tag').id='call-mode-label';page.querySelector('.call-note').id='call-note';
 var captions=document.createElement('div');captions.className='call-captions';captions.innerHTML='<div id="call-error-card" class="call-error-card" hidden><p id="call-error-text"></p><div class="call-error-btns"><button type="button" id="call-error-retry" class="lx-btn lx-btn-primary lx-btn-sm">重试连接</button><button type="button" id="call-error-config" class="lx-btn lx-btn-secondary lx-btn-sm">连接设置</button></div></div><p id="mobile-call-hint" class="call-you"></p><button id="call-context" type="button" aria-pressed="false" aria-describedby="context-detail"><span class="context-line">接着聊<span aria-hidden="true" class="context-switch"></span></span><span id="context-detail"></span></button><p id="call-transcript"></p><p id="call-reply"></p>';page.querySelector('.call-center').appendChild(captions);
 var contextChoice=null,contextButton=$('call-context');
 function showContext(){
  contextButton.hidden=!!data.active;
  if(data.active)return;
  var api=window.lingxiCallContext;
  var include=contextChoice===null?!!(data.state!=='error'&&data.continue_default===true&&api&&api.defaultInclude()):contextChoice;
  contextButton.setAttribute('aria-pressed',String(include));
  $('context-detail').textContent=include?'带上最多 6 条消息和小本摘要':'不带上次聊天和小本';
 }
 contextButton.onclick=function(){
  if(data.active)return;
  contextChoice=contextButton.getAttribute('aria-pressed')!=='true';
  showContext();
 };
 function settings(){if(data.active)native('stopCall');window.lingxiUi.navigate('settings');}
 $('call-error-config').onclick=settings;
 $('call-error-retry').onclick=function(){$('call-start').click();};
 function syncCallTimer(){
  var timerEl=$('call-timer');if(!timerEl)return;
  if(!started||!data.active){timerEl.hidden=true;timerEl.textContent='00:00';if(timerHandle){clearInterval(timerHandle);timerHandle=0;}return;}
  timerEl.hidden=false;
  var seconds=Math.max(0,Math.floor((Date.now()-started)/1000));
  timerEl.textContent=String(Math.floor(seconds/60)).padStart(2,'0')+':'+String(seconds%60).padStart(2,'0');
  if(!timerHandle&&!document.hidden)timerHandle=setInterval(syncCallTimer,1000);
 }
 function native(method,value){try{if(!window.LingxiAndroid||typeof LingxiAndroid[method]!=='function')throw new Error('missing bridge');if(arguments.length>1)LingxiAndroid[method](value);else LingxiAndroid[method]();return true;}catch(e){if(window.lingxiLogError)window.lingxiLogError('call',String(method)+' failed',e&&e.message||String(e));else if(window.LingxiAndroid&&typeof LingxiAndroid.logError==='function'){try{LingxiAndroid.logError();}catch(ig){console.warn('[lingxi] logError failed',ig);}}$('call-status').textContent='操作未完成，请重新打开灵犀后重试。';return false;}}
 function render(next,fromEvent){data=next||{};var active=!!data.active;var who=roleDisplayName();if(active&&!started)started=Date.now();if(!active)started=0;syncCallTimer();
  if(wasActive&&!active)contextChoice=null;
  showContext();
  $('call-start').hidden=active;$('call-hangup').hidden=!active;$('call-mute').disabled=!active;$('call-interrupt').disabled=!active||['playing','processing','waiting'].indexOf(data.state)<0;
  $('call-mute').setAttribute('aria-pressed',String(!!data.muted));$('call-mute').setAttribute('aria-label',data.muted?'取消静音':'静音');$('call-mute').innerHTML='<span>◎</span>'+(data.muted?'取消静音':'静音');page.dataset.state=data.state||'idle';page.dataset.active=String(active);
  var label={connecting:'连接中…',listening:'倾听中',processing:'思考中…',playing:'播报中',muted:'已静音',waiting:'已打断 · 等待说话',ended:'通话已结束',error:'连接失败'}[data.state];$('call-status').textContent=label||'准备就绪';
  var errCard=$('call-error-card'),errText=$('call-error-text');
  if(errCard&&errText){var isErr=data.state==='error';errCard.hidden=!isErr;if(isErr)errText.textContent=data.message||'连接未完成，请检查手机网络后重试。';}
  page.querySelector('.call-top>span').textContent='与'+who+'通话';
  page.querySelector('.call-center h1').textContent=who;
  $('call-mode-label').textContent=data.cloud_asr?'在线识别 · 云端对话':'手机识别 · 云端对话';
  $('call-note').textContent=data.cloud_asr?'录音发给识别服务，文字发给 DeepSeek。':'手机识别语音，文字发给 DeepSeek。';
  $('call-stats').textContent=active?(data.muted?'麦克风已关闭':'可随时打断'):'使用当前角色的音色和语速';
  if(data.state==='playing')$('call-status').textContent=who+'正在回答';
  $('mobile-call-hint').textContent=active||data.state==='error'?'':$('call-note').textContent;
  $('call-config').disabled=active;
  $('call-transcript').textContent=data.transcript?'你：'+data.transcript:'';$('call-reply').textContent=data.reply?who+'：'+data.reply:'';
  if(data.state==='error'){$('call-reply').textContent='';}
  var showingReply=Boolean(data.reply&&(data.state==='playing'||!data.transcript));
  $('call-transcript').hidden=showingReply;$('call-reply').hidden=!showingReply;
  if(!active || !wasActive || data.state==='playing'){noticeUntil=0;noticeText='';}
  if(active && /^(没有听清|米团这次)/.test(data.message||'')){
    noticeText=data.message;noticeUntil=Date.now()+3500;
    clearTimeout(noticeTimer);
    noticeTimer=setTimeout(function(){
      if(data.active&&data.state==='listening'&&$('call-status').textContent===noticeText)$('call-status').textContent='倾听中';
      noticeUntil=0;
    },3500);
  }
  if(active && data.state==='listening' && Date.now()<noticeUntil)$('call-status').textContent=noticeText;
  $('call-transcript').className='call-you';$('call-reply').className='call-ai';if(lastCommitted&&data.transcript===lastCommitted&&data.phase==='LISTENING'){$('call-transcript').textContent='';$('call-reply').textContent='';}
  if(window.lingxiAvatar&&mounted)window.lingxiAvatar.callState(data.phase||({playing:'SPEAKING',processing:'THINKING',waiting:'INTERRUPTED',listening:'LISTENING'}[data.state]||'IDLE'),data.state==='playing'?undefined:0);
  if(!active||!wasActive){lastCommitted='';finished={};page.querySelectorAll('.call-history-turn').forEach(function(n){n.remove();});}
  var ended=wasActive&&!active;
  wasActive=active;
  if(ended&&mounted&&data.state==='ended'&&window.lingxiUi.page()==='call')window.lingxiUi.navigate('companion');
  if(!framePending){framePending=true;requestAnimationFrame(function(){framePending=false;captions.scrollTop=data.active?captions.scrollHeight:0;});}
 }
 function refresh(){try{var snapshot=JSON.parse(LingxiAndroid.callInfo());if(!snapshot.active&&snapshot.state==='ended')snapshot.state='idle';render(snapshot);}catch(e){render({state:'error',message:'语音暂不可用，请重新打开灵犀。'});}}
 $('call-start').onclick=function(){if(data.active)return;if(window.lingxiSpeech)window.lingxiSpeech.stop();if(window.lingxiMic)window.lingxiMic.cancel();if(typeof window.cancelPendingChat==='function')window.cancelPendingChat(false);native('setCallCharacter',window.lingxiCharacter&&window.lingxiCharacter.id||'cyannyan');var api=window.lingxiCallContext;
  var include=contextButton.getAttribute('aria-pressed')==='true';
  if(!api||!native('configureCall',JSON.stringify(api.snapshot(include))))return;
  contextChoice=null;
  native('startCall');};
 $('call-hangup').onclick=function(){native('stopCall');};$('call-mute').onclick=function(){native('muteCall',!data.muted);};$('call-interrupt').onclick=function(){native('interruptCall');};
 $('call-back').onclick=function(){if(data.active)native('stopCall');window.lingxiUi.navigate('companion');};$('call-config').onclick=settings;
 window.addEventListener('lingxi-call',function(e){render(e.detail,true);});window.addEventListener('lingxi-ui-page',function(e){if(e.detail.page!=='call'){contextChoice=null;if(data.active)native('stopCall');restore(e.detail.page);}else{mount();refresh();}});
 window.addEventListener('lingxi-call-audio',function(e){var a=e.detail;if(data.active&&a.generation===data.generation&&window.lingxiAvatar)window.lingxiAvatar.callState('SPEAKING',a.level||0);});
 window.addEventListener('lingxi-call-turn',function(e){var t=e.detail;if(!data.active||!t.id||finished[t.id])return;finished[t.id]=true;lastCommitted=t.user;var block=document.createElement('div');block.className='call-history-turn';var u=document.createElement('p'),a=document.createElement('p');u.className='call-you';a.className='call-ai';u.textContent='你：'+t.user;a.textContent=roleDisplayName()+'：'+t.reply;block.append(u,a);captions.insertBefore(block,$('call-transcript'));if(!t.synthetic&&window.lingxiCallContext)window.lingxiCallContext.accept(t);});
 window.addEventListener('lingxi-device-resume',refresh);window.addEventListener('pageshow',refresh);document.addEventListener('visibilitychange',function(){if(document.hidden){if(timerHandle){clearInterval(timerHandle);timerHandle=0;}}else{refresh();}});
 var back=window.lingxiPhoneBack;window.lingxiPhoneBack=function(){if(window.lingxiUi.page()==='call'){if(data.active)native('stopCall');window.lingxiUi.navigate('companion');return;}back();};
 refresh();
 }if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();})();
