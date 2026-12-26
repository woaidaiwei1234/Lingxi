package cn.lingxi.companion;

/** Deterministic low-level/noise/normal-speech endpoint regression. No microphone. */
public final class CallSpeechGateTest {
 private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 public static void main(String[] args){
  CallSpeechGate quiet=new CallSpeechGate();
  for(int i=0;i<60;i++)require(!quiet.frame(40,i*20),"Quiet phrase ended before ASR evidence");
  for(int i=60;i<200;i++)require(!quiet.frame(40,i*20),"Quiet continuing speech cut before recognizer endpoint");
  quiet.speechEnded();
  require(quiet.frame(20,4000),"Recognized quiet phrase never submitted");
  CallSpeechGate noise=new CallSpeechGate();
  for(int i=0;i<599;i++)require(!noise.frame(35,i*20),"Stationary noise treated as spoken sentence");
  require(noise.frame(35,11980),"Safety cap missing");
  CallSpeechGate regular=new CallSpeechGate();
  for(int i=0;i<10;i++)require(!regular.frame(2000,i*20),"Voiced speech cut");
  for(int i=10;i<32;i++)require(!regular.frame(10,i*20),"Normal tail cut too soon");
  require(regular.frame(10,640),"Normal tail did not submit");
  CallSpeechGate clear=new CallSpeechGate();
  for(int i=0;i<30;i++)require(!clear.frame(1600,i*20),"cut voice");
  for(int i=30;i<46;i++)require(!clear.frame(25,i*20),"cut short pause");
  require(clear.frame(25,920),"clear endpoint not reached at 340ms");
  CallSpeechGate compound=new CallSpeechGate();
  for(int i=0;i<100;i++)require(!compound.frame(1600,i*20),"cut long voice");
  require(!compound.frame(20,2320),"long breath cut at 340ms");
  require(compound.frame(20,2440),"long endpoint not reached at 460ms");
  // A delayed Vosk segment may arrive just as the speaker starts another clause.
  CallSpeechGate resumed=new CallSpeechGate();
  for(int i=0;i<50;i++)require(!resumed.frame(40,i*20),"soft phrase truncated");
  resumed.speechEnded();
  for(int i=50;i<70;i++)require(!resumed.frame(1600,i*20),"old segment cut resumed speech");
  require(!resumed.frame(20,1500),"breath cut after endpoint");
  require(resumed.frame(20,1800),"end lost after resumed speech");
  CallSpeechGate nextTurn=new CallSpeechGate();
  require(!nextTurn.frame(20,5000),"New turn reused old endpoint");
  System.out.println("PASS: quiet recognized endpoint, no early quiet cutoff, stationary noise guard, normal tail, fresh turn, safety cap; no microphone");
 }
}
