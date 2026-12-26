package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONObject;
import java.util.concurrent.*;

/** Generates only a fixed sample to a cache WAV, with no speaker playback. */
public final class TtsSmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){Bundle output=new Bundle();NativeTts tts=null;CountDownLatch initialized=new CountDownLatch(1),played=new CountDownLatch(1);java.util.concurrent.atomic.AtomicBoolean playbackOk=new java.util.concurrent.atomic.AtomicBoolean(false);try{
        tts=new NativeTts(getTargetContext(),(state,id,level)->{if("ready".equals(state)||"unavailable".equals(state))initialized.countDown();if("tts-check".equals(id)&&("end".equals(state)||"error".equals(state))){playbackOk.set("end".equals(state));played.countDown();}},true);
        if(!initialized.await(90,TimeUnit.SECONDS)||!tts.ready())throw new Exception("offline TTS initialization failed");
        JSONObject result=tts.benchmark().get(90,TimeUnit.SECONDS);Bundle progress=new Bundle();progress.putString("benchmark",result.toString());sendStatus(0,progress);
        tts.speak("你好，我是灵犀。今天也陪你慢慢聊。","soft",1.0,"tts-check");if(!played.await(60,TimeUnit.SECONDS)||!playbackOk.get())throw new Exception("silent streaming playback failed");
        result.put("streamingPlayback","passed-muted-voice-9");output.putString("result",result.toString());finish(0,output);
    }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}finally{if(tts!=null)tts.close();}}
}
