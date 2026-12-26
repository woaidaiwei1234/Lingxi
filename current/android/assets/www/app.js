const $ = id => document.getElementById(id);
let connected = false, pending = false, history = [], toastTimer, /* LINGXI-VOICE-2026-11-03 */
 remote=false;
let activeCharacterId=window.lingxiCharacter?.id||'cyannyan',characterVersion=0,chatAbort=null,waitingBubble=null;
const conversations=new Map();
// Call integration uses this same character history and memory pipeline, without triggering chat TTS.
const callSeen=new Set();
const localPolicy=window.lingxiCompanion;
const CALL_STORE='lingxi-call-records-v1';
const CALL_OPT='lingxi-keep-calls-v1';
let keepCalls=load(CALL_OPT,false)===true;
function callRecords(){
  if(!keepCalls)return [];
  const rows=load(CALL_STORE,[]);
  return Array.isArray(rows)?rows.filter(x=>x&&typeof x.id==='string').slice(-80):[];
}
function callVisitor(){return (window.lingxiVisitor&&window.lingxiVisitor.name)||memory.name||'';}
function voiceHistoryReply(caption,modelReply){
  if(activeCharacterId!=='tororo')return caption;
  if(typeof modelReply==='string'&&modelReply.length<=2000){
    try{
      const parsed=JSON.parse(modelReply);
      if(parsed&&typeof parsed.meow==='string'&&/^喵{1,8}$/.test(parsed.meow)&&typeof parsed.translation==='string'&&
          parsed.translation.trim()&&parsed.translation.length<=600&&parsed.meow+'（'+parsed.translation+'）'===caption){
        const emotion=['happy','idle','sleepy','angry','caring','affectionate'].includes(parsed.emotion)?parsed.emotion:'idle';
        return JSON.stringify({meow:parsed.meow,translation:parsed.translation,emotion});
      }
    }catch(_){}
  }
  const match=/^(喵{1,8})（([^\r\n]{1,600})）$/.exec(caption);
  return match?JSON.stringify({meow:match[1],translation:match[2],emotion:'idle'}):'';
}
function addVoiceTurn(user,reply,modelReply){
  const content=voiceHistoryReply(reply,modelReply);
  if(!content)return;
  const input={role:'user',content:user};
  // Keep the live context, never feed voice turns through later text summaries.
  history=history.concat([input,{role:'assistant',content}]).slice(-18);
}
window.lingxiCallContext={
 defaultInclude:function(){
   return window.lingxiAiActive!=='local'&&window.lingxiAiProvider==='deepseek';
 },
 snapshot:function(choice){
   const include=typeof choice==='boolean'?choice:this.defaultInclude();
   return {character:activeCharacterId,include_context:include,memory:include?buildMemoryPayload():'',
     messages:include?history.slice(-6).map(x=>({role:x.role,content:String(x.content||'').slice(0,activeCharacterId==='tororo'?2000:800)})):[],
     voice:window.lingxiSpeech&&window.lingxiSpeech.configuration?window.lingxiSpeech.configuration():{}};
 },
 accept:function(turn){
   if(!turn||!turn.id||callSeen.has(turn.id)||!turn.user)return;
   callSeen.add(turn.id);
   if(callSeen.size>160)callSeen.delete(callSeen.values().next().value);
   const user=String(turn.user).slice(0,1000),reply=String(turn.reply||'（通话已中断，未完成回答）').slice(0,1200);
   const modelReply=activeCharacterId==='tororo'?voiceHistoryReply(reply,turn.model_reply):'';
   addVoiceTurn(user,reply,modelReply);
   bubble(user,'user');bubble(reply,'assistant',characterName()+' · 通话');
   window.dispatchEvent(new CustomEvent('lingxi-voice-mood',{detail:{text:user}}));
   if(!keepCalls)return;
   const records=callRecords();
   if(records.some(x=>x.id===turn.id))return;
   records.push({id:turn.id,character:activeCharacterId,visitor:callVisitor(),user,reply,modelReply,at:Date.now()});
   save(CALL_STORE,records.slice(-80));
   if(autoMemory){extractFactsFromTurn(user);rememberEpisode(user);}
 },
 restore:function(){
   if(!keepCalls||history.length)return;
   const records=callRecords().filter(x=>x.character===activeCharacterId&&x.visitor===callVisitor()).slice(-6);
   for(const x of records){
     callSeen.add(x.id);
     if(typeof x.reply==='string'&&!x.reply.endsWith('（未播完）')&&x.reply!=='（通话已中断，未完成回答）')addVoiceTurn(x.user,x.reply,x.modelReply);
     bubble(x.user,'user');bubble(x.reply,'assistant',characterName()+' · 通话');
   }
 }
};
window.addEventListener('lingxi-avatar-changed',()=>setTimeout(()=>window.lingxiCallContext.restore(),0));
window.addEventListener('lingxi-conversation-cleared',()=>{
  if(keepCalls)save(CALL_STORE,callRecords().filter(x=>x.character!==activeCharacterId||x.visitor!==callVisitor()));
  callSeen.clear();
});
let lastFailedRequest=null,pendingTurn=null,connectionPending=false;
window.lingxiChatPending=false;
function setChatVoiceBusy(on){window.lingxiChatPending=!!on;try{if(window.LingxiAndroid&&typeof LingxiAndroid.setVoiceThink==='function')LingxiAndroid.setVoiceThink(!!on);}catch(e){}try{window.lingxiMic&&window.lingxiMic.refresh&&window.lingxiMic.refresh();}catch(e){}}
// LINGXI-REVIEW-2026-11-03: abandon incomplete turns as drafts, never committed history.
function cancelPendingChat(restoreDraft=true){
  if(pending)window.lingxiSpeech?.stop();
  characterVersion++;lastFailedRequest=null;
  let hadPartialStream=false;
  if(typeof streamSessions!=='undefined'&&streamSessions.size){
    for(const [sid,s] of [...streamSessions.entries()]){
      if(s&&s.text)hadPartialStream=true;
      window.lingxiCancelStream?.(sid);
    }
  }
  chatAbort?.abort();chatAbort=null;
  waitingBubble?.remove();waitingBubble=null;
  if($('message'))$('message').disabled=false;
  if(pendingTurn){
    if(!hadPartialStream){
      pendingTurn.node.remove();
      if(restoreDraft){const draft=$('message').value;$('message').value=draft===pendingTurn.text?draft:pendingTurn.text+(draft?'\n'+draft:'');}
    }
  }
  pendingTurn=null;pending=false;setChatVoiceBusy(false);window.dispatchEvent(new Event('lingxi-thinking-end'));$('send').disabled=connectionPending;$('new-chat').disabled=false;
  $('mood').textContent=window.lingxiCharacter?.mood||'我在这里，慢慢说就好';
}
function load(key, fallback) { try { return JSON.parse(localStorage.getItem(key)) ?? fallback; } catch { return fallback; } }
function save(key,value) { try { localStorage.setItem(key,JSON.stringify(value)); return true; } catch { toast('浏览器无法保存数据，请检查存储权限。'); return false; } }
let memory = load('lingxi-memory-v1',{name:'',preferences:''});
if (!memory || typeof memory.name !== 'string' || typeof memory.preferences !== 'string') memory={name:'',preferences:''};
// LINGXI-MEMORY-2026-11-03: durable prefs + auto facts (localStorage + optional native mirror).
const MEMORY_BUDGET=1000,FACT_MAX=36,FACT_LEN=80;
let facts = normalizeFacts(load('lingxi-facts-v1',[]));
let autoMemory = load('lingxi-memory-auto-v1',false)===true;
// LINGXI-DIGEST-2026-11-03: rolling conversation digest (heuristic; no LLM on chat path).
let sessionDigest = load('lingxi-digest-v1','');
if (typeof sessionDigest !== 'string') sessionDigest='';
sessionDigest=sessionDigest.replace(/\s+/g,' ').trim().slice(0,160);

const DIGEST_MAX=160;
let reminders = load('lingxi-reminders-v1',[]);
if (!Array.isArray(reminders)) reminders=[];
reminders=reminders.filter(r=>r && typeof r.text==='string' && Number.isFinite(r.at) && typeof r.id==='string');
function normalizeFacts(list){
  if(!Array.isArray(list))return [];
  const out=[];const seen=new Set();
  for(const item of list){
    if(!item||typeof item!=='object')continue;
    let text=String(item.text||'').replace(/\s+/g,' ').trim();
    if(!text)continue;if(text.length>FACT_LEN)text=text.slice(0,FACT_LEN);
    const key=text.toLowerCase();if(seen.has(key))continue;seen.add(key);
    out.push({id:String(item.id||('f'+Math.random().toString(36).slice(2,10))),text,source:String(item.source||'auto'),at:Number(item.at)||Date.now()});
    if(out.length>=FACT_MAX)break;
  }
  return out;
}
function nativeMemoryAvailable(){try{return !!(window.LingxiAndroid&&typeof LingxiAndroid.loadMemory==='function'&&typeof LingxiAndroid.saveMemory==='function');}catch(e){return false;}}
function memoryBlob(){return {v:3,autoMemory:!!autoMemory,memory:{name:memory.name||'',preferences:memory.preferences||''},facts,digest:sessionDigest||''};}
function persistMemoryState(showToast){
  const ok1=save('lingxi-memory-v1',memory);
  const ok2=save('lingxi-facts-v1',facts);
  const ok3=save('lingxi-memory-auto-v1',!!autoMemory);
  const ok4=save('lingxi-digest-v1',sessionDigest||'');
  let nativeOk=true;
  if(nativeMemoryAvailable()){try{nativeOk=!!LingxiAndroid.saveMemory(JSON.stringify(memoryBlob()));}catch(e){nativeOk=false;}}
  if(showToast&&!(ok1&&ok2&&ok3&&ok4&&nativeOk))toast('记忆保存不完整，请检查存储权限。');
  return ok1&&ok2&&ok3&&ok4&&nativeOk;
}
function hydrateMemoryFromNative(){
  if(!nativeMemoryAvailable())return;
  try{
    const raw=LingxiAndroid.loadMemory();
    if(!raw)return;
    const blob=JSON.parse(raw);if(!blob||typeof blob!=='object')return;
    if(blob.memory&&typeof blob.memory==='object'){
      const name=typeof blob.memory.name==='string'?blob.memory.name:'';
      const preferences=typeof blob.memory.preferences==='string'?blob.memory.preferences:'';
      if((!memory.name&&name)||(!memory.preferences&&preferences)){memory={name:memory.name||name,preferences:memory.preferences||preferences};}
      if((!facts||!facts.length)&&Array.isArray(blob.facts))facts=normalizeFacts(blob.facts);
      else if(Array.isArray(blob.facts)&&blob.facts.length){
        const map=new Map(facts.map(f=>[f.text.toLowerCase(),f]));
        for(const f of normalizeFacts(blob.facts)){if(!map.has(f.text.toLowerCase()))map.set(f.text.toLowerCase(),f);}
        facts=normalizeFacts([...map.values()].sort((a,b)=>b.at-a.at));
      }
      if(typeof blob.autoMemory==='boolean')autoMemory=blob.autoMemory;
      if(typeof blob.digest==='string' && blob.digest.trim()){
        if(!sessionDigest)sessionDigest=blob.digest.replace(/\s+/g,' ').trim().slice(0,DIGEST_MAX);
        else {
          const map=new Map();
          for(const part of (sessionDigest+'；'+blob.digest).split(/[；;]+/)){
            const p=part.trim();if(!p)continue;map.set(p.toLowerCase(),p);
          }
          sessionDigest=[...map.values()].join('；').slice(0,DIGEST_MAX);
        }
      }
      save('lingxi-memory-v1',memory);save('lingxi-facts-v1',facts);save('lingxi-memory-auto-v1',!!autoMemory);save('lingxi-digest-v1',sessionDigest||'');
    }
  }catch(e){}
}
hydrateMemoryFromNative();
function buildMemoryPayload(query){
  const name=(window.lingxiVisitor&&window.lingxiVisitor.name)||memory.name||'';
  return localPolicy.payload(name,memory.preferences,sessionDigest,facts,query,MEMORY_BUDGET);
}
// Undo details are scoped to a visible note and never serialized to disk.
const factReplacements=new WeakMap();
function addFact(text,source,editingId){
  text=String(text||'').replace(/\s+/g,' ').trim();
  if(!text)return false;
  if(text.length>FACT_LEN)text=text.slice(0,FACT_LEN);
  const key=text.toLowerCase();
  const topic=localPolicy.preference(text);
  const other=facts.filter(f=>f.id!==editingId);
  const sameTopic=topic?other.filter(f=>localPolicy.preference(f.text)===topic):[];
  if(sameTopic.some(f=>f.source==='manual'))return false;
  if(other.some(f=>f.text.toLowerCase()===key)&&sameTopic.length<=1&&!editingId)return false;
  if(editingId&&(!facts.some(f=>f.id===editingId)||other.some(f=>f.text.toLowerCase()===key)))return false;
  const entry={id:'f'+Date.now().toString(36)+Math.random().toString(36).slice(2,6),text,source:source||'auto',at:Date.now()};
  const rest=other.filter(f=>!sameTopic.includes(f));
  const replaced=sameTopic.concat(rest.slice(FACT_MAX-1));
  if(replaced.length)factReplacements.set(entry,replaced);
  facts=[entry,...rest].slice(0,FACT_MAX);
  persistMemoryState(false);renderFacts();return entry;
}
function renderMemoryNote(entry){
  const list=$('messages');if(!list||!entry)return;
  const row=document.createElement('div');
  row.className='lx-inline-note';
  row.setAttribute('role','status');
  const txt=document.createElement('span');
  txt.textContent=(factReplacements.has(entry)?'小本已更新：':'已记入小本：')+entry.text;
  const undo=document.createElement('button');
  undo.type='button';
  undo.className='lx-inline-undo';
  undo.textContent='撤销';
  undo.onclick=()=>{
    if(!facts.includes(entry)){row.remove();return;}
    const prior=factReplacements.get(entry)||[];
    const remaining=facts.filter(x=>x.id!==entry.id);
    const restore=prior.filter(x=>!remaining.some(f=>f.text===x.text||
      (localPolicy.preference(f.text)&&localPolicy.preference(f.text)===localPolicy.preference(x.text))));
    facts=remaining.concat(restore).sort((a,b)=>b.at-a.at).slice(0,FACT_MAX);
    factReplacements.delete(entry);
    persistMemoryState(false);renderFacts();
    row.remove();
    toast('已撤销该条记忆');
  };
  row.append(txt,undo);
  list.append(row);
  list.scrollTop=list.scrollHeight;
}
function extractFactsFromTurn(userText,quiet){
  if(!autoMemory||!localPolicy.canLearn(userText))return 0;
  let added=0;
  for(const fact of localPolicy.learnedFacts(userText)){
    const saved=fact?addFact(fact,'auto'):false;
    if(saved){added++;if(!quiet)renderMemoryNote(saved);}
    if(added>=2)break;
  }
  if(added&&!quiet){const el=$('memory-result');if(el)el.textContent='已自动记下 '+added+' 条，可在记忆小本里编辑。';}
  return added;
}
function rememberEpisode(text){
  if(!autoMemory)return;
  const item=localPolicy.episode(text,new Date());
  if(!item)return;
  const merged=localPolicy.merge(sessionDigest,item,DIGEST_MAX);
  if(merged===sessionDigest)return;
  sessionDigest=merged;
  persistMemoryState(true);renderDigest();
}
function renderDigest(){
  const el=$('session-digest');
  if(el)el.textContent=sessionDigest?'近况：'+sessionDigest:'还没有近况。开启自动记忆后，会在本机提取近期进展。';
}
function renderFacts(){
  const list=$('facts-list');if(!list)return;
  list.replaceChildren();
  if(!facts.length){const empty=document.createElement('p');empty.className='footnote';empty.textContent='暂无自动/补充事实。可以说「记住：我喜欢喝茶」。';list.append(empty);return;}
  for(const f of [...facts].sort((a,b)=>b.at-a.at)){
    const row=document.createElement('article');row.className='fact-row';
    const text=document.createElement('div');text.textContent=f.text;
    const meta=document.createElement('small');meta.textContent=(f.source==='manual'?'手动':'自动')+' \u00b7 '+new Date(f.at).toLocaleString();
    text.append(meta);
    const del=document.createElement('button');del.type='button';del.className='text-button';del.textContent='删除';
    del.onclick=()=>{facts=facts.filter(x=>x.id!==f.id);persistMemoryState(false);renderFacts();const el=$('memory-result');if(el)el.textContent='已删除一条事实。';};
    const edit=document.createElement('button');edit.type='button';edit.className='text-button';edit.textContent='修改';
    edit.onclick=()=>{
      const input=document.createElement('input');input.type='text';input.value=f.text;input.maxLength=FACT_LEN;
      input.setAttribute('aria-label','修改记忆内容');input.style.minWidth='0';input.style.flex='1';
      const apply=document.createElement('button');apply.type='button';apply.className='text-button';apply.textContent='保存';
      const cancel=document.createElement('button');cancel.type='button';cancel.className='text-button';cancel.textContent='取消';
      cancel.onclick=renderFacts;
      apply.onclick=()=>{
        const status=$('memory-result');
        if(input.value.trim()===f.text){renderFacts();return;}
        if(addFact(input.value,'manual',f.id))status.textContent='已更新这条记忆。';
        else status.textContent='内容为空、重复或与手动记忆冲突，请检查后再保存。';
      };
      input.onkeydown=e=>{if(e.isComposing||e.keyCode===229)return;if(e.key==='Enter')apply.click();if(e.key==='Escape')cancel.click();};
      row.replaceChildren(input,apply,cancel);input.focus();input.select();
    };
    row.append(text,edit,del);list.append(row);
  }
}
$('keep-calls').checked=keepCalls;
$('keep-calls').onchange=function(){
  if(save(CALL_OPT,this.checked)){
    keepCalls=this.checked;
    const hint=document.querySelector('.lx-session-hint');
    if(hint)hint.textContent=hint.textContent.replace(' · 通话文字保存已开启','')+(keepCalls?' · 通话文字保存已开启':'');
    toast(keepCalls?'新通话文字将保存在本机':'不再保存新通话，旧记录保留');
  }else this.checked=keepCalls;
};
$('erase-calls').onclick=async()=>{
  if(!await confirmAction({title:'清除通话文字',message:'删除本机所有角色已存的通话文字？当前对话和已提取的小本记忆不受影响。',confirmText:'清除',danger:true},'清除已存通话文字？'))return;
  try{localStorage.removeItem(CALL_STORE);toast('已清除已存通话文字');}catch(e){toast('清除失败，请检查存储权限');}
};
$('erase-digest').onclick=async()=>{
  if(!await confirmAction({title:'清除近况',message:'清除本机的近况摘要？已保存的事实会保留。',confirmText:'清除',danger:true},'清除近况？'))return;
  sessionDigest='';renderDigest();if(persistMemoryState(true))toast('已清除近况');
};
$('nickname').value=memory.name; $('preferences').value=memory.preferences;
if($('auto-memory')){$('auto-memory').checked=!!autoMemory;$('auto-memory').onchange=()=>{autoMemory=!!$('auto-memory').checked;persistMemoryState(false);const el=$('memory-result');if(el)el.textContent=autoMemory?'已开启自动记忆。':'已关闭自动记忆，仍保留已有事实。';};}
renderFacts();renderDigest();
let toastHideTimer;
function toast(text) {
  const el=$('toast');if(!el)return;
  clearTimeout(toastTimer);clearTimeout(toastHideTimer);
  el.textContent=text;el.hidden=false;
  el.classList.remove('is-visible','is-leaving');void el.offsetWidth;el.classList.add('is-visible');
  toastTimer=setTimeout(()=>{
    el.classList.add('is-leaving');
    toastHideTimer=setTimeout(()=>{el.classList.remove('is-visible','is-leaving');el.hidden=true;},190);
  },3200);
}
function autoSizeMessage(){
  const field=$('message');if(!field)return;
  field.style.height='auto';
  field.style.height=Math.min(76,Math.max(28,field.scrollHeight))+'px';
}
function createThinkingBubble(initialText){
  const el=document.createElement('div');
  el.className='bubble assistant lx-thinking-bubble';
  const dots=document.createElement('span');
  dots.className='lx-typing-dots';
  dots.setAttribute('aria-hidden','true');
  dots.innerHTML='<i></i><i></i><i></i>';
  const label=document.createElement('span');
  label.className='lx-thinking-text';
  label.textContent=initialText||'正在思考…';
  const cancelBtn=document.createElement('button');
  cancelBtn.type='button';
  cancelBtn.className='lx-cancel-pending';
  cancelBtn.setAttribute('aria-label','取消本次回复');
  cancelBtn.textContent='取消';
  cancelBtn.onclick=()=>{cancelPendingChat(true);autoSizeMessage();toast('已取消本次回复');};
  el.append(dots,label,cancelBtn);
  $('messages').append(el);
  $('messages').scrollTop=$('messages').scrollHeight;
  return el;
}
function setWaitText(el,text){
  if(!el)return;
  const label=el.querySelector('.lx-thinking-text');
  if(label)label.textContent=text;
  else el.textContent=text;
}
async function confirmAction(opts,fallbackText){
  if(window.lingxiDialog&&typeof window.lingxiDialog.confirm==='function'){
    return await window.lingxiDialog.confirm(opts);
  }
  console.warn('[lingxi] lingxiDialog unavailable; falling back to native confirm');
  return confirm(fallbackText||opts.message||'确认执行此操作？');
}
async function readJson(response){
  let data;const type=response.headers.get('content-type')||'';
  try{if(!type.toLowerCase().includes('application/json'))throw Error('not-json');data=JSON.parse(await response.text());if(!data||typeof data!=='object'||Array.isArray(data))throw Error('invalid-json');}
  catch{const error=Error(response.status===401?'访问登录已过期，请刷新页面重新登录。':remote?'远程连接暂时不稳定，暂未收到有效回复。请稍后重试。':'服务暂时返回异常内容，请稍后重试。');error.retryable=[200,502,503,504,520,521,522,523,524,525,526].includes(response.status);throw error;}
  if(!response.ok){
    const error=Error(response.status===401?'访问登录已过期，请刷新页面重新登录。':typeof data.error==='string'?data.error:'操作失败，请稍后重试。');
    error.retryable=data.retryable===true||(data.retryable!==false&&[429,502,503,504,520,521,522,523,524].includes(response.status));
    if(response.status===499){error.name='AbortError';error.retryable=false;}
    throw error;
  }
  return data;
}
function pauseRetry(delay,signal){return new Promise((resolve,reject)=>{const aborted=()=>{clearTimeout(timer);reject(new DOMException('cancelled','AbortError'));};const timer=setTimeout(()=>{signal?.removeEventListener('abort',aborted);resolve();},delay);if(signal?.aborted)return aborted();signal?.addEventListener('abort',aborted,{once:true});});}
async function api(route, body, signal,onRetry) {
  const canRetry=route==='chat'&&window.lingxiSupportsChatRetry===true;
  const payload=canRetry?{...body,requestId:body.requestId||crypto.randomUUID()}:body;
  for(let attempt=0;;attempt++){
    try{const response=await fetch('/api/'+route,{method:'POST',headers:{'Content-Type':'application/json','X-Lingxi-Client':'1'},body:JSON.stringify(payload),signal});return await readJson(response);}
    catch(error){if(signal?.aborted||error.name==='AbortError')throw error;const retryable=error.retryable||error instanceof TypeError;if(!canRetry||!retryable||attempt>=2){if(error instanceof TypeError)throw Error('网络连接中断，请检查网络后重试。');throw error;}onRetry?.(attempt+1);await pauseRetry(attempt?1500:700,signal);}
  }
}
window.lingxiNetwork={readJson};
function updateStatus() { setTimeout(()=>window.LingxiAndroid?.refreshTopBar(),80);
  $('status').textContent=!connected?'演示模式':window.lingxiAiProvider==='auto'?'自动模式已连接':window.lingxiAiActive==='local'?'本地模型已连接':'DeepSeek 已连接'; $('status').classList.toggle('connected',connected);
  $('settings').textContent=connected?'连接设置':'连接 DeepSeek';
  $('settings').hidden=remote;
  if(remote){$('status').textContent=connected?'远程试用 · 已连接':'等待主机连接';$('chat-note').textContent='远程试用：对话和已保存偏好经 Cloudflare 中转并发送至 DeepSeek。请勿输入敏感信息；本次入口有使用次数和时间限制。';}
  else
  $('chat-note').textContent=!connected?'演示模式仅展示交互。连接后可选择 DeepSeek 或本地模型。'
    :window.lingxiAiProvider==='auto'?'自动模式优先使用本地模型。本地不可用时，会尝试把当前对话和相关记忆发给 DeepSeek。'
    :window.lingxiAiActive==='local'||window.lingxiAiProvider==='local'?'文字聊天由本地模型处理，通话使用 DeepSeek。记忆和通话保存选项见小本。'
    :'当前对话和相关记忆会发送至 DeepSeek。记忆和通话保存选项见小本。';
}
function reportNativeError(mod,msg,detail){
  if(window.lingxiLogError){window.lingxiLogError(mod||'app',msg||'chat error',detail||'');return;}
  if(window.LingxiAndroid&&typeof LingxiAndroid.logError==='function'){
    try{LingxiAndroid.logError(String(mod||'app'),String(msg||'error'),String(detail||''));}
    catch(arityErr){try{LingxiAndroid.logError();}catch(e){console.warn('[lingxi] logError failed',e);}}
  }
}
function copyTextValue(text){
  if(!text)return;
  if(navigator.clipboard&&typeof navigator.clipboard.writeText==='function'){
    navigator.clipboard.writeText(text).then(()=>toast('已复制到剪贴板')).catch(()=>fallbackCopy(text));
  }else{fallbackCopy(text);}
}
function fallbackCopy(text){
  try{
    const ta=document.createElement('textarea');ta.value=text;ta.style.position='fixed';ta.style.opacity='0';
    document.body.appendChild(ta);ta.select();document.execCommand('copy');ta.remove();toast('已复制到剪贴板');
  }catch(e){reportNativeError('clipboard','copy failed',e&&e.message||String(e));toast('当前环境暂不支持复制');}
}
// A4: Zero-noise floating bubble action menu (400ms long-press or contextmenu; single active menu; WV83 safe)
let activeBubbleMenu=null;
function closeBubbleMenu(){
  if(activeBubbleMenu){activeBubbleMenu.remove();activeBubbleMenu=null;}
}
document.addEventListener('pointerdown',e=>{if(activeBubbleMenu&&!activeBubbleMenu.contains(e.target))closeBubbleMenu();},true);
document.addEventListener('keydown',e=>{if(e.key==='Escape')closeBubbleMenu();});
window.addEventListener('lingxi-ui-page',closeBubbleMenu);
$('messages')?.addEventListener('scroll',closeBubbleMenu,{passive:true});

function openBubbleMenu(bubbleEl,text,userPrompt,clientX,clientY){
  closeBubbleMenu();
  const menu=document.createElement('div');
  menu.className='lx-bubble-menu';
  menu.setAttribute('role','menu');
  const addItem=(label,fn)=>{
    const b=document.createElement('button');
    b.type='button';b.setAttribute('role','menuitem');b.textContent=label;
    b.onclick=()=>{closeBubbleMenu();fn();};
    menu.append(b);
  };
  addItem('朗读',()=>{if(window.lingxiSpeech)window.lingxiSpeech.speak(text,true,'reply');else speak(text,'reply');});
  addItem('复制',()=>copyTextValue(text));
  addItem('记入小本',()=>{
    const added=addFact(text.slice(0,FACT_LEN),'manual');
    if(added){renderMemoryNote(added);toast('已记入记忆小本');}
    else{toast('小本里已有这条记忆');}
  });
  if(userPrompt){
    addItem('重新回答',()=>{
      if(pending||connectionPending)return;
      if(history.length>=2&&history[history.length-1].role==='assistant'&&history[history.length-2].content===userPrompt){
        history=history.slice(0,-2);
      }
      bubbleEl.remove();
      const cur=$('message').value;
      const keptDraft=(cur.trim()&&cur.trim()!==userPrompt)?cur:'';
      $('message').value=userPrompt;autoSizeMessage();
      $('chat-form').requestSubmit();
      if(keptDraft){$('message').value=keptDraft;autoSizeMessage();}
    });
  }
  document.body.append(menu);
  activeBubbleMenu=menu;
  const mr=menu.getBoundingClientRect();
  const br=bubbleEl.getBoundingClientRect();
  const ax=Number.isFinite(clientX)?clientX:(br.left+br.width/2);
  const left=Math.max(8,Math.min(window.innerWidth-mr.width-8,ax-mr.width/2));
  const top=(br.top-mr.height-6>=8)?(br.top-mr.height-6):Math.min(window.innerHeight-mr.height-8,br.bottom+6);
  menu.style.left=Math.round(left)+'px';
  menu.style.top=Math.round(top)+'px';
}
function attachBubbleActions(el,text,userPrompt){
  if(!el||!text)return;
  el.dataset.lxReply='1';
  let holdTimer=0,sx=0,sy=0,moved=false;
  el.addEventListener('pointerdown',e=>{
    if(e.button&&e.button!==0)return;
    if(e.target&&e.target.closest&&e.target.closest('button,summary,a'))return;
    sx=e.clientX;sy=e.clientY;moved=false;
    clearTimeout(holdTimer);
    holdTimer=setTimeout(()=>{if(!moved)openBubbleMenu(el,text,userPrompt,sx,sy);},400);
  },{passive:true});
  el.addEventListener('pointermove',e=>{
    if(holdTimer&&Math.hypot(e.clientX-sx,e.clientY-sy)>10){moved=true;clearTimeout(holdTimer);holdTimer=0;}
  },{passive:true});
  const endHold=()=>{clearTimeout(holdTimer);holdTimer=0;};
  el.addEventListener('pointerup',endHold,{passive:true});
  el.addEventListener('pointercancel',endHold,{passive:true});
  el.addEventListener('contextmenu',e=>{e.preventDefault();endHold();openBubbleMenu(el,text,userPrompt,e.clientX,e.clientY);});
}
let consecutiveChatErrors=0;
function errorBubble(msg,retryText){
  const el=document.createElement('div');
  el.className='bubble error lx-error-bubble';
  const span=document.createElement('span');
  span.textContent=msg||'发送失败，请重试。';
  el.append(span);
  if(retryText){
    const btn=document.createElement('button');
    btn.type='button';btn.className='lx-retry-btn';btn.textContent='↻ 重试';
    btn.onclick=()=>{
      if(pending||connectionPending)return;
      btn.disabled=true;btn.textContent='重试中…';
      el.remove();
      const cur=$('message').value;
      const keptDraft=(cur.trim()&&cur.trim()!==retryText)?cur:'';
      $('message').value=retryText;autoSizeMessage();
      $('chat-form').requestSubmit();
      if(keptDraft){$('message').value=keptDraft;autoSizeMessage();toast('已保留你正在输入的内容');}
    };
    el.append(btn);
  }
  if(consecutiveChatErrors>=2){
    const hint=document.createElement('button');
    hint.type='button';hint.className='lx-retry-btn lx-retry-settings';hint.textContent='检查手机网络和 AI 连接';
    hint.onclick=()=>{if($('settings'))$('settings').click();};
    el.append(hint);
  }
  $('messages').append(el);
  $('messages').scrollTop=$('messages').scrollHeight;
  return el;
}
// B1: Forward-compatible streaming consumer contract: CustomEvent('lingxi-stream',{detail:{id,delta,done,error,userPrompt}})
function formatStreamPreview(raw){
  return String(raw||'')
    .replace(/\[(?:mood|expr|act)\s*[:：]\s*[A-Za-z0-9_-]{0,24}\]?/gi,'')
    .replace(/\s*\|\|\|\s*/g,' ')
    .replace(/\|{1,2}$/,'')
    .replace(/\[(?:mood|expr|act)[^\]]*$/i,'')
    .trimStart();
}
const streamSessions=new Map();
const settledStreams=new Map();
let activeStreamErrorId='';
const cancelledStreamIds=new Set();
const MAX_CANCELLED_STREAMS=64;
function markStreamCancelled(id){
  if(!id)return;
  if(cancelledStreamIds.size>=MAX_CANCELLED_STREAMS){
    const oldest=cancelledStreamIds.values().next().value;
    if(oldest!==undefined)cancelledStreamIds.delete(oldest);
  }
  cancelledStreamIds.add(id);
}
window.addEventListener('lingxi-stream',e=>{
  const d=e.detail||{};
  const id=d.id;if(!id)return;
  if(cancelledStreamIds.has(id)){if(d.done||d.error)cancelledStreamIds.delete(id);return;}
  let s=streamSessions.get(id);
  if(!s){
    if(d.done&&!d.delta&&!d.error)return;
    waitingBubble?.remove();waitingBubble=null;
    const node=bubble('','assistant','');
    node.classList.add('lx-streaming-bubble');
    const textSpan=document.createElement('span');
    const stopBtn=document.createElement('button');
    stopBtn.type='button';
    stopBtn.className='lx-cancel-pending lx-stream-stop';
    stopBtn.setAttribute('aria-label','停止生成');
    stopBtn.textContent='停止';
    let stopTriggered=false;
    const triggerStop=()=>{
      if(stopTriggered)return;
      stopTriggered=true;
      markStreamCancelled(id);
      if(pending)cancelPendingChat(true);
      else window.lingxiCancelStream(id);
      autoSizeMessage();
      toast('已停止生成');
    };
    stopBtn.addEventListener('pointerdown',ev=>{ev.preventDefault();triggerStop();});
    stopBtn.onclick=triggerStop;
    node.append(textSpan,stopBtn);
    const lastUser=[...history].reverse().find(m=>m&&m.role==='user')?.content||'';
    const prompt=(typeof d.userPrompt==='string'&&d.userPrompt.trim())?d.userPrompt.trim():(pendingTurn?.text||lastUser);
    s={id,node,textSpan,stopBtn,text:'',userPrompt:prompt,cancelled:false};
    streamSessions.set(id,s);
  }
  if(s.cancelled||cancelledStreamIds.has(id))return;
  if(typeof d.delta==='string'&&d.delta){
    s.text+=d.delta;
    if(s.cancelled||cancelledStreamIds.has(id))return;
    s.textSpan.textContent=formatStreamPreview(s.text);
    if(pending&&!d.error)window.lingxiSpeech?.offer?.(s.text);
    $('messages').scrollTop=$('messages').scrollHeight;
  }
  if(d.error){
    s.stopBtn?.remove();
    s.node.classList.remove('lx-streaming-bubble');
    const preview=formatStreamPreview(s.text).trim();
    if(preview){s.textSpan.textContent=preview+'（已中断）';}
    else{s.node.remove();}
    window.lingxiSpeech?.stop();
    activeStreamErrorId=id;
    reportNativeError('stream',String(d.error),id);
    errorBubble(String(d.error),s.userPrompt||'');
    streamSessions.delete(id);
    return;
  }
  if(d.done){
    s.stopBtn?.remove();
    s.node.classList.remove('lx-streaming-bubble');
    const finalText=formatStreamPreview(s.text).trim();
    if(finalText){
      s.textSpan.textContent=finalText;
      if(settledStreams.size>=16){
        const oldest=settledStreams.keys().next().value;
        if(oldest!==undefined)settledStreams.delete(oldest);
      }
      settledStreams.set(id,{node:s.node,textSpan:s.textSpan,text:finalText});
      attachBubbleActions(s.node,finalText,s.userPrompt||'');
      if(!pending)history=[...history,{role:'assistant',content:finalText}].slice(-18);
    }else{
      s.node.remove();
    }
    streamSessions.delete(id);
  }
});
window.lingxiCancelStream=function(id){
  if(!id)return;
  markStreamCancelled(id);
  const s=streamSessions.get(id);
  if(s){
    s.cancelled=true;
    s.stopBtn?.remove();
    s.node.classList.remove('lx-streaming-bubble');
    const preview=formatStreamPreview(s.text).trim();
    if(preview)s.textSpan.textContent=preview+'（已中断）';
    else s.node.remove();
    streamSessions.delete(id);
  }
};
function removeEmptyStarters(){
  const existing=$('messages')?.querySelector('.lx-empty-starters');
  if(existing)existing.remove();
  const hint=$('messages')?.querySelector('.lx-session-hint');
  if(hint)hint.remove();
}
function renderEmptyStarters(){
  removeEmptyStarters();
  if(history.length||pending)return;
  const hasSavedMemory=facts.length>0||Boolean(sessionDigest)||Boolean(memory.name)||Boolean(memory.preferences);
  const hint=document.createElement('p');
  hint.className='lx-session-hint';
  hint.textContent=hasSavedMemory
    ?(facts.length>0?'已载入小本里的 '+facts.length+' 条记忆 · 本次为新对话':'已记住你的偏好设置 · 本次为新对话')
    :'文字会话临时保留 · 记忆和通话保存选项见小本';
  if(keepCalls)hint.textContent+=' · 通话文字保存已开启';
  $('messages')?.append(hint);
  const list=window.lingxiCharacter?.suggestions;
  if(!Array.isArray(list)||!list.length)return;
  const wrap=document.createElement('div');
  wrap.className='lx-empty-starters';
  wrap.setAttribute('role','group');
  wrap.setAttribute('aria-label','快捷开场');
  for(const item of list.slice(0,3)){
    if(!item||!item.label||!item.prompt)continue;
    const btn=document.createElement('button');
    btn.type='button';
    btn.className='lx-starter-chip';
    btn.textContent=item.label;
    btn.onclick=()=>{
      if(pending||connectionPending)return;
      removeEmptyStarters();
      $('message').value=item.prompt;autoSizeMessage();
      $('chat-form').requestSubmit();
    };
    wrap.append(btn);
  }
  if(wrap.childNodes.length){$('messages').append(wrap);$('messages').scrollTop=$('messages').scrollHeight;}
}
function bubble(text,role='assistant',label='') { const el=document.createElement('div'); el.className='bubble '+role; if(label){const small=document.createElement('small');small.textContent=label;el.append(small);} el.append(document.createTextNode(text));$('messages').append(el);$('messages').scrollTop=$('messages').scrollHeight;return el; }
function characterName(){return window.lingxiCharacter?.name||'灵犀';}
function addTranslation(el,text){if(!text)return;const details=document.createElement('details');details.className='meow-translation';const summary=document.createElement('summary');summary.textContent='翻译喵语';const translation=document.createElement('p');translation.textContent=text;const note=document.createElement('small');note.textContent='AI 角色释义，非真实动物语言翻译';details.append(summary,translation,note);el.append(details);}
function greeting() { const profile=window.lingxiCharacter,name=profile?.responseMode==='meow'?'':window.lingxiVisitor?.name||memory.name;const el=bubble((name?name+'，':'')+(profile?.greeting||'你好，我是灵犀，一个 AI 陪伴原型。你可以先试试界面，也可以连接 DeepSeek 开始真实对话。'),'assistant','');addTranslation(el,profile?.greetingTranslation);renderEmptyStarters(); }
function resetVisitorConversation(){cancelPendingChat(false);history=[];conversations.clear();pending=false;$('send').disabled=false;$('new-chat').disabled=false;$('message').disabled=false;$('message').value='';autoSizeMessage();$('messages').replaceChildren();window.lingxiSpeech?.stop();window.speechSynthesis?.cancel();$('character').classList.remove('speaking');}
window.addEventListener('lingxi-visitor-leaving',resetVisitorConversation);
window.addEventListener('lingxi-visitor-entered',()=>{resetVisitorConversation();renderCharacter();greeting();});
function renderCharacter(){
  const profile=window.lingxiCharacter;if(!profile)return;
  const heading=$('character-heading');if(heading&&profile.headline){heading.replaceChildren();profile.headline.forEach((line,index)=>{if(index)heading.append(document.createElement('br'));heading.append(document.createTextNode(line));});}
  for(const[id,value]of [['character-intro',profile.intro],['persona-name',profile.name],['persona-title',profile.title+' · '+profile.tagline],['persona-traits','性格：'+profile.traits],['persona-relationship','相处方式：'+profile.relationship],['persona-interests','喜好：'+profile.interests],['persona-style','说话方式：'+profile.speechStyle],['chat-heading-text',profile.chatHeading]])if($(id)&&value)$(id).textContent=value;
  if(profile.placeholder)$('message').placeholder=profile.placeholder;
  if(profile.mood)$('mood').textContent=profile.mood;
  if(profile.suggestions)document.querySelectorAll('[data-prompt]').forEach((button,index)=>{const item=profile.suggestions[index];if(item){button.textContent=item.label;button.dataset.prompt=item.prompt;}});
  if($('tease-cat'))$('tease-cat').textContent=profile.responseMode==='meow'?'摸摸猫猫':profile.id==='cyannyan'?'逗逗她':'互动一下';
}
renderCharacter();
greeting();
window.addEventListener('lingxi-avatar-changed',event=>{
  const next=event.detail?.characterId||event.detail?.id;if(!next)return;
  if(next!==activeCharacterId){
    cancelPendingChat();
    conversations.set(activeCharacterId,{history:[...history],nodes:Array.from($('messages').childNodes),draft:$('message').value});
    activeCharacterId=next;const saved=conversations.get(next);history=saved?.history||[];$('message').value=saved?.draft||'';autoSizeMessage();
    $('messages').replaceChildren(...(saved?.nodes||[]));pending=false;$('send').disabled=false;$('new-chat').disabled=false;$('message').disabled=false;
    window.lingxiSpeech?.stop();window.speechSynthesis?.cancel();$('character').classList.remove('speaking');
    if(!saved?.nodes.length)greeting();$('messages').scrollTop=$('messages').scrollHeight;
  }
  renderCharacter();
});
for(const name of ['chat','memory','reminder']) $(''+name+'-tab').onclick=()=> { for(const n of ['chat','memory','reminder']) { $(n+'-panel').hidden=n!==name;$(n+'-tab').setAttribute('aria-selected',String(n===name)); } };
$('settings').onclick=()=> { $('connection-result').textContent='';const dlg=$('connection-dialog');if(window.lingxiDialog&&typeof window.lingxiDialog.open==='function')window.lingxiDialog.open(dlg);else if(dlg&&!dlg.open)dlg.showModal(); };
$('connection-dialog').addEventListener('click',e=>{if(e.target===$('connection-dialog'))$('connection-dialog').close();});
if($('voice-dialog'))$('voice-dialog').addEventListener('click',e=>{if(e.target===$('voice-dialog'))$('voice-dialog').close();});
$('close-dialog').onclick=()=>{$('api-key').value='';$('connection-dialog').close();};
function restoreConnectionForm(){
  $('api-key').value='';
  if(window.lingxiSetAiProvider)window.lingxiSetAiProvider(window.lingxiAiProvider||'deepseek');
  if(window.lingxiCloudModel)$('model').value=window.lingxiCloudModel;
}
$('connection-dialog').addEventListener('close',restoreConnectionForm);
$('connection-form').onsubmit=async e=>{
  e.preventDefault();
  if(connectionPending)return;
  const provider=$('provider-toggle')?.dataset.selection||window.lingxiAiProvider||'deepseek';
  const key=provider==='local'?'':$('api-key').value.trim();
  const model=$('model').value;
  const testCloud=provider==='auto'&&!!window.lingxiCloudModel&&model!==window.lingxiCloudModel;
  if((provider==='deepseek'||testCloud)&&!key&&!window.lingxiAiRemembered&&!window.lingxiCloudReady){
    $('connection-result').textContent='请先输入 DeepSeek API 密钥。';return;
  }
  connectionPending=true;cancelPendingChat();
  $('connect').disabled=true;$('disconnect').disabled=true;
  $('connection-result').textContent='正在测试连接…';
  try{
    const body={provider,model,remember:$('remember-api-key').checked};
    if(key)body.key=key;
    if(testCloud)body.test_cloud=true;
    const connection=await api('connect',body);
    connected=true;
    window.lingxiAiProvider=connection.provider||provider;
    window.lingxiAiActive=connection.active||(window.lingxiAiProvider==='local'?'local':'deepseek');
    window.lingxiAiRemembered=!!connection.remembered;
    window.lingxiCloudReady=!!(connection.cloudReady||connection.remembered||key||window.lingxiAiActive==='deepseek');
    window.lingxiCloudModel=connection.cloudModel||(connection.model!=='lingxi-local'&&connection.model)||window.lingxiCloudModel;
    restoreConnectionForm();
    if(window.lingxiUpdateKeyHint)window.lingxiUpdateKeyHint();
    updateStatus();
    $('connection-result').textContent=connection.warning||(window.lingxiAiRemembered?'连接成功。已保存密钥，切换回来无需重填。':'连接成功，可以关闭此窗口开始聊天。');
    toast(window.lingxiAiActive==='local'?'本地模型已连接':'DeepSeek 已连接');
  }catch(error){
    $('connection-result').textContent=error.message;
  }finally{
    connectionPending=false;$('send').disabled=pending;$('connect').disabled=false;$('disconnect').disabled=false;
  }
};
$('disconnect').onclick=async()=>{
  if(connectionPending)return;connectionPending=true;cancelPendingChat();window.lingxiSpeech?.stop();
  $('connect').disabled=true;$('disconnect').disabled=true;
  try{await api('disconnect',{});connected=false;
    window.lingxiAiRemembered=false;window.lingxiCloudReady=false;window.lingxiAiActive='';
    if(window.lingxiUpdateKeyHint)window.lingxiUpdateKeyHint();
    updateStatus();$('api-key').value='';$('connection-result').textContent='已清除当前会话密钥，并删除本机加密保存的 DeepSeek 密钥。';}
  catch(e){$('connection-result').textContent=e.message;}
  finally{connectionPending=false;$('send').disabled=pending;$('connect').disabled=false;$('disconnect').disabled=false;}
};
function speak(text,source='reply') { if(window.lingxiSpeech){window.lingxiSpeech.speak(text,false,source);return;} if(!$('voice').checked)return; if(!('speechSynthesis' in window))return; speechSynthesis.cancel(); const speech=new SpeechSynthesisUtterance(text);speech.lang='zh-CN';const voices=speechSynthesis.getVoices();speech.voice=voices.find(v=>v.lang.toLowerCase().startsWith('zh'))||null;speech.rate=.98; speech.onstart=()=>$('character').classList.add('speaking');speech.onend=speech.onerror=()=>$('character').classList.remove('speaking');speechSynthesis.speak(speech); }
$('voice').onchange=()=>{if(!$('voice').checked){window.lingxiSpeech?.stop();window.speechSynthesis?.cancel();$('character').classList.remove('speaking');}};
function demo(text) { if(/你好|认识/.test(text))return '你好！这是固定示例回复。连接 DeepSeek 后，我才能根据你说的内容真正回应。';if(/累|难过/.test(text))return '先歇一会儿吧。这是一条演示回复；如果愿意，可以连接 DeepSeek 再聊聊今天发生的事。';return '这条消息已经收到。当前是演示模式，不会调用 AI。点击右上角“连接 DeepSeek”，就能开始真实对话。'; }
$('chat-form').onsubmit=async e=>{
  e.preventDefault();const text=$('message').value.trim();if(!text||pending||connectionPending)return;
  removeEmptyStarters();
  if(window.lingxiAvatar&&typeof window.lingxiAvatar.clearGazeHint==='function')window.lingxiAvatar.clearGazeHint();
  const version=characterVersion,character=activeCharacterId,abort=new AbortController();chatAbort=abort;
  pending=true;$('send').disabled=true;$('new-chat').disabled=true;$('message').disabled=true;$('message').value='';autoSizeMessage();/* LINGXI-UI-2026-11-02: close the Android IME when a message is sent. */if(window.lingxiAndroid)$('message').blur();pendingTurn={text,node:bubble(text,'user')};
  $('mood').textContent=window.lingxiCharacter?.waiting||'正在想怎么回应你…';
  try{window.lingxiMic&&window.lingxiMic.cancel();}catch(e){}setChatVoiceBusy(true);window.dispatchEvent(new CustomEvent('lingxi-thinking',{detail:{text}}));
  const wait=createThinkingBubble(window.lingxiCharacter?.waiting||'正在思考…');waitingBubble=wait;let sentBody,fingerprint;
  try{
    let reply,translation='',emotion,mood='',segments=[],settledStream=null;
    activeStreamErrorId='';
    if(connected){
      let visionContext='';
      if(window.lingxiInteraction&&typeof window.lingxiInteraction.prepareVisionForChat==='function'){
        try{visionContext=await window.lingxiInteraction.prepareVisionForChat(text,msg=>{if(version===characterVersion&&wait)setWaitText(wait,msg);},abort.signal)||'';}catch(ignored){}
        if(version!==characterVersion||abort.signal.aborted)return;
      }
      const next=[...history,{role:'user',content:text}].slice(-19);sentBody={messages:next,memory:buildMemoryPayload(text),character};if(visionContext)sentBody.visionContext=visionContext;fingerprint=JSON.stringify(sentBody);if(window.lingxiSupportsChatRetry)sentBody.requestId=lastFailedRequest?.version===version&&lastFailedRequest.fingerprint===fingerprint?lastFailedRequest.requestId:crypto.randomUUID();if(window.lingxiAndroid)sentBody.stream=true;const data=await api('chat',sentBody,abort.signal,attempt=>{if(version===characterVersion)setWaitText(wait,'连接短暂中断，正在重试（'+attempt+'/2）…');});if(version!==characterVersion)return;lastFailedRequest=null;reply=data.reply;translation=data.translation||'';emotion=data.emotion;mood=data.mood||'';segments=Array.isArray(data.segments)?data.segments.filter(s=>typeof s==='string'&&s.trim()):[];if(data.streamed&&data.streamId&&settledStreams.has(data.streamId)){settledStream=settledStreams.get(data.streamId);settledStreams.delete(data.streamId);}history=[...next,{role:'assistant',content:translation?JSON.stringify({meow:reply,translation,emotion}):reply}].slice(-18);extractFactsFromTurn(text);rememberEpisode(text);
    }
    else if(window.lingxiCharacter?.responseMode==='meow'){reply='喵喵';translation='这是固定示例。连接 DeepSeek 后，猫猫会根据你说的话生成回应和释义。';}
    else reply=demo(text);
    if(version!==characterVersion)return;
    pendingTurn=null;wait.remove();
    const roleLabel=connected?'':characterName()+' · 演示回复';
    window.dispatchEvent(new CustomEvent('lingxi-reply',{detail:{text:reply,emotion,mood}}));
    if(settledStream&&settledStream.node&&settledStream.node.isConnected){
      consecutiveChatErrors=0;
      if(reply&&settledStream.textSpan)settledStream.textSpan.textContent=reply;
      addTranslation(settledStream.node,translation);
      if(!settledStream.node.dataset.lxReply)attachBubbleActions(settledStream.node,reply||settledStream.text,text);
      if(window.lingxiSpeech?.finish)window.lingxiSpeech.finish(reply||settledStream.text);
      else speak(reply||settledStream.text);
    }else if(segments.length>1){
      consecutiveChatErrors=0;
      bubble(segments[0],'assistant',roleLabel);
      speak(reply);
      (async()=>{
        let lastSeg=null;
        for(let i=1;i<segments.length;i++){
          const delay=Math.min(860,360+segments[i-1].length*16);
          await new Promise(r=>setTimeout(r,delay));
          if(version!==characterVersion)return;
          lastSeg=bubble(segments[i],'assistant');
        }
        if(lastSeg)attachBubbleActions(lastSeg,reply,text);
      })();
    }else{
      consecutiveChatErrors=0;
      const answer=bubble(reply,'assistant',roleLabel);addTranslation(answer,translation);attachBubbleActions(answer,reply,text);
      speak(reply);
    }
  }catch(error){if(version!==characterVersion)return;if(error.name==='AbortError'){cancelPendingChat();return;}window.lingxiSpeech?.stop();const streamAlreadyErrored=Boolean(activeStreamErrorId);activeStreamErrorId='';if(!streamAlreadyErrored){reportNativeError('chat',error&&error.message||'chat failed',activeCharacterId);consecutiveChatErrors++;pendingTurn?.node.remove();}pendingTurn=null;wait.remove();if(!streamAlreadyErrored){errorBubble(error.message,text);if(sentBody?.requestId)lastFailedRequest={version,fingerprint,requestId:sentBody.requestId};}$('message').disabled=false;if(!streamAlreadyErrored&&!$('message').value){$('message').value=text;autoSizeMessage();}}
  finally{if(version===characterVersion){pending=false;setChatVoiceBusy(false);window.dispatchEvent(new Event('lingxi-thinking-end'));chatAbort=null;waitingBubble=null;pendingTurn=null;$('message').disabled=false;$('send').disabled=connectionPending;$('new-chat').disabled=false;$('mood').textContent=window.lingxiCharacter?.mood||'我在这里，慢慢说就好';/* LINGXI-UI-2026-11-02: Android kiosk must not reopen the IME after every reply. */if(!window.lingxiAndroid)$('message').focus();}}
};
$('message').addEventListener('input',()=>{autoSizeMessage();if(window.lingxiAvatar&&typeof window.lingxiAvatar.setGazeHint==='function')window.lingxiAvatar.setGazeHint(0.55,-0.22);});
$('message').addEventListener('focus',()=>{if(window.lingxiAvatar&&typeof window.lingxiAvatar.setGazeHint==='function')window.lingxiAvatar.setGazeHint(0.55,-0.22);});
$('message').addEventListener('blur',()=>{if(window.lingxiAvatar&&typeof window.lingxiAvatar.clearGazeHint==='function')window.lingxiAvatar.clearGazeHint();});
$('message').onkeydown=e=>{if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();$('chat-form').requestSubmit();}};
document.querySelectorAll('[data-prompt]').forEach(button=>button.onclick=()=>{$('message').value=button.dataset.prompt;autoSizeMessage();$('message').focus();});
$('new-chat').onclick=()=>{lastFailedRequest=null;conversations.delete(activeCharacterId);history=[];$('messages').replaceChildren();window.lingxiSpeech?.stop();window.speechSynthesis?.cancel();window.dispatchEvent(new Event('lingxi-conversation-cleared'));$('character').classList.remove('speaking');greeting();};
$('memory-form').onsubmit=e=>{e.preventDefault();memory={name:$('nickname').value.trim(),preferences:$('preferences').value.trim()};if($('auto-memory'))autoMemory=!!$('auto-memory').checked;if(persistMemoryState(true)){$('memory-result').textContent='已保存。之后聊天会带上这些偏好与事实（有字数上限）。';toast('记忆已保存');}};
if($('clear-facts'))$('clear-facts').onclick=async()=>{if(!facts.length){$('memory-result').textContent='没有可清空的事实。';return;}const ok=await confirmAction({title:'清空事实记忆',message:'清空全部自动与手动添加的事实？手动填写的称呼与偏好不会删除。',confirmText:'清空事实',cancelText:'取消',danger:true},'清空全部自动/补充事实？手动偏好不会删除。');if(!ok)return;facts=[];persistMemoryState(false);renderFacts();renderDigest();$('memory-result').textContent='已清空事实记忆。';toast('已清空事实记忆');};
if($('add-fact'))$('add-fact').onclick=()=>{const raw=($('fact-input')&&$('fact-input').value||'').trim();if(!raw){$('memory-result').textContent='请先填写一条事实。';return;}if(addFact(raw,'manual')){if($('fact-input'))$('fact-input').value='';$('memory-result').textContent='已添加事实。';}else $('memory-result').textContent='这条已存在或无效。';};
$('delete-memory').onclick=async()=>{const ok=await confirmAction({title:'删除全部记忆',message:'删除全部本机记忆（含互动计数、已存通话文字、称呼、偏好、事实与摘要）并清空各角色当前对话？此操作不可撤销。',confirmText:'确认删除',cancelText:'取消',danger:true},'删除全部记忆（偏好+事实）并清空各角色当前对话？已发送出去的内容无法撤回。');if(!ok)return;try{localStorage.removeItem('lingxi-memory-v1');localStorage.removeItem('lingxi-facts-v1');localStorage.removeItem('lingxi-digest-v1');localStorage.removeItem('lingxi-call-records-v1');localStorage.removeItem('lingxi-room-counts-v1');localStorage.removeItem('lingxi-room-remember-v1');window.dispatchEvent(new Event('lingxi-room-reset'));callSeen.clear();memory={name:'',preferences:''};facts=[];sessionDigest='';if(nativeMemoryAvailable()){try{LingxiAndroid.clearMemory();}catch(e){}}persistMemoryState(false);$('nickname').value='';$('preferences').value='';if($('fact-input'))$('fact-input').value='';renderFacts();renderDigest();cancelPendingChat(false);pending=false;$('send').disabled=false;$('new-chat').disabled=false;conversations.clear();history=[];$('messages').replaceChildren();window.lingxiSpeech?.stop();window.dispatchEvent(new Event('lingxi-conversation-cleared'));greeting();$('memory-result').textContent='已删除本机记忆并清空各角色当前会话。';toast('已删除全部记忆');}catch{toast('删除失败，请检查浏览器存储权限。');}};
function renderReminders(){const list=$('reminder-list');list.replaceChildren();for(const r of [...reminders].sort((a,b)=>a.at-b.at)){const row=document.createElement('article');const text=document.createElement('div');text.textContent=r.text;const small=document.createElement('small');small.textContent=new Date(r.at).toLocaleString()+(r.done?' · 已提醒':' · 待提醒');text.append(small);const del=document.createElement('button');del.className='text-button';del.textContent='删除';del.onclick=()=>{const next=reminders.filter(x=>x.id!==r.id);if(save('lingxi-reminders-v1',next)){reminders=next;renderReminders();}};row.append(text,del);list.append(row);}}
$('reminder-form').onsubmit=e=>{e.preventDefault();const text=$('reminder-text').value.trim(),at=new Date($('reminder-time').value).getTime();if(!text||!Number.isFinite(at)||at<=Date.now()){ $('reminder-result').textContent='请填写内容，并选择未来的时间。';return;}if(reminders.length>=30){$('reminder-result').textContent='最多保存30条提醒，请先删除旧提醒。';return;}const next=[...reminders,{id:crypto.randomUUID(),text,at,done:false}];if(save('lingxi-reminders-v1',next)){reminders=next;renderReminders();$('reminder-result').textContent='已添加。请保持页面打开、手机保持前台运行。';$('reminder-text').value='';}};
renderReminders();setInterval(()=>{let changed=false;for(const r of reminders){if(!r.done&&r.at<=Date.now()){r.done=true;changed=true;toast('提醒：'+r.text);speak('提醒你，'+r.text,'reminder');}}if(changed){save('lingxi-reminders-v1',reminders);renderReminders();}},1000);
if(!window.lingxiMic){
const Recognition=window.SpeechRecognition||window.webkitSpeechRecognition;
if(!Recognition){$('mic').disabled=true;$('mic').textContent='此浏览器不支持语音输入';}else{const recognition=new Recognition();recognition.lang='zh-CN';recognition.interimResults=false;let listening=false;recognition.onresult=e=>{$('message').value=e.results[0][0].transcript;autoSizeMessage();$('message').focus();};recognition.onend=()=>{listening=false;$('mic').textContent='🎙 语音输入';};recognition.onerror=()=>toast('语音输入不可用，请检查麦克风权限和浏览器语音服务，或直接打字。');$('mic').onclick=async()=>{if(listening){recognition.stop();return;}if(!load('lingxi-mic-notice',false)){const ok=await confirmAction({title:'开启浏览器语音输入',message:'语音识别由浏览器提供，可能使用联网服务处理音频，并非离线识别。是否继续？',confirmText:'继续使用',cancelText:'取消',danger:false},'语音识别由浏览器提供，可能使用联网服务处理音频。这不是离线识别。是否继续？');if(!ok)return;save('lingxi-mic-notice',true);}try{recognition.start();listening=true;$('mic').textContent='停止录音';}catch{toast('无法启动语音输入，请稍后重试。');}};}
}
async function refreshStatus(){
  for(let attempt=0;;attempt++){try{const s=await readJson(await fetch('/api/status'));connected=s.connected;remote=remote||s.remote===true;const cloudModel=s.cloudModel||s.model;if(cloudModel&&Array.from($('model').options).some(option=>option.value===cloudModel)){window.lingxiCloudModel=cloudModel;$('model').value=cloudModel;}window.lingxiCloudReady=!!(s.cloudReady||s.remembered||s.active==='deepseek');window.lingxiAiProvider=s.provider||window.lingxiAiProvider||'deepseek';window.lingxiAiActive=s.active||'';window.lingxiAiRemembered=!!s.remembered;if(window.lingxiSetAiProvider)window.lingxiSetAiProvider(window.lingxiAiProvider);if(window.lingxiUpdateKeyHint)window.lingxiUpdateKeyHint();updateStatus();return;}catch(error){if(attempt>=2||!(error.retryable||error instanceof TypeError)){updateStatus();toast(error.message||'服务暂时未连接，请稍后刷新页面。');return;}await pauseRetry(attempt?700:300);}}
}
refreshStatus();window.addEventListener('online',refreshStatus);

