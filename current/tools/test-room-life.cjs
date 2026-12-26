'use strict';
const assert=require('node:assert/strict'),{test}=require('node:test');
const {readFileSync}=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const script=readFileSync(path.resolve(__dirname,'../android/assets/www/room.js'),'utf8');
function scene(){
  let now=0;
  const poses=[],events={},store=new Map(),elements=new Map();
  const element=()=>{
    const classes=new Set();
    return {
      hidden:false,isConnected:true,children:[],listeners:{},
      addEventListener(name,callback){this.listeners[name]=callback;},
      classList:{
        toggle(name,flag){if(flag)classes.add(name);else classes.delete(name);},
        remove(name){classes.delete(name);},add(name){classes.add(name);},contains(name){return classes.has(name);}
      },
      matches(){return false;},closest(){return null;},
      appendChild(child){this.children.push(child);if(child.id)elements.set(child.id,child);},
      prepend(child){this.appendChild(child);},setAttribute(){},getBoundingClientRect(){return {top:0,left:0,height:350,width:400};},
      querySelector(){return element();}
    };
  };
  const home=element(),stage=element(),check=element();
  for(const [key,value] of [['character',stage],['room-remember',check],['memory-result',element()],['lx-leave',element()]])elements.set(key,value);
  const document={body:element(),activeElement:element(),readyState:'complete',hidden:false,
    getElementById:id=>elements.get(id)||null,createElement:element,addEventListener:(key,fn)=>events[key]=fn,
    querySelector:selector=>selector.includes('companion')?home:null};
  const state={focus:false,quiet:false,page:'companion',resting:false};
  const window={lingxiUi:{page:()=>state.page},lingxiAvatar:{activeId:'oliya',roomAction:name=>poses.push(name)},
    lingxiInteraction:{isResting:()=>state.resting,isFocusing:()=>state.focus,isQuiet:()=>state.focus||state.quiet,showBubble(){},haptic(){}},
    addEventListener:(key,fn)=>events[key]=fn};
  vm.runInNewContext(script,{document,window,performance:{now:()=>now},clearTimeout(){},setTimeout(){return 1;},
    localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v),removeItem:k=>store.delete(k)}});
  const room=window.lingxiRoom;
  const tick=ms=>{now=ms;room.tick();};
  return {room,tick,state,poses,document,window,events,stage,home,elements,check,store};
}
test('a free morning moves through activity, invitation, doze and one-touch wake',()=>{
  const s=scene();s.tick(14000);s.tick(37000);s.tick(70000);s.tick(105000);
  assert.deepEqual(s.poses,['busy','invite','busy','nap']);
  let intercepted=false;
  s.stage.listeners.pointerdown({target:s.stage,stopImmediatePropagation(){intercepted=true;}});
  assert.ok(intercepted);assert.equal(s.poses.at(-1),'wake');
  assert.equal(s.home.classList.contains('lx-napping'),false);
  assert.equal(s.store.size,0);
});
test('suppressed during focus, quiet, away, hidden, typing response and calls',()=>{
  for(const setting of ['focus','quiet','resting','hidden','busy','call','settings']){
    const s=scene();
    if(setting==='hidden')s.document.hidden=true;
    else if(setting==='call')s.document.body.classList.add('call-immersive');
    else if(setting==='settings')s.state.page='settings';
    else if(setting==='busy')s.window.lingxiChatPending=true;
    else s.state[setting]=true;
    for(const t of [15000,40000,85000,200000])s.tick(t);
    assert.deepEqual(s.poses,[],setting);
    if(setting==='focus')assert.ok(s.elements.get('lx-play').disabled&&s.elements.get('lx-play-desk').disabled);
  }
});
test('nothing stored by default, opt in persists six counters only, opt out removes both keys',()=>{
  const s=scene();
  for(const t of [0,7000,14000,21000]){s.tick(t);s.room.touch();}
  assert.equal(s.store.size,0);s.check.checked=true;s.check.onchange();
  assert.equal(s.store.size,2);const counts=JSON.parse(s.store.get('lingxi-room-counts-v1'));
  assert.equal(Object.keys(counts).length,6);assert.equal(counts.oliya,4);
  s.check.checked=false;s.check.onchange();assert.equal(s.store.size,0);
});
test('switching to another page cancels invitations and pending sleep',()=>{
  const s=scene();s.tick(14000);s.tick(37000);
  const invitation=s.home.children.at(-1);assert.equal(invitation.hidden,false);
  s.events['lingxi-ui-before-page']();assert.equal(invitation.hidden,true);
  assert.equal(s.room.playing(),false);assert.equal(s.poses.at(-1),'cancel');
});
