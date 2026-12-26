/* One live model in three compositions. UI state stays separate from account and voice data. */
(function(){
'use strict';
const by = id => document.getElementById(id);
const body = document.body;
const trim = (n,lo,hi)=>Math.max(lo,Math.min(hi,n));
const full = ()=>({zoom:100,x:0,y:0});
const bounds = {
  // Center offset and frame size, normalized against the original model canvas.
  cyannyan:[-.0128,.0218,.8142,.967],hiyori:[.0123,.0243,.3991,.900],
  haru:[-.0018,-.0063,.8064,.8835],tororo:[-.122,.0155,.6845,.733],
  'deepseek-chan':[.0587,-.0228,.8388,.7767],oliya:[.0036,-.001,.9875,.9952]
};
const near={cyannyan:158,hiyori:210,haru:206,tororo:145,'deepseek-chan':150,oliya:154};
const states=new Map();
let edit=null,menu,editor,returnToDesk=false,backFromOther=false;
const scene=()=>body.classList.contains('call-immersive')?'call':body.classList.contains('lx-desk-mode')?'desk':'chat';
const key=id=>'lingxi-framing-v1:'+scene()+':'+id;
function saved(id){
 const k=key(id);
 if(states.has(k))return states.get(k);
 let value;
 try {
   value=JSON.parse(localStorage.getItem(k));
   if(!value && scene()==='chat'){
     const old=Number(localStorage.getItem('lingxi-stage-zoom-v1'));
     if(old>=.9 && old<=1.6)value={zoom:Math.round(old*100),x:0,y:0};
   }
 }catch(ignored){}
 if(!value || ![value.x,value.y,value.zoom].every(Number.isFinite))value=full();
 states.set(k,value);return value;
}
function persist(k,v){
 const data={zoom:v.zoom,x:v.x,y:v.y};
 states.set(k,data);
 try{localStorage.setItem(k,JSON.stringify(data));return true;}catch(ignored){return false;}
}
function aim(w,h,m,id,ime){
 const [ox,oy,bw,bh]=bounds[id]||[0,0,1,1];
 const context=scene();
 const active=by('call-page')?.dataset.active==='true';
 const top=Math.min(.25,66/h);
 const [u,v,sw,sh]=context==='desk'?[.748,.557,.41,.74]:
   context==='call'?(active?[.5,.424,.71,.769]:[.5,(.957+top)/2,.93,.957-top]):
   ime?[.5,.515,.89,.92]:[.5,(.966+top)/2,.92,.966-top];
 const pose=(edit&&edit.key===key(id))?edit.data:saved(id);
 const zoom=trim(Math.round(pose.zoom),50,260);
 const fit=Math.min(w*sw/(m.lingxiWidth*bw),h*sh/(m.lingxiHeight*bh));
 const scale=fit*zoom/100;
 const width=scale*m.lingxiWidth*bw,height=scale*m.lingxiHeight*bh;
 const anchorY=v*h+Math.max(0,(scale-fit)*m.lingxiHeight*bh/2);
 const cx=trim((u+pose.x)*w,.05*w+.12*width,.95*w-.12*width);
 const cy=trim(anchorY+pose.y*h,.08*h+.16*height,.92*h+.48*height);
 // Keep the face in view when zooming in. Do not write keyboard-time offsets to storage.
 if(edit && edit.key===key(id) && !ime){
   edit.data={zoom:zoom,x:cx/w-u,y:(cy-anchorY)/h};
 }
 return {x:cx-ox*m.lingxiWidth*scale,y:cy-oy*m.lingxiHeight*scale,scale:scale};
}
// Blank-area taps for the retractable toolbar must not steal a model gesture.
function overModel(x,y){
 const a=window.lingxiAvatar,m=a?.instance;
 const box=by('character')?.getBoundingClientRect();
 if(!box||!m)return false;
 const [ox,oy,bw,bh]=bounds[a.activeId]||[0,0,1,1];
 const w=m.lingxiWidth*m.scale.x,h=m.lingxiHeight*m.scale.y;
 return Math.abs(x-box.left-m.x-ox*w)<=w*bw*.5+5 &&
        Math.abs(y-box.top-m.y-oy*h)<=h*bh*.5+5;
}
window.lingxiFrame={aim,overModel};
function fit(){window.lingxiAvatar?.refit?.(true);}
function refresh(){
 if(!edit)return;
 fit();
 by('frame-slider').value=edit.data.zoom;
 by('frame-percent').textContent=edit.data.zoom+'%';
}
function openFrame(){
 const id=window.lingxiAvatar?.activeId;
 if(!id || edit || body.classList.contains('login-pending'))return;
 if(window.lingxiIme?.isOpen?.())window.lingxiIme.close();
 window.lingxiRoom?.close();
 edit={id:id,key:key(id),data:{...saved(id)}};
 editor.classList.toggle('left-panel',scene()==='desk');
 editor.querySelector('strong').textContent=({call:'通话',chat:'打字',desk:'桌面'})[scene()]+'取景';
 body.classList.add('lx-framing');
 try{editor.showModal();}catch(e){edit=null;body.classList.remove('lx-framing');return;}
 refresh();
}
const pointers=new Map();
function endFrame(commit){
 if(!edit)return;
 if(commit && edit.key===key(edit.id)){
   if(!persist(edit.key,edit.data) && typeof window.toast==='function')window.toast('存储不可用，取景仅在本次使用中有效。');
 }
 edit=null;pointers.clear();
 body.classList.remove('lx-framing');
 if(editor.open)editor.close();
 fit();
}
function bindFrame(){
 editor=document.createElement('dialog');editor.id='scene-editor';editor.setAttribute('aria-label','调整角色取景');
 editor.innerHTML='<div class="frame-surface" aria-label="单指拖动，双指缩放"></div>'+
 '<div class="frame-controls"><div><strong>角色取景</strong><output id="frame-percent">100%</output></div>'+
 '<small>单指移动，双指缩放</small><input aria-label="模型大小" id="frame-slider" type="range" min="50" max="260" step="1">'+
 '<div><button id="frame-full">全貌</button><button id="frame-near">近景</button></div>'+
 '<button id="frame-reset">位置居中</button><div><button id="frame-cancel">取消</button><button id="frame-save">保存</button></div></div>';
 body.appendChild(editor);
 const pad=editor.querySelector('.frame-surface');
 let anchor;
 function current(){
   const arr=Array.from(pointers.values()),a=arr[0],b=arr[1]||a;
   return {x:(a.x+b.x)/2,y:(a.y+b.y)/2,d:Math.hypot(a.x-b.x,a.y-b.y)};
 }
 function start(){if(edit && pointers.size)anchor={...current(),pose:{...edit.data}};}
 pad.addEventListener('pointerdown',e=>{
   if(e.button!==0||pointers.size>=2||!edit)return;
   e.preventDefault();pad.setPointerCapture(e.pointerId);pointers.set(e.pointerId,{x:e.clientX,y:e.clientY});start();
 });
 pad.addEventListener('pointermove',e=>{
   if(!edit||!pointers.has(e.pointerId))return;
   pointers.set(e.pointerId,{x:e.clientX,y:e.clientY});
   const p=current(),r=by('character').getBoundingClientRect();
   if(r.width<2||r.height<2)return;
   edit.data={x:anchor.pose.x+(p.x-anchor.x)/r.width,y:anchor.pose.y+(p.y-anchor.y)/r.height,
     zoom:trim(Math.round(anchor.pose.zoom*(anchor.d>4?p.d/anchor.d:1)),50,260)};
   refresh();
 });
 for(const ev of ['pointerup','pointercancel','lostpointercapture']){
   pad.addEventListener(ev,e=>{if(pointers.delete(e.pointerId))start();});
 }
 pad.addEventListener('wheel',e=>{
   if(!edit)return;e.preventDefault();edit.data.zoom=trim(edit.data.zoom-Math.sign(e.deltaY)*5,50,260);refresh();
 },{passive:false});
 editor.addEventListener('cancel',e=>{e.preventDefault();endFrame(false);});
 editor.addEventListener('close',()=>{if(edit&&!editor.open)endFrame(false);});
 by('frame-slider').oninput=e=>{if(edit){edit.data.zoom=+e.target.value;refresh();}};
 by('frame-full').onclick=()=>{edit.data=full();refresh();};
 by('frame-near').onclick=()=>{edit.data={...full(),zoom:near[edit.id]||155};refresh();};
 by('frame-reset').onclick=()=>{edit.data.x=0;edit.data.y=0;refresh();};
 by('frame-cancel').onclick=()=>endFrame(false);
 by('frame-save').onclick=()=>endFrame(true);
 for(const [id,delta] of [['stage-zoom-in',10],['stage-zoom-out',-10]]){
   if(by(id))by(id).onclick=()=>{
     const role=window.lingxiAvatar?.activeId;if(!role)return;
     const v=saved(role);persist(key(role),{...v,zoom:trim(v.zoom+delta,50,260)});fit();
   };
 }
}
const paths={
 frame:'M3 9V4h5m8 0h5v5M3 15v5h5m8 0h5v-5M9 12h6m-3-3v6',
 person:'M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM4 21c0-8 16-8 16 0',
 menu:'M5 12h.1m6.9 0h.1m6.9 0h.1',
 clock:'M21 12A9 9 0 1 1 3 12a9 9 0 0 1 18 0M12 6v6l4 2',
 write:'M7 18l-4 3V6q0-3 3-3h12q3 0 3 3v9q0 3-3 3zM8 9h8m-8 4h5',
 phone:'M6 3H4a2 2 0 0 0-2 2c.4 9 8 16.6 17 17a2 2 0 0 0 2-2v-3l-5-2-2 2a17 17 0 0 1-7-7l2-2-2-5Z'
};
function icon(n){
 return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="'+(n==='menu'?3.6:1.8)+'" aria-hidden="true"><path d="'+paths[n]+'"/></svg>';
}
function tool(node,id,label,name,click){
 const b=document.createElement('button');b.id=id;b.type='button';b.className='scene-tool';b.title=label;
 b.setAttribute('aria-label',label);b.innerHTML=icon(name);b.onclick=click;node.appendChild(b);return b;
}
function desk(silent){
 if(body.classList.contains('login-pending')||window.lingxiUi.page()!=='companion')return;
 if(!window.lingxiInteraction.isDeskMode())window.lingxiInteraction.enterDeskMode(silent);
 fit();
}
function chat(){
 window.lingxiInteraction.exitDeskMode();fit();
 requestAnimationFrame(()=>{const m=by('messages');if(m && !m.scrollTop)m.scrollTop=m.scrollHeight;});
}
function bindMenu(){
 menu=document.createElement('dialog');menu.id='scene-options';
 menu.innerHTML='<div class="scene-menu-title"><strong>陪伴工具</strong><button type="button" aria-label="关闭工具">✕</button></div><div class="scene-options-grid"></div>';
 body.appendChild(menu);
 menu.querySelector('button').onclick=()=>menu.close();
 menu.addEventListener('click',e=>{if(e.target===menu)menu.close();});
 const grid=menu.querySelector('.scene-options-grid');
 for(const [id,label] of [['notes','记忆小本'],['iot','物联设备'],['settings','设置'],['play','猜拳'],['face','面部跟随'],['look','看一眼'],['expressions','表情'],['voice','角色声音'],['vision','识物']]){
   let b=document.createElement('button');b.textContent=label;b.type='button';b.dataset.sceneAction=id;
   b.onclick=()=>{
     menu.close();
     if(id==='play')by('lx-play').click();
     else if(id==='face')by('lx-desk-face').click();
     else if(id==='look'){chat();by('lx-desk-look').click();}
     else if(id==='voice')by('voice-settings').click();
     else if(id==='vision')by('lx-vision-open').click();
     else if(id==='expressions'){chat();setTimeout(()=>by('stage-expressions').click(),0);}
     else window.lingxiUi.navigate(id);
   };grid.appendChild(b);
 }
 menu.appendChild(document.querySelector('.lx-focus-card'));
}
function backgrounds(){
function art(key,palette,moon){
 let seed=114,rand=()=>((seed=seed*16807%2147483647)/2147483647);
 let [top,mid,low,far,near,front]=palette;
 let s='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 500" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><defs><linearGradient id="sky'+key+'" x2="0" y2="1"><stop stop-color="'+top+'"/><stop offset=".56" stop-color="'+mid+'"/><stop offset="1" stop-color="'+low+'"/></linearGradient></defs><path d="M0 0H1000V500H0Z" fill="url(#sky'+key+')"/>';
 if(key!=='B')for(let i=0;i<138;i++){let x=rand()*1000,y=rand()*315,r=rand()*1.55+.38;s+='<circle fill="#eefbff" opacity="'+(rand()*.6+.3)+'" cx="'+x+'" cy="'+y+'" r="'+r+'"/>'}
 const x=moon[0],y=moon[1];for(let r of [94,70,49,37])s+='<circle cx="'+x+'" cy="'+y+'" r="'+r+'" fill="#fff2d2" opacity="'+(r===37?.94:.075)+'"/>';
 if(key==='C')s+='<path d="M454 155l140-68-130 67z" fill="#c9f6ff" opacity=".52"/>';
 for(let j=0;j<3;j++){
  let d='M0 510';let h=key==='C'?305:260;
  for(let k=-1;k<=18;k++)d+=' L'+(k*62)+' '+(h+58*j+Math.cos(k*.67+j)*27+rand()*54);
  s+='<path fill="'+[far,near,front][j]+'" d="'+d+'V510Z"/>';
  if(j===1&&key!=='B')for(let i=0;i<38;i++){let a=Math.floor(rand()*1000),b=h+104+rand()*61,w=16+rand()*45;
   s+='<path fill="'+front+'" d="M'+a+' '+b+'l'+w/2+' -14 '+w/2+' 14v90h-'+w+'Z"/>';
   for(let z=5;z<w-4;z+=9)if(rand()>.35)s+='<rect fill="#ffde9c" opacity=".85" x="'+(a+z)+'" y="'+(b+7)+'" width="4" height="7"/>';
  }
 }
 for(let i=0;i<36;i++){let x=rand()*1000,y=rand()*305+155,r=rand()*2.7+.5;s+='<circle fill="#e0ffff" opacity="'+(rand()*.5+.15)+'" cx="'+x+'" cy="'+y+'" r="'+r+'"/>'}
 body.style.setProperty('--scene-'+key,'url("data:image/svg+xml,'+encodeURIComponent(s+'</svg>')+'")');
}
art('A',['#264574','#9e9cc9','#ffcc95','#727fa7','#4b668a','#243e64'],[806,162]);
art('B',['#88cede','#d6f0ed','#fff3cf','#afd9da','#82bcc3','#5493a8'],[568,100]);
art('C',['#0d203e','#204a6b','#7dadbf','#255575','#1b3e57','#122d45'],[566,97]);

}
function init(){
 const root=by('companion-page'),call=by('call-page');
 if(!root||!call||!window.lingxiInteraction||!by('lx-desk-call'))return;
 backgrounds();bindFrame();bindMenu();
 const bar=document.createElement('div');bar.id='scene-tools';root.querySelector('.companion').append(bar);
 tool(bar,'scene-clock','回到时钟','clock',()=>desk(false));
 tool(bar,'scene-role','切换角色','person',()=>document.querySelector('.lx-choose-role').click());
 tool(bar,'scene-frame','调整角色取景','frame',openFrame);
 tool(bar,'scene-menu','陪伴工具与设置','menu',()=>{
   const follow=menu.querySelector('[data-scene-action="face"]');
   follow.textContent=window.lingxiHandTracking?.isRunning?.()?'停止跟随':'面部跟随';
   menu.showModal();
 });
 tool(call.querySelector('.call-top'),'call-frame','调整通话取景','frame',openFrame);
 by('lx-desk-call').innerHTML=icon('phone')+'聊一会儿';
 by('lx-desk-call').onclick=()=>window.lingxiUi.navigate('call');
 by('lx-desk-chat').innerHTML=icon('write')+'打字';by('lx-desk-chat').onclick=chat;
 by('open-call').title='语音通话';
 const greeting=document.createElement('div');greeting.id='scene-greeting';by('lx-desk-time').after(greeting);
 function greet(){
   const t=new Date().getHours();const name=window.lingxiCharacter?.name||'灵犀';
   greeting.textContent=window.lingxiInteraction.isFocusing()?'专注中　'+by('lx-focus-timer').textContent:
     t<5?'夜深了，早点休息吧。':t<11?'早上好，今天也慢慢来。':t<14?'中午好，记得好好吃饭。':t<18?'下午好，歇一会儿吧。':t<23?'晚上好，今天辛苦啦。':'晚安，'+name+'陪你收尾。';
 }
 new MutationObserver(greet).observe(by('lx-desk-time'),{childList:true});
 new MutationObserver(()=>{if(window.lingxiInteraction.isDeskMode())greet();}).observe(by('lx-focus-timer'),{childList:true});
 window.addEventListener('lingxi-visitor-entered',()=>desk(true));
 window.addEventListener('lingxi-auth-locked',()=>{endFrame(false);if(menu.open)menu.close();returnToDesk=backFromOther=false;});
 window.addEventListener('lingxi-avatar-changed',()=>{endFrame(false);fit();greet();by('live-canvas').setAttribute('aria-label',(window.lingxiCharacter?.name||'灵犀')+' Live2D 角色');});
 window.addEventListener('lingxi-ui-before-page',e=>{
   endFrame(false);
   if(menu.open)menu.close();
   if(e.detail.from==='companion'){
     const onDesk=window.lingxiInteraction.isDeskMode();
     if(e.detail.to==='call')returnToDesk=onDesk;
     else backFromOther=onDesk;
   }else if(e.detail.from==='call'&&e.detail.to!=='companion'){
     backFromOther=returnToDesk;returnToDesk=false;
   }
 });
 window.addEventListener('lingxi-ui-page',e=>{
   if(e.detail.page==='companion'&&(returnToDesk||backFromOther)){
     returnToDesk=backFromOther=false;desk(true);
   }
   requestAnimationFrame(fit);
 });
 window.addEventListener('lingxi-call',()=>requestAnimationFrame(fit));
 const back=window.lingxiPhoneBack;
 window.lingxiPhoneBack=function(){
   if(edit){endFrame(false);return;}
   if(menu.open){menu.close();return;}
   if(document.querySelector('dialog[open]')){back();return;}
   if(window.lingxiUi.page()==='companion'&&!window.lingxiInteraction.isDeskMode()){
     if(window.lingxiIme?.isOpen?.())window.lingxiIme.close();else desk(false);
     return;
   }
   back();
 };
 body.classList.add('lx-landscape');
 greet();desk(true);
}
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();
})();
