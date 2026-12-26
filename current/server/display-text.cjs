'use strict';
// Display only. The model reply retained for history/TTS is never rewritten.
const names=['mood','expr','act'];
function displayText(raw,final=false){
 let out='',space='',afterSeparator=false;
 const body=text=>{out+=afterSeparator?(out?' ':''):space;space='';afterSeparator=false;out+=text;};
 for(let i=0;i<raw.length;){
  if(raw[i]==='['){
   const tail=raw.slice(i),tag=/^\[(?:mood|expr|act)\s*[:：]\s*[A-Za-z0-9_-]{1,24}\]/i.exec(tail);
   if(tag){i+=tag[0].length;continue;}
   const lower=tail.slice(1).toLowerCase();
   // Retain ambiguous suffixes until more input arrives. Never emit a partial
   // known control, including a truncated name, then retract it on completion.
   const partialName=names.some(name=>name.startsWith(lower));
   const partialTag=/^\[(?:mood|expr|act)\s*(?:[:：]\s*[A-Za-z0-9_-]{0,24})?$/i.test(tail);
   if(partialName||partialTag){if(final&&tail==='[')body('[');break;}
  }
  if(raw[i]==='|'){
   let end=i;while(raw[end]==='|')end++;
   let count=end-i;
   if(count>=3){space='';afterSeparator=true;count%=3;}
   if(count&&end===raw.length&&!final)break;
   if(count)body('|'.repeat(count));
   i=end;continue;
  }
  const ch=raw[i++];
  if(/\s/.test(ch)){if(!afterSeparator)space+=ch;continue;}
  body(ch);
 }
 return final?out+space:out;
}
module.exports={displayText};
