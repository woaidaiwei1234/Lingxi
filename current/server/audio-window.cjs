'use strict';
/** Send against the hardware playback head, not an accumulating 20ms wall timer. */
class AudioWindow {
 constructor({leadSamples=4800,maxBurst=8}={}){this.lead=leadSamples;this.burst=maxBurst;this.sent=0;this.played=0;this.maxQueued=0;this.underruns=0;}
 progress(samples,underruns=0){if(!Number.isInteger(samples)||samples<0||samples>this.sent||samples<this.played||!Number.isInteger(underruns)||underruns<0||underruns>10000)throw Error('playback_progress');this.played=samples;this.underruns=Math.max(this.underruns,underruns);}
 available(){return Math.min(this.burst,Math.max(0,Math.floor((this.lead-(this.sent-this.played))/320)));}
 written(bytes){this.sent+=bytes/2;this.maxQueued=Math.max(this.maxQueued,this.sent-this.played);}
}
module.exports={AudioWindow};
