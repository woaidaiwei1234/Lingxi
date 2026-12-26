'use strict';
const test=require('node:test'), assert=require('node:assert/strict');
const {EventEmitter}=require('node:events');
const {Conversation}=require('./conversation.cjs');
const {catReply,catHistory,boundary}=require('./call-reply.cjs');
const {frame}=require('./protocol.cjs');
const {setTimeout:wait}=require('node:timers/promises');
const fixture={meow:'喵喵',translation:'先把桌上的纸箱留给我。',emotion:'happy'};
function setup(t,opts={}){
  const events=[],history=[],spoken=[];
  let n=0;
  const sock=Object.assign(new EventEmitter(),{readyState:1,bufferedAmount:0,
    send(data){if(!Buffer.isBuffer(data))events.push(JSON.parse(data));},
    ping(){this.emit('pong');},close(){},terminate(){}});
  const instance=new Conversation(sock,{
    transcribe:async()=>({text:'今天过得怎么样'}),
    synthesize:async(text,speaker,signal)=>{
      if(opts.failVoice===n)throw Error('no sample');
      spoken.push(text);
      return {pcm:Buffer.alloc(640,1).toString('base64'),rate:16000};
    }
  },{generate:async job=>{
    history.push(job.messages);
    n++;
    if(opts.provider)return opts.provider(job);
    const result=opts.invalid===n?'invalid':JSON.stringify(fixture);
    for(const ch of result)job.onDelta(ch);
  }});
  t.after(()=>instance.dispose());
  function command(type,extra={}){instance.command(Buffer.from(JSON.stringify({type,generation:instance.generation,...extra})));}
  command('session.configure',{persona:'测试',speaker:-1,response_mode:'meow',key:'fixture-not-live-credential',model:'deepseek-flash',...opts.config});
  function turn(){
    for(let j=0;j<5;j++)instance.audio(frame(1,instance.generation,j,Buffer.alloc(640,5)));
    command('turn.commit');
  }
  async function until(f){
    for(let i=0;i<300;i++){if(f())return;await wait(5);}
    assert.fail('state '+instance.state);
  }
  async function complete(){
    turn();await until(()=>instance.state==='WAIT_PLAYED');command('reply.played');
  }
  return {instance,history,spoken,events,command,turn,complete,until};
}
test('cat caption from previous device is normalized and malformed examples excluded',()=>{
  assert.equal(catReply('喵（你好）').meow,'喵');
  assert.equal(catReply('```json\n'+JSON.stringify(fixture)+'\n```').caption,'喵喵（先把桌上的纸箱留给我。）');
  for(const s of ['null','{}','[]','{"meow":"汪","translation":"好"}','{"meow":["喵"],"translation":"好"}'])assert.equal(catReply(s),null);
  const user={role:'user',content:'好'};
  const rows=catHistory([user,{role:'assistant',content:'喵（你好）'},user,{role:'assistant',content:'bad'}]);
  assert.equal(rows.length,2);assert.equal(JSON.parse(rows[1].content).translation,'你好');
});
test('12 cat turns retain JSON examples and bounded history, never read the translation out loud',async t=>{
  const c=setup(t);
  for(let i=0;i<12;i++)await c.complete();
  for(const rows of c.history)for(const row of rows.filter(x=>x.role==='assistant'))assert.deepEqual(JSON.parse(row.content),fixture);
  assert.equal(c.instance.history.length,12);
  assert.equal(c.instance.completedTurns,12);
  assert.deepEqual(c.spoken,Array(12).fill('喵喵'));
  assert.equal(c.events.filter(x=>x.type==='turn.complete').at(-1).reply,'喵喵（先把桌上的纸箱留给我。）');
});
for(const issue of ['invalid','failVoice'])test('second cat turn '+issue+' recovers without committing fiction',async t=>{
  const c=setup(t,{[issue]:2});await c.complete();c.turn();
  await c.until(()=>c.instance.generation===3);
  assert.equal(c.instance.state,'LISTENING');
  assert.equal(c.instance.history.length,2);assert.equal(c.instance.recoveries,1);
  assert.equal(c.events.filter(x=>x.type==='turn.notice').length,1);
  await c.complete();assert.equal(c.instance.completedTurns,2);
});
test('short phrase starts before model finishes and split mood tags never reach new TTS',async t=>{
  let release;
  const gate=new Promise(r=>{release=r;});t.after(()=>release());
  const c=setup(t,{config:{speaker:3,response_mode:'text',clean_speech:true},provider:async job=>{
    job.onDelta('我在。');await gate;
    for(const ch of '|||坐一会儿。[mood:caring]') job.onDelta(ch);
  }});
  c.turn();await c.until(()=>c.spoken.length>0);assert.equal(c.spoken[0],'我在。');
  release();await c.until(()=>c.instance.state==='WAIT_PLAYED');
  assert.equal(c.spoken.join(''),'我在。 坐一会儿。');
  assert.equal(boundary('a'.repeat(23)+'🐳'),23);
});
test('simulated clock allows 30 min and ends at 60 min, heartbeat maintained',t=>{
  t.mock.timers.enable({apis:['setInterval','setTimeout']});
  const c=setup(t);t.mock.timers.tick(1800000);
  assert.equal(c.instance.closed,false);
  t.mock.timers.tick(1800000);
  assert.equal(c.instance.failureCode,'duration_limit');assert.equal(c.instance.closed,true);
});
test('late ASR result cannot erase the new input after interrupt',async t=>{
  let finish;
  const c=setup(t);c.instance.voice.transcribe=()=>new Promise(resolve=>{finish=resolve;});
  c.turn();await c.until(()=>!!finish);c.command('interrupt');
  c.instance.audio(frame(1,c.instance.generation,0,Buffer.alloc(640,2)));
  finish({text:'late'});await wait(5);
  assert.equal(c.instance.input.length,1);assert.equal(c.history.length,0);
});
