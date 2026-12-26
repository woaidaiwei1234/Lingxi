package cn.lingxi.companion;
import android.media.*;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HttpsURLConnection;

/** Captures once, tries HTTPS recognition, and reuses the same PCM for offline fallback. */
final class CloudFirstAsr {
    private final SpeechSettings settings;
    private final OfflineAsr offline;
    private final OfflineAsr.Listener listener;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger generation=new AtomicInteger();
    private volatile boolean recording=false,closed=false,usingOffline=false;
    private volatile AudioRecord activeAudio;
    private final Object resourceLock=new Object();
    private volatile CancellationScope currentScope;
    /** Ownership is per capture: cancellation before a resource is bound still closes that resource. */
    static final class CancellationScope {
        private boolean cancelled;
        private Runnable disconnect;
        private Future<?> fallback;
        synchronized void check()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("cancelled");}
        synchronized void bindConnection(Runnable action)throws InterruptedIOException{if(cancelled){action.run();throw new InterruptedIOException("cancelled");}disconnect=action;}
        synchronized void unbindConnection(Runnable action){if(disconnect==action)disconnect=null;}
        synchronized void bindFallback(Future<?> task)throws InterruptedIOException{if(cancelled){task.cancel(true);throw new InterruptedIOException("cancelled");}fallback=task;}
        synchronized void unbindFallback(Future<?> task){if(fallback==task)fallback=null;}
        void cancel(){Runnable action;Future<?> task;synchronized(this){cancelled=true;action=disconnect;disconnect=null;task=fallback;fallback=null;}if(task!=null)task.cancel(true);if(action!=null)action.run();}
    }
    private volatile String engine="offline";
    CloudFirstAsr(SpeechSettings settings,OfflineAsr offline,OfflineAsr.Listener listener){this.settings=settings;this.offline=offline;this.listener=listener;}
    String activeEngine(){return engine;}
    synchronized void start(){
        if(closed||recording)return;
        if("offline".equals(settings.mode())||!settings.configured()){
            usingOffline=true;engine="offline";
            if(!"offline".equals(settings.mode())&&!settings.fallback()){listener.event("error","联网识别尚未配置，请在设备设置中填写识别服务密钥。");return;}
            offline.start();return;
        }
        usingOffline=false;engine="online";recording=true;int version=generation.incrementAndGet();CancellationScope scope=new CancellationScope();CancellationScope old=currentScope;currentScope=scope;if(old!=null)old.cancel();listener.event("starting","");worker.execute(()->capture(version,scope));
    }
    void finish(){if(usingOffline){offline.finish();return;}recording=false;stopAudio();}
    synchronized void cancel(){generation.incrementAndGet();recording=false;offline.cancel();CancellationScope scope=currentScope;currentScope=null;if(scope!=null)scope.cancel();stopAudio();}
    private void stopAudio(){synchronized(resourceLock){AudioRecord audio=activeAudio;if(audio!=null)try{audio.stop();}catch(IllegalStateException ignored){}}}
    private void emit(int version,String state,String text){if(!closed&&version==generation.get())listener.event(state,text);}
    private void capture(int version,CancellationScope scope){
        AudioRecord audio=null;byte[] pcm=null;
        try{
            if(version!=generation.get())return;
            if(!recording){emit(version,"error","录音太短，请再说一次。");return;}
            int minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if(minimum<=0)throw new IOException();
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum*2,8192));if(audio.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException();
            synchronized(resourceLock){scope.check();if(version!=generation.get()||!recording||closed)return;activeAudio=audio;audio.startRecording();}emit(version,"recording","");long started=SystemClock.elapsedRealtime();ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];
            while(recording&&version==generation.get()&&!closed&&bytes.size()<960000&&SystemClock.elapsedRealtime()-started<30000){int count=audio.read(buffer,0,Math.min(buffer.length,960000-bytes.size()));if(count<0){if(!recording)break;throw new IOException();}if(count>0)bytes.write(buffer,0,count);}
            pcm=bytes.toByteArray();
        }catch(Exception error){emit(version,"error","麦克风未能录音，请检查权限后重试。");return;}
        finally{synchronized(resourceLock){if(activeAudio==audio)activeAudio=null;if(audio!=null){try{audio.stop();}catch(IllegalStateException ignored){}audio.release();}}if(version==generation.get())recording=false;}
        if(version!=generation.get()||closed)return;
        if(pcm==null||pcm.length<3200){emit(version,"error","录音太短，请再说一次。");return;}
        emit(version,"processing","");
        try{String text=transcribe(pcm,scope);if(text.isEmpty())throw new IOException();emit(version,"result",text);}
        catch(Exception error){
            if(version!=generation.get()||closed)return;
            if(settings.fallback()&&offline.ready()){
                engine="offline-fallback";emit(version,"processing","联网识别未成功，正在使用离线备用…");
                Future<String> task=null;
                try{scope.check();task=offline.transcribePcm(pcm);scope.bindFallback(task);String text=task.get(35,TimeUnit.SECONDS);scope.check();emit(version,text.isEmpty()?"error":"result",text.isEmpty()?"联网和离线备用都未识别出文字，请重试。":text);}catch(Exception fallbackError){emit(version,"error","联网识别失败，离线备用也未完成，请重试。");}
                finally{if(task!=null){task.cancel(true);scope.unbindFallback(task);}}
            }else emit(version,"error","联网识别未成功，请检查识别服务密钥、余额和网络。");
        }
    }
    String transcribe(byte[] pcm,CancellationScope scope)throws Exception{
        scope.check();
        String boundary="Lingxi"+UUID.randomUUID().toString().replace("-","");ByteArrayOutputStream form=new ByteArrayOutputStream();
        form.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n"+settings.model()+"\r\n--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));form.write(wav(pcm));form.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpsURLConnection request=(HttpsURLConnection)new URL(settings.endpoint()).openConnection();Runnable disconnect=request::disconnect;scope.bindConnection(disconnect);
        try{request.setConnectTimeout(12000);request.setReadTimeout(30000);request.setInstanceFollowRedirects(false);request.setRequestMethod("POST");request.setDoOutput(true);request.setRequestProperty("Authorization","Bearer "+settings.key());request.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);byte[] body=form.toByteArray();request.setFixedLengthStreamingMode(body.length);scope.check();try(OutputStream output=request.getOutputStream()){scope.check();output.write(body);}scope.check();if(request.getResponseCode()!=200)throw new IOException();String text;try(InputStream input=request.getInputStream()){text=new JSONObject(ApiEngine.read(input,1048576)).optString("text","").trim();}return text.length()>2000?text.substring(0,2000):text;}
        finally{request.disconnect();scope.unbindConnection(disconnect);}
    }
    static byte[] wav(byte[] pcm)throws IOException{ByteArrayOutputStream output=new ByteArrayOutputStream();output.write("RIFF".getBytes(StandardCharsets.US_ASCII));little(output,pcm.length+36,4);output.write("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));little(output,16,4);little(output,1,2);little(output,1,2);little(output,16000,4);little(output,32000,4);little(output,2,2);little(output,16,2);output.write("data".getBytes(StandardCharsets.US_ASCII));little(output,pcm.length,4);output.write(pcm);return output.toByteArray();}
    private static void little(OutputStream out,int value,int bytes)throws IOException{for(int i=0;i<bytes;i++)out.write((value>>>(8*i))&255);}
    void close(){closed=true;cancel();worker.shutdown();}
}
