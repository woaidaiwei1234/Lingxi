package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONObject;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
public final class OnlineTtsSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){OnlineTts tts=null;Bundle output=new Bundle();CountDownLatch played=new CountDownLatch(1);AtomicBoolean ok=new AtomicBoolean();java.util.concurrent.atomic.AtomicLong started=new java.util.concurrent.atomic.AtomicLong(),firstPlayback=new java.util.concurrent.atomic.AtomicLong();try{
  tts=new OnlineTts((state,id,level)->{if("online-check".equals(id)&&"start".equals(state))firstPlayback.set(android.os.SystemClock.elapsedRealtime()-started.get());if("online-check".equals(id)&&("end".equals(state)||"error".equals(state))){ok.set(state.equals("end"));played.countDown();}},true);
  JSONObject benchmark=tts.benchmark().get(60,TimeUnit.SECONDS);Bundle progress=new Bundle();progress.putString("benchmark",benchmark.toString());sendStatus(0,progress);
  started.set(android.os.SystemClock.elapsedRealtime());tts.speak("你好，今天想聊些什么？我在这里陪着你。","soft",1.0,"online-check");if(!played.await(40,TimeUnit.SECONDS)||!ok.get())throw new Exception("Online silent playback failed");benchmark.put("streamFirstPlaybackMs",firstPlayback.get());benchmark.put("directDecoder",tts.earlyStarted);benchmark.put("playback","passed-muted-new-text");output.putString("result",benchmark.toString());finish(0,output);
 }catch(Exception e){StringBuilder detail=new StringBuilder();for(Throwable t=e;t!=null;t=t.getCause())detail.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("; ");output.putString("error",detail.toString());finish(1,output);}finally{if(tts!=null)tts.close();}}
}
