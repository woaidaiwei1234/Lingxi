package cn.lingxi.companion;

import android.media.*;
import android.os.*;
import okhttp3.*;
import okio.ByteString;
import org.json.JSONObject;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Direct phone-to-service online synthesis. Never receives the DeepSeek key. */
final class OnlineTts {
 interface Listener {void event(String state,String id,double level);}
 static final class Audio {final byte[] bytes;final long firstMs,totalMs;Audio(byte[] b,long f,long t){bytes=b;firstMs=f;totalMs=t;}}
 private final Listener listener;
 private final boolean muted;
 private final Handler ui=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ExecutorService decode=Executors.newSingleThreadExecutor();
 volatile boolean earlyStarted;
 private final AtomicInteger generation=new AtomicInteger();
 private final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).writeTimeout(10,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build();
 private final LinkedHashMap<String,Audio> cache=new LinkedHashMap<String,Audio>(8,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,Audio> e){return size()>6;}};
 private volatile WebSocket socket;
 private volatile StreamingAudio streaming;
 private volatile boolean closed;
 private volatile long clockOffsetSeconds;
 private final Object warmLock=new Object();
 private WarmSpeechSocket warm;
 private MediaPlayer player;
 private int playerVersion;
 OnlineTts(Listener listener){this(listener,false);}
 OnlineTts(Listener listener,boolean muted){this.listener=listener;this.muted=muted;}
 private static String id(){return UUID.randomUUID().toString().replace("-","");}
 private static String date(){SimpleDateFormat f=new SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date());}
 private static String xml(String value){return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;").replaceAll("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f]"," ");}
 private static String ssml(String text,String preset,double speed){
   String voice="girl".equals(preset)?"zh-CN-XiaoyiNeural":"zh-CN-XiaoxiaoNeural";
   int rate=(int)Math.round((Math.max(.85,Math.min(1.3,speed))-1)*100)+(preset.equals("gentle")?-4:0),pitch=preset.equals("girl")?4:preset.equals("soft")?3:0;
   if(text.length()<70&&(text.contains("慢慢")||text.contains("歇一会")||text.contains("没关系")||text.contains("晚安")))rate-=4;
   return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'><voice name='"+voice+"'><prosody pitch='+"+pitch+"Hz' rate='"+(rate>=0?"+":"")+rate+"%' volume='+0%'>"+xml(text)+"</prosody></voice></speak>";
 }
 private Request request(){
   String url="wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken="+EdgeToken.TOKEN+"&ConnectionId="+id()+"&Sec-MS-GEC="+EdgeToken.generate(System.currentTimeMillis()/1000+clockOffsetSeconds)+"&Sec-MS-GEC-Version=2-143.0.3650.75";
   return new Request.Builder().url(url).header("Origin","chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold").header("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0").header("Cookie","muid="+id().toUpperCase(Locale.ROOT)+";").header("Pragma","no-cache").header("Cache-Control","no-cache").build();
 }
 /** Hide the handshake behind model response time; expire unused connections after 8 s. */
 void prepare(){
   synchronized(warmLock){
     if(closed||warm!=null)return;
     WarmSpeechSocket next=new WarmSpeechSocket();warm=next;
     next.bind(client.newWebSocket(request(),next));
     ui.postDelayed(()->{synchronized(warmLock){if(warm==next){warm=null;next.cancel();}}},8000);
   }
 }
 private WebSocket takeWarm(WebSocketListener target){
   synchronized(warmLock){WarmSpeechSocket next=warm;warm=null;return next==null?null:next.claim(target);}
 }
 private Audio fetch(String text,String preset,double speed,int version,java.util.function.Consumer<MediaDataSource> startStreaming)throws Exception {
   String key=preset+"/"+speed+"/"+text;Audio cached=cache.get(key);if(cached!=null){if(startStreaming!=null){StreamingAudio source=new StreamingAudio();source.append(cached.bytes,0,cached.bytes.length);source.end();streaming=source;startStreaming.accept(source);}return cached;}
   for(int attempt=0;attempt<2;attempt++){
     final CountDownLatch done=new CountDownLatch(1);final ByteArrayOutputStream bytes=new ByteArrayOutputStream();final Throwable[] failure={null};final long started=SystemClock.elapsedRealtime();final long[] first={-1};final boolean[] clockAdjusted={false};final StreamingAudio source=new StreamingAudio();if(startStreaming!=null)streaming=source;final boolean[] startedPlayback={false},turnEnded={false};
     WebSocketListener callbacks=new WebSocketListener(){
       @Override public void onOpen(WebSocket ws,Response response){
         if(closed||version!=generation.get()){ws.cancel();done.countDown();return;}
         ws.send("X-Timestamp:"+date()+"\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n");
         ws.send("X-RequestId:"+id()+"\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:"+date()+"Z\r\nPath:ssml\r\n\r\n"+ssml(text,preset,speed));
       }
       @Override public void onMessage(WebSocket ws,String value){if(value.contains("Path:turn.end")){turnEnded[0]=true;source.end();ws.close(1000,"complete");done.countDown();}}
       @Override public void onMessage(WebSocket ws,ByteString value){
         byte[] data=value.toByteArray();if(data.length<2)return;int length=((data[0]&255)<<8)|(data[1]&255),start=length+2;if(start>data.length){failure[0]=new IOException("Malformed speech frame");ws.cancel();done.countDown();return;}
         String headers=new String(data,2,length,StandardCharsets.UTF_8);if(!headers.contains("Path:audio"))return;if(data.length==start)return;
         if(bytes.size()+data.length-start>3000000){failure[0]=new IOException("Speech audio limit");ws.cancel();done.countDown();return;}
         if(first[0]<0)first[0]=SystemClock.elapsedRealtime()-started;bytes.write(data,start,data.length-start);
         try{source.append(data,start,data.length-start);if(startStreaming!=null&&!startedPlayback[0]&&bytes.size()>=720){startedPlayback[0]=true;startStreaming.accept(source);}}catch(IOException e){failure[0]=e;source.cancel();ws.cancel();done.countDown();}
       }
       @Override public void onFailure(WebSocket ws,Throwable error,Response response){
         if(response!=null&&response.code()==403){String serverDate=response.header("Date");if(serverDate!=null)try{SimpleDateFormat format=new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",Locale.US);clockOffsetSeconds=(format.parse(serverDate).getTime()-System.currentTimeMillis())/1000;clockAdjusted[0]=true;}catch(Exception ignored){}}
         source.cancel();failure[0]=new IOException(response==null?"Online speech connection failed":"Online speech HTTP "+response.code());done.countDown();
       }
       @Override public void onClosed(WebSocket ws,int code,String reason){if(!turnEnded[0]){failure[0]=new IOException("Speech stream ended early");source.cancel();}else source.end();done.countDown();}
     };
     WebSocket current=takeWarm(callbacks);boolean usedWarm=current!=null;
     if(current==null)current=client.newWebSocket(request(),callbacks);
     socket=current;if(closed||version!=generation.get()){current.cancel();throw new CancellationException();}
     boolean ended=done.await(25,TimeUnit.SECONDS);if(!ended)current.cancel();if(socket==current)socket=null;
     if(closed||version!=generation.get())throw new CancellationException();
     if(clockAdjusted[0]&&attempt==0&&bytes.size()==0)continue;
     // An idle speculative connection may have been closed by the service. Retry cold once.
     if(usedWarm&&attempt==0&&ended&&failure[0]!=null&&bytes.size()==0)continue;
     if(!ended){source.cancel();throw new SocketTimeoutException();}if(failure[0]!=null)throw new IOException(failure[0]);if(bytes.size()<500)throw new IOException("No speech audio");source.end();
     if(startStreaming!=null&&!startedPlayback[0]){startedPlayback[0]=true;startStreaming.accept(source);}
     Audio audio=new Audio(bytes.toByteArray(),first[0],SystemClock.elapsedRealtime()-started);if(audio.bytes.length<1000000)cache.put(key,audio);return audio;
   }
   throw new IOException("Online speech unavailable");
 }
 void speak(String text,String preset,double speed,String speechId){
   stop();if(closed||text==null||text.trim().isEmpty()||text.length()>1200){listener.event("error",speechId,0);return;}int version=generation.get();listener.event("preparing",speechId,0);
   worker.execute(()->{try{fetch(text,preset,speed,version,source->playEarly(source,speechId,version));}catch(CancellationException ignored){}catch(Exception error){if(!closed&&version==generation.get())listener.event("error",speechId,0);}});
 }
 void prime(String text,String preset,double speed){
   if(closed||text==null||text.trim().isEmpty()||text.length()>1200)return;
   final int version=generation.get();
   worker.execute(()->{
     if(closed||version!=generation.get())return;
     try{fetch(text,preset,speed,version,null);}catch(Exception ignored){}
   });
 }
 private void playEarly(MediaDataSource source,String id,int version){
   if(closed||version!=generation.get())return;
   decode.execute(()->{
     if(closed||version!=generation.get())return;
     final boolean[] played={false};
     try{
       EarlySpeechPlayer.run(source,muted,()->!closed&&version==generation.get(),()->{
         played[0]=true;earlyStarted=true;
         if(!closed&&version==generation.get())listener.event("start",id,0);
       },rms->{
         if(!closed&&version==generation.get()&&id.startsWith("mobile-call-"))listener.event("level",id,rms);
       });
       if(!closed&&version==generation.get())listener.event("end",id,0);
     }catch(Exception failure){
       if(closed||version!=generation.get())return;
       if(played[0])listener.event("error",id,0);
       else ui.post(()->play(source,id,version));
     }
   });
 }
 private void play(MediaDataSource source,String id,int version){
   if(closed||version!=generation.get())return;
   try{
     MediaPlayer media=new MediaPlayer();player=media;playerVersion=version;media.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());if(muted)media.setVolume(0,0);
     media.setDataSource(source);
     media.setOnPreparedListener(p->{if(closed||version!=generation.get()){release(p);return;}p.start();listener.event("start",id,0);});
     media.setOnCompletionListener(p->{if(version==generation.get()&&!closed)listener.event("end",id,0);release(p);});
     media.setOnErrorListener((p,w,e)->{if(version==generation.get()&&!closed)listener.event("error",id,0);release(p);return true;});media.prepareAsync();
   }catch(Exception error){if(version==generation.get()&&!closed)listener.event("error",id,0);}
 }
 private void release(MediaPlayer value){if(player==value)player=null;try{value.release();}catch(Exception ignored){}}
 void stop(){int cancelledBefore=generation.incrementAndGet();StreamingAudio source=streaming;if(source!=null)source.cancel();WebSocket ws=socket;if(ws!=null)ws.cancel();ui.post(()->{if(player!=null&&playerVersion<cancelledBefore)release(player);});}
 Future<JSONObject> benchmark(){return worker.submit(()->{int version=generation.get();Audio audio=fetch("你好，我是灵犀。今天也陪你慢慢聊。","girl",1.0,version,null);JSONObject result=new JSONObject();result.put("firstAudioMs",audio.firstMs);result.put("completeMs",audio.totalMs);result.put("audioBytes",audio.bytes.length);return result;});}
 void close(){closed=true;stop();synchronized(warmLock){if(warm!=null){warm.cancel();warm=null;}}worker.shutdownNow();decode.shutdownNow();client.dispatcher().cancelAll();client.connectionPool().evictAll();}
}
