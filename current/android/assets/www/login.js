(()=>{
  const screen=document.getElementById('welcome-screen'),app=document.getElementById('lingxi-app');
  const input=document.getElementById('welcome-name'),remember=document.getElementById('welcome-remember'),error=document.getElementById('welcome-error'),enter=document.getElementById('welcome-enter');
  const sessionKey='lingxi-visitor-session-v1',savedKey='lingxi-visitor-nickname-v1';
  let active=false,transitionTimer;
  const valid=value=>typeof value==='string'&&value.trim().length>0&&value.trim().length<=20&&!/[\u0000-\u001f\u007f]/.test(value);
  function read(storage,key){try{return storage.getItem(key);}catch{return null;}}
  // Reading storage through a callback also handles browsers that block access to the property itself.
  function stored(kind,key){try{return read(window[kind],key);}catch{return null;}}
  function write(kind,key,value){try{value===null?window[kind].removeItem(key):window[kind].setItem(key,value);return true;}catch{return false;}}
  // LINGXI-UI-2026-11-02: the native top-bar shield is a screenshot overlay; hide it
  // while the nickname welcome screen is visible so it cannot duplicate the "灵犀" brand.
  function setWelcomeVisible(value){try{if(window.LingxiAndroid&&LingxiAndroid.setWelcomeVisible)LingxiAndroid.setWelcomeVisible(!!value);}catch(error){}}
  const saved=stored('localStorage',savedKey);if(valid(saved)){input.value=saved;remember.checked=true;}
  function showApp(name,animate){
    active=true;window.lingxiVisitor={name};document.getElementById('visitor-name').textContent=name+'，你好';
    document.getElementById('visitor-switch').hidden=false;
    app.inert=false;document.body.classList.remove('login-pending');
    window.dispatchEvent(new CustomEvent('lingxi-visitor-entered',{detail:{name}}));
    const finish=()=>{screen.hidden=true;screen.classList.remove('leaving');screen.inert=true;window.dispatchEvent(new Event('resize'));/* LINGXI-UI-2026-11-02: don't raise the IME on the Android kiosk after entering. */if(animate&&!window.lingxiAndroid)document.getElementById('message').focus({preventScroll:true});setWelcomeVisible(false);};
    clearTimeout(transitionTimer);
    if(animate&&!window.matchMedia('(prefers-reduced-motion: reduce)').matches){screen.classList.add('leaving');screen.inert=true;transitionTimer=setTimeout(finish,550);}else finish();
  }
  const current=stored('sessionStorage',sessionKey)||stored('localStorage','lingxi-device-visitor-v1');
  if(valid(current))window.lingxiVisitor={name:current};
  const ready=()=>{enter.disabled=false;if(valid(current))showApp(current,false);else{app.inert=true;setWelcomeVisible(true);requestAnimationFrame(()=>input.focus({preventScroll:true}));}};
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',ready,{once:true});else ready();
  document.getElementById('welcome-form').addEventListener('submit',event=>{
    event.preventDefault();if(active)return;
    const name=input.value.trim();if(!valid(name)){error.textContent='起个 1～20 字的昵称吧，不要只留空格。';input.setAttribute('aria-invalid','true');input.focus();return;}
    input.removeAttribute('aria-invalid');error.textContent='';enter.disabled=true;
    write('sessionStorage',sessionKey,name);write('localStorage',savedKey,remember.checked?name:null);
    showApp(name,true);
  });
  input.addEventListener('input',()=>{input.removeAttribute('aria-invalid');error.textContent='';});
  document.getElementById('visitor-switch').addEventListener('click',()=>{
    clearTimeout(transitionTimer);active=false;write('sessionStorage',sessionKey,null);
    window.lingxiSpeech?.stop();window.speechSynthesis?.cancel();
    document.querySelectorAll('dialog[open]').forEach(dialog=>dialog.close());
    window.dispatchEvent(new Event('lingxi-visitor-leaving'));
    screen.classList.remove('leaving');screen.hidden=false;screen.inert=false;app.inert=true;enter.disabled=false;
    document.body.classList.add('login-pending');setWelcomeVisible(true);input.focus({preventScroll:true});input.select();
  });
})();
