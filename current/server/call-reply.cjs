'use strict';
const {displayText} = require('./display-text.cjs');

// Model examples must stay JSON across turns, including after switching from chat.
function catReply(value) {
  if (typeof value !== 'string' || value.length > 2000) return null;
  const fenced = /^```(?:json)?\s*([\s\S]*?)\s*```$/i.exec(value.trim());
  let data;
  try { data = JSON.parse(fenced ? fenced[1] : value); } catch {
    // Older phones provide already rendered cat captions.
    const caption = /^(喵{1,8})（([^\r\n]{1,140})）$/.exec(value.trim());
    if (!caption) return null;
    data = {meow:caption[1], translation:caption[2]};
  }
  if (!data || typeof data.meow !== 'string' || !/^喵{1,8}$/.test(data.meow)
      || typeof data.translation !== 'string' || !data.translation.trim()
      || data.translation.length > 140) return null;
  const meow=data.meow, translation=displayText(data.translation,true).trim();
  if (!translation) return null;
  const emotion = ['happy','idle','sleepy','angry','caring','affectionate'].includes(data.emotion)
    ? data.emotion : 'idle';
  return {meow, caption:meow+'（'+translation+'）', content:JSON.stringify({meow,translation,emotion})};
}

function catHistory(rows) {
  const out=[];
  for(let i=1;i<rows.length;i++) {
    if(rows[i].role!=='assistant'||rows[i-1].role!=='user') continue;
    const parsed=catReply(rows[i].content);
    if(parsed) out.push(rows[i-1],{role:'assistant',content:parsed.content});
  }
  return out;
}

// Allow a short opening phrase to begin playback before the rest arrives.
function boundary(text) {
  for (let i=0; i<Math.min(text.length,24); ++i) {
    if (i>=2 && /[。！？!?；;]/.test(text[i])) return i+1;
    if (i>=9 && /[，,]/.test(text[i]) && !/\d/.test(text[i-1])) return i+1;
  }
  if (text.length<24) return 0;
  return /[\ud800-\udbff]/.test(text[23]) ? 23 : 24;
}
module.exports={catReply,catHistory,boundary};
