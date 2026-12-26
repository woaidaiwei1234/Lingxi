package cn.lingxi.companion;

import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONObject;
import java.util.concurrent.*;

/** Development-only check using a fixed synthetic sample, never the microphone. */
public final class AsrSmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle output=new Bundle();CountDownLatch initialized=new CountDownLatch(1);OfflineAsr asr=null;
        try{
            asr=new OfflineAsr(getTargetContext(),(state,text)->{if("ready".equals(state)||"unavailable".equals(state))initialized.countDown();});
            if(!initialized.await(45,TimeUnit.SECONDS)||!asr.ready())throw new Exception("model initialization failed");
            JSONObject result=asr.fixedSampleCheck().get(40,TimeUnit.SECONDS);
            if(result.getString("text").trim().isEmpty())throw new Exception("empty transcription");
            output.putString("result",result.toString());finish(0,output);
        }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
        finally{if(asr!=null)asr.close();}
    }
}
