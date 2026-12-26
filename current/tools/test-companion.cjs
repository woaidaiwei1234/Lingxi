'use strict';
const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const test=require('node:test'),assert=require('node:assert/strict');
const www=path.resolve(__dirname,'../android/assets/www');
const policy=require(path.join(www,'companion.js')).lingxiCompanion;
const app=fs.readFileSync(path.join(www,'app.js'),'utf8');
test('memory payload remains valid within 1000 characters, includes relevant older facts',()=>{
  const facts=[{text:'喜欢地平线',at:1},...Array.from({length:35},(_,i)=>({text:'用来填充的普通内容'+i,at:10+i}))];
  const raw=policy.payload('小林','🐳"'.repeat(500),'近况',facts,'地平线连不上',1000);
  assert.ok(raw.length<=1000);assert.equal(JSON.parse(raw).facts[0].includes('地平线'),true);
});
test('recent event first, preserve adjacent experience, avoid secrets and explicit opt-out',()=>{
  const d=new Date(2026,11,12);
  const a=policy.episode('地平线又连不上服务器了',d),b=policy.episode('终于好了',d);
  assert.equal(policy.merge(a,b,160),'2026/12/12 终于好了；2026/12/12 地平线又连不上服务器了');
  assert.equal(policy.merge(a,a,160),a);
  for(const x of ['今天密码123','不要记住今天我准备搬家','今天我准备填验证码','我最近连不上？'])assert.equal(policy.episode(x,d),'');
});
test('quiet period expires, calm response resumes, taps rotate and respect cooldown',()=>{
  const state=policy.reactions(),list=['甲','乙'],first=()=>0;
  assert.equal(state.choose(list,0,first),'甲');assert.equal(state.choose(list,20,first),'');
  assert.equal(state.choose(list,2500,first),'乙');
  state.hear('好累',5000);assert.equal(state.choose(list,8000,first),'');
  assert.equal(state.quiet(605000),false);
  state.hear('别打扰',606000);state.hear('陪我聊',606500);assert.equal(state.quiet(606501),false);
});
function fixture(enabled,auto=true) {
  const store=new Map(),listeners={},notes=[],bubbles=[];
  const key='lingxi-call-records-v1',opt='lingxi-keep-calls-v1';
  if(enabled)store.set(opt,true);
  const ctx=vm.createContext({window:{lingxiCompanion:policy,addEventListener:(k,f)=>listeners[k]=f,dispatchEvent(){}},
    CustomEvent:class{},load:(k,f)=>store.has(k)?store.get(k):f,
    save:(k,v)=>store.set(k,v),bubble:v=>bubbles.push(v),characterName:()=>'',autoMemory:auto,
    history:[],activeCharacterId:'oliya',memory:{name:'test'},buildMemoryPayload:()=>'{}',
    extractFactsFromTurn:s=>notes.push(s),rememberEpisode:s=>notes.push(s)});
  vm.runInContext(app.slice(app.indexOf('const callSeen'),app.indexOf('let lastFailedRequest')),ctx);
  const call=ctx.window.lingxiCallContext;
  return {store,key,call,notes,bubbles,listeners};
}
test('no consent means no restore, no call transcript writes or indirect learning, legacy kept',()=>{
  const f=fixture(false);
  const old=[{id:'test',visitor:'test',character:'oliya',user:'旧',reply:'旧'}];f.store.set(f.key,old);
  f.call.restore();assert.equal(f.bubbles.length,0);
  f.call.accept({id:'1',user:'今天我喜欢听歌',reply:'嗯'});
  // Live context can be shared deliberately without enabling persistent transcripts.
  assert.equal(f.call.snapshot().messages.length,0);
  assert.equal(f.call.snapshot(true).messages.length,2);
  f.listeners['lingxi-conversation-cleared']();
  assert.equal(f.store.get(f.key),old);assert.equal(f.notes.length,0);
  assert.doesNotMatch(app,/maybeDigestConversation|buildHeuristicDigest/);
});
test('opt-in keeps at most 80 turns, duplicate commit suppressed, memory independently disabled',()=>{
  const f=fixture(true,false);
  for(let i=1;i<=82;i++)f.call.accept({id:String(i),user:'今天我喜欢听歌',reply:'嗯'});
  f.call.accept({id:'82',user:'重复',reply:'嗯'});
  assert.equal(f.store.get(f.key).length,80);assert.equal(f.store.get(f.key)[0].id,'3');
  assert.equal(f.notes.length,0);assert.equal(f.bubbles.length,164);
});
test('packaged scripts synchronized, all HTML references and privacy controls present',()=>{
  const html=fs.readFileSync(path.join(www,'index.html'),'utf8');
  assert.ok(html.indexOf('/companion.js')>0&&html.indexOf('/companion.js')<html.indexOf('/app.js'));
  for(const id of ['keep-calls','erase-calls','erase-digest'])assert.ok(html.includes('id="'+id+'"'));
  for(const script of ['interaction-engine.js','ui-shell.js','call-ui.js'])assert.deepEqual(fs.readFileSync(path.join(www,script)),fs.readFileSync(path.join(www,'../../web',script)));
  for(const name of ['app','avatar','call-ui','companion','interaction-engine','ui-shell'])new vm.Script(fs.readFileSync(path.join(www,name+'.js'),'utf8'));
});
