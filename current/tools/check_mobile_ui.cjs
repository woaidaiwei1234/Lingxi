'use strict';
// Browser regression for the packaged UI, backed only by synthetic local
// Android events. No external network, paired device, audio or real profile.
const {chromium}=require(process.env.LINGXI_PLAYWRIGHT||'playwright');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const www=path.resolve(__dirname,'../android/assets/www');
const save=process.env.LINGXI_UI_OUT;
const html='https://lingxi-fixture.invalid/';
const viewports=[[786,393],[640,360],[960,480],[568,320]];
async function init(page,fresh=false){
  const errors=[];
  page.on('pageerror',e=>{errors.push(e.message);console.error(e.stack);});
  await page.route('**/*',async route=>{
    const url=new URL(route.request().url());
    if(url.origin!==new URL(html).origin)return route.abort();
    const target=path.resolve(www,'.'+(url.pathname==='/'?'/index.html':decodeURIComponent(url.pathname)));
    if(!target.startsWith(www+path.sep)||!fs.existsSync(target)||!fs.statSync(target).isFile())
      return route.fulfill({status:404,body:''});
    await route.fulfill({path:target});
  });
  await page.addInitScript(isNew=>{
    const auth={loggedIn:!isNew,hasAccount:!isNew,username:isNew?'':'预览用户',displayName:isNew?'':'预览用户',oobeCompleted:!isNew};
    const status={connected:!isNew,provider:isNew?'deepseek':'local',active:isNew?'':'local',model:isNew?'deepseek-flash':'lingxi-local',cloudModel:'deepseek-flash',remembered:!isNew,version:'1.0.36'};
    window.probes=[];
    window.outgoing=[];
    let idle={state:'idle',phase:'IDLE',active:false,muted:false,transport:'mobile',cloud_asr:false,continue_default:false};
    window.emitCall=delta=>{idle={...idle,...delta};dispatchEvent(new CustomEvent('lingxi-call',{detail:idle}));};
    window.LingxiAndroid={
      authState:()=>JSON.stringify(auth),
      createAccount:(username,pass,displayName)=>JSON.stringify(Object.assign(auth,{username,displayName,hasAccount:true,ok:true,oobeCompleted:true})),
      loginAccount:()=>JSON.stringify(Object.assign(auth,{loggedIn:true,ok:true})),
      saveOobeProgress(){},wifiStatus(){return '{"connected":false}';},battery(){return '{"level":82}';},
      request:(id,route,raw)=>{
        const body=JSON.parse(raw);
        let value={connected:false,devices:[]};
        if(route==='connect'){
          window.probes.push({provider:body.provider,hasKey:!!body.key,testCloud:!!body.test_cloud,model:body.model});
          Object.assign(status,{provider:body.provider,active:body.provider==='deepseek'?'deepseek':'local',connected:true});
          if(body.provider!=='local'&&body.key)status.remembered=body.remember;
          if(body.test_cloud||body.key||body.provider==='deepseek')status.cloudModel=body.model;
          value=status;
        }else if(route==='disconnect'){status.remembered=status.connected=false;status.active='';value=status;}
        else if(route==='status')value=status;
        else if(route==='chat')value={reply:'好，我知道了。'};
        setTimeout(()=>window.lingxiNativeResult(id,200,value),0);
      },
      capabilities:()=>JSON.stringify({loggedIn:auth.loggedIn,tts:false,asr:true,kiosk:false,memory:true,version:'1.0.36',ime:{}}),
      callInfo:()=>JSON.stringify(idle),setCallCharacter(){},configureCall:x=>window.outgoing.push(JSON.parse(x)),
      startCall(){window.emitCall({state:'listening',phase:'LISTENING',active:true});},
      stopCall(){window.emitCall({state:'ended',phase:'ENDED',active:false});},
      cancel(){},stopSpeech(){},stopRecognition(){},refreshTopBar(){},cancelRecognition(){},setVoiceThink(){},loadMemory(){return '';},saveMemory(){return true;},
      setWelcomeVisible(){},logError(){},setCharacter(){},setAppearance(){},setCameraActive(){},setHandActive(){},
    };
    if(!isNew)localStorage.setItem('lingxi-facts-v1',JSON.stringify([{id:'test1',text:'我喜欢喝茶',source:'auto',at:Date.now()}]));
  },fresh);
  await page.goto(html,{waitUntil:'load'});
  if(fresh)return errors;
  await page.waitForFunction(()=>window.lingxiUi&&window.lingxiAiActive==='local'&&!document.body.classList.contains('login-pending'),null,{timeout:5000});
  return errors;
}
async function image(page,label){
  if(save)await page.screenshot({path:path.join(save,label+'.png'),animations:'disabled'});
}
async function onboarding(browser){
 const page=await browser.newPage({viewport:{width:786,height:393},serviceWorkers:'block',reducedMotion:'reduce'});
 page.setDefaultTimeout(4800);
 const click=id=>page.locator('#'+id).click();
 try{
  const errors=await init(page,true);
  await page.locator('#oobe-next').waitFor({state:'visible'});
  await image(page,'welcome');
  await click('oobe-next');await click('oobe-next');await click('oobe-skip');
  await page.locator('#lx-acc-user').fill('preview');
  await page.locator('#lx-acc-nick').fill('小北');
  await page.locator('#lx-acc-pwd').fill('preview-fixture');
  await page.locator('#lx-acc-pwd2').fill('preview-fixture');
  await click('oobe-create');
  await page.locator('#lx-login-pwd').fill('preview-fixture');await click('lx-login-submit');
  await page.locator('#lx-desk-time').waitFor({state:'visible'});
  await click('lx-desk-chat');
  await page.locator('#open-call').waitFor({state:'visible'});
  assert.equal(await page.evaluate(()=>window.lingxiVisitor.name),'小北');
  console.log('PASS simulated first launch, account form and sign-in');
  const settings=async()=>{
    await page.evaluate(()=>window.lingxiUi.navigate('settings'));
    await click('lx-ai-settings');
    await page.locator('#connection-form').waitFor({state:'visible'});
  };
  await settings();
  await click('provider-local');await click('close-dialog');
  await page.waitForFunction(()=>!document.getElementById('connection-dialog').open);
  assert.equal(await page.evaluate(()=>window.lingxiAiProvider),'deepseek','cancelled change affected live provider');
  await settings();await click('provider-auto');
  await page.locator('#api-key').fill('fixture-only');
  await page.locator('#model').selectOption('deepseek-v4-pro');
  await click('connect');
  await page.waitForFunction(()=>window.lingxiAiRemembered===true&&probes.length===1);
  assert.equal(await page.locator('#api-key').inputValue(),'');
  await page.locator('#model').selectOption('deepseek-flash');
  await click('connect');await page.waitForFunction(()=>probes.length===2&&!document.getElementById('connect').disabled);
  assert.equal(await page.evaluate(()=>probes[1].testCloud),true,'auto model change not applied');
  await page.locator('#api-key').fill('hidden-fixture');
  await click('provider-local');await click('connect');
  await page.waitForFunction(()=>probes.length===3&&!document.getElementById('connect').disabled);
  assert.equal(await page.evaluate(()=>probes[2].hasKey),false,'local probe carries a hidden key');
  await click('disconnect');await page.waitForFunction(()=>!document.getElementById('disconnect').disabled);
  assert.equal(await page.evaluate(()=>window.lingxiAiRemembered),false,'retained stale indicator');
  await click('provider-deepseek');assert.ok(await page.locator('#saved-key-hint').isHidden());
  assert.deepEqual(errors,[]);
  console.log('PASS cancelled settings, auto cloud selection, hidden fields and disconnect');
 }catch(e){await image(page,'setup-error');throw e;}
 finally{await page.close();}
}
async function run(){
 const browser=await chromium.launch({headless:true,executablePath:process.env.LINGXI_BROWSER||undefined,
    args:['--disable-background-networking','--disable-sync','--enable-unsafe-swiftshader']});
 try{
  const page=await browser.newPage({viewport:{width:786,height:393},serviceWorkers:'block',reducedMotion:'reduce'});
  page.setDefaultTimeout(4500);
  try{
   const errors=await init(page);
   await page.locator('#lx-desk-time').waitFor({state:'visible'});
   await page.locator('#lx-desk-chat').click();
   await page.locator('#open-call').click();
   await page.waitForFunction(()=>window.lingxiUi.page()==='call');
   const toggle=page.locator('#call-context');
   assert.equal(await toggle.count(),1,'Missing per-call context control');
   assert.equal(await toggle.getAttribute('aria-pressed'),'false','local consent must default off');
   for(const [width,height] of viewports){
    await page.setViewportSize({width,height});
    await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
    await image(page,'call-'+width);
    assert.equal(await page.evaluate(()=>window.lingxiIme.isOpen()),false,'resizing both dimensions is not a keyboard');
    const info=await page.evaluate(()=>{
      const box=id=>document.getElementById(id).getBoundingClientRect();
      const visible=id=>{const r=box(id);const el=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);
        return r.left>=0&&r.top>=0&&r.right<=innerWidth+1&&r.bottom<=innerHeight+1&&r.width>0&&r.height>0&&document.getElementById(id).contains(el);};
      return {toggle:visible('call-context'),start:visible('call-start'),bottom:box('call-context').bottom,top:box('call-start').top};
    });
    assert.ok(info.toggle&&info.start&&info.bottom<=info.top,JSON.stringify({width,info}));
    console.log('PASS controls visible and clickable '+width+'x'+height);
   }
   await page.setViewportSize({width:786,height:393});
   await page.locator('#call-start').click();
   await toggle.waitFor({state:'hidden',timeout:2000});
   let sent=await page.evaluate(()=>outgoing.at(-1));
   assert.equal(sent.memory,'');assert.equal(sent.messages.length,0);
   await page.locator('#call-hangup').click();
   await page.locator('#open-call').waitFor({state:'visible'});
   await page.locator('#message').focus();
   await page.setViewportSize({width:786,height:235});
   await page.waitForFunction(()=>window.lingxiIme.isOpen());
   await page.setViewportSize({width:786,height:393});
   await page.waitForFunction(()=>!window.lingxiIme.isOpen());
   console.log('PASS keyboard resize and return to chat');
   await page.locator('#open-call').click();
   assert.equal(await page.locator('#call-status').innerText(),'准备就绪');
   await toggle.click();
   assert.equal(await toggle.getAttribute('aria-pressed'),'true');
   await image(page,'context-on');
   await page.locator('#call-start').click();
   sent=await page.evaluate(()=>outgoing.at(-1));
   assert.ok(JSON.parse(sent.memory).facts.includes('我喜欢喝茶'));
   await page.evaluate(()=>emitCall({active:false,state:'error',phase:'ENDED',message:'模拟连接失败'}));
   await page.locator('#call-error-retry').waitFor({state:'visible'});
   await image(page,'call-error');
   await page.locator('#call-error-retry').click();
   assert.equal(await page.evaluate(()=>outgoing.at(-1).include_context),false);
   await page.locator('#call-hangup').click();
   console.log('PASS per-call inclusion, reset on retry, return to chat');
   await page.evaluate(()=>{
     window.lingxiAiProvider=window.lingxiAiActive='deepseek';
     emitCall({state:'idle',continue_default:true});
   });
   await page.locator('#open-call').click();
   assert.equal(await toggle.getAttribute('aria-pressed'),'true');
   await toggle.click();
   await page.locator('#call-start').click();
   assert.equal(await page.evaluate(()=>outgoing.at(-1).include_context),false);
   await page.evaluate(()=>emitCall({active:false,state:'error',phase:'ENDED',message:'模拟连接失败'}));
   assert.equal(await toggle.getAttribute('aria-pressed'),'false','a failure must not reactivate previous chat');
   await page.locator('#call-error-retry').click();
   assert.equal(await page.evaluate(()=>outgoing.at(-1).include_context),false);
   await page.locator('#call-hangup').click();
   console.log('PASS cloud opt-out survives connection error and retry');
   await page.evaluate(()=>window.lingxiUi.navigate('notes'));
   await page.locator('#facts-list .fact-row button').filter({hasText:'修改'}).first().click();
   const input=page.getByLabel('修改记忆内容');
   await input.fill('我不喜欢喝茶');
   await image(page,'memory-edit');
   await page.locator('#facts-list button').filter({hasText:'保存'}).click();
   assert.match(await page.locator('#facts-list').innerText(),/我不喜欢喝茶/);
   assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('lingxi-facts-v1'))[0].source),'manual');
   await page.locator('#facts-list button').filter({hasText:'修改'}).first().click();
   await input.fill('取消这次修改');
   await page.locator('#facts-list button').filter({hasText:'取消'}).click();
   assert.ok(!(await page.locator('#facts-list').innerText()).includes('取消这次修改'));
   assert.deepEqual(errors,[]);
   console.log('PASS memory edit, save and cancel. No page errors.');
   await onboarding(browser);
  }catch(e){
    await image(page,'error-state');
    console.error(await page.evaluate(()=>({body:document.body.className,page:window.lingxiUi?.page(),provider:window.lingxiAiProvider,sent:outgoing.length,info:window.LingxiAndroid.callInfo(),active:document.activeElement?.id})));
    throw e;
  }
 }finally{await browser.close();}
}
module.exports={init,chromium};
if(require.main===module)run().catch(e=>{console.error(e);process.exitCode=1;});
