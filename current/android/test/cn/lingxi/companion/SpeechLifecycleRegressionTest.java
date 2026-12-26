package cn.lingxi.companion;
/** Host fixture executes the production Bridge.speak source with a controllable UI queue. */
public final class SpeechLifecycleRegressionTest {
 public static void main(String[] args){
  for(int scenario=0;scenario<4;scenario++){
   SpeechTransitionFixture f=new SpeechTransitionFixture();f.speak("fixture","girl",1,"owned");
   if(scenario==0)f.activityResumed=false;
   if(scenario==1)f.mediaDestroyed=true;
   if(scenario==2)f.auth.current++;
   if(scenario==3)f.mediaEpoch++; // pause and resume before the queued callback runs
   f.queue.remove().run();
   if(f.tts.plays!=0||f.cancelled!=1||f.speechInput.cancels!=0)throw new AssertionError("late speak touched media, scenario="+scenario);
  }
  SpeechTransitionFixture good=new SpeechTransitionFixture();good.speak("fixture","girl",1,"owned");good.queue.remove().run();
  if(good.tts.plays!=1||good.cancelled!=0)throw new AssertionError("foreground speech regressed");
  System.out.println("PASS source-extracted UI Runnable: pause, destroy, auth invalidation, pause/resume epoch, foreground control");
 }
}
