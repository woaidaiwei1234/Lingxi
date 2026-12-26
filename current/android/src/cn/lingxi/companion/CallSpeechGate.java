package cn.lingxi.companion;

/** Endpoint existing capture using acoustic activity OR the existing ASR endpoint.
 * Keeps quiet intelligible speech from waiting for the 12 second safety cap.
 * No model, audio retention or Android/UI dependency. Times are monotonic ms. */
final class CallSpeechGate {
 private double floor=65;
 private int frames,voiced,consecutive,peakRun;
 private long lastVoice=-1;
 private boolean recognizedEnd;
 synchronized void speechEnded(){recognizedEnd=true;}
 synchronized boolean frame(double energy,long now){
  frames++;
  if(energy>Math.max(140,floor*2.7)){voiced++;lastVoice=now;peakRun=Math.max(peakRun,++consecutive);}
  else {consecutive=0;floor=floor*.97+Math.min(energy,300)*.03;}
  // A stable partial is not an endpoint: softly spoken words may not change
  // the draft for a while. Use Vosk's actual completed-segment signal instead.
  // Short, clearly voiced phrases can settle earlier. Leave extra room for
  // a breath between clauses on longer utterances, or weak/intermittent input.
  int tail=peakRun>=12&&voiced>=15&&voiced<=80&&floor<110?340:460;
  // Recognition may lag behind a new breath or a second clause. If there is
  // recent acoustic speech, wait for its own tail before accepting an endpoint.
  boolean settled=lastVoice<0||now-lastVoice>=tail;
  return frames>=600||(recognizedEnd||voiced>=6)&&settled;
 }
}
