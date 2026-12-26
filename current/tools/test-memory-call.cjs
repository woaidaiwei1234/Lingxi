'use strict';
const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const {test}=require('node:test'),assert=require('node:assert/strict');
const www=path.resolve(__dirname,'../android/assets/www');
const policy=require(path.join(www,'companion.js')).lingxiCompanion;
const app=fs.readFileSync(path.join(www,'app.js'),'utf8');
const section=(start,end)=>app.slice(app.indexOf(start),app.indexOf(end,app.indexOf(start)));
// Real persistence, message acceptance and policy, with a throwaway in-memory
// localStorage and only the DOM methods needed to follow the Undo action.
function newSession({store=new Map(),provider='deepseek',character='oliya',auto=true}={}){
  const rows=[],notes=[];
  const node=()=>({children:[],append(...children){this.children.push(...children);},
    remove(){this.removed=true;},setAttribute(){},classList:{add(){}}});
  const messages={...node(),append:n=>notes.push(n)};
  const window={lingxiCompanion:policy,lingxiAiProvider:provider,lingxiAiActive:provider,
    addEventListener(){},dispatchEvent(){}};
  const ctx=vm.createContext({window,CustomEvent:class{},history:[],activeCharacterId:character,
    document:{createElement:node},$:id=>id==='messages'?messages:null,
    localStorage:{getItem:k=>store.get(k)??null,setItem:(k,v)=>store.set(k,v),removeItem:k=>store.delete(k)},
    toast(){},bubble:text=>rows.push(text),characterName:()=>character});
  vm.runInContext(section('const callSeen','let lastFailedRequest')+'\n'+
    section('function load(key','$(\'keep-calls\').checked'),ctx);
  vm.runInContext('autoMemory='+JSON.stringify(auto),ctx);
  return {store,rows,notes,call:window.lingxiCallContext,
      learn:text=>ctx.extractFactsFromTurn(text), fact:ctx.addFact, episode:ctx.rememberEpisode,
      saved:()=>JSON.parse(JSON.stringify(vm.runInContext('facts',ctx))).map(x=>x.text),
      payload:()=>JSON.parse(ctx.buildMemoryPayload('喝茶'))};
}
test('last clear preference wins, unrelated topics and manual notes survive; undo restores prior preference',()=>{
  const f=newSession();
  f.learn('我喜欢喝茶');f.learn('我喜欢喝咖啡');f.learn('我不喜欢喝茶。');
  assert.deepEqual(f.saved(),['我不喜欢喝茶','我喜欢喝咖啡']);
  assert.ok(!f.payload().facts.includes('我喜欢喝茶'));
  f.notes.at(-1).children.at(-1).onclick();
  assert.deepEqual(f.saved().sort(),['我喜欢喝茶','我喜欢喝咖啡'].sort());
  assert.deepEqual(newSession({store:f.store}).saved(),f.saved());
  f.learn('我现在不喜欢喝茶了');assert.ok(!f.saved().includes('我喜欢喝茶'));
  f.learn('我喜欢喝茶');assert.deepEqual(f.saved(),['我喜欢喝茶','我喜欢喝咖啡']);
  f.fact('我喜欢抹茶','manual');f.learn('我讨厌抹茶');assert.equal(f.saved().filter(t=>t.includes('抹茶')).length,1);
  assert.ok(f.saved().includes('我喜欢抹茶'));
});
test('questions, quotes, hypothetical, short-lived moods and opt-outs do not become permanent preferences',()=>{
  const f=newSession();
  for(const text of ['你觉得我喜欢喝茶吗？','我喜欢喝茶吗','要是我喜欢喝茶呢','如果我喜欢喝茶，你会怎么说',
    '他问：“我喜欢喝茶吗？”','她说我喜欢喝茶','今天我不喜欢喝茶','我今天不想喝茶','我不想说话','不要记住我喜欢茶',
    '我喜欢面条，别保存','我的密码是1234，我喜欢猫','请问我叫什么名字','我喜欢喝茶还是咖啡？']){
      f.learn(text);assert.deepEqual(f.saved(),[],text);
  }
  f.learn('请记住：我喜欢喝茶。');assert.deepEqual(f.saved(),['我喜欢喝茶']);
  f.learn('我叫小北。');assert.ok(f.saved().includes('称呼偏好：小北'));
  const off=newSession({auto:false});off.learn('我喜欢喝茶');off.episode('今天搬家了');
  assert.deepEqual(off.saved(),[]);assert.ok(!off.payload().digest);
});
test('existing contradictory auto facts stay editable but only the latest eligible fact goes into the prompt',()=>{
  const store=new Map();
  store.set('lingxi-facts-v1',JSON.stringify(['我喜欢喝茶','我不喜欢喝茶','我喜欢喝茶吗？'].map((text,i)=>({id:String(i),source:'auto',at:i+1,text}))));
  const f=newSession({store});
  assert.equal(f.saved().length,3);
  assert.deepEqual(f.payload().facts,['我不喜欢喝茶']);
});
test('indirect opt-outs, ambiguous statements and unknown provider stay private',()=>{
  const f=newSession({provider:'unknown'});
  for(const text of ['我喜欢喝茶。别把这句话记住','不要把这个记下来。我喜欢喝茶','我叫小北，不要存','我爱人喜欢喝茶',
    '我爱好是摄影','我叫啥名字','我叫什么名字','我喜欢喝茶吧','我喜欢喝茶吗。你怎么看',
    '朋友说我喜欢喝茶','今天修好了，别把这个写进小本']){
    f.learn(text);f.episode(text);assert.deepEqual(f.saved(),[],text);assert.ok(!f.payload().digest,text);
  }
  f.fact('钻石','manual');
  assert.equal(f.call.snapshot().include_context,false);
});
test('temporary preference is available as a dated event only on the day it occurred',()=>{
  const same=new Date(2026,11,22),tomorrow=new Date(2026,11,23);
  const day=policy.episode('今天我不想喝茶',same);
  assert.ok(day);
  const digest=day+'；2026/12/20 完成了一次练习';
  assert.ok(JSON.parse(policy.payload('','',digest,[],'',1000,same)).digest.includes('喝茶'));
  assert.equal(JSON.parse(policy.payload('','',digest,[],'',1000,tomorrow)).digest,'2026/12/20 完成了一次练习');
});
test('a local or automatic chat is private on a new call until the user chooses to continue',()=>{
  for(const provider of ['local','auto','deepseek']){
    const f=newSession({provider});f.fact('手动信息','manual');
    for(let i=0;i<6;i++)f.call.accept({id:String(i+1),user:'消息'+i,reply:'回复'+i});
    const defaultContext=f.call.snapshot();
    assert.equal(defaultContext.messages.length,provider==='deepseek'?6:0);
    assert.equal(f.call.snapshot(false).messages.length,0);assert.equal(f.call.snapshot(false).memory,'');
    const allowed=f.call.snapshot(true);assert.equal(allowed.messages.length,6);
    assert.deepEqual(JSON.parse(allowed.memory).facts,['手动信息']);
    if(provider!=='deepseek')assert.equal(f.call.snapshot().memory,'');
    assert.ok(!f.store.has('lingxi-call-records-v1'));
  }
});
test('cat replies keep JSON in the model window and clean captions in the UI, including restored calls',()=>{
  const store=new Map([['lingxi-keep-calls-v1','true']]);
  const f=newSession({store,character:'tororo'});
  const expected={meow:'喵喵',translation:'纸箱给我。',emotion:'happy'};
  f.call.accept({id:'1',user:'纸箱呢？',reply:'喵喵（纸箱给我。）',model_reply:JSON.stringify(expected)});
  assert.equal(f.rows.at(-1),'喵喵（纸箱给我。）');
  assert.deepEqual(JSON.parse(f.call.snapshot().messages.at(-1).content),expected);
  const g=newSession({store,character:'tororo'});g.call.restore();
  assert.deepEqual(JSON.parse(g.call.snapshot().messages.at(-1).content),expected);
  assert.equal(g.rows.at(-1),'喵喵（纸箱给我。）');
  const records=JSON.parse(store.get('lingxi-call-records-v1'));
  store.set('lingxi-call-records-v1',JSON.stringify([{id:'legacy',character:'tororo',visitor:'',user:'你好',reply:records[0].reply}]));
  const legacy=newSession({store,character:'tororo'});legacy.call.restore();
  assert.equal(JSON.parse(legacy.call.snapshot().messages.at(-1).content).translation,'纸箱给我。');
});
