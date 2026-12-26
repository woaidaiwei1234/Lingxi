(function(){
  'use strict';
  function init(){
    var $=function(id){return document.getElementById(id);},app=$('lingxi-app'),main=app.querySelector('main');
    if(!app||!main)return;
    document.body.classList.add('ui-v062');main.id='companion-page';main.classList.add('lx-page');
    var icons={home:'<path d="M4 10.5 12 4l8 6.5V20H4Z"/><path d="M9 20v-7h6v7"/>',iot:'<rect x="5" y="5" width="14" height="14" rx="4"/><path d="M9 1v4m6-4v4M9 19v4m6-4v4M1 9h4m-4 6h4m14-6h4m-4 6h4"/>',notes:'<path d="M6 3h12v18H6Z"/><path d="M9 8h6m-6 4h6m-6 4h4M3 7h3m-3 5h3m-3 5h3"/>',settings:'<path d="M4 7h16M4 17h16"/><circle cx="9" cy="7" r="3"/><circle cx="15" cy="17" r="3"/>',lamp:'<path d="m8 3-4 10h16L16 3ZM12 13v7m-4 1h8"/>',sensor:'<path d="M10 14.5V5a2 2 0 0 1 4 0v9.5a4 4 0 1 1-4 0Z"/><path d="M12 9v8"/>',arrow:'<path d="m9 5 7 7-7 7"/>',user:'<circle cx="12" cy="8" r="3"/><path d="M5 21v-2a7 7 0 0 1 14 0v2"/>',spark:'<path d="m12 2 2.8 7.2L22 12l-7.2 2.8L12 22l-2.8-7.2L2 12l7.2-2.8Z"/>'};
    function icon(name){return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+icons[name]+'</svg>';}
    var nav=document.createElement('nav');nav.className='lx-nav';nav.setAttribute('aria-label','主导航');
    [['companion','home','陪伴'],['iot','iot','物联'],['notes','notes','小本'],['settings','settings','设置']].forEach(function(item){var b=document.createElement('button');b.type='button';b.dataset.page=item[0];b.innerHTML=icon(item[1])+'<span>'+item[2]+'</span>';b.setAttribute('aria-label',item[2]);b.onclick=function(){navigate(item[0]);};nav.appendChild(b);});app.appendChild(nav);
    function page(id,content){var el=document.createElement('section');el.id=id+'-page';el.className='lx-page lx-scroll-page';el.hidden=true;el.innerHTML=content;app.appendChild(el);return el;}
    window.lingxiIot.mount(page('iot',''));
    var notes=page('notes','<div class="lx-page-heading"><div><span class="lx-eyebrow">LITTLE THINGS</span><h1>把小事，好好收着</h1><p>留住你愿意分享的偏好，也留一句给稍后的自己。</p></div></div><div class="lx-notes-card"></div>');
    var tabs=document.querySelector('.workspace>.tabs'),notesCard=notes.querySelector('.lx-notes-card');notesCard.appendChild(tabs);notesCard.appendChild($('memory-panel'));notesCard.appendChild($('reminder-panel'));
    $('chat-tab').hidden=true;tabs.setAttribute('aria-label','小本内容');
    var noteSelection='memory';
    ['memory','reminder'].forEach(function(name){$(name+'-tab').onclick=function(){noteSelection=name;['memory','reminder'].forEach(function(n){$(n+'-panel').hidden=n!==name;$(n+'-tab').setAttribute('aria-selected',String(n===name));});$('chat-panel').hidden=false;};});
    $('memory-tab').click();
    var memoryDescriptions=$('memory-panel').querySelectorAll('.panel-title p');if(memoryDescriptions[0])memoryDescriptions[0].textContent='小本保存在本机。文字聊天会带上相关内容，通话只在打开「接着聊」时带上。关闭自动记忆会保留已有内容。';if(memoryDescriptions[1])memoryDescriptions[1].textContent='可以手动添加，也可以聊天时说「记住：…」。';
    if($('hand-toggle'))$('hand-toggle').setAttribute('aria-label','手势互动');
    var settings=page('settings','<div class="lx-page-heading"><div><span class="lx-eyebrow">MAKE IT YOURS</span><h1>调成，你喜欢的样子</h1><p>声音、连接与日常设置，在这里慢慢调整。</p></div><span class="lx-version">灵犀</span></div><div class="lx-settings-grid"><section class="lx-settings-card"><h2>陪伴偏好</h2><button type="button" class="lx-setting-row" id="lx-voice-settings"><span class="lx-row-icon">♫</span><span><strong>声音与朗读</strong><small>角色音色、语速与云端声音</small></span>'+icon('arrow')+'</button><button type="button" class="lx-setting-row" id="lx-ai-settings"><span class="lx-row-icon">'+icon('spark')+'</span><span><strong>AI 连接</strong><small id="lx-ai-summary">查看当前连接</small></span>'+icon('arrow')+'</button><button type="button" class="lx-setting-row" id="lx-speech-settings"><span class="lx-row-icon">◎</span><span><strong>语音输入</strong><small>识别方式与服务配置</small></span>'+icon('arrow')+'</button><button type="button" class="lx-setting-row" id="lx-switch-visitor"><span class="lx-row-icon">' + icon('user') + '</span><span><strong>切换昵称</strong><small>换一个称呼，开启新的对话</small></span>'+icon('arrow')+'</button></section><section class="lx-settings-card"><h2>设备与屏幕</h2><div class="lx-brightness"><div><strong>屏幕亮度</strong><span id="lx-brightness-value">跟随系统</span></div><label class="sr-only" for="lx-brightness-range">屏幕亮度</label><input id="lx-brightness-range" type="range" min="5" max="100" value="70"><button type="button" id="lx-brightness-system" class="lx-link-button">跟随系统亮度</button></div><button type="button" class="lx-setting-row" id="lx-device-settings"><span class="lx-row-icon">⌁</span><span><strong>网络与设备</strong><small>连接 Wi-Fi，查看网络状态</small></span>'+icon('arrow')+'</button><a href="/credits.html" class="lx-setting-row"><span class="lx-row-icon">ⓘ</span><span><strong>关于灵犀</strong><small>模型来源与开源许可</small></span>'+icon('arrow')+'</a><button type="button" class="lx-exit-button" id="lx-exit">退出到系统桌面 <span>需要管理员密码 ↗</span></button></section></div>');
    var chatTitle=document.createElement('div');chatTitle.className='lx-chat-title';chatTitle.innerHTML='<div><span class="lx-eyebrow">JUST YOU & ME</span><h2>陪你，聊一会儿</h2></div>';$('new-chat').textContent='新对话 ↗';chatTitle.appendChild($('new-chat'));document.querySelector('.workspace').prepend(chatTitle);
    $('message').setAttribute('rows','1');
    var current='companion';
    function navigate(name){
      if(['companion','iot','notes','settings','call'].indexOf(name)<0)return;
      if(current!==name)window.dispatchEvent(new CustomEvent('lingxi-ui-before-page',{detail:{from:current,to:name}}));
      current=name;document.body.dataset.lxPage=name;document.body.classList.remove('phone-chat');
      ['companion','iot','notes','settings','call'].forEach(function(n){var section=$(n+'-page');if(section)section.hidden=n!==name;});
      nav.querySelectorAll('button').forEach(function(b){b.setAttribute('aria-current',b.dataset.page===name?'page':'false');});
      if(name==='companion')$('chat-panel').hidden=false;
      if(name==='notes')$(noteSelection+'-tab').click();
      if(name==='settings')refreshSettings();
      if(name!=='companion'){try{if(window.lingxiMic)window.lingxiMic.cancel();if(window.lingxiHandTracking)window.lingxiHandTracking.stop();}catch(e){}}
      window.dispatchEvent(new CustomEvent('lingxi-ui-page',{detail:{page:name}}));
      window.dispatchEvent(new Event('resize'));if(document.activeElement&&document.activeElement.blur)document.activeElement.blur();
    }
    window.lingxiUi={navigate:navigate,page:function(){return current;}};
    $('phone-settings').onclick=function(){navigate('settings');};$('menu-device').onclick=function(){navigate('settings');$('lingxi-menu').hidden=true;};
    $('phone-character').onclick=function(){navigate('companion');};$('phone-chat').onclick=function(){navigate('companion');};
    window.lingxiPhoneBack=function(){var dialog=document.querySelector('dialog[open]');if(dialog)dialog.close();else navigate('companion');};
    window.addEventListener('lingxi-native-recognition',function(e){if(e.detail.state==='result')navigate('companion');});
    window.addEventListener('lingxi-visitor-leaving',function(){navigate('companion');});
    $('lx-voice-settings').onclick=function(){$('voice-settings').click();};$('lx-ai-settings').onclick=function(){$('settings').click();};$('lx-switch-visitor').onclick=function(){$('visitor-switch').click();};
    function nativeAction(method){if(typeof LingxiAndroid[method]==='function')LingxiAndroid[method]();}
    $('lx-device-settings').onclick=function(){nativeAction('deviceSettings');};$('lx-speech-settings').onclick=function(){nativeAction('speechSettings');};$('lx-exit').onclick=function(){nativeAction('exitKiosk');};
    var enableMode=document.createElement('button');enableMode.type='button';enableMode.className='lx-setting-row';enableMode.hidden=true;enableMode.innerHTML='<span class="lx-row-icon">'+icon('home')+'</span><span><strong>开启专用模式</strong><small>让灵犀常驻这台设备</small></span>'+icon('arrow');enableMode.onclick=function(){nativeAction('enableKiosk');};$('lx-exit').before(enableMode);
    function refreshSettings(){
      $('lx-ai-summary').textContent=$('status').textContent||'查看当前连接';
      var capabilities=window.lingxiPhoneCapabilities();
      enableMode.hidden=!!capabilities.usbKiosk||capabilities.kiosk!==false;
      if(capabilities.usbKiosk)$('lx-exit').textContent=capabilities.kiosk?'管理员退出专机':'返回系统桌面';
      settings.querySelector('.lx-version').textContent='灵犀'+(capabilities.version?' '+capabilities.version:'');
      try{var value=JSON.parse(LingxiAndroid.displayInfo());$('lx-brightness-range').value=String(value.brightness<0?value.system:value.brightness);$('lx-brightness-value').textContent=value.brightness<0?'跟随系统':value.brightness+'%';}catch(e){}
    }
    window.addEventListener('lingxi-kiosk-updated',refreshSettings);
    $('lx-brightness-range').oninput=function(){$('lx-brightness-value').textContent=this.value+'%';if(LingxiAndroid.setBrightness)LingxiAndroid.setBrightness(Number(this.value));};$('lx-brightness-system').onclick=function(){if(LingxiAndroid.setBrightness)LingxiAndroid.setBrightness(-1);refreshSettings();};
    navigate('companion');
  }
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();
})();
