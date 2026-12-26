'use strict';
// Exercise the shipped UI with the same synthetic, offline bridge as check_mobile_ui.
const assert=require('node:assert/strict'),path=require('node:path');
const {init,chromium}=require('./check_mobile_ui.cjs');
const ids=['star','tape','coast','pixel','line','milk','cut','draw'];
const names=['星轨','随身听','玻璃','掌机','线条','奶油','斜切','手绘'];
const key='lingxi-control-theme-v1';
const out=process.env.LINGXI_UI_OUT;
async function check(page) {
  const errors=await init(page);
  const $=s=>page.locator(s),click=async s=>$(s).click({timeout:3100});
  const visible=async s=>$(s).isVisible();
  const wait=async s=>$(s).waitFor({state:'visible',timeout:4000});
  const snap=async n=>{if(out){await page.waitForTimeout(140);await page.screenshot({path:path.join(out,n+'.png'),animations:'disabled'})}};
  const skin=()=>page.locator('body').getAttribute('data-lx-buttons');
  const hit=async (...selectors)=>{
    const misses=await page.evaluate(ss=>ss.filter(s=>{
      const n=document.querySelector(s);if(!n)return true;
      const r=n.getBoundingClientRect();
      return r.width<39||r.height<39||r.x<-1||r.y<-1||r.right>innerWidth+1||r.bottom>innerHeight+1||
        !n.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2));
    }),selectors);assert.deepEqual(misses,[],'Unreachable: '+misses.join(', '));
  };
  const ready=async()=>{await wait('#lx-desk-call');await page.waitForFunction(()=>!!window.lingxiAvatar?.instance);await page.waitForTimeout(160)};
  async function tools(){
    if(await visible('#scene-orbit')&&!(await visible('#scene-menu')))await click('#scene-orbit');
    await hit('#scene-menu');await click('#scene-menu');await wait('#scene-options[open]');
  }
  async function settings(){
    await tools();await click('[data-scene-action=settings]');await wait('#lx-set-buttons');
    await $('#lx-set-buttons').scrollIntoViewIfNeeded();
    await hit('#lx-set-buttons');await snap('settings');await click('#lx-set-buttons');
    await wait('#lx-key-picker[open]');
  }
  async function home(){
    await click('#lx-key-done');await click('.lx-nav [data-page=companion]');await wait('#lx-desk-call')
  }
  await ready();
  await snap('first');
  assert.equal(await skin(),'star','Upgrade with no preference starts on Star Orbit');
  assert.equal(await visible('#scene-frame'),false);
  await click('#scene-orbit');await page.waitForTimeout(280);
  await hit('#scene-role','#scene-frame','#scene-menu','#scene-orbit');await snap('star-orbit');
  await page.evaluate(()=>lingxiPhoneBack());assert(!(await visible('#scene-menu')));
  await settings();
  assert.deepEqual(await page.locator('[data-lx-preset]').evaluateAll(a=>a.map(n=>n.dataset.lxPreset)),ids);
  assert.deepEqual(await page.locator('[data-lx-preset]').evaluateAll(a=>a.map(n=>n.getAttribute('aria-label'))),names);
  await hit(...ids.map(k=>'[data-lx-preset='+k+']'));
  await snap('picker');
  const swatch=await page.evaluate(()=>{
    const pane=document.querySelector('#lx-key-picker'),cur=pane.querySelector('[aria-pressed=true]');
    return [getComputedStyle(cur).backgroundColor,pane.getBoundingClientRect().bottom-pane.querySelector('.lx-key-bottom').getBoundingClientRect().bottom];
  });
  assert.equal(swatch[0],'rgb(34, 75, 91)','High contrast selection');
  assert(swatch[1]<15,'No extra blank area under the picker');
  const compact=()=>$('#lx-key-quiet').isChecked();
  assert(await compact());await click('#lx-key-quiet');assert(!await compact());
  await home();
  const scenes=async(id)=>{
    await hit('#lx-desk-chat','#lx-desk-call');await snap(id+'-C');
    if(id==='coast'){
      await page.mouse.click(33,149);await page.waitForTimeout(330);
      assert.equal(await visible('#lx-desk-call'),false);
      await hit('#lx-key-wake');await snap('coast-quiet');
      await click('#lx-key-wake');await page.waitForTimeout(300);await hit('#lx-desk-call');
    }
    await tools();await snap(id+'-tools');await click('#lx-key-shortcut');
    assert.equal(await visible('#scene-options'),false);await wait('#lx-key-picker[open]');
    await page.evaluate(()=>lingxiPhoneBack());assert.equal(await visible('#lx-key-picker'),false);
    if(['tape','coast','pixel'].includes(id)){
      for(const [target,dialog,close] of [['#scene-role','.lx-role-sheet','button[aria-label="关闭角色选择"]'],['#scene-frame','#scene-editor','#frame-cancel']]){
        await tools();await hit(target);await click(target);await wait(dialog+'[open]');
        assert.equal(await visible('#scene-options'),false,'No stacked menus');await click(close);
      }
    }
    await click('#lx-desk-chat');await wait('#message');await hit('#scene-clock','#open-call','#new-chat','#send','#mic');
    assert.equal(await skin(),id);await snap(id+'-B');
    assert(await page.evaluate(()=>{
      const box=s=>document.querySelector(s).getBoundingClientRect();
      return box('#mic').right<=box('#send').left && box('#send').right<=box('#chat-form').right-3
        && box('#new-chat').right<box('#open-call').left && box('#open-call').right<=box('.lx-chat-actions').right+1;
    }),'All four text controls fit');
    if(id==='star'){await click('#scene-orbit');await page.waitForTimeout(320);await hit('#scene-frame','#scene-menu','#scene-role');await snap('orbit-B')}
    await click('#scene-frame');await click('#frame-full');await click('#frame-save');
    await page.fill('#message','保留这句');await click('#open-call');await wait('#call-start');
    await hit('#call-back','#call-frame','#call-start','#call-context');await snap(id+'-prepare');
    const count=await page.evaluate(()=>outgoing.length);
    await click('#call-start');
    await page.evaluate(()=>emitCall({active:true,state:'playing',phase:'SPEAKING',reply:'嗯，我在听。今天过得怎么样？',transcript:'今天不错。'}));
    await wait('#call-hangup');await hit('#call-mute','#call-hangup','#call-interrupt','#call-back');
    assert.equal(await skin(),id);await snap(id+'-A');
    await page.evaluate(()=>emitCall({active:true,muted:true,state:'listening',phase:'LISTENING'}));
    assert.equal(await $('#call-mute').getAttribute('aria-pressed'),'true');
    assert(await visible('#call-mute .lx-keyface'));
    await click('#call-hangup');await wait('#message');
    assert.equal(await $('#message').inputValue(),'保留这句');await page.fill('#message','');
    assert.equal(await page.evaluate(()=>outgoing.length),count+1);
    await click('#scene-clock');await wait('#lx-desk-call');
  };
  for(const id of ids){
    await settings();await click('[data-lx-preset='+id+']');
    assert.equal(await skin(),id);
    assert.equal(await $('[data-lx-preset][aria-pressed=true]').getAttribute('data-lx-preset'),id);
    assert.equal(await page.evaluate(k=>JSON.parse(localStorage.getItem(k)).style,key),id);
    await home();await scenes(id);
    console.log('PASS',id,'via Settings, desk, text, call and return');
  }
  assert.deepEqual(await page.evaluate(()=>[lingxiAvatar.metrics.loads,document.querySelectorAll('#live-canvas').length]),[1,1]);
  await page.reload({waitUntil:'load'});await ready();assert.equal(await skin(),'draw');
  await settings();assert(!await compact());await click('#lx-key-quiet');
  await click('[data-lx-preset=star]');await home();
  for(const [w,h] of [[568,320],[640,360],[960,480],[786,393]]){
    await page.setViewportSize({width:w,height:h});await page.waitForTimeout(190);
    await hit('#lx-desk-call','#lx-desk-chat','#scene-orbit');
    await settings();await snap('picker-'+w);
    for(const id of ids) {const s='[data-lx-preset='+id+']';await $(s).scrollIntoViewIfNeeded();await hit(s)}
    await home();console.log('PASS picker',w,h);
  }
  for(const value of ['{','null','{"style":"toString","iconsOnly":false}']){
    await page.evaluate(([k,v])=>localStorage.setItem(k,v),[key,value]);
    await page.reload({waitUntil:'load'});await ready();assert.equal(await skin(),'star');
  }
  await tools();await click('#lx-key-shortcut');
  await page.evaluate(()=>{const f=Storage.prototype.setItem;Storage.prototype.setItem=function(k,v){
    if(k==='lingxi-control-theme-v1')throw new Error('storage unavailable');return f.call(this,k,v);
  }});
  await click('[data-lx-preset=draw]');assert.equal(await skin(),'draw');
  assert.match(await $('#lx-key-hint').textContent(),/仅本次生效/);
  await page.reload({waitUntil:'load'});await ready();assert.equal(await skin(),'star');
  await settings();await page.evaluate(()=>window.dispatchEvent(new Event('lingxi-auth-locked')));
  assert(!(await visible('#lx-key-picker')));
  assert.deepEqual(errors,[]);console.log('PASS persistence, invalid preference, single avatar, no script error');
}
async function main(){
 const browser=await chromium.launch({executablePath:process.env.LINGXI_BROWSER||undefined,channel:process.env.LINGXI_BROWSER?undefined:'chrome',headless:true,args:['--enable-unsafe-swiftshader']});
 try{const p=await browser.newPage({viewport:{width:786,height:393},serviceWorkers:'block',reducedMotion:'reduce'});
 p.setDefaultTimeout(6500);await check(p)}
 finally{await browser.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1});
