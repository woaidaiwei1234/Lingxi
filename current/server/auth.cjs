'use strict';
const crypto=require('node:crypto'),fs=require('node:fs'),path=require('node:path');
const hash=value=>crypto.createHash('sha256').update(value).digest('hex');
class Auth {
 constructor({file,clock=Date.now}={}){this.file=file;this.clock=clock;this.pair=null;this.failures=0;this.blockedUntil=0;this.device=null;if(file&&fs.existsSync(file)){const state=JSON.parse(fs.readFileSync(file,'utf8'));if(state.version!==1||state.device&&(!/^[a-f0-9]{64}$/.test(state.device.hash)||typeof state.device.name!=='string'))throw Error('invalid_device_store');this.device=state.device;}}
 save(){if(!this.file)return;fs.mkdirSync(path.dirname(this.file),{recursive:true});fs.writeFileSync(this.file+'.tmp',JSON.stringify({version:1,device:this.device}),{mode:0o600});fs.renameSync(this.file+'.tmp',this.file);}
 issueCode(){const code=String(crypto.randomInt(0,100000000)).padStart(8,'0');this.pair={hash:hash(code),expires:this.clock()+120000};return {code,expires_in:120};}
 redeem(code,name){
  const now=this.clock();if(now<this.blockedUntil)return {status:429,error:'pair_rate_limit'};
  if(typeof code!=='string'||!/^\d{8}$/.test(code)||!this.pair||this.pair.expires<=now||!crypto.timingSafeEqual(Buffer.from(hash(code)),Buffer.from(this.pair.hash))){if(++this.failures>=6){this.blockedUntil=now+30000;this.failures=0;}return {status:401,error:'pair_invalid'};}
  if(this.device)return {status:409,error:'already_paired'};
  const token=crypto.randomBytes(32).toString('base64url');this.device={hash:hash(token),name:typeof name==='string'?name.replace(/[\x00-\x1f]/g,'').slice(0,60):'灵犀手机'};try{this.save();}catch(error){this.device=null;throw error;}this.pair=null;this.failures=0;return {status:200,token};
 }
 accepts(token){return typeof token==='string'&&/^[A-Za-z0-9_-]{43}$/.test(token)&&this.device!==null&&crypto.timingSafeEqual(Buffer.from(hash(token)),Buffer.from(this.device.hash));}
 clear(){const previous=this.device;this.device=null;try{this.save();}catch(error){this.device=previous;throw error;}this.pair=null;this.failures=0;this.blockedUntil=0;}
}
module.exports={Auth};
