'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {displayText}=require('./display-text.cjs');
const cases=[
 ['普通正文（括号）[说明] [mood board] [action:ok] A|B A||B 😀','普通正文（括号）[说明] [mood board] [action:ok] A|B A||B 😀'],
 ['第一段|||第二段 ||| 第三段|||第四段|||第五段 [mood:default]','第一段 第二段 第三段 第四段 第五段 '],
 ['甲[mood:happy]乙[EXPR ： smile]丙[act:wave]丁','甲乙丙丁'],
 ['正文 [mood:def','正文 '],['正文 [mo','正文 '],['正文 |','正文 |'],['正文 ||','正文 ||'],
 ['正文 |||','正文'],['|','|'],['||','||'],['|||',''],
 ['  正文  保留\t空白\n末尾  ','  正文  保留\t空白\n末尾  '],
 ['正文 \t||','正文 \t||'],['正文|||末尾 ||','正文 末尾 ||'],
 ['正文 [说明','正文 [说明'],['正文 [mood:普通说明]','正文 [mood:普通说明]'],
 ['正文 [','正文 ['],['正文 [mood:abcdefghijklmnopqrstuvwxyz]','正文 [mood:abcdefghijklmnopqrstuvwxyz]']
];
for(const [raw,expected] of cases)test('display preserves text and removes only controls: '+JSON.stringify(raw),()=>{
 assert.equal(displayText(raw,true),expected);
 let previous='';
 for(let i=1;i<=raw.length;i++){
  const next=displayText(raw.slice(0,i));
  assert.ok(next.startsWith(previous),'incremental display retracted at '+i);
  previous=next;
 }
 assert.ok(expected.startsWith(previous),'final display retracted');
});
test('every boundary and single-character chunks yield the same multi-segment display',()=>{
 const raw='甲 ||| 乙 [mood:default] 丙|||丁[expr:smile]戊[act:wave]己 [mood:unclosed';
 const expected='甲 乙  丙 丁戊己 ';
 for(let cut=0;cut<=raw.length;cut++){
  const prefix=displayText(raw.slice(0,cut));
  const final=displayText(raw,true);
  assert.ok(final.startsWith(prefix));assert.equal(final,expected);
 }
});
