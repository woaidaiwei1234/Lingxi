'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),crypto=require('node:crypto'),http=require('node:http');
const {createService}=require('./service.cjs'),{Auth}=require('./auth.cjs'),{frame,decode}=require('./protocol.cjs'),WS=require('./vendor/ws');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
test('real speech loading is preparing in both health and control status',async t=>{
 const admin=crypto.randomBytes(32).toString('base64url');
 const service=await createService({port:0,adminToken:admin,fixture:Buffer.alloc(640),voice:{ready:false}});
 t.after(()=>service.close());
 for(const route of ['/health','/admin/status']){
  const response=await fetch(service.origin+route,{headers:{Authorization:'Bearer '+admin}});
  assert.equal(response.status,200);assert.equal((await response.json()).mode,'preparing');
 }
});
async function setup(t,options={}){
 const admin=crypto.randomBytes(32).toString('base64url'),pcm=Buffer.alloc(640*6);for(let i=0;i<pcm.length;i+=2)pcm.writeInt16LE(1100,i);
 const service=await createService({port:0,adminToken:admin,fixture:pcm,sessionOptions:{processingMs:10,frameMs:2,ackMs:1000,heartbeatMs:500,...options}});t.after(()=>service.close());
 async function api(path,body,headers={}){const r=await fetch(service.origin+path,{method:body===undefined?'GET':'POST',headers:{Authorization:'Bearer '+admin,'Content-Type':'application/json',...headers},body:body===undefined?undefined:JSON.stringify(body)});return {status:r.status,body:await r.json()};}
 async function pair(){const c=await api('/admin/pair-code',{});const p=await api('/v1/pair',{code:c.body.code,device_name:'fixture phone'},{Authorization:''});assert.equal(p.status,200);return p.body.token;}
 function open(token,extra={}){
  const ws=new WS(service.origin.replace('http','ws')+'/v1/call',{headers:{Authorization:'Bearer '+token,'X-Lingxi-Call-Version':'1',...extra.headers},...extra});const queue=[],waiters=[];let closed=false;
  function drain(){for(let i=waiters.length-1;i>=0;i--){const w=waiters[i],at=queue.findIndex(w.match);if(at>=0){waiters.splice(i,1);clearTimeout(w.timer);w.resolve(queue.splice(at,1)[0]);}}}
  ws.on('message',(b,binary)=>{queue.push(binary?{binary:true,data:b}:JSON.parse(b.toString()));drain();});ws.on('error',()=>{});ws.on('close',()=>{closed=true;});
  return {ws,queue,get closed(){return closed},send:type=>ws.send(JSON.stringify(type)),next(match,timeout=1500){const at=queue.findIndex(match);if(at>=0)return Promise.resolve(queue.splice(at,1)[0]);return new Promise((resolve,reject)=>{const w={match,resolve,timer:setTimeout(()=>{waiters.splice(waiters.indexOf(w),1);reject(Error('event timeout'));},timeout)};waiters.push(w);});},async close(){if(ws.readyState===1)ws.close();for(let i=0;i<100&&!closed;i++)await delay(5);}};
 }
 return {service,api,pair,open};
}
function voice(socket,generation){for(let seq=0;seq<5;seq++){const pcm=Buffer.alloc(640);for(let p=0;p<640;p+=2)pcm.writeInt16LE(1000,p);socket.ws.send(frame(1,generation,seq,pcm));}socket.send({type:'turn.commit',generation});}
async function closed(c){for(let i=0;i<100&&!c.closed;i++)await delay(5);assert.equal(c.closed,true);}
test('pairing: expiry, single use, rate limit, hashed token and revoke',()=>{
 let now=0;const a=new Auth({clock:()=>now}),code=a.issueCode().code;now=120001;assert.equal(a.redeem(code,'a').status,401);const fresh=a.issueCode().code,r=a.redeem(fresh,'a');assert.equal(r.status,200);assert.notEqual(a.device.hash,r.token);assert.equal(a.accepts(r.token),true);assert.equal(a.redeem(fresh,'a').status,401);a.clear();assert.equal(a.accepts(r.token),false);
 const rate=new Auth({clock:()=>now});for(let i=0;i<6;i++)assert.equal(rate.redeem('bad','a').status,401);assert.equal(rate.redeem('bad','a').status,429);now+=30001;assert.equal(rate.redeem('bad','a').status,401);
});
test('HTTP: admin authentication, hostile Origin/Host, malformed pair and no secret in health',async t=>{
 const {service,api}=await setup(t);assert.equal((await api('/admin/status',undefined,{Authorization:''})).status,401);assert.equal((await api('/admin/status',undefined,{Origin:'https://evil.invalid'})).status,403);assert.equal((await api('/v1/pair',{code:'x'},{Authorization:''})).status,401);
 const host=await new Promise(resolve=>{http.get(service.origin+'/health',{headers:{Host:'evil.invalid'}},r=>{r.resume();resolve(r.statusCode);});});assert.equal(host,403);
 const health=await api('/health');assert.deepEqual(Object.keys(health.body).sort(),['mode','ok','protocol','service']);
});
test('WebSocket rejects unauthorized, bad Origin and a second session',async t=>{
 const {service,pair,open}=await setup(t);const token=await pair();
 async function status(headers){return new Promise(resolve=>{const c=new WS(service.origin.replace('http','ws')+'/v1/call',{headers});c.on('error',()=>{});c.on('unexpected-response',(_,r)=>{r.resume();c.terminate();resolve(r.statusCode);});});}
 assert.equal(await status({'X-Lingxi-Call-Version':'1'}),401);assert.equal(await status({Authorization:'Bearer '+token,'X-Lingxi-Call-Version':'1',Origin:'https://evil.invalid'}),403);
 const c=open(token);await c.next(x=>x.type==='session.ready');assert.equal(await status({Authorization:'Bearer '+token,'X-Lingxi-Call-Version':'1'}),409);await c.close();assert.equal(service.active,null);
});
test('PCM roundtrip, sequence, negotiated format and playback acknowledgement',async t=>{
 const {pair,open,service}=await setup(t),c=open(await pair()),ready=await c.next(x=>x.type==='session.ready');assert.equal(ready.input_rate,16000);voice(c,ready.generation);
 const p=await c.next(x=>x.type==='turn.processing');assert.equal(p.received_bytes,3200);await c.next(x=>x.type==='reply.start');const end=await c.next(x=>x.type==='reply.end');assert.equal(end.frames,6);
 const packets=c.queue.filter(x=>x.binary).map(x=>decode(x.data,2));assert.equal(packets.length,6);assert.deepEqual(packets.map(x=>x.sequence),[0,1,2,3,4,5]);assert.equal(service.active.state,'WAIT_PLAYED');c.send({type:'reply.played',generation:end.generation});const next=await c.next(x=>x.type==='listen');assert.ok(next.generation>end.generation);await c.close();
});
test('interrupt cancels work, advances generation and discards late old input',async t=>{
 const {pair,open,service}=await setup(t,{processingMs:60}),c=open(await pair()),r=await c.next(x=>x.type==='session.ready');voice(c,r.generation);await c.next(x=>x.type==='turn.processing');c.send({type:'interrupt',generation:r.generation});const n=await c.next(x=>x.type==='listen');c.ws.send(frame(1,r.generation,99,Buffer.alloc(640)));await delay(90);assert.equal(c.queue.some(x=>x.type==='reply.start'),false);assert.equal(service.active.staleFrames,1);assert.equal(service.active.generation,n.generation);await c.close();
});
test('mute discards incomplete input, playback can continue muted, unmute starts fresh',async t=>{
 const {pair,open,service}=await setup(t),c=open(await pair());await c.next(x=>x.type==='session.ready');c.send({type:'mute',value:true});const m=await c.next(x=>x.type==='session.muted');assert.equal(service.active.state,'MUTED');c.send({type:'mute',value:false});const n=await c.next(x=>x.type==='listen');assert.ok(n.generation>m.generation);voice(c,n.generation);await c.next(x=>x.type==='reply.start');c.send({type:'mute',value:true});await c.next(x=>x.type==='mute.changed');const e=await c.next(x=>x.type==='reply.end');c.send({type:'reply.played',generation:e.generation});await c.next(x=>x.type==='session.muted');assert.equal(service.active.muted,true);await c.close();
});
test('invalid audio and rate flood release the sole session',async t=>{
 const {pair,open,service}=await setup(t),token=await pair();let c=open(token);await c.next(x=>x.type==='session.ready');c.ws.send(Buffer.alloc(18));await closed(c);assert.equal(service.active,null);
 c=open(token);const r=await c.next(x=>x.type==='session.ready');for(let i=0;i<110;i++)c.ws.send(frame(1,r.generation,i,Buffer.alloc(640)));await closed(c);assert.equal(service.active,null);
});
test('revocation, duration and lost heartbeat terminate and release ownership',async t=>{
 const {pair,open,api,service}=await setup(t,{maxMs:60,heartbeatMs:15}),c=open(await pair(),{autoPong:false});await c.next(x=>x.type==='session.ready');await closed(c);assert.equal(service.active,null);
 const c2=open(await (async()=>{await api('/admin/unpair',{});return pair()})());await c2.next(x=>x.type==='session.ready');await api('/admin/unpair',{});await closed(c2);assert.equal(service.active,null);
});
test('slow playback acknowledgement and send backlog are bounded',async t=>{
 const {pair,open,service}=await setup(t,{ackMs:40});const token=await pair(),c=open(token),r=await c.next(x=>x.type==='session.ready');voice(c,r.generation);await c.next(x=>x.type==='reply.end');await closed(c);assert.equal(service.active,null);
 const c2=open(token),r2=await c2.next(x=>x.type==='session.ready');Object.defineProperty(service.active.ws,'bufferedAmount',{value:300000});c2.send({type:'mute',value:true});await closed(c2);assert.equal(service.active,null);
});
test('hard duration limit, protocol version, payload limit and silent turn',async t=>{
 const {pair,open,service}=await setup(t,{maxMs:150,heartbeatMs:1000});const token=await pair();
 const status=await new Promise(resolve=>{const ws=new WS(service.origin.replace('http','ws')+'/v1/call',{headers:{Authorization:'Bearer '+token}});ws.on('error',()=>{});ws.on('unexpected-response',(_,r)=>{r.resume();ws.terminate();resolve(r.statusCode);});});assert.equal(status,426);
 const c=open(token),r=await c.next(x=>x.type==='session.ready');c.send({type:'turn.commit',generation:r.generation});await c.next(x=>x.type==='listen');assert.equal(c.queue.some(x=>x.type==='reply.start'),false);await closed(c);assert.equal(service.active,null);
 const c2=open(token);await c2.next(x=>x.type==='session.ready');c2.ws.send(Buffer.alloc(5000));await closed(c2);assert.equal(service.active,null);
});
test('credential store write failures never issue an unusable token',()=>{
 const auth=new Auth(),code=auth.issueCode().code;auth.save=()=>{throw Error('fixture write failure')};assert.throws(()=>auth.redeem(code,'test'));assert.equal(auth.device,null);
});
test('paired device survives server restart; revoke is persisted',()=>{
 const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),root=path.resolve(os.tmpdir()),dir=fs.mkdtempSync(path.join(root,'lingxi-call-test-'));
 try{const file=path.join(dir,'devices.json'),first=new Auth({file}),token=first.redeem(first.issueCode().code,'fixture').token;assert.equal(new Auth({file}).accepts(token),true);const next=new Auth({file});next.clear();assert.equal(new Auth({file}).accepts(token),false);assert.equal(fs.readFileSync(file,'utf8').includes(token),false);}
 finally{assert.equal(path.dirname(path.resolve(dir)),root);assert.ok(path.basename(dir).startsWith('lingxi-call-test-'));fs.rmSync(dir,{recursive:true});}
});
