package cn.lingxi.companion;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;

/** Uses the upstream Vosk Android API; capture, cancellation and UI events are Lingxi adaptations. */
final class OfflineAsr {
    interface Listener { void event(String state,String text); }
    private final Context context;
    private final Listener listener;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger generation=new AtomicInteger();
    private volatile String state="loading";
    private volatile boolean recording=false,closed=false;
    private volatile AudioRecord activeAudio;
    private Model model;
    OfflineAsr(Context context,Listener listener){
        this.context=context.getApplicationContext();this.listener=listener;
        worker.execute(()->{
            try{
                LibVosk.setLogLevel(LogLevel.WARNINGS);
                File directory=unpack();model=new Model(directory.getAbsolutePath());
                state="ready";if(!closed)listener.event("ready","");
            }catch(Exception|LinkageError error){state="error";if(!closed)listener.event("unavailable","离线语音模型未能载入，请重新打开应用。");}
        });
    }
    boolean ready(){return "ready".equals(state)&&!closed;}
    String state(){return state;}
    private File unpack()throws IOException{
        File base=new File(context.getFilesDir(),"asr-vosk-cn-0.22"),directory=new File(base,"vosk-model-small-cn-0.22"),marker=new File(base,".ready-v1");
        if(marker.isFile()&&new File(directory,"am/final.mdl").isFile())return directory;
        if(!base.mkdirs()&&!base.isDirectory())throw new IOException("model directory");
        String prefix=base.getCanonicalPath()+File.separator;long bytes=0;int entries=0;
        try(ZipInputStream zip=new ZipInputStream(context.getAssets().open("private/vosk-model-small-cn-0.22.zip"))){
            ZipEntry entry;byte[] buffer=new byte[65536];
            while((entry=zip.getNextEntry())!=null){
                if(++entries>500)throw new IOException("model entry limit");
                File file=new File(base,entry.getName());if(!file.getCanonicalPath().startsWith(prefix))throw new IOException("model path");
                if(entry.isDirectory()){if(!file.mkdirs()&&!file.isDirectory())throw new IOException("directory");continue;}
                File parent=file.getParentFile();if(!parent.mkdirs()&&!parent.isDirectory())throw new IOException("directory");
                try(FileOutputStream output=new FileOutputStream(file)){int count;while((count=zip.read(buffer))!=-1){bytes+=count;if(bytes>160000000)throw new IOException("model size limit");output.write(buffer,0,count);}}
            }
        }
        if(!new File(directory,"am/final.mdl").isFile()||!new File(directory,"conf/model.conf").isFile())throw new IOException("model files missing");
        if(!marker.createNewFile()&&!marker.isFile())throw new IOException("model marker");return directory;
    }
    void start(){
        if(!ready()){listener.event("error","loading".equals(state)?"离线语音正在准备，稍等片刻再试。":"离线语音暂时不可用，请重新打开应用。");return;}
        if(recording)return;
        final int version=generation.incrementAndGet();recording=true;listener.event("starting","");
        worker.execute(()->capture(version));
    }
    void finish(){recording=false;if(activeAudio==null&&!closed)listener.event("idle","");stopAudio();}
    void cancel(){generation.incrementAndGet();recording=false;stopAudio();if(!closed)listener.event("idle","");}
    private void stopAudio(){AudioRecord audio=activeAudio;if(audio!=null)try{audio.stop();}catch(IllegalStateException ignored){}}
    private void emit(int version,String state,String text){if(!closed&&version==generation.get())listener.event(state,text);}
    private static String clean(String raw,String key)throws Exception{return new JSONObject(raw).optString(key,"").trim().replaceAll("(?<=[\\u4e00-\\u9fff])\\s+(?=[\\u4e00-\\u9fff])","");}
    private void capture(int version){
        AudioRecord audio=null;Recognizer recognizer=null;StringBuilder completed=new StringBuilder();
        try{
            if(version!=generation.get()||closed||!recording)return;
            int minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(minimum<=0)throw new IOException("audio format unsupported");
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum*2,8192));
            if(audio.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("microphone initialization");
            activeAudio=audio;recognizer=new Recognizer(model,16000.f);audio.startRecording();
            if(audio.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("microphone did not start");
            emit(version,"recording","");byte[] buffer=new byte[4096];long started=SystemClock.elapsedRealtime(),lastPartial=0;int total=0;
            while(recording&&version==generation.get()&&!closed&&total<16000*2*30&&SystemClock.elapsedRealtime()-started<30000){
                int count=audio.read(buffer,0,buffer.length);
                if(count<0){if(!recording||version!=generation.get())break;throw new IOException("microphone read");}
                if(count==0)continue;total+=count;
                if(recognizer.acceptWaveForm(buffer,count)){
                    String text=clean(recognizer.getResult(),"text");completed.append(text);emit(version,"partial",completed.toString());
                }else if(SystemClock.elapsedRealtime()-lastPartial>=250){lastPartial=SystemClock.elapsedRealtime();emit(version,"partial",completed.toString()+clean(recognizer.getPartialResult(),"partial"));}
            }
            if(version!=generation.get()||closed)return;
            emit(version,"processing","");String result=completed.toString()+clean(recognizer.getFinalResult(),"text");
            emit(version,result.isEmpty()?"error":"result",result.isEmpty()?"没有听清，请靠近麦克风再试一次。":result);
        }catch(Exception|LinkageError error){emit(version,"error","未能完成录音识别，请检查麦克风权限或重新打开应用。");}
        finally{
            if(audio!=null){try{audio.stop();}catch(IllegalStateException ignored){}audio.release();}
            if(activeAudio==audio)activeAudio=null;if(recognizer!=null)recognizer.close();
            if(version==generation.get())recording=false;
        }
    }
    Future<JSONObject> fixedSampleCheck(){
        return worker.submit(()->{
            if(!ready())throw new IOException("model not ready");
            long started=SystemClock.elapsedRealtime();StringBuilder text=new StringBuilder();int bytes=0;
            try(InputStream input=context.getAssets().open("private/asr-fixture.pcm");Recognizer recognizer=new Recognizer(model,16000.f)){
                byte[] buffer=new byte[4096];int count;while((count=input.read(buffer))!=-1){bytes+=count;if(recognizer.acceptWaveForm(buffer,count))text.append(clean(recognizer.getResult(),"text"));}
                text.append(clean(recognizer.getFinalResult(),"text"));
            }
            JSONObject result=new JSONObject();result.put("text",text.toString());result.put("elapsedMs",SystemClock.elapsedRealtime()-started);result.put("audioSeconds",bytes/32000.0);return result;
        });
    }
    /** Feed 20 ms frames without blocking AudioRecord. The recognizer lives
     * on the same serial worker as the model, including disposal on cancellation. */
    final class LiveTurn {
        private final byte[] end=new byte[0];
        private final ArrayBlockingQueue<byte[]> frames=new ArrayBlockingQueue<>(602);
        private final Future<String> result;
        LiveTurn(java.util.function.Consumer<String> heard){this(heard,()->{});}
        LiveTurn(java.util.function.Consumer<String> heard,Runnable segmentEnded){
            result=worker.submit(()->{
                if(!ready())throw new IOException("model not ready");
                StringBuilder text=new StringBuilder();
                try(Recognizer r=new Recognizer(model,16000.f)){
                    byte[] block=new byte[3200];int used=0,blocks=0;
                    while(true){
                        byte[] frame=frames.poll(16,TimeUnit.SECONDS);
                        if(frame==null||closed)throw new IOException("turn timeout");
                        if(frame!=end){
                            System.arraycopy(frame,0,block,used,frame.length);used+=frame.length;
                            if(used<block.length)continue;
                        }
                        if(used>0){
                            boolean endpoint=r.acceptWaveForm(block,used);
                            String segment=endpoint?clean(r.getResult(),"text"):"";
                            if(endpoint)text.append(segment);
                            if(endpoint||++blocks%3==0){
                                String draft=text.toString()+(endpoint?"":clean(r.getPartialResult(),"partial"));
                                if(!draft.isEmpty())heard.accept(draft);
                            }
                            // A draft, an empty segment, or the final flush is not evidence
                            // that a live speaker finished a phrase.
                            if(frame!=end&&!segment.isEmpty()&&!closed&&!Thread.currentThread().isInterrupted())
                                segmentEnded.run();
                        }
                        used=0;if(frame==end)break;
                    }
                    return text.append(clean(r.getFinalResult(),"text")).toString();
                }
            });
        }
        boolean offer(byte[] frame){return frame.length==640&&frames.offer(frame);}
        String finish()throws Exception{
            if(!frames.offer(end))throw new IOException("audio overflow");
            return result.get(15,TimeUnit.SECONDS);
        }
        void cancel(){result.cancel(true);frames.clear();}
    }
    Future<String> transcribePcm(byte[] pcm){return worker.submit(()->{if(!ready())throw new IOException("model not ready");StringBuilder text=new StringBuilder();try(Recognizer recognizer=new Recognizer(model,16000.f)){for(int offset=0;offset<pcm.length;offset+=4096){if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("cancelled");int count=Math.min(4096,pcm.length-offset);byte[] chunk=java.util.Arrays.copyOfRange(pcm,offset,offset+count);if(recognizer.acceptWaveForm(chunk,count))text.append(clean(recognizer.getResult(),"text"));}if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("cancelled");text.append(clean(recognizer.getFinalResult(),"text"));}return text.toString();});}
    void close(){closed=true;cancel();worker.execute(()->{if(model!=null){model.close();model=null;}});worker.shutdown();}
}
