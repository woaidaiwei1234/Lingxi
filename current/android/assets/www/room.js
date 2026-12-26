// Local desk companion. This file never requests sensors, network access or model output.
(function (host) {
  'use strict';
  const roles=['deepseek-chan','oliya','tororo','cyannyan','hiyori','haru'];
  const normal=id=>roles.includes(id)?id:'cyannyan';
  const moves=['石头','剪刀','布'];
  function match(random) {
    let mine=0, theirs=0, next=0, closed=false;
    const draw=()=>Math.floor(random()*3);
    next=draw(); // commit the partner's hand before any input
    return function play(choice) {
      if(closed||!Number.isInteger(choice)||choice<0||choice>2)return null;
      const other=next;
      const win=(other-choice+3)%3;
      if(win===1)mine++;
      if(win===2)theirs++;
      closed=mine===2||theirs===2;
      if(!closed)next=draw();
      return {other,win,mine,theirs,closed};
    };
  }
  function bond(saved) {
    const values=Object.create(null), last=Object.create(null);
    for(const id of roles){
      const num=saved&&saved[id];
      values[id]=Number.isInteger(num)&&num>=0?Math.min(num,30):0;
    }
    return {
      add(id,now) {
        id=normal(id);
        if(last[id]!=null&&now-last[id]<6500)return false;
        last[id]=now;
        if(values[id]>=30)return false;
        values[id]++;return true;
      },
      familiar:id=>values[normal(id)]>=4,
      exportCounts:()=>Object.assign({},values)
    };
  }
  // A horizontal back-and-forth on the lower stage. A normal drag is not a wave.
  function wave(x,y,start) {
    let last=x,dir=0,turns=0,done=false;
    return function move(nx,ny,now) {
      if(done||now-start>1800||Math.abs(ny-y)>62){done=true;return false;}
      if(Math.abs(nx-last)<35)return false;
      const d=Math.sign(nx-last);
      if(dir&&d!==dir)turns++;
      last=nx;dir=d;
      if(turns>=2){done=true;return true;}
      return false;
    };
  }
  if(typeof document==='undefined'){module.exports={match,bond,wave};return;}
  const $=id=>document.getElementById(id);
  const key='lingxi-room-counts-v1',opt='lingxi-room-remember-v1';
  const lines={
    'deepseek-chan':['给我留一个呀。','这回换我赢了吧？','刚才那局……算你厉害。','平手。你偷看我出拳了？','泡泡被你抢到了。','我才没睡，刚闭眼。','今天也摸摸头？'],
    oliya:['这一局归你。','猜到了。','输得心服口服。','平手。再来。','接得很稳。','……我只是在想事情。','嗯。今天破例。'],
    tororo:['喵？','喵！','喵呜……','咪？','喵呜！','咪……','呼噜……'],
    cyannyan:['哼，让你一次。','轮到我赢了。','下次可没这么容易。','又一样？','接住啦。','才没睡着呢。','就一下哦。'],
    hiyori:['这手真快。','嘿，中了！','你赢啦！','默契不错呀。','好快！','嗯？几点了？','再摸一下嘛。'],
    haru:['你得一分。','这次我猜对了。','这局你赢了。','想到一起去了。','刚好落在你手里。','我醒啦。','手心好暖。']
  };
  function start(){
    const api=host.lingxiInteraction, stage=$('character');
    const home=document.querySelector('#companion-page .companion');
    if(!api||!stage||!home||$('lx-play'))return;
    const bar=home.querySelector('.lx-stage-pill-bar');
    if(!bar)return;
    const role=()=>normal(host.lingxiAvatar?.activeId||host.lingxiCharacter?.id);
    const clock=()=>performance.now();
    let remembered=false, affection=bond(), timer=0, nap=false, wakeTimer=0;
    let playing=false, play, locked=false, pointer=null, hiddenAt=0;
    let next=clock()+14000, step=0, roleAtStart=role(), lookAway=0;
    const check=$('room-remember');
    function restore(){
      remembered=false;affection=bond();
      try{
        remembered=localStorage.getItem(opt)==='yes';
        if(remembered)affection=bond(JSON.parse(localStorage.getItem(key)||'{}'));
      }catch(_){remembered=false;}
      check.checked=remembered;
    }
    restore();
    function keep(){
      if(!remembered)return;
      try{localStorage.setItem(key,JSON.stringify(affection.exportCounts()));}
      catch(_){remembered=false;check.checked=false;$('memory-result').textContent='本机保存失败，互动只在本次使用中保留。';}
    }
    check.onchange=function(){
      try{
        if(this.checked){
          localStorage.setItem(opt,'yes'); remembered=true;keep();
        }else{
          localStorage.removeItem(opt);remembered=false;
          localStorage.removeItem(key);
        }
        $('memory-result').textContent=remembered?'只在本机记住各角色互动次数。':'已关闭，之后仅本次使用有效。';
      }catch(_){restore();$('memory-result').textContent='保存失败，请检查本机存储。';}
    };
    function learn(){if(affection.add(role(),clock()))keep();}
    function pose(name,dir){host.lingxiAvatar?.roomAction?.(name,dir||1);}
    function say(index){api.showBubble(lines[role()][index],2700);}
    function blocked(){
      return document.hidden||document.body.classList.contains('login-pending')||
        document.body.classList.contains('call-immersive')||host.lingxiUi?.page()!=='companion'||
        host.lingxiChatPending||stage.classList.contains('speaking')||stage.classList.contains('is-switching')||
        api.isResting()||document.querySelector('dialog[open]')||
        document.activeElement?.matches('input, textarea, [contenteditable=true]');
    }
    const icon='<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 6h8c3 0 4 3 5 10 .4 3-2 4-4 2l-2-2H9l-2 2c-2 2-4.4 1-4-2C4 9 5 6 8 6Z"/><path d="M6 11h4m-2-2v4m7-1h.2m2-2h.2"/></svg>';
    const button=document.createElement('button');button.type='button';button.id='lx-play';
    button.className='lx-stage-pill';button.innerHTML=icon+'<span>猜拳</span>';bar.appendChild(button);
    const desk=document.createElement('button');desk.type='button';desk.className='lx-desk-action';desk.id='lx-play-desk';
    desk.innerHTML=icon+'<span>猜拳</span>';home.querySelector('.lx-desk-actions')?.prepend(desk);
    const panel=document.createElement('section');panel.className='lx-duel';panel.hidden=true;panel.setAttribute('aria-label','猜拳，先赢两次获胜');
    panel.innerHTML='<div class="lx-duel-top"><strong id="lx-tally"></strong><span id="lx-round" role="status"></span><button type="button" aria-label="结束猜拳" id="lx-leave">×</button></div><div class="lx-hands"></div>';
    home.appendChild(panel);
    const hands=panel.querySelector('.lx-hands');
    const dot=document.createElement('button');dot.type='button';dot.className='lx-wisp';dot.hidden=true;
    dot.setAttribute('aria-label','接住它');home.appendChild(dot);
    function clearWisp(){dot.hidden=true;clearTimeout(wakeTimer);}
    function wake(){
      if(nap){nap=false;home.classList.remove('lx-napping');pose('wake');}
    }
    function resetIdle(){
      pointer=null;clearWisp();wake();next=clock()+22000;step=0;
    }
    function close(){
      clearTimeout(timer);pose('cancel');playing=false;locked=false;play=null;
      panel.hidden=true;home.classList.remove('lx-playing');button.setAttribute('aria-expanded','false');
      desk.setAttribute('aria-expanded','false');resetIdle();
    }
    function score(a,b){
      $('lx-tally').textContent='你 '+a+' ∶ '+b+' '+(host.lingxiCharacter?.name||'对方');
    }
    function begin(){
      if(blocked()||api.isFocusing())return;
      resetIdle();clearTimeout(timer);playing=true;roleAtStart=role();locked=false;
      play=match(Math.random);panel.hidden=false;home.classList.add('lx-playing');
      button.setAttribute('aria-expanded','true');desk.setAttribute('aria-expanded','true');
      score(0,0);$('lx-round').textContent='先赢两次';
      hands.innerHTML='';
      moves.forEach((name,i)=>{
        const b=document.createElement('button');b.type='button';
        b.innerHTML='<span aria-hidden="true">'+['✊','✌','✋'][i]+'</span>'+name;
        b.onclick=()=>choose(i);hands.appendChild(b);
      });
    }
    function choose(i){
      if(!playing||locked||blocked()||role()!==roleAtStart)return;
      const r=play(i);if(!r)return;
      locked=true;
      hands.querySelectorAll('button').forEach((b,index)=>{b.disabled=true;b.classList.toggle('chosen',i===index);});
      $('lx-round').textContent='石头、剪刀……';pose('ready');
      timer=setTimeout(()=>{
        if(!playing||blocked()||role()!==roleAtStart){close();return;}
        score(r.mine,r.theirs);
        const verdict=r.win===0?'平手':r.win===1?'你赢了':'对方赢了';
        $('lx-round').textContent=moves[i]+' 对 '+moves[r.other]+' · '+verdict;
        pose(r.win===2?'win':r.win===1?'lose':'wave');
        if(!api.isQuiet()&&(r.closed||r.win===0))say(r.win===0?3:r.win===1?2:1);
        if(r.closed){
          learn();hands.innerHTML='<button type="button">再来一局</button><button type="button">收工</button>';
          hands.children[0].onclick=begin;hands.children[1].onclick=close;
          return;
        }
        timer=setTimeout(()=>{
          locked=false;
          hands.querySelectorAll('button').forEach(b=>{b.disabled=false;b.classList.remove('chosen');});
        },650);
      },480);
    }
    button.onclick=desk.onclick=()=>playing?close():begin();
    $('lx-leave').onclick=close;
    document.addEventListener('keydown',e=>{if(playing&&e.key==='Escape')close();});
    function wisp(){
      dot.classList.toggle('is-bubble',role()==='deepseek-chan');
      dot.textContent=role()==='deepseek-chan'?'':role()==='tororo'?'♪':'✦';
      dot.setAttribute('aria-label',role()==='deepseek-chan'?'戳破泡泡':'接住小星星');
      dot.hidden=false;wakeTimer=setTimeout(clearWisp,9500);
    }
    dot.onclick=()=>{
      if(dot.hidden||blocked()||api.isQuiet())return;
      resetIdle();learn();pose('win');say(4);api.haptic('tap');
    };
    function intercept(e){
      if(e.target.closest('button,input,textarea,select,a,.stage-toolbar'))return;
      if(playing){e.stopImmediatePropagation();return;}
      if(blocked())return;
      if(nap){
        resetIdle();e.stopImmediatePropagation();
        if(!api.isQuiet())say(5);
        return;
      }
      next=clock()+22000;step=0;
      const r=stage.getBoundingClientRect();
      const upper=(e.clientY-r.top)<r.height*.42;
      if(upper && affection.familiar(role()) && !api.isQuiet()&&clock()>=lookAway){
        pose('lean',e.clientX-r.left<r.width/2?-1:1);
        lookAway=clock()+8500;
      }
      if(!upper)pointer={id:e.pointerId,track:wave(e.clientX,e.clientY,clock())};
    }
    stage.addEventListener('pointerdown',intercept,true);
    stage.addEventListener('pointermove',e=>{
      if(!pointer||pointer.id!==e.pointerId||!pointer.track(e.clientX,e.clientY,clock()))return;
      pointer=null;
      if(!playing&&!blocked()&&!api.isQuiet()){pose('wave');learn();api.haptic('tap');}
    },true);
    ['pointerup','pointercancel'].forEach(type=>stage.addEventListener(type,()=>{pointer=null;},true));
    function tick(){
      const now=clock();
      if(!home.isConnected)return;
      const unavailable=api.isFocusing();
      if(button.disabled!==unavailable){
        button.disabled=desk.disabled=unavailable;
        button.title=desk.title=unavailable?'暂停专注后可以猜拳':'先赢两次，试试手气';
      }
      if(blocked()||api.isQuiet()||playing){
        clearWisp();wake();next=now+16000;step=0;return;
      }
      if(now<next)return;
      if(nap){wake();step=0;next=now+25000;return;}
      if(step===0){
        pose('busy');next=now+23000;
      }else if(step===1){
        pose('invite');wisp();next=now+33000;
      }else if(step===2){
        pose('busy');next=now+35000;
      }else if(host.lingxiHandActive){
        pose('wave');step=-1;next=now+45000;
      }else{
        nap=true;home.classList.add('lx-napping');pose('nap');next=now+40000;
      }
      step++;
    }
    function greeted(){
      if(!playing&&!blocked()&&!api.isQuiet())pose(affection.familiar(role())?'welcome':'wave');
    }
    host.addEventListener('lingxi-avatar-changed',()=>{close();lookAway=0;});
    ['lingxi-thinking','lingxi-ui-before-page','lingxi-auth-locked','lingxi-visitor-leaving','lingxi-call-start','lingxi-conversation-cleared'].forEach(k=>host.addEventListener(k,close));
    host.addEventListener('lingxi-visitor-leaving',()=>{affection=bond();});
    host.addEventListener('lingxi-visitor-entered',restore);
    host.addEventListener('lingxi-room-reset',()=>{close();affection=bond();check.checked=remembered=false;});
    host.addEventListener('lingxi-device-motion',e=>{if(e.detail?.faceDown)close();});
    document.addEventListener('visibilitychange',()=>{
      if(document.hidden){hiddenAt=clock();close();}
      else if(hiddenAt&&clock()-hiddenAt>45000)greeted();
    });
    host.lingxiRoom={
      tick,close,greeted,playing:()=>playing,
      touch:function(){
        if(playing||api.isQuiet()||blocked())return false;
        const known=affection.familiar(role());learn();
        return known;
      },
      patLine:()=>lines[role()][6]
    };
  }
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',start);
  else start();
})(typeof window==='undefined'?globalThis:window);
