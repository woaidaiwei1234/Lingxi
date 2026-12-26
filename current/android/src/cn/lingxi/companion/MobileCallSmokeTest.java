package cn.lingxi.companion;

import android.app.Instrumentation;
import android.os.*;
import org.json.*;
import java.io.*;
import java.net.URL;
import java.security.cert.Certificate;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/** Uses only the packaged utterance, a fake SSE connection and synthetic text. */
public final class MobileCallSmokeTest extends Instrumentation {
    static void require(boolean ok,String label)throws Exception{if(!ok)throw new Exception(label);}
    private static final class Wire extends HttpsURLConnection {
        final ByteArrayOutputStream sent=new ByteArrayOutputStream();
        Wire()throws IOException{super(new URL("https://fixture.invalid/"));}
        public String getCipherSuite(){return "fixture";}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
        public OutputStream getOutputStream(){return sent;}
        public int getResponseCode(){return 200;}
        public String getContentType(){return "text/event-stream";}
        public InputStream getInputStream()throws IOException{
            StringBuilder s=new StringBuilder();
            for(String word:new String[]{"你回来了。","|||先坐会儿。","[mood:caring]"})
                s.append("data: {\"choices\":[{\"delta\":{\"content\":\"").append(word).append("\"}}]}\n\n");
            return new ByteArrayInputStream(s.append("data: [DONE]\n\n").toString().getBytes("UTF-8"));
        }
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();OfflineAsr asr=null;ApiEngine api=null;
        try{
            CountDownLatch ready=new CountDownLatch(1);
            asr=new OfflineAsr(getTargetContext(),(s,t)->ready.countDown());
            require(ready.await(35,TimeUnit.SECONDS)&&asr.ready(),"model");
            ByteArrayOutputStream sample=new ByteArrayOutputStream();
            try(InputStream in=getTargetContext().getAssets().open("private/asr-fixture.pcm")){
                byte[] buf=new byte[4096];int n;while((n=in.read(buf))>0)sample.write(buf,0,n);
            }
            byte[] pcm=sample.toByteArray();
            OfflineAsr.LiveTurn cancelledTurn=asr.new LiveTurn(draft->{});
            cancelledTurn.offer(new byte[640]);cancelledTurn.cancel();
            OfflineAsr.LiveTurn live=asr.new LiveTurn(draft->{});
            long t=SystemClock.elapsedRealtime();
            for(int pos=0;pos<pcm.length;pos+=640){
                require(live.offer(java.util.Arrays.copyOfRange(pcm,pos,pos+640)),"frame");
                long pause=t+(pos/640+1)*20-SystemClock.elapsedRealtime();
                if(pause>0)SystemClock.sleep(pause);
            }
            long last=SystemClock.elapsedRealtime();
            String text=live.finish();
            require(!text.isEmpty(),"fixture");
            out.putLong("paced_audio_ms",last-t);
            out.putLong("after_audio_ms",SystemClock.elapsedRealtime()-last);
            Wire wire=new Wire();api=new ApiEngine(getTargetContext(),()->wire,true);
            JSONObject cfg=api.callConfiguration("hiyori");
            require(!cfg.has("key"),"secret in configuration");
            ApiEngine.Call job=new ApiEngine.Call();
            SpeechQueue queue=new SpeechQueue();
            StringBuilder heard=new StringBuilder(),raw=new StringBuilder();
            job.streamListener=chunk->heard.append(queue.offer(SpeechQueue.clean(raw.append(chunk).toString())));
            ApiEngine.Result answer=api.mobileReply(job,"hiyori",cfg,new JSONArray(),text);
            require(answer.status==200&&job.streamed&&heard.toString().equals("你回来了。"),"first phrase");
            JSONObject payload=new JSONObject(wire.sent.toString("UTF-8"));
            require(payload.getBoolean("stream")&&!payload.has("key"),"wire");
            String finalText=SpeechQueue.clean(answer.body.getString("reply"));
            require(queue.finish(finalText).isEmpty(),"do not overlap");
            require(queue.ended().equals("先坐会儿。"),"second phrase");queue.ended();
            require(queue.complete()&&finalText.equals("你回来了。 先坐会儿。"),"tail");
            queue.reset();queue.offer("你回来了。");queue.ended();
            require(!queue.complete()&&queue.finish(finalText).equals("先坐会儿。"),"early end");
            queue.reset();require(queue.ended().isEmpty()&&!queue.complete(),"interrupt");
            ApiEngine.Call cancelled=new ApiEngine.Call();cancelled.cancel();
            try{api.mobileReply(cancelled,"hiyori",cfg,new JSONArray(),text);throw new Exception("cancel");}
            catch(InterruptedIOException expected){}
            out.putString("mobile","fixture-asr mock-sse split speech interrupt cancellation passed");
        }catch(Exception e){out.putString("error",e.getClass().getSimpleName()+" "+e.getMessage());}
        finally{if(api!=null)api.close();if(asr!=null)asr.close();}
        finish(out.containsKey("error")?1:0,out);
    }
}
