// Local-only decisions. No network, microphone, camera, or timers.
(function (host) {
  'use strict';
  const sensitive = /(?:不要|别|不用|不需(?:要)?|不许|不能|禁止|不想让你).{0,18}(?:记|存|写进|写入|写到|收录|留在|加入小本)|不记录|不保存|密码|密钥|验证码|token|api[-_ ]?key|https?:\/\/|\d{8,}/i;
  const canLearn = text => !sensitive.test(text);
  // Prefer a missed fact over turning a question or a quote into a preference.
  function assertion(text) {
    return canLearn(text) && !/[?？“”「」『』"‘’]|(?:吗|么|呢|嘛|吧)(?:[。！!，,；;\s]|$)|(?:什么|啥|哪位|几个|多少|怎么|为啥|为什么)|(?:如果|假如|假设|要是|是不是|会不会|你觉得|你认为|举例|比如说|请问|你猜|转述|听说)|(?:他|她|它|同学|朋友)说/.test(text);
  }
  const temporary = /^(?:我)?(?:今天|今晚|这次|暂时|现在先|此刻|这会儿|最近几天|这几天|这周|明天|昨天|刚才)|^我(?:现在)?不想/;
  function preference(text) {
    const clean=String(text||'').trim().replace(/[。！!，,；;\s]+$/g,'');
    const match=clean.match(/^(?:我)?(?:现在|已经|其实|以后|一直)?(?:不再喜欢|不喜欢|喜欢|不再爱|不爱|爱|讨厌)\s*(.{1,60})$/);
    if(!match || !assertion(clean) || /^(?:我)?(?:现在|其实)?爱(?:人|好是|好有|好了)/.test(clean) || /[，,。；;]|但是|不过|还是|而且|因为/.test(match[1]))return '';
    return match[1].replace(/了$/,'').replace(/\s+/g,'').toLowerCase();
  }
  function learnedFacts(raw) {
    const text=String(raw||'').trim();
    if(!assertion(text))return [];
    const found=[];
    for(const clause of text.split(/[。！!；;\n]+/)){
      let phrase=clause.trim().replace(/^(?:其实|不对|更正一下|改口了|改成)[，,：:\s]*/,'');
      const direct=phrase.match(/^(?:请帮我记住|帮我记住|请记住|记住|记一下)[：:\s]*(.+)$/);
      if(direct)phrase=direct[1].trim();
      if(!phrase || temporary.test(phrase))continue;
      let match, fact='';
      if((match=phrase.match(/^(?:我叫|叫我|请叫我)\s*([\u4e00-\u9fffA-Za-z0-9_·]{1,20})$/)))fact='称呼偏好：'+match[1];
      else if((match=phrase.match(/^我住在\s*([^，,]{1,30})$/)))fact='所在地：'+match[1];
      else if(phrase.startsWith('我')&&preference(phrase))fact=phrase;
      else if((match=phrase.match(/^(?:我是一名|我从事|我的工作是|我的工作在)\s*([^，,]{1,40})$/)))fact='职业/身份：'+match[1];
      else if((match=phrase.match(/^(?:我家里?|家里)(?:有|养了)\s*([^，,]{1,30})$/)))fact='家庭：'+match[1];
      else if(direct)fact=phrase;
      if(fact&&!found.includes(fact))found.push(fact);
      if(found.length===2)break;
    }
    return found;
  }
  // Preserve old stored rows. Only the hand-picked or latest eligible value
  // for each topic is considered when the prompt is assembled.
  function activeFacts(facts){
    const topics=new Set();
    return facts.slice().sort((a,b)=>Number(b.source==='manual')-Number(a.source==='manual')||b.at-a.at).filter(f=>{
      if(f.source==='auto'&&(!assertion(f.text)||temporary.test(f.text)))return false;
      const topic=preference(f.text);
      if(!topic)return true;
      if(topics.has(topic))return false;
      topics.add(topic);return true;
    });
  }
  function relevantDigest(digest,now){
    const today=[now.getFullYear(),now.getMonth()+1,now.getDate()].join('/');
    return String(digest||'').split('；').filter(row=>{
      const entry=row.match(/^(\d{4}\/\d{1,2}\/\d{1,2})\s+(.+)$/);
      if(!entry||entry[1]===today)return true;
      return !(temporary.test(entry[2])&&/(?:喜欢|不想|讨厌|不爱)/.test(entry[2]));
    }).join('；');
  }
  const words = str => {
    const s = String(str).toLowerCase().replace(/[^\u4e00-\u9fffa-z0-9]/g,'');
    const out = new Set();
    for (let i=1; i<s.length; ++i) out.add(s.slice(i-1,i+1));
    return out;
  };

  // Fit whole fields, never slice the serialized JSON or split a Unicode character.
  function payload(name, preferences, digest, facts, query, limit, now=new Date()) {
    const body = {name:String(name || '').slice(0,60), preferences:'', facts:[]};
    const timely=relevantDigest(digest,now);
    if (timely) body.digest = timely.slice(0,160);
    const terms = words(query || '');
    const ranked = activeFacts(facts).map(f => {
      let hits = 0;
      for (const term of words(f.text)) if (terms.has(term)) hits++;
      return {f, hits};
    }).sort((a,b) => b.hits-a.hits || b.f.at-a.f.at);
    function append(item) {
      body.facts.push(item.f.text);
      if (JSON.stringify(body).length > limit) body.facts.pop();
    }
    const first = ranked.filter(x => x.hits).slice(0,2);
    first.forEach(append);
    let left = limit - JSON.stringify(body).length;
    for (const ch of String(preferences || '')) {
      left -= JSON.stringify(ch).length - 2;
      if (left < 0) break;
      body.preferences += ch;
    }
    ranked.forEach(item => { if (!first.includes(item)) append(item); });
    return JSON.stringify(body);
  }

  // Summarize recent user events, never extract assistant guesses as facts.
  function episode(raw, now) {
    const text = String(raw || '').trim();
    if (!assertion(text)) return '';
    const found = text.split(/[。；！？\n]/).find(x =>
      /^(今天|我今天|今晚|我今晚|最近|这周|明天|我正在|我在做|我忙着|我打算|我准备)|连不上|没连上|打不开|闪退|卡住了|修好了|解决了|搞定了|终于好了/.test(x.trim()));
    if (!found) return '';
    const stamp = [now.getFullYear(),now.getMonth()+1,now.getDate()].join('/');
    return stamp+' '+Array.from(found.trim().replace(/\s+/g,' ')).slice(0,44).join('');
  }
  function merge(old, recent, limit) {
    const keep = [];
    for (const item of (recent+'；'+old).split(/[；;]/).map(x=>x.trim()).filter(Boolean)) {
      if (keep.includes(item)) continue;
      if (keep.concat(item).join('；').length <= limit) keep.push(item);
    }
    return keep.join('；');
  }

  function reactions() {
    let last = '', until = 0, quietUntil = 0;
    return {
      hear(text,now) {
        if (/别打扰|安静点|不想说话|好累|很累|难过|心烦|心情不好|别闹/.test(text)) quietUntil=now+10*60000;
        else if (/陪我聊|聊一会|没事了|好多了/.test(text)) quietUntil=0;
      },
      quiet(now) {return now < quietUntil;},
      choose(list,now,random) {
        if (!list || !list.length || now<until || now<quietUntil) return '';
        const available=list.length>1 ? list.filter(x=>x!==last) : list;
        last=available[Math.floor(random()*available.length)];
        until=now+2400;
        return last;
      }
    };
  }
  host.lingxiCompanion = {payload, episode, merge, canLearn, reactions, preference, learnedFacts};
})(typeof window === 'undefined' ? module.exports : window);
