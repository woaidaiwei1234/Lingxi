'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const www=path.resolve(__dirname,'../android/assets/www');
const {match,bond,wave}=require(path.join(www,'room.js'));

test('all nine hands score correctly; partner commits before the player',()=>{
  const expected=[[0,1,2],[2,0,1],[1,2,0]];
  for(let ai=0;ai<3;ai++)for(let user=0;user<3;user++){
    let count=0;
    const play=match(()=>{count++;return (ai+.1)/3;});
    assert.equal(count,1);
    const r=play(user);
    assert.equal(r.other,ai);assert.equal(r.win,expected[user][ai]);
    assert.equal(r.mine,Number(r.win===1));assert.equal(r.theirs,Number(r.win===2));
  }
});
test('ties are free, invalid moves never score, first to two locks result',()=>{
  const play=match(()=>0);
  for(const x of [-1,3,null,NaN,'0'])assert.equal(play(x),null);
  for(let i=0;i<10;i++)assert.equal(play(0).closed,false);
  assert.equal(play(2).mine,1);assert.equal(play(1).theirs,1);
  assert.equal(play(2).closed,true);assert.equal(play(1),null);
});
test('wave requires two reversals within one short horizontal stroke',()=>{
  let m=wave(0,0,0);
  assert.ok(!m(50,2,100)&&!m(-10,3,250)&&m(45,10,400));
  assert.equal(m(-10,0,500),false);
  for(const [y,now] of [[0,1900],[90,800]]){
    m=wave(0,0,0);m(50,0,200);m(-10,0,400);assert.ok(!m(50,y,now));
  }
});
test('affinity advances on spaced interactions only, stays per role, retains only bounded numbers',()=>{
  const b=bond({oliya:-5,tororo:400,unknown:'none'});
  for(let i=0;i<100;i++)b.add('oliya',i);
  assert.equal(b.familiar('oliya'),false);
  [7000,14000,21000].forEach(t=>b.add('oliya',t));
  assert.ok(b.familiar('oliya'));assert.ok(!b.familiar('deepseek-chan'));
  const saved=b.exportCounts();assert.equal(saved.tororo,30);assert.equal(Object.keys(saved).length,6);
  assert.equal(bond(saved).familiar('oliya'),true);
  assert.ok(!bond().familiar('oliya'));
});
test('room wiring and Web mirrors parse and match the packaged assets',()=>{
  for(const file of ['interaction-engine.js','interaction-engine.css']){
    assert.deepEqual(fs.readFileSync(path.join(www,file)),fs.readFileSync(path.join(www,'../../web',file)));
  }
  const index=fs.readFileSync(path.join(www,'index.html'),'utf8');
  assert.ok(index.indexOf('/room.js')>index.indexOf('/interaction-engine.js'));
  assert.equal(index.match(/id="room-remember"/g).length,1);
  const source=fs.readFileSync(path.join(www,'room.js'),'utf8');
  assert.doesNotMatch(source,/getUserMedia|fetch\(|setInterval\(|\.startFaceTrack/);
  for(const file of ['app.js','avatar.js','room.js','interaction-engine.js'])new vm.Script(fs.readFileSync(path.join(www,file),'utf8'));
});
