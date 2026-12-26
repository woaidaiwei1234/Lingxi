package cn.lingxi.companion;

import android.content.Context;
import android.net.*;
import android.os.*;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.*;
import org.json.*;

/** One phone owns capture, turn boundaries, playback and history. All state
 * transitions run on the main looper. Only completed audible turns are saved. */
final class MobileCall {
    interface Listener {void event(JSONObject data);}
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService work=Executors.newFixedThreadPool(2);
    private final Context context;
    private final ApiEngine api;
    private final OfflineAsr offline;
    private final CloudFirstAsr online;
    private final SpeechSettings settings;
    private final SpeechOutput output;
    private final Listener listener;
    private final PcmCallAudio audio;
    private String character="cyannyan",state="idle",notice="",session="",spokenId="",transcript="",reply="";
    private String catExample="";
    private JSONObject request=new JSONObject(),config;
    private JSONArray history;
    private boolean muted,closed,cloud;
    private volatile boolean active;
    private volatile int turn;
    private volatile String lastSnapshot="{}";
    private ApiEngine.Call job;
    private CloudFirstAsr.CancellationScope scope;
    private Future<?> pending;
    private OfflineAsr.LiveTurn live;
    private Runnable deadline;
    private long committed,firstPlayback;
    private int utterance;
    private final SpeechQueue queue=new SpeechQueue();

    MobileCall(Context context,ApiEngine api,OfflineAsr offline,CloudFirstAsr online,
               SpeechSettings settings,SpeechOutput output,Listener listener){
        this.context=context.getApplicationContext();this.api=api;this.offline=offline;
        this.online=online;this.settings=settings;this.output=output;this.listener=listener;
        audio=new PcmCallAudio(context,false);cloud=useCloud();publish(false);
    }
    private boolean useCloud(){return "online".equals(settings.mode())&&settings.configured();}
    boolean active(){return active;}
    JSONObject snapshot(){
        try{
            JSONObject out=new JSONObject(lastSnapshot);
            if(!active)out.put("cloud_asr",useCloud()).put("continue_default",api.defaultCallContext());
            return out;
        }catch(Exception ignored){return new JSONObject();}
    }
    private void run(Runnable action){
        if(Looper.myLooper()==main.getLooper())action.run();else main.post(action);
    }
    void character(String value){run(()->{
        if(!active&&value!=null&&value.matches("[a-z0-9_-]{1,48}"))character=value;
    });}
    void configure(String raw){run(()->{
        if(active)return;
        request=new JSONObject();
        if(raw!=null&&raw.length()<=22000)try{
            request=new JSONObject(raw);
            character(request.optString("character",character));
        }catch(Exception ignored){}
    });}
    private String phase(){
        if(!active)return "idle".equals(state)?"IDLE":"ENDED";
        if("playing".equals(state))return "SPEAKING";
        if("processing".equals(state))return "THINKING";
        return "LISTENING";
    }
    private void publish(boolean emit){
        try{
            JSONObject value=new JSONObject().put("state",state).put("phase",phase()).put("active",active)
                .put("muted",muted).put("character",character).put("transport","mobile")
                .put("cloud_asr",cloud).put("generation",turn).put("session_id",session)
                .put("capture_open",audio.captureOpen()).put("playback_open","playing".equals(state))
                .put("first_playback_ms",firstPlayback).put("message",notice)
                .put("transcript",transcript).put("reply",reply);
            lastSnapshot=value.toString();if(emit)listener.event(value);
        }catch(JSONException ignored){}
    }
    private boolean current(int n){return !closed&&active&&turn==n;}
    private boolean connected(){
        ConnectivityManager manager=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities network=manager.getNetworkCapabilities(manager.getActiveNetwork());
        return network!=null&&network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    void start(){
        if(active||closed)return;
        transcript=reply="";cloud=useCloud();muted=false;firstPlayback=0;
        if(!connected()){end("error","手机没有联网。连接网络后再试。");return;}
        if(!cloud&&!"offline".equals(settings.mode())&&!settings.fallback()){
            end("error","请在语音输入设置中连接识别服务，或允许手机识别。");return;
        }
        try{
            config=api.callConfiguration(character,request);
            history=config.getJSONArray("history");request=new JSONObject();
        }catch(Exception e){end("error","请在设置中连接 DeepSeek，再开始通话。");return;}
        if(!cloud&&!offline.ready()){end("error","手机正在准备语音识别，请稍后重试。");return;}
        session=UUID.randomUUID().toString();final String owner=session;
        active=true;
        if(!audio.focus(()->run(()->{if(active&&owner.equals(session))stop("音频已被其他应用接管。");}))){
            end("error","暂时无法使用音频，请稍后再试。");return;
        }
        listen("");
    }
    private void listen(String hint){
        invalidate();notice=hint;state=muted?"muted":"listening";publish(true);
        if(muted)return;
        final int n=turn;
        if(!cat())output.prepare();
        main.postDelayed(()->{
            if(!current(n)||muted)return;
            if(!connected()){end("error","手机网络已断开，麦克风已关闭。");return;}
            final OfflineAsr.LiveTurn stream=live=cloud?null:offline.new LiveTurn(draft->main.post(()->{
                if(current(n)&&"listening".equals(state)){transcript=draft;reply="";publish(true);}
            }),()->main.post(()->{
                // A cancelled turn's Vosk callback must never close its successor's mic.
                if(current(n)&&!muted&&"listening".equals(state))audio.speechEnded();
            }));
            audio.startCapture(new PcmCallAudio.Capture(){
                final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                int voiced=0,first=-1;
                public boolean frame(byte[] pcm){
                    if(!current(n)||bytes.size()>=384000)return false;
                    long level=0;
                    for(int i=0;i<pcm.length;i+=2)level+=Math.abs((short)((pcm[i]&255)|(pcm[i+1]<<8)));
                    if(level>320*95){voiced++;if(first<0)first=bytes.size();}
                    if(stream!=null){
                        if(!stream.offer(pcm)){fail(n,"语音处理繁忙，请稍后重试。");return false;}
                    }else bytes.write(pcm,0,pcm.length);
                    return true;
                }
                public void committed(){
                    byte[] pcm=bytes.toByteArray();
                    int start=Math.max(0,first-9600);
                    main.post(()->{
                        if(!current(n))return;
                        if(stream==null&&voiced<4){listen("");return;}
                        process(n,stream==null?java.util.Arrays.copyOfRange(pcm,start,pcm.length):pcm);
                    });
                }
                public void error(){fail(n,"麦克风不可用，请检查录音权限。");}
            });
        },utterance==0?0:140);
    }
    private boolean cat(){return "meow".equals(config.optString("response_mode"));}
    private String recognizeOnline(byte[] pcm,CloudFirstAsr.CancellationScope s)throws Exception{
        try{return online.transcribe(pcm,s);}
        catch(Exception e){s.check();if(!settings.fallback()||!offline.ready())throw e;}
        s.check();
        Future<String> result=offline.transcribePcm(pcm);
        try{s.bindFallback(result);return result.get(15,TimeUnit.SECONDS);}
        finally{s.unbindFallback(result);result.cancel(true);}
    }
    private void process(int n,byte[] pcm){
        committed=SystemClock.elapsedRealtime();firstPlayback=0;
        if(cloud||!reply.isEmpty())transcript="";
        reply=notice="";state="processing";publish(true);
        final CloudFirstAsr.CancellationScope s=scope=new CloudFirstAsr.CancellationScope();
        final ApiEngine.Call call=job=new ApiEngine.Call();
        final JSONObject role=config;
        final JSONArray past=history;
        final String who=character;
        final OfflineAsr.LiveTurn stream=live;
        deadline=()->fail(n,"这次等待太久了，请检查网络后重试。");
        main.postDelayed(deadline,60000);
        pending=work.submit(()->{
            String text;
            try{text=(stream!=null?stream.finish():recognizeOnline(pcm,s)).trim();s.check();}
            catch(Exception e){fail(n,"语音识别未完成，请检查语音输入设置。");return;}
            if(!current(n))return;
            if(text.isEmpty()){main.post(()->{if(current(n)){transcript="";listen("没有听清，请再说一次。");}});return;}
            main.post(()->{if(current(n)){transcript=text;publish(true);}});
            StringBuilder streamed=new StringBuilder();
            call.streamListener=delta->{
                if(!current(n)||streamed.length()>1200)return;
                String partial=streamed.append(delta).toString();
                main.post(()->{
                    if(!current(n))return;
                    reply=SpeechQueue.clean(partial);publish(true);
                    String head=queue.offer(reply);if(!head.isEmpty())speak(head);
                });
            };
            try{
                ApiEngine.Result result=api.mobileReply(call,who,role,past,text);
                if(result.status==422&&"meow".equals(role.optString("response_mode"))){
                    recoverCat(n,"米团这次没说清，再跟它说一句吧。");return;
                }
                if(result.status!=200){fail(n,result.body.optString("error","回答失败，请重试。"));return;}
                main.post(()->{if(current(n))answer(result.body);});
            }catch(Exception e){fail(n,"云端回答未完成，请检查手机网络后重试。");}
        });
    }
    private void answer(JSONObject body){
        reply=SpeechQueue.clean(body.optString("reply"));
        if(reply.isEmpty()){end("error","没有收到完整回答，请重试。");return;}
        if(cat()){
            try{catExample=ApiEngine.catModelReply(body);}
            catch(JSONException e){recoverCat(turn,"米团这次没说清，再跟它说一句吧。");return;}
            reply+="（"+body.optString("translation")+"）";playCat();return;
        }
        publish(true);
        String next=queue.finish(reply);
        if(next==null){end("error","回答内容已变化，已停止朗读。");return;}
        if(!next.isEmpty())speak(next);
        else if(queue.complete())complete();
        else if(!queue.tail.isEmpty())output.prime(queue.tail,profile(),speed(),spokenId);
    }
    private String profile(){return config.optString("voice_profile","girl");}
    private double speed(){return config.optDouble("speed",1);}
    private void speak(String text){
        spokenId="mobile-call-"+session+"-"+(++utterance);
        output.speak(text,profile(),speed(),spokenId);
    }
    private void started(){
        if(firstPlayback==0)firstPlayback=SystemClock.elapsedRealtime()-committed;
        state="playing";publish(true);
    }
    void speechEvent(String event,String id,double level){
        main.post(()->{
            if(!active||!id.equals(spokenId))return;
            if("start".equals(event))started();
            else if("level".equals(event))level(level);
            else if("error".equals(event))end("error","朗读未完成，请检查网络后重试。");
            else if("end".equals(event)){
                spokenId="";String next=queue.ended();
                if(!next.isEmpty())speak(next);
                else if(queue.complete())complete();
                else {state="processing";publish(true);}
            }
        });
    }
    private void level(double value){
        try{listener.event(new JSONObject().put("kind","audio").put("generation",turn).put("level",value));}
        catch(JSONException ignored){}
    }
    private void recoverCat(int n,String hint){run(()->{
        if(!current(n))return;
        if("playing".equals(state)){end("error","角色声音播放未完成。");return;}
        transcript=reply="";
        listen(hint);
    });}
    private void playCat(){
        final int n=turn;
        try(InputStream input=context.getAssets().open("www/audio/tororo.wav")){
            // Bundled 24 kHz mono PCM sample -> the call output's 16 kHz clock.
            byte[] wav=new byte[60044];new DataInputStream(input).readFully(wav);
            byte[] pcm=new byte[40000];
            for(int i=0;i<20000;i++){
                int src=44+2*(i*3/2);
                pcm[i*2]=wav[src];pcm[i*2+1]=wav[src+1];
            }
            utterance++;
            audio.startPlayback(new PcmCallAudio.Played(){
                public void started(){main.post(()->{if(current(n))MobileCall.this.started();});}
                public void done(){main.post(()->{if(current(n))complete();});}
                public void error(){recoverCat(n,"米团这次没能出声，请再说一次。");}
                public void progress(long played,long written,double v,int gaps){main.post(()->{if(current(n))level(v);});}
            });
            for(int i=0;i<pcm.length;i+=1280)
                if(!audio.offer(java.util.Arrays.copyOfRange(pcm,i,Math.min(i+1280,pcm.length))))throw new IOException();
            if(!audio.endPlayback())throw new IOException();
        }catch(Exception e){recoverCat(n,"米团这次没能出声，请再说一次。");}
    }
    private void complete(){
        try{
            history.put(ApiEngine.object("role","user").put("content",transcript));
            history.put(ApiEngine.object("role","assistant").put("content",catExample.isEmpty()?reply:catExample));
            while(history.length()>12)history.remove(0);
            listener.event(new JSONObject().put("kind","turn").put("id",session+":"+turn)
                .put("user",transcript).put("reply",reply).put("model_reply",catExample).put("synthetic",false));
        }catch(JSONException ignored){}
        listen("");
    }
    private void invalidate(){
        turn++;if(deadline!=null)main.removeCallbacks(deadline);deadline=null;
        audio.stopCapture();audio.stopPlayback();
        if(!spokenId.isEmpty()){spokenId="";output.stop();}
        if(live!=null){live.cancel();live=null;}
        if(pending!=null)pending.cancel(true);
        ApiEngine.Call old=job;CloudFirstAsr.CancellationScope previous=scope;
        if(old!=null||previous!=null)work.execute(()->{
            if(previous!=null)previous.cancel();if(old!=null)old.cancel();
        });
        pending=null;scope=null;job=null;queue.reset();catExample="";
    }
    void mute(boolean on){run(()->{
        if(!active||muted==on)return;
        muted=on;
        if("listening".equals(state)||"muted".equals(state)){transcript=reply="";listen("");}else publish(true);
    });}
    void interrupt(){run(()->{if(active){transcript=reply="";listen("");}});}
    void stop(String reason){run(()->{if(active)end("ended",reason);});}
    private void fail(int n,String reason){run(()->{if(current(n))end("error",reason);});}
    private void end(String result,String reason){
        active=false;invalidate();audio.stop();muted=false;state=result;notice=reason;
        history=null;config=null;request=new JSONObject();transcript=reply="";utterance=0;publish(true);
    }
    void close(){if(closed)return;closed=true;if(active)end("ended","通话结束");audio.close();work.shutdown();}
}
