package cn.lingxi.companion;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import com.k2fsa.sherpa.onnx.*;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;

/** Offline Kokoro voices with bounded streaming playback and per-utterance cancellation. */
final class NativeTts {
    interface Listener {void event(String state,String id,double level);}
    private final Context context;
    private final Listener listener;
    private final boolean silentPlayback;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger generation=new AtomicInteger();
    private final LinkedHashMap<String,short[]> cache=new LinkedHashMap<String,short[]>(8,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,short[]> entry){return size()>6;}};
    private volatile String state="loading";
    private volatile boolean closed=false;
    private volatile AudioTrack currentTrack;
    private OfflineTts model;
    NativeTts(Context context,Listener listener){this(context,listener,false);}
    NativeTts(Context context,Listener listener,boolean silentPlayback){
        this.context=context.getApplicationContext();this.listener=listener;this.silentPlayback=silentPlayback;
        worker.execute(()->{
            try{
                File root=unpack();String p=root.getAbsolutePath()+"/";
                OfflineTtsKokoroModelConfig kokoro=new OfflineTtsKokoroModelConfig();kokoro.setModel(p+"model.int8.onnx");kokoro.setVoices(p+"voices.bin");kokoro.setTokens(p+"tokens.txt");kokoro.setLexicon(p+"lexicon-us-en.txt,"+p+"lexicon-zh.txt");kokoro.setDataDir(p+"espeak-ng-data");kokoro.setDictDir(p+"dict");
                OfflineTtsModelConfig engine=new OfflineTtsModelConfig();engine.setKokoro(kokoro);engine.setNumThreads(1); // LINGXI-VOICE-2026-11-03: serial with local LLM; avoid 3-thread peakengine.setProvider("cpu");engine.setDebug(false);
                OfflineTtsConfig config=new OfflineTtsConfig();config.setModel(engine);config.setMaxNumSentences(1);config.setSilenceScale(.15f);config.setRuleFsts(p+"phone-zh.fst,"+p+"date-zh.fst,"+p+"number-zh.fst");
                model=new OfflineTts(null,config);if(model.numSpeakers()<15)throw new IOException("Chinese voice set missing");state="ready";if(!closed)listener.event("ready","",0);
            }catch(Exception|LinkageError error){state="error";android.util.Log.e("LingxiTts","Offline model initialization failed",error);if(!closed)listener.event("unavailable","",0);}
        });
    }
    boolean ready(){return "ready".equals(state)&&!closed;}
    String state(){return state;}
    private File unpack()throws IOException{
        File base=new File(context.getFilesDir(),"tts-kokoro-int8-v1_1-r20261026"),directory=new File(base,"kokoro-int8-multi-lang-v1_1"),marker=new File(base,".ready-v1");
        if(marker.isFile()&&new File(directory,"model.int8.onnx").isFile()&&new File(directory,"voices.bin").isFile())return directory;
        if(!base.mkdirs()&&!base.isDirectory())throw new IOException("TTS model directory");String prefix=base.getCanonicalPath()+File.separator;long total=0;int count=0;
        try(ZipInputStream zip=new ZipInputStream(context.getAssets().open("private/kokoro-model.zip"))){ZipEntry entry;byte[] buffer=new byte[131072];while((entry=zip.getNextEntry())!=null){if(++count>10000)throw new IOException("TTS entry limit");File file=new File(base,entry.getName());if(!file.getCanonicalPath().startsWith(prefix))throw new IOException("TTS path");if(entry.isDirectory()){if(!file.mkdirs()&&!file.isDirectory())throw new IOException("TTS directory");continue;}File parent=file.getParentFile();if(!parent.mkdirs()&&!parent.isDirectory())throw new IOException("TTS directory");try(FileOutputStream out=new FileOutputStream(file)){int n;while((n=zip.read(buffer))!=-1){total+=n;if(total>400000000)throw new IOException("TTS size limit");out.write(buffer,0,n);}}}}
        if(!new File(directory,"model.int8.onnx").isFile()||!new File(directory,"voices.bin").isFile()||!new File(directory,"lexicon-zh.txt").isFile())throw new IOException("TTS model missing");
        if(!marker.createNewFile()&&!marker.isFile())throw new IOException("TTS marker");return directory;
    }
    void speak(String text,String preset,double speed,String id){
        if(text==null||text.trim().isEmpty()||text.length()>1200){listener.event("error",id,0);return;}
        stop();final int version=generation.get();final int speaker="gentle".equals(preset)?14:"soft".equals(preset)?9:3;
        final float rate=(float)Math.max(.85,Math.min(1.3,speed))*("gentle".equals(preset)?.95f:1.02f);
        worker.execute(()->play(text.trim(),speaker,rate,id,version));
    }
    private void play(String text,int speaker,float speed,String id,int version){
        if(closed||version!=generation.get())return;if(!ready()){listener.event("error",id,0);return;}
        AudioTrack track=null;
        try{
            int rate=model.sampleRate(),minimum=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(Math.max(minimum,rate)).setTransferMode(AudioTrack.MODE_STREAM).build();
            currentTrack=track;if(silentPlayback)track.setVolume(0);track.play();final AudioTrack output=track;final long[] written={0},lastLevel={0};final boolean[] started={false};
            String cacheKey=speaker+"/"+speed+"/"+text;short[] stored=cache.get(cacheKey);
            final IOException[] playbackFailure={null};
            java.util.function.Consumer<short[]> stream=samples->{
                if(version!=generation.get()||closed)return;
                try{PcmWriter.write(samples,(pcm,offset,count)->output.write(pcm,offset,count,AudioTrack.WRITE_BLOCKING),()->version!=generation.get()||closed,(offset,n)->{
                    if(!started[0]){started[0]=true;listener.event("start",id,0);}
                    long now=SystemClock.elapsedRealtime();if(now-lastLevel[0]>=70){lastLevel[0]=now;double sum=0;for(int i=offset;i<offset+n;i++){double x=samples[i]/32768.0;sum+=x*x;}listener.event("level",id,Math.sqrt(sum/Math.max(1,n)));}written[0]+=n;
                });}catch(IOException error){playbackFailure[0]=error;}
            };
            if(stored!=null)stream.accept(stored);
            else{
                ByteArrayOutputStream accumulated=new ByteArrayOutputStream();final boolean[] invalidOutput={false};
                for(String part:chunks(text)){
                    if(version!=generation.get()||closed)break;
                    // JNI resolves invoke(float[]) with an Integer return type.
                    // A Java lambda only exposes invoke(Object), unlike this typed adapter.
                    model.generateWithCallback(part,speaker,speed,new kotlin.jvm.functions.Function1<float[],Integer>(){@Override public Integer invoke(float[] samples){
                        if(version!=generation.get()||closed||playbackFailure[0]!=null)return 0;
                        short[] pcm=convert(samples);if(pcm==null){invalidOutput[0]=true;return 0;}if(accumulated.size()+pcm.length*2<=1600000){byte[] bytes=new byte[pcm.length*2];for(int i=0;i<pcm.length;i++){bytes[2*i]=(byte)pcm[i];bytes[2*i+1]=(byte)(pcm[i]>>>8);}accumulated.write(bytes,0,bytes.length);}stream.accept(pcm);return playbackFailure[0]==null&&version==generation.get()&&!closed?1:0;
                    }});
                    if(invalidOutput[0])throw new IOException("Invalid offline speech output");
                    if(playbackFailure[0]!=null)throw playbackFailure[0];
                }
                if(version==generation.get()&&!closed&&written[0]*2==accumulated.size()&&accumulated.size()>0){byte[] bytes=accumulated.toByteArray();short[] pcm=new short[bytes.length/2];for(int i=0;i<pcm.length;i++)pcm[i]=(short)((bytes[2*i]&255)|(bytes[2*i+1]<<8));cache.put(cacheKey,pcm);}
            }
            if(playbackFailure[0]!=null)throw playbackFailure[0];
            if(version==generation.get()&&!closed&&written[0]==0)throw new IOException("Empty offline speech output");
            long deadline=SystemClock.elapsedRealtime()+Math.min(120000,written[0]*1000/rate+2000);
            while(version==generation.get()&&!closed&&(output.getPlaybackHeadPosition()&0xffffffffL)<written[0]&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(20);
            if(version==generation.get()&&!closed){if((output.getPlaybackHeadPosition()&0xffffffffL)<written[0])throw new IOException("Audio playback stalled");listener.event("end",id,0);}
        }catch(Exception|LinkageError error){if(version==generation.get()&&!closed)listener.event("error",id,0);}
        finally{if(track!=null){try{track.stop();}catch(IllegalStateException ignored){}track.release();}if(currentTrack==track)currentTrack=null;}
    }
    private static short[] convert(float[] samples){short[] out=new short[samples.length];for(int i=0;i<out.length;i++){if(!Float.isFinite(samples[i]))return null;out[i]=(short)(Math.max(-1,Math.min(1,samples[i]))*32767);}return out;}
    private static List<String> chunks(String text){List<String> out=new ArrayList<>();StringBuilder current=new StringBuilder();for(String part:text.split("(?<=[。！？!?；;，,])")){current.append(part);if(current.length()>=12){out.add(current.toString());current.setLength(0);}}if(current.length()>0)out.add(current.toString());return out;}
    void stop(){generation.incrementAndGet();AudioTrack track=currentTrack;if(track!=null)try{track.pause();track.flush();track.stop();}catch(IllegalStateException ignored){}}
    Future<JSONObject> benchmark(){return worker.submit(()->{
        if(!ready())throw new IOException("offline TTS not ready");String text="你好，我是灵犀。今天也陪你慢慢聊。";long started=SystemClock.elapsedRealtime();long[] first={-1};
        GeneratedAudio audio=model.generateWithCallback(text,3,1.0f,new kotlin.jvm.functions.Function1<float[],Integer>(){@Override public Integer invoke(float[] values){if(first[0]<0)first[0]=SystemClock.elapsedRealtime()-started;return 1;}});long elapsed=SystemClock.elapsedRealtime()-started;float[] samples=audio.getSamples();double sum=0,peak=0;for(float value:samples){if(!Float.isFinite(value))throw new IOException("non-finite TTS output");sum+=value*value;peak=Math.max(peak,Math.abs(value));}if(samples.length==0||sum<.001)throw new IOException("silent TTS output");
        File output=new File(context.getCacheDir(),"lingxi-tts-check.wav");audio.save(output.getAbsolutePath());
        JSONObject result=new JSONObject();result.put("text",text);result.put("firstAudioMs",first[0]);result.put("elapsedMs",elapsed);result.put("audioSeconds",samples.length/(double)audio.getSampleRate());result.put("sampleRate",audio.getSampleRate());result.put("speaker",3);result.put("threads",1);result.put("rms",Math.sqrt(sum/samples.length));result.put("peak",peak);return result;
    });}
    void close(){closed=true;stop();worker.execute(()->{cache.clear();if(model!=null){model.release();model=null;}});worker.shutdown();}
}
