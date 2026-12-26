'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const {createService}=require('./service.cjs'),WS=require('./vendor/ws'),{frame}=require('./protocol.cjs');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function setup(t,synthesizeStream){
 const voice={ready:true,transcribe:async()=>({text:'你好',elapsed_ms:1}),synthesizeStream};
 const service=await createService({port:0,adminToken:crypto.randomBytes(32).toString('base64url'),fixture:Buffer.alloc(2),voice,generate:async({onDelta})=>onDelta('你好，今天过得怎么样？')});t.after(()=>service.close());
 const token=service.auth.redeem(service.auth.issueCode().code,'test').token;
 const ws=new WS(service.origin.replace('http:','ws:')+'/v2/call',{headers:{Authorization:'Bearer '+token,'X-Lingxi-Call-Version':'2'}}),events=[];ws.on('error',()=>{});ws.on('message',(b,binary)=>events.push(binary?{binary:true}:JSON.parse(b)));t.after(()=>ws.terminate());
 async function next(type,after=0){for(let n=0;n<400;n++){const e=events.slice(after).find(e=>e.type===type);if(e)return e;await delay(5);}throw Error('Missing '+type);}
 await next('session.configure_required');ws.send(JSON.stringify({type:'session.configure',key:'test-key-not-a-live-credential',model:'deepseek-flash',persona:'测试角色',speaker:9}));const ready=await next('session.ready');
 function input(generation){for(let n=0;n<5;n++)ws.send(frame(1,generation,n,Buffer.alloc(640,8)));ws.send(JSON.stringify({type:'turn.commit',generation}));}
 return {ws,events,next,input,ready};
}
test('PCM arrives before synthesis completes',async t=>{
 let complete=false;const c=await setup(t,async(text,speaker,signal,speed,emit)=>{emit(Buffer.alloc(6400,1));await delay(180);emit(Buffer.alloc(6400,2));complete=true;return {rate:16000};});
 c.input(c.ready.generation);await c.next('reply.start');assert.equal(complete,false);for(let n=0;n<15&&!c.events.some(x=>x.binary);n++)await delay(5);assert.ok(c.events.some(x=>x.binary));assert.equal(complete,false);await c.next('reply.end');assert.equal(complete,true);
});
test('late stream producer cannot restore audio after interrupt',async t=>{
 const c=await setup(t,async(text,speaker,signal,speed,emit)=>{emit(Buffer.alloc(6400,1));await delay(180);emit(Buffer.alloc(6400,2));return {rate:16000};});
 c.input(c.ready.generation);await c.next('reply.start');const at=c.events.length;c.ws.send(JSON.stringify({type:'interrupt',generation:c.ready.generation}));await c.next('listen',at);const frames=c.events.filter(x=>x.binary).length;await delay(250);assert.equal(c.events.filter(x=>x.binary).length,frames);assert.equal(c.events.slice(at).some(x=>x.type==='turn.complete'),false);
});
test('partial stream failure ends call instead of claiming completed reply',async t=>{
 const c=await setup(t,async(text,speaker,signal,speed,emit)=>{emit(Buffer.alloc(6400,1));await delay(40);throw Error('online_voice_failed');});
 c.input(c.ready.generation);await c.next('reply.start');assert.equal((await c.next('error')).code,'online_voice_failed');assert.equal(c.events.some(x=>x.type==='reply.end'||x.type==='turn.complete'),false);
});
