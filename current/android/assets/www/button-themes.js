/* Button appearance is a device preference. Never re-create the real buttons:
   navigation, recording, calls, cancellation and accessibility stay with their owners. */
(function () {
'use strict';
const storage='lingxi-control-theme-v1';
const themes=[
 ['star','星轨','点月亮展开工具'],['tape','随身听','三枚实体按键'],
 ['coast','玻璃','轻触空白处收起'],['pixel','掌机','像素图标'],
 ['line','线条','极简细线'],['milk','奶油','柔和立体'],
 ['cut','斜切','利落斜边'],['draw','手绘','猫耳纸签']
];
const icons={
  "phone": "<path d=\"M5.6 3.2H9L10.5 8 8 10c1.1 2.8 3.3 5 6.1 6l2.1-2.6 4.8 1.8v3.3c0 1.8-1.1 2.6-2.8 2.5C10.5 20.3 3.7 13.5 3 5.8 2.9 4.3 3.9 3.2 5.6 3.2Z\"/>",
  "msg": "<path d=\"M6.5 18.2 3 21V7c0-2 1.7-3.6 3.8-3.6h10.4C19.3 3.4 21 5 21 7v7.5c0 2-1.7 3.7-3.8 3.7Z\"/><path d=\"M8 9h8m-8 4h5\"/>",
  "user": "<circle cx=\"12\" cy=\"7.5\" r=\"4\"/><path d=\"M3.7 20.6c.7-8.2 15.9-8.2 16.6 0\"/>",
  "frame": "<path d=\"M8 4H4v4m12-4h4v4M4 16v4h4m12-4v4h-4M12 9v6m-3-3h6\"/>",
  "more": "<path stroke-width=\"3.5\" d=\"M4.8 12H5m6.9 0h.2m6.9 0h.2\"/>",
  "clock": "<circle cx=\"12\" cy=\"12\" r=\"9\"/><path d=\"M12 6v6l4 2.5\"/>",
  "back": "<path d=\"M10 5l-7 7 7 7M4 12h17\"/>",
  "mic": "<rect x=\"9\" y=\"2.5\" width=\"6\" height=\"12\" rx=\"3\"/><path d=\"M5 10.8a7 7 0 0 0 14 0M12 18v3.5M8.5 21.5h7\"/>",
  "mute": "<path d=\"M4 3l16 18M5 10.8a7 7 0 0 0 10.5 6M19 10.8q0 1.6-.7 3M15 10V5a3 3 0 0 0-6 0M9 9v3a3 3 0 0 0 4.8 2M12 18v3.5M8.5 21.5h7\"/>",
  "hang": "<path d=\"M2 13q0-5.1 10-5.1T22 13v2.2q-.1 1-1.4 1l-3.9-.5q-.9 0-.9-1.3v-2.2a12.7 12.7 0 0 0-7.6 0v2.2q0 1.2-.9 1.3l-3.9.5q-1.3 0-1.4-1Z\"/>",
  "plus": "<path d=\"M12 4v16M4 12h16\"/>",
  "close": "<path d=\"M5 5l14 14M19 5 5 19\"/>",
  "stop": "<rect x=\"5.5\" y=\"5.5\" width=\"13\" height=\"13\" rx=\"2\" fill=\"currentColor\" stroke-width=\"0\"/>",
  "send": "<path d=\"m3 11 18-8-7 18-3-7Z\"/><path d=\"m11 14 10-11\"/>",
  "tick": "<path d=\"M4.5 12.5 10 18 20 6\"/>",
  "spark": "<path d=\"M15 2.8a9.5 9.5 0 1 0 6.4 13.8A8.6 8.6 0 0 1 15 2.8Z\" fill=\"currentColor\" stroke=\"none\"/><path d=\"m18 4 1.4 3.6L23 9l-3.6 1.3L18 14l-1.4-3.7L13 9l3.6-1.4Z\" fill=\"currentColor\" stroke=\"none\"/>",
  "pixelPhone": "<path fill=\"currentColor\" stroke=\"none\" d=\"M5 2h6v6H9v2h2v2h2v2h2v-2h2v1h4v7h-2v2h-6v-2h-3v-2H8v-2H6v-2H4v-3H2V5h3zM5 5v5h1v3h2v2h2v2h3v1h2v1h3v-3h-2v1h-3v-1h-2v-2H9v-2H7v-2H6V8h2V5z\" fill-rule=\"evenodd\"/>",
  "pixelTalk": "<path fill=\"currentColor\" stroke=\"none\" d=\"M4 3h16v2h2v12h-2v2H9v1H7v2H3v-5H2V5h2zm1 3v12h1v-2h13V6Zm2 4h2v2H7Zm4 0h2v2h-2Zm4 0h2v2h-2Z\" fill-rule=\"evenodd\"/>",
  "arcgrid": "<g fill=\"currentColor\" stroke=\"none\"><rect x=\"4\" y=\"4\" height=\"6\" width=\"6\" rx=\"1\"/><rect x=\"14\" y=\"4\" height=\"6\" width=\"6\" rx=\"1\"/><rect x=\"4\" y=\"14\" height=\"6\" width=\"6\" rx=\"1\"/><rect x=\"14\" y=\"14\" height=\"6\" width=\"6\" rx=\"1\"/></g>",
  "chevRight": "<path d=\"m9 5 7 7-7 7\"/>"
};
const by=id=>document.getElementById(id);
const svg=id=>'<svg viewBox="0 0 24 24" class="lx-keysvg" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round">'+icons[id]+'</svg>';
const ears='<svg viewBox="0 0 41 15" class="lx-ears" aria-hidden="true"><path d="M1 14Q2 6 5 2Q6 0 15 11Q20 10 26 11Q34 0 35 2Q39 7 40 14"/></svg>';
function read(){
  try{
    const p=JSON.parse(localStorage.getItem(storage));
    if(p && themes.some(t=>p.style===t[0]))return {style:p.style,iconsOnly:p.iconsOnly!==false};
  }catch(_){}
  return {style:'star',iconsOnly:true};
}
function face(style,icon,label,kind,down){
  if(style==='pixel'){
    if(icon==='phone')icon='pixelPhone';
    if(icon==='msg'||icon==='send')icon='pixelTalk';
  }
  return '<i class="lx-keyface'+(label?'':' lx-glyph')+(kind?' lx-'+kind:'')+(down?' lx-down':'')+'" aria-hidden="true">'+
    (icon?svg(icon):'')+(label?'<b class="lx-klabel">'+label+'</b>':'')+(style==='draw'&&kind==='major'&&label?ears:'')+'</i>';
}
function init(){
 const body=document.body,stage=document.querySelector('#companion-page .companion');
 const appearance=by('lx-set-appearance'),bar=by('scene-tools'),actions=document.querySelector('.lx-desk-actions');
 const menu=by('scene-options'),ui=window.lingxiUi;
 if(!ui||!appearance||!stage||!bar||!actions||!menu||by('lx-key-picker'))return;
 const pref=read();
 const row=document.createElement('button');
 row.type='button';row.id='lx-set-buttons';row.className='lx-setting-row';
 row.setAttribute('aria-haspopup','dialog');row.setAttribute('aria-controls','lx-key-picker');
 row.innerHTML='<span class="lx-row-icon">'+svg('arcgrid')+'</span><span><strong>按键样式</strong><small id="lx-key-summary"></small></span>'+svg('chevRight');
 appearance.parentNode.insertBefore(row,appearance);
 const panel=document.createElement('dialog');
 panel.id='lx-key-picker';panel.setAttribute('aria-labelledby','lx-key-title');
 panel.innerHTML='<div class="lx-key-heading"><strong id="lx-key-title">按键样式</strong><span id="lx-key-now" aria-live="polite"></span><button type="button" id="lx-key-done">完成</button></div>'+
  '<div class="lx-key-grid" role="group" aria-label="常驻、通话和打字的按键外观"></div>'+
  '<div class="lx-key-bottom"><label><input type="checkbox" id="lx-key-quiet"><span>辅助键只留图标</span></label><span id="lx-key-hint" role="status"></span></div>';
 body.appendChild(panel);
 const hint=by('lx-key-hint'),quiet=by('lx-key-quiet'),grid=panel.querySelector('.lx-key-grid');
 for(const [id,name] of themes){
   const b=document.createElement('button');
   b.type='button';b.dataset.lxPreset=id;b.dataset.lxSkin=id;
   b.setAttribute('aria-label',name);
   b.innerHTML=face(id,'phone','聊一会儿','major')+'<span class="lx-variant-name">'+name+svg('tick')+'</span>';
   b.onclick=()=>{pref.style=id;apply(true);};
   grid.appendChild(b);
 }
 quiet.onchange=()=>{pref.iconsOnly=quiet.checked;apply(true)};
 function open(){
   if(menu.open)menu.close();
   if(panel.open)return;
   if(window.lingxiDialog)window.lingxiDialog.open(panel);else panel.showModal();
   panel.scrollTop=0;
 }
 row.onclick=open;
 by('lx-key-done').onclick=()=>panel.close();
 panel.addEventListener('click',e=>{if(e.target===panel)panel.close()});
 const title=menu.querySelector('.scene-menu-title'),closeTools=title.querySelector('button');
 const quick=document.createElement('button');quick.id='lx-key-shortcut';quick.type='button';quick.textContent='按键样式';
 quick.onclick=open;title.insertBefore(quick,closeTools);
 const orbit=document.createElement('button');
 orbit.id='scene-orbit';orbit.className='scene-tool';orbit.type='button';orbit.setAttribute('aria-expanded','false');
 orbit.setAttribute('aria-controls','scene-role scene-frame scene-menu');
 orbit.setAttribute('aria-label','展开工具与设置');orbit.title='展开工具与设置';bar.appendChild(orbit);
 const path=document.createElementNS('http://www.w3.org/2000/svg','svg');
 path.id='lx-orbit-ink';path.setAttribute('aria-hidden','true');path.setAttribute('viewBox','0 0 182 177');
 path.innerHTML='<path d="M34 23C34 99 77 143 157 143" fill="none" stroke="#f5dba4"/><path d="M27 22C27 104 79 151 156 151" fill="none" stroke="#fce3ab" stroke-dasharray="1 4"/><path d="m43 67 2 5 5 2-5 1-2 6-1-6-6-1 6-2zm59 61 2 5 6 1-6 2-2 6-2-6-5-2 5-1z" fill="#ffe1a2"/>';
 bar.appendChild(path);
 const wake=document.createElement('button');
 wake.id='lx-key-wake';wake.type='button';wake.setAttribute('aria-label','显示通话和打字工具栏');
 actions.parentNode.appendChild(wake);
 const role=by('scene-role'),frame=by('scene-frame'),more=by('scene-menu');
 const other=[role,frame,more];
 // These same commands can move into the tools dialog on compact toolbars.
 for(const b of [role,frame])b.addEventListener('click',()=>{
   if(menu.open&&menu.contains(b))menu.close();
 },true);
 role.dataset.lxTip='角色';frame.dataset.lxTip='取景';more.dataset.lxTip='更多';
 const control=[
   ['lx-desk-call','phone','聊一会儿','major'],['lx-desk-chat','msg','打字'],
   ['scene-clock','clock'],['scene-role','user'],['scene-frame','frame'],['scene-menu','more'],['scene-orbit','spark',null,'major'],
   ['new-chat','plus'],['open-call','phone',null,'major'],['mic','mic'],['mic-cancel','close'],['send','send',null,'major'],
   ['call-back','back','返回'],['call-config',null,'设置'],['call-frame','frame'],
   ['call-mute','mic'],['call-interrupt','stop'],['call-hangup','hang',null,'end'],['call-start','phone','开始通话','major']
 ];
 const onDesk=()=>body.classList.contains('lx-desk-mode')&&ui.page()==='companion';
 let layout='',folded=false;
 function paint(entry){
   const [id,base,label,special]=entry,b=by(id);
   if(!b)return;
   const down=b.getAttribute('aria-pressed')==='true';
   const aux=id==='scene-menu'&&(onDesk()||pref.style==='star');
   const kind=special||((id==='scene-menu'||id==='scene-role'||id==='scene-frame')&&pref.style==='star'?'orbit-key':'');
   const simple=!label&&!kind&&!aux&&pref.iconsOnly;
   const icon=(id==='call-mute'&&down)?'mute':id==='scene-menu'&&pref.style==='pixel'?'arcgrid':base;
   if(!b.hasAttribute('aria-label'))b.setAttribute('aria-label',label||b.title||b.textContent.trim());
   b.dataset.lxSkin=pref.style;
   b.classList.toggle('lx-light-key',menu.contains(b)||(!onDesk()&&by('companion-page').contains(b)&&!body.classList.contains('call-immersive')));
   b.classList.toggle('lx-simple-key',simple);
   b.classList.toggle('lx-label-key',!!label);
   b.innerHTML=face(pref.style,icon,label,kind,down);
   if(b.dataset.lxTip&&pref.style==='star'){
     const tag=document.createElement('small');tag.className='lx-arc-label';
     tag.setAttribute('aria-hidden','true');tag.textContent=b.dataset.lxTip;b.appendChild(tag);
   }
 }
 function paintAll(){control.forEach(paint)}

 function showArc(on){
   const star=pref.style==='star';
   bar.classList.toggle('lx-arc-open',star&&on);
   orbit.hidden=!star;
   orbit.setAttribute('aria-expanded',String(star&&on));
   orbit.setAttribute('aria-label',on?'收起工具':'展开工具与设置');
   orbit.title=orbit.getAttribute('aria-label');
   path.style.display=star&&on?'block':'none';
   other.forEach(b=>{b.hidden=star&&!on});
 }
 orbit.onclick=()=>showArc(!bar.classList.contains('lx-arc-open'));
 // Close before following the selected action. This does not invoke the action twice.
 document.addEventListener('click',e=>{
   if(bar.classList.contains('lx-arc-open')&&!orbit.contains(e.target))showArc(false);
 },true);
 function fold(on){
   folded=on&&pref.style==='coast'&&onDesk();
   body.classList.toggle('lx-bar-asleep',folded);
   actions.setAttribute('aria-hidden',String(folded));
   wake.hidden=!folded;
 }
 wake.onclick=()=>fold(false);
 let blank;
 stage.addEventListener('pointerdown',e=>{
   blank=null;
   if(!onDesk()||pref.style!=='coast'||!e.isPrimary||e.button!==0||
      e.target.closest('button,a,input,dialog,select,textarea,[role=button],.lx-desk-actions')||
      document.querySelector('dialog[open]')||window.lingxiFrame.overModel(e.clientX,e.clientY))return;
   blank={x:e.clientX,y:e.clientY,t:Date.now(),id:e.pointerId};
   e.stopPropagation();
 },true);
 stage.addEventListener('pointercancel',()=>{blank=null},true);
 stage.addEventListener('pointerup',e=>{
   const p=blank;blank=null;
   if(!p||p.id!==e.pointerId||!onDesk()||pref.style!=='coast')return;
   e.stopPropagation();
   if(Date.now()-p.t<480&&Math.hypot(p.x-e.clientX,p.y-e.clientY)<12)fold(!folded);
 },true);
 function updateLayout(force){
   const desk=onDesk(),style=pref.style;
   const current=style+(desk?':desk':':panel');
   if(!force&&layout===current)return;
   layout=current;fold(false);showArc(false);blank=null;
   const tuck=desk&&(style==='tape'||style==='coast'||style==='pixel');
   // Keep the existing action listeners, labels and IDs, including the framing editor.
   if(tuck){
     title.insertBefore(role,quick);title.insertBefore(frame,quick);
     if(style!=='pixel')actions.appendChild(more);else bar.insertBefore(more,orbit);
   }else for(const n of other)bar.insertBefore(n,orbit);
   paintAll();
 }
 function apply(write){
   const t=themes.find(item=>item[0]===pref.style);
   let stored=true;
   if(write)try{localStorage.setItem(storage,JSON.stringify(pref))}catch(_){stored=false}
   body.dataset.lxButtons=pref.style;
   by('lx-key-summary').textContent='当前 · '+t[1]+'　'+t[2];
   by('lx-key-now').textContent='当前 · '+t[1];
   quiet.checked=pref.iconsOnly||pref.style==='line';
   quiet.disabled=pref.style==='line';
   for(const b of grid.children)b.setAttribute('aria-pressed',String(b.dataset.lxPreset===pref.style));
   hint.textContent=stored?t[2]:'仅本次生效，无法保存到本机';
   updateLayout(true);
 }
 apply(false);
 // Call and voice input code can replace child text while a turn is active.
 for(const entry of control.filter(t=>['call-mute','mic','mic-cancel','send'].includes(t[0]))){
   const b=by(entry[0]);if(!b)continue;
   new MutationObserver(()=>{
     const face=b.querySelector('.lx-keyface');
     if(!face||face.classList.contains('lx-down')!==(b.getAttribute('aria-pressed')==='true'))paint(entry);
   }).observe(b,{childList:true,attributes:true,attributeFilter:['aria-pressed']});
 }
 new MutationObserver(()=>updateLayout(false)).observe(body,{attributes:true,attributeFilter:['class','data-lx-page']});
 function reset(){
   if(panel.open)panel.close();
   blank=null;showArc(false);fold(false);
 }
 window.addEventListener('lingxi-ui-before-page',reset);
 window.addEventListener('lingxi-auth-locked',reset);
 window.addEventListener('lingxi-visitor-leaving',reset);
 document.addEventListener('visibilitychange',()=>{if(document.hidden){showArc(false);fold(false)}});
 const back=window.lingxiPhoneBack;
 window.lingxiPhoneBack=function(){
   if(panel.open){panel.close();return}
   if(bar.classList.contains('lx-arc-open')){showArc(false);return}
   if(folded){fold(false);return}
   return back.apply(this,arguments);
 };
}
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();
})();
