'use strict';
const HEADER=16, PCM_BYTES=640;
function frame(kind,generation,sequence,pcm){
  if(!Buffer.isBuffer(pcm)||pcm.length<2||pcm.length>PCM_BYTES||pcm.length%2)throw Error('pcm_length');
  const out=Buffer.allocUnsafe(HEADER+pcm.length);out.write('LXCA');out[4]=1;out[5]=kind;out.writeUInt16LE(0,6);out.writeUInt32LE(generation,8);out.writeUInt32LE(sequence,12);pcm.copy(out,HEADER);return out;
}
function decode(data,kind){
  if(data.length<HEADER+2||data.length>HEADER+PCM_BYTES||data.length%2||data.toString('ascii',0,4)!=='LXCA'||data[4]!==1||data[5]!==kind||data.readUInt16LE(6)!==0)throw Error('audio_packet');
  return {generation:data.readUInt32LE(8),sequence:data.readUInt32LE(12),pcm:data.subarray(HEADER)};
}
function energy(pcm){let sum=0;for(let i=0;i<pcm.length;i+=2)sum+=Math.abs(pcm.readInt16LE(i));return sum/(pcm.length/2);}
module.exports={HEADER,PCM_BYTES,frame,decode,energy};
