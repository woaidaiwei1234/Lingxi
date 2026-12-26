package cn.lingxi.companion;
import android.content.Context;
import android.media.*;
import android.os.Handler;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import org.vosk.Recognizer;
import static cn.lingxi.companion.RouteTest.check;

/** All actions are executed on the main test thread. */
final class MobileSession implements AutoCloseable {
    final Context ctx;
    final ApiEngine api;
    final MobileCall call;
    final OfflineAsr asr;
    final SpeechOutput speech=new SpeechOutput();
    final List<JSONObject> turns=new ArrayList<>(),states=new ArrayList<>();
    static void install(){Wire.install();}
    MobileSession(String assets,String character)throws Exception{
        Wire.status=200;Wire.cloud.clear();Wire.localOk=true;
        Wire.response="好，我们继续。";
        AudioTrack.hold=AudioTrack.failNextWrite=false;
        ctx=new Context(assets);
        ctx.credentials.put("deepseek","fixture-only");
        api=new ApiEngine(ctx,Wire::new);
        CountDownLatch ready=new CountDownLatch(1);
        asr=new OfflineAsr(ctx,(stage,text)->ready.countDown());
        check(ready.await(3,TimeUnit.SECONDS)&&asr.ready(),"fixture ASR initialization");
        call=new MobileCall(ctx,api,asr,new CloudFirstAsr(),new SpeechSettings(),speech,e->{
            if("turn".equals(e.optString("kind")))turns.add(e);
            if(e.has("state"))states.add(e);
        });
        call.character(character);
        call.start();mic();
    }
    String state(){return call.snapshot().optString("state");}
    // stop() precedes release() on the worker. A non-null current can already be stopped.
    private static AudioRecord recording(){
        AudioRecord candidate=AudioRecord.current;
        return candidate!=null&&candidate.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING?candidate:null;
    }
    AudioRecord mic()throws Exception{
        Handler.await(()->recording()!=null||!call.active(),"capture open");
        check(call.active()&&"listening".equals(state()),"expected listening, got "+call.snapshot());
        AudioRecord live=recording();
        check(live!=null,"expected a recording input");
        return live;
    }
    void say()throws Exception{
        AudioRecord in=mic();
        int n=Recognizer.endpoints.get();
        in.feed(111,5);
        Handler.await(()->Recognizer.endpoints.get()>n&&"你好".equals(call.snapshot().optString("transcript")),"quiet words");
        // Extra quiet frames let the real gate evaluate the asynchronous endpoint.
        for(int k=0;k<12&&in==AudioRecord.current;k++){
            int before=in.count.get();in.feed(25,1);
            Handler.await(()->in.count.get()>before||in!=AudioRecord.current,"frame processing");
        }
        Handler.await(()->AudioRecord.current!=in,"quiet final segment must commit before the 12s recording cap");
    }
    void endSpeech()throws Exception{
        String id=speech.id;
        check(!id.isEmpty(),"missing utterance");speech.id="";
        call.speechEvent("start",id,0);call.speechEvent("end",id,0);
        Handler.drain();
    }
    public void close()throws Exception{
        AudioTrack.hold=false;
        call.close();asr.close();api.close();
        Handler.await(()->AudioRecord.current==null&&AudioTrack.playing.get()==0,"stop media");
    }
}
