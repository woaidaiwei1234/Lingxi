(function(host){
  'use strict';
  // Keep the character's words intact. Only render formatting and role hints for speech.
  function text(s){
    return String(s||'').replace(/\[(?:mood|act|expr)\s*[:：][\w-]{1,24}\]/gi,'')
      .replace(/\s*\|\|\|\s*/g,' ').replace(/```[\s\S]*?```/g,' ')
      .replace(/\[([^\]]+)\]\(https?:\/\/[^)]+\)/g,'$1')
      .replace(/(\*\*|__|`)/g,'').replace(/^\s*#{1,6}\s+/gm,'')
      .replace(/([。！？!?，,、；])\s+/g,'$1').replace(/\s+/g,' ').trim();
  }
  function first(raw){
    if(!raw||/https?:|`|^\s*[\[{"#]|[*_]|[\n\r]/i.test(raw))return '';
    const s=String(raw).replace(/\s*\|\|\|\s*/g,'\n').trimStart();
    for(let i=0;i<Math.min(s.length,56);i++){
      if(/[\[（(“"]/.test(s[i]))return '';
      if((i>=3&&/[。！？!?]/.test(s[i]))||(i>=5&&s[i]==='\n')||(i>=12&&/[，；]/.test(s[i]))){
        // Wait for trailing punctuation on the next delta only if the last token is incomplete.
        const phrase=text(s.slice(0,i+1));
        if(!phrase||/^[.。，！…？\s]+$/.test(phrase))return '';
        return phrase;
      }
    }
    return '';
  }
  function make(){
    let pending=null;
    return {
      arm(){pending={head:'',done:false,stopped:false,settled:false,tail:''};},
      cancel(){if(pending)pending.stopped=true;},
      offer(raw){
        if(!pending||pending.head||pending.stopped||pending.settled)return '';
        pending.head=first(raw);
        return pending.head;
      },
      finish(raw){
        const s=text(raw),p=pending;
        if(!p)return {speak:s};
        if(p.settled)return {};
        p.settled=true;
        if(p.stopped)return {};
        if(!p.head)return {speak:s};
        if(!s.startsWith(p.head))return {changed:true};
        p.tail=s.slice(p.head.length).replace(/^[\s，。；！!？?、…]+/,'');
        if(!p.tail)return {};
        if(p.done)return {speak:p.tail};
        return {prime:p.tail};
      },
      end(){
        if(!pending||pending.stopped||!pending.head||pending.done)return '';
        pending.done=true;return pending.tail;
      }
    };
  }
  host.lingxiSpoken={text,first,make};
})(typeof window==='undefined'?module.exports:window);
