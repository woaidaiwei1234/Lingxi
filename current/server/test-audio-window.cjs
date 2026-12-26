'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),{AudioWindow}=require('./audio-window.cjs');
test('hardware-head window tolerates delayed ticks without accumulating timer drift or unbounded burst',()=>{const w=new AudioWindow();for(let i=0;i<200;i++){for(let n=w.available();n>0;n--)w.written(640);assert.ok(w.sent-w.played<=4800);w.progress(Math.max(w.played,w.sent-1600),0);}assert.ok(w.sent>300000);assert.ok(w.maxQueued<=4800);});
test('future, replayed and malformed playback feedback rejected',()=>{const w=new AudioWindow();w.written(640);w.progress(160,0);for(const n of [-1,159,321,NaN])assert.throws(()=>w.progress(n,0));assert.throws(()=>w.progress(160,-1));});
