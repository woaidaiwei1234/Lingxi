'use strict';
const https=require('node:https');
// Fixed endpoint: phone data cannot select a URL or request a redirect.
async function generate({key,model,messages,signal,onDelta,maxChars=140,open=https.request}){
 const payload=JSON.stringify({model,messages,stream:true,thinking:{type:'disabled'},max_tokens:180});
 return new Promise((resolve,reject)=>{
  let finished=false,total='',buffer='',bytes=0,sawDone=false;
  const finish=(error)=>{if(finished)return;finished=true;clearTimeout(deadline);signal?.removeEventListener('abort',abort);error?reject(error):resolve(total);};
  const abort=()=>{request.destroy();finish(Error('cancelled'));};
  const deadline=setTimeout(()=>{request.destroy();finish(Error('deepseek_timeout'));},25000);
  const request=open('https://api.deepseek.com/chat/completions',{method:'POST',headers:{Authorization:'Bearer '+key,'Content-Type':'application/json','Content-Length':Buffer.byteLength(payload)}},response=>{
   if(response.statusCode!==200){response.resume();finish(Error(response.statusCode===401?'deepseek_auth':response.statusCode===429?'deepseek_rate':response.statusCode>=300&&response.statusCode<400?'deepseek_redirect':'deepseek_unavailable'));return;}
   response.setEncoding('utf8');response.on('data',part=>{
    if(finished)return;bytes+=Buffer.byteLength(part);buffer+=part;if(bytes>100000||buffer.length>16000){request.destroy();return finish(Error('deepseek_response_limit'));}
    try{for(let at;(at=buffer.indexOf('\n'))>=0;){const line=buffer.slice(0,at).trim();buffer=buffer.slice(at+1);if(!line.startsWith('data:'))continue;const body=line.slice(5).trim();if(body==='[DONE]'){sawDone=true;continue;}const event=JSON.parse(body);if(event.error)throw Error();const text=event.choices?.[0]?.delta?.content;if(typeof text==='string'&&text){const limited=text.slice(0,maxChars-total.length);if(limited){total+=limited;onDelta(limited);}}}}
    catch{request.destroy();finish(Error('deepseek_invalid_response'));}
   });
   response.on('end',()=>finish(!sawDone||!total.trim()?Error('deepseek_empty_response'):null));response.on('error',()=>finish(Error('deepseek_unavailable')));
  });
  request.on('error',()=>finish(Error(signal?.aborted?'cancelled':'deepseek_unavailable')));signal?.addEventListener('abort',abort,{once:true});
  if(signal?.aborted){abort();return;}request.end(payload);
 });
}
module.exports={generate};
