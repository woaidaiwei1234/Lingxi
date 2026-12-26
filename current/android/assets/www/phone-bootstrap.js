/* Compatibility and an asynchronous bridge for the phone's bundled WebView. */
window.lingxiAndroid=true;
try{window.lingxiAvatarZoom=Math.max(.9,Math.min(1.6,Number(localStorage.getItem('lingxi-stage-zoom-v1'))||1.1));}catch(error){window.lingxiAvatarZoom=1.1;}
if(!Object.hasOwn)Object.hasOwn=function(object,key){return Object.prototype.hasOwnProperty.call(object,key);};
if(!Array.prototype.at)Object.defineProperty(Array.prototype,'at',{value:function(index){index=Math.trunc(index)||0;return this[index<0?this.length+index:index];}});
if(!Element.prototype.replaceChildren)Element.prototype.replaceChildren=function(){while(this.firstChild)this.removeChild(this.firstChild);this.append.apply(this,arguments);};
if(!crypto.randomUUID)crypto.randomUUID=function(){var bytes=new Uint8Array(16);crypto.getRandomValues(bytes);bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;var h=Array.from(bytes,function(v){return v.toString(16).padStart(2,'0');}).join('');return h.slice(0,8)+'-'+h.slice(8,12)+'-'+h.slice(12,16)+'-'+h.slice(16,20)+'-'+h.slice(20);};
if(!HTMLFormElement.prototype.requestSubmit)HTMLFormElement.prototype.requestSubmit=function(){var button=document.createElement('button');button.type='submit';button.hidden=true;this.appendChild(button);button.click();button.remove();};
if(window.HTMLDialogElement&&!HTMLDialogElement.prototype.showModal){HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','');};HTMLDialogElement.prototype.close=function(){this.removeAttribute('open');this.dispatchEvent(new Event('close'));};}
(function(){
  var originalFetch=window.fetch.bind(window),sequence=0,pending=new Map(),cancelledIds=new Set(),pageId=crypto.randomUUID();
  window.lingxiNativeResult=function(id,status,body){cancelledIds.delete(id);var job=pending.get(id);if(!job)return;job.clean();job.resolve(new Response(JSON.stringify(body),{status:status,headers:{'Content-Type':'application/json; charset=utf-8'}}));};
  window.lingxiNativeStream=function(detail){if(!detail||!detail.id||cancelledIds.has(detail.id)||!pending.has(detail.id))return;window.dispatchEvent(new CustomEvent('lingxi-stream',{detail:detail}));};
  window.fetch=function(input,options){
    var url=new URL(typeof input==='string'?input:input.url,location.href);
    if(url.origin!==location.origin||url.pathname.indexOf('/api/')!==0)return originalFetch(input,options);
    options=options||{};
    return new Promise(function(resolve,reject){
      var id=pageId+'_'+String(++sequence),signal=options.signal,timer;
      function clean(){clearTimeout(timer);pending.delete(id);if(signal)signal.removeEventListener('abort',abort);}
      function cancelNative(){cancelledIds.add(id);if(cancelledIds.size>64){var oldest=cancelledIds.values().next().value;if(oldest!==undefined)cancelledIds.delete(oldest);}if(window.lingxiCancelStream)try{window.lingxiCancelStream(id);}catch(error){}try{if(LingxiAndroid.cancelRequest)LingxiAndroid.cancelRequest(id);}catch(error){}}
      function abort(){clean();cancelNative();reject(new DOMException('cancelled','AbortError'));}
      if(signal&&signal.aborted){abort();return;}
      pending.set(id,{resolve:resolve,clean:clean,abort:abort});if(signal)signal.addEventListener('abort',abort,{once:true});
      timer=setTimeout(function(){clean();cancelNative();reject(new Error('连接超时，请稍后重试。'));},100000);
      try{LingxiAndroid.request(id,url.pathname.slice(5),typeof options.body==='string'?options.body:'{}');}catch(error){clean();reject(new Error('手机服务未能启动，请重新打开灵犀。'));}
    });
  };
  window.addEventListener('pagehide',function(){Array.from(pending.values()).forEach(function(job){job.abort();});});
  window.lingxiPhoneCapabilities=function(){try{return JSON.parse(LingxiAndroid.capabilities());}catch(error){return {tts:false,asr:false};}};
  document.addEventListener('DOMContentLoaded',function(){
    var byId=function(id){return document.getElementById(id);};
    // LINGXI-UI-2026-11-02: battery + a single menu under the top-left brand.
    function updateBattery(){
      var element=byId('battery');if(!element)return;
      try{
        var info=JSON.parse(LingxiAndroid.battery?LingxiAndroid.battery():'{}');
        if(info&&typeof info.level==='number'&&info.level>=0){element.textContent=(info.charging?'⚡':'🔋')+' '+Math.round(info.level)+'%';element.classList.toggle('low',info.level<=20);}
        else element.textContent='🔋 --';
        setTimeout(function(){try{if(LingxiAndroid.refreshTopBar)LingxiAndroid.refreshTopBar();}catch(error){}},120);
      }catch(error){element.textContent='🔋 --';}
    }
    updateBattery();setInterval(updateBattery,30000);window.addEventListener('lingxi-device-resume',updateBattery);
    var menuButton=byId('lingxi-menu-button'),menu=byId('lingxi-menu');
    function closeMenu(){if(menu)menu.hidden=true;if(menuButton)menuButton.setAttribute('aria-expanded','false');}
    if(menuButton&&menu){
      menuButton.onclick=function(event){if(event)event.stopPropagation();menu.hidden=!menu.hidden;menuButton.setAttribute('aria-expanded',String(!menu.hidden));};
      menu.addEventListener('click',function(event){event.stopPropagation();});
      document.addEventListener('click',closeMenu);
      document.addEventListener('keydown',function(event){if(event.key==='Escape')closeMenu();});
      byId('menu-device').onclick=function(event){event.stopPropagation();closeMenu();try{LingxiAndroid.settings();}catch(error){}};
      byId('menu-nickname').onclick=function(event){event.stopPropagation();closeMenu();var button=byId('visitor-switch');if(button)button.click();};
      byId('menu-connection').onclick=function(event){event.stopPropagation();closeMenu();var button=byId('settings');if(button)button.click();};
    }
    function navigate(chat){document.body.classList.toggle('phone-chat',chat);byId('phone-character').setAttribute('aria-selected',String(!chat));byId('phone-chat').setAttribute('aria-selected',String(chat));window.dispatchEvent(new Event('resize'));if(chat){byId('chat-tab').click();byId('messages').scrollTop=byId('messages').scrollHeight;}}
    byId('phone-character').onclick=function(){navigate(false);document.activeElement.blur();};byId('phone-chat').onclick=function(){navigate(true);};
    byId('phone-settings').onclick=function(){LingxiAndroid.settings();};
    byId('stage-expressions').onclick=function(){document.body.classList.toggle('stage-expressions-open');};
    function zoom(step){window.lingxiAvatarZoom=Math.max(.9,Math.min(1.6,window.lingxiAvatarZoom+step));try{localStorage.setItem('lingxi-stage-zoom-v1',String(window.lingxiAvatarZoom));}catch(error){}window.dispatchEvent(new Event('lingxi-avatar-zoom'));}
    byId('stage-zoom-in').onclick=function(){zoom(.1);};byId('stage-zoom-out').onclick=function(){zoom(-.1);};
    function rememberVisitor(){if(window.lingxiVisitor&&window.lingxiVisitor.name)try{localStorage.setItem('lingxi-device-visitor-v1',window.lingxiVisitor.name);}catch(error){}setTimeout(function(){if(LingxiAndroid.refreshTopBar)LingxiAndroid.refreshTopBar();},100);}
    rememberVisitor();window.addEventListener('lingxi-visitor-entered',rememberVisitor);
    window.lingxiPhoneBack=function(){var dialog=document.querySelector('dialog[open]');if(dialog)dialog.close();else navigate(false);};
    window.addEventListener('lingxi-visitor-leaving',function(){try{localStorage.removeItem('lingxi-device-visitor-v1');}catch(error){}navigate(false);});
    window.addEventListener('lingxi-native-recognition',function(event){if(event.detail.state==='result'&&event.detail.text)navigate(true);});
    // LINGXI-AI-2026-11-03: provider toggle UI for AI 连接 dialog.
    (function setupProviderToggle(){
      function $(id){return document.getElementById(id);}
      function setProvider(next,draft){
        var selected=next||window.lingxiAiProvider||'deepseek';
        // A selection inside the dialog is provisional until a successful probe.
        if(!draft)window.lingxiAiProvider=selected;
        if($('provider-toggle'))$('provider-toggle').dataset.selection=selected;
        ['deepseek','local','auto'].forEach(function(name){
          var button=$('provider-'+name);if(!button)return;
          button.setAttribute('aria-pressed',String(name===selected));
          button.classList.toggle('active',name===selected);
        });
        var deepseekFields=$('deepseek-fields');
        var localNote=$('local-footnote');
        var help=$('connection-help');
        if(deepseekFields)deepseekFields.hidden=selected==='local';
        if(localNote)localNote.hidden=selected==='deepseek';
        if(help){
          if(selected==='local')help.textContent='使用手机本机本地模型（127.0.0.1:18080）。不需要 DeepSeek 密钥。';
          else if(selected==='auto')help.textContent='优先本地模型。本地不可用时，对话和相关记忆会发给 DeepSeek。填写新密钥或切换云端模型会同时测试云端。';
          else help.textContent='使用 DeepSeek 云端。勾选保存后，下次打开应用可继续使用。';
        }
        if(window.lingxiUpdateKeyHint)window.lingxiUpdateKeyHint();
      }
      window.lingxiUpdateKeyHint=function(){
        var hint=$('saved-key-hint');
        var input=$('api-key');
        var remembered=!!window.lingxiAiRemembered;
        if(hint){
          hint.hidden=!remembered;
          hint.textContent=remembered?'已保存密钥，切换回来无需重填。点「测试并连接」即可。':'';
        }
        if(input){
          input.placeholder=remembered?'已保存，可留空直接连接':'请输入 DeepSeek API 密钥';
        }
      };
      ['deepseek','local','auto'].forEach(function(name){
        var button=$('provider-'+name);if(!button)return;
        button.addEventListener('click',function(event){event.preventDefault();setProvider(name,true);});
      });
      setProvider(window.lingxiAiProvider||'deepseek');
      window.lingxiSetAiProvider=setProvider;
      window.addEventListener('lingxi-ai-provider',function(){setProvider(window.lingxiAiProvider||'deepseek');});
    })();
  });
})();
