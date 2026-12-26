'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {make,first,text}=require('../android/assets/www/spoken.js').lingxiSpoken;
test('first sentence, prefetch, and exactly one tail',()=>{
 const p=make();p.arm();
 assert.equal(p.offer('我在这儿'),'');
 assert.equal(p.offer('我在这儿。没'),'我在这儿。');
 assert.equal(p.offer('我在这儿。没关系。'),'');
 assert.deepEqual(p.finish('我在这儿。没关系。'),{prime:'没关系。'});
 assert.equal(p.end(),'没关系。');assert.equal(p.end(),'');
});
test('ended before finish: tail starts at once; split marker and mood never spoken',()=>{
 const p=make();p.arm();
 assert.equal(p.offer('慢慢说我在听||'),'');
 assert.equal(p.offer('慢慢说我在听|||'),'慢慢说我在听');
 assert.equal(p.end(),'');assert.deepEqual(p.finish('慢慢说我在听 接着呢？[mood:happy]'),{speak:'接着呢？'});
});
test('stop, replacement, no repetition, and revised head',()=>{
 const p=make();p.arm();p.offer('我们回去吧。');p.cancel();
 assert.deepEqual(p.finish('我们回去吧。明天再来。'),{});assert.equal(p.end(),'');
 p.arm();p.offer('今天天气好。');assert.deepEqual(p.finish('明天下雨'),{changed:true});assert.equal(p.end(),'');
 p.arm();p.offer('今天天气好。');assert.deepEqual(p.finish('今天天气好。'),{});assert.equal(p.end(),'');
});
test('skip incomplete markup, data, URLs and control fragments',()=>{
 for(const s of ['[mood:happy]你好啊。','https://x.com？','{"meow":"喵。"}','我看到[act:p','一般在3.14'])assert.equal(first(s),'');
 assert.equal(text('**注意**， [链接](https://example.com) [expr:shy]'),'注意，链接');
});
test('manual, offline or no chunks retains full reply',()=>{
 assert.deepEqual(make().finish('你好'),{speak:'你好'});
 const p=make();p.arm();assert.deepEqual(p.finish('可以'),{speak:'可以'});
});
test('normal phrases preserve names and numbers',()=>{
 assert.equal(first('我觉得你的这个方案已经很清楚了，先来试试。'),'我觉得你的这个方案已经很清楚了，');
 assert.equal(first('明天早上 8:30 我们见面。'),'明天早上 8:30 我们见面。');
});
