'use strict';
const http=require('node:http'),https=require('node:https'),fs=require('node:fs'),crypto=require('node:crypto'),path=require('node:path');
const {WebSocketServer}=require('./vendor/ws');
const {Auth}=require('./auth.cjs'),{Session}=require('./session.cjs');
const {Conversation}=require('./conversation.cjs');
const bearer=req=>/^Bearer ([A-Za-z0-9_-]+)$/.exec(req.headers.authorization||'')?.[1]||'';
const same=(a,b)=>typeof a==='string'&&typeof b==='string'&&a.length===b.length&&crypto.timingSafeEqual(Buffer.from(a),Buffer.from(b));
function privateIp(ip){return typeof ip==='string'&&/^(10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+)$/.test(ip)&&ip.split('.').every(x=>String(Number(x))===x&&Number(x)<=255);}
function sameSubnet(ip,address,bits){if(!privateIp(ip)||!privateIp(address)||!Number.isInteger(bits)||bits<8||bits>30)return false;const n=s=>s.split('.').reduce((a,b)=>(a*256+Number(b))>>>0,0),mask=(0xffffffff<<(32-bits))>>>0;return (n(ip)&mask)===(n(address)&mask);}
async function createService({port=18092,host='127.0.0.1',adminToken,auth,fixture,sessionOptions={},onShutdown,lan,voice,generate}={}){
 if(host!=='127.0.0.1')throw Error('stage_a_loopback_only');
 if(!adminToken||adminToken.length<32)throw Error('admin_capability_required');
 if(!Buffer.isBuffer(fixture)||!fixture.length||fixture.length%2||fixture.length>1000000)throw Error('invalid_fixed_fixture');
 auth=auth||new Auth();let active=null,lastMetrics=null,actualPort=0,lanServer=null,lanPort=0;const wss=new WebSocketServer({noServer:true,maxPayload:4096,perMessageDeflate:false});
 const realWss=new WebSocketServer({noServer:true,maxPayload:32768,perMessageDeflate:false});
 const lanInfo=()=>lanServer?{enabled:true,address:lan.address,port:lanPort,server_name:'lingxi-call.local',certificate:lan.certDer.toString('base64')}:{enabled:false};
 const origin=()=>`http://127.0.0.1:${actualPort}`;
 function valid(req){return ['127.0.0.1:'+actualPort,'localhost:'+actualPort].includes(req.headers.host)&&(!req.headers.origin||req.headers.origin===origin()||req.headers.origin===`http://localhost:${actualPort}`);}
 function json(res,status,data){res.writeHead(status,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});res.end(JSON.stringify(data));}
 async function body(req){let size=0,parts=[];for await(const p of req){if((size+=p.length)>1024)throw Error('body_limit');parts.push(p);}return JSON.parse(Buffer.concat(parts).toString('utf8'));}
 const server=http.createServer(async(req,res)=>{
  try{
   if(!valid(req))return json(res,403,{error:'origin_or_host'});
   const pathname=new URL(req.url,origin()).pathname;
   if(req.method==='GET'&&pathname==='/health')return json(res,200,{ok:true,service:'lingxi-call',protocol:voice?2:1,mode:voice?(voice.ready?'generative':'preparing'):'mock'});
   if(req.method==='GET'&&pathname==='/'){
    const html=fs.readFileSync(path.join(__dirname,'control.html'));
    res.writeHead(200,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'",'Referrer-Policy':'no-referrer'});return res.end(html);
   }
   if(req.method==='GET'&&['/control.js','/control.css'].includes(pathname)){res.writeHead(200,{'Content-Type':pathname.endsWith('.js')?'text/javascript; charset=utf-8':'text/css; charset=utf-8','Cache-Control':'no-store'});return res.end(fs.readFileSync(path.join(__dirname,pathname.slice(1))));}
   if(pathname.startsWith('/admin/')){
    if(!same(bearer(req),adminToken))return json(res,401,{error:'admin_required'});
    if(req.method==='GET'&&pathname==='/admin/status')return json(res,200,{mode:voice?(voice.ready?'generative':'preparing'):'mock',voice_ready:!!voice?.ready,paired:!!auth.device,device:auth.device?.name||'',active:!!active,call_state:active?.state||'IDLE',generation:active?.generation||0,received_frames:active?.totalFrames||0,input:active?{frames:active.inputFrames,voiced_frames:active.voiceFrames,max_frame_energy:Math.round(active.inputEnergyMax)}:null,last_call_metrics:lastMetrics,lan:lanServer?{enabled:true,address:lan.address,port:lanPort}:{enabled:false}});
    if(req.method==='POST'&&pathname==='/admin/pair-code')return json(res,200,auth.issueCode());
    if(req.method==='POST'&&pathname==='/admin/unpair'){auth.clear();active?.fail('pairing_revoked');return json(res,200,{ok:true});}
    if(req.method==='POST'&&pathname==='/admin/shutdown'&&onShutdown){json(res,200,{ok:true});setTimeout(onShutdown,50).unref();return;}
    return json(res,404,{error:'not_found'});
   }
   if(req.method==='POST'&&pathname==='/v1/pair'){
    const data=await body(req),result=auth.redeem(data.code,data.device_name);return json(res,result.status,result.status===200?{token:result.token,protocol:1}:{error:result.error});
   }
   if(req.method==='GET'&&pathname==='/v1/lan-info'){
    if(!auth.accepts(bearer(req)))return json(res,401,{error:'device_required'});
    return json(res,200,lanInfo());
   }
   json(res,404,{error:'not_found'});
  }catch(error){if(!res.headersSent)json(res,error.message==='body_limit'?413:400,{error:'invalid_request'});else res.destroy();}
 });
 server.headersTimeout=5000;server.requestTimeout=5000;server.keepAliveTimeout=3000;
 function upgrade(req,socket,head,allowed){
  function reject(status){socket.end(`HTTP/1.1 ${status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);}
  const real=req.url==='/v2/call';
  if(!allowed||!real&&req.url!=='/v1/call')return reject('403 Forbidden');
  if(!auth.accepts(bearer(req)))return reject('401 Unauthorized');
  if(req.headers['x-lingxi-call-version']!==(real?'2':'1'))return reject('426 Upgrade Required');
  if(real&&!voice?.ready)return reject('503 Service Unavailable');
  if(active)return reject('409 Conflict');
  // All checks and handleUpgrade occur synchronously; no await between ownership check and claim.
  (real?realWss:wss).handleUpgrade(req,socket,head,ws=>{const options={...sessionOptions,generate,onClose:s=>{if(active===s){lastMetrics={
    failure_code:s.failureCode||null,stage:s.stage||null,generation:s.generation,
    completed_turns:s.completedTurns||0,recoveries:s.recoveries||0,
    timings:s.timings||null,network_rtt_ms:s.rttMs??null,output_samples:(s.outputBytes||0)/2,underruns:s.window?.underruns??0,last_input:s.lastInput||null};active=null;}}};active=real?new Conversation(ws,voice,options):new Session(ws,fixture,options);});
 }
 server.on('upgrade',(req,socket,head)=>upgrade(req,socket,head,valid(req)));
 await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(port,host,resolve);});actualPort=server.address().port;
 try{if(lan){
  if(!privateIp(lan.address)||!sameSubnet(lan.address,lan.address,lan.prefixLength)||!Buffer.isBuffer(lan.certDer)||new crypto.X509Certificate(lan.certDer).checkHost('lingxi-call.local')!=='lingxi-call.local')throw Error('invalid_lan_identity');
  function validLan(req){return req.headers.host===`lingxi-call.local:${lanPort}`&&!req.headers.origin&&sameSubnet(req.socket.remoteAddress,lan.address,lan.prefixLength);}
  lanServer=https.createServer({pfx:lan.pfx,minVersion:'TLSv1.2',handshakeTimeout:5000},(req,res)=>{
   if(!validLan(req))return json(res,403,{error:'lan_boundary'});
   if(req.method==='GET'&&req.url==='/health')return json(res,200,{ok:true,service:'lingxi-call',protocol:voice?2:1,mode:voice?(voice.ready?'generative':'preparing'):'mock'});
   json(res,404,{error:'not_found'});
  });
  lanServer.headersTimeout=5000;lanServer.requestTimeout=5000;lanServer.keepAliveTimeout=3000;lanServer.maxConnections=32;
  lanServer.on('upgrade',(req,socket,head)=>upgrade(req,socket,head,validLan(req)));
  await new Promise((resolve,reject)=>{lanServer.once('error',reject);lanServer.listen(lan.port===undefined?18093:lan.port,lan.address,resolve);});lanPort=lanServer.address().port;
 }}catch(e){server.closeAllConnections();await new Promise(r=>server.close(r));lanServer?.close();wss.close();realWss.close();throw e;}
 return {server,auth,origin:origin(),lanInfo,get active(){return active},async close(){active?.fail('server_shutdown');for(const group of [wss,realWss])for(const ws of group.clients)ws.terminate();await Promise.all([server,lanServer].filter(Boolean).map(s=>{s.closeAllConnections();return new Promise(r=>s.close(r));}));wss.close();realWss.close();}};
}
module.exports={createService,privateIp,sameSubnet};
