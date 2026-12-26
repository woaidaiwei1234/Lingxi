'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),{EventEmitter}=require('node:events');
const {Voice}=require('./voice.cjs');
function fixture(){
 const commands=[],child=new EventEmitter();child.stdout=new EventEmitter();child.stdout.setEncoding=()=>{};
 child.stdin=new EventEmitter();child.stdin.write=line=>{const job=JSON.parse(line);commands.push(job);queueMicrotask(()=>child.stdout.emit('data',JSON.stringify({id:job.id,ok:true,stream:job.stream||job.id,text:'fixture'})+'\n'));return true;};child.kill=()=>{};
 const voice=new Voice({spawnWorker:()=>child});queueMicrotask(()=>child.stdout.emit('data','{"type":"ready"}\n'));
 return {voice,commands};
}
test('abort after a settled ASR feed disposes its stream without pending jobs',async t=>{
 const {voice,commands}=fixture();t.after(()=>voice.close());const abort=new AbortController();
 const recognition=await voice.recognition(abort.signal,()=>{});recognition.feed(Buffer.alloc(640));await new Promise(r=>setImmediate(r));
 assert.equal(voice.pending.size,0);abort.abort();await new Promise(r=>setImmediate(r));
 const begin=commands.find(c=>c.type==='asr.begin'),dispose=commands.filter(c=>c.type==='asr.dispose');
 assert.equal(dispose.length,1);assert.equal(dispose[0].stream,begin.stream);assert.ok(begin.stream);
});
test('late old cancellation cannot dispose a new recognition; end cleans ownership once',async t=>{
 const {voice,commands}=fixture();t.after(()=>voice.close());const old=new AbortController(),next=new AbortController();
 await voice.recognition(old.signal,()=>{});const current=await voice.recognition(next.signal,()=>{});old.abort();
 await current.end(Buffer.alloc(0));next.abort();await new Promise(r=>setImmediate(r));
 const starts=commands.filter(c=>c.type==='asr.begin'),stops=commands.filter(c=>c.type==='asr.dispose');
 assert.notEqual(starts[0].stream,starts[1].stream);assert.equal(stops.filter(c=>c.stream===starts[0].stream).length,1);
 assert.equal(stops.filter(c=>c.stream===starts[1].stream).length,1);assert.equal(voice.pending.size,0);
});
