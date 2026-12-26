package cn.lingxi.companion;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.util.concurrent.*;
import java.util.ArrayDeque;
import android.media.audiofx.*;

/** One audio worker: capture must release before playback can start, and vice versa. */
final class PcmCallAudio {
 interface Capture {boolean frame(byte[] pcm);void committed();void error();}
 interface Played {void done();void error();default void started(){}default void progress(long played,long written,double level,int underruns){}}
 private static final byte[] END=new byte[0];
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Object lock=new Object();private final AudioManager manager;private final boolean mutedPlayback;
 private volatile AudioRecord recorder;private volatile Playback playback;private volatile int captureEpoch;private volatile boolean closed;
 private volatile CallSpeechGate captureGate;
 private AudioFocusRequest focus;
 private volatile long lastPlaybackReleased;
 private final java.util.concurrent.atomic.AtomicInteger openTracks=new java.util.concurrent.atomic.AtomicInteger();
 private static final class Playback {final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(64);volatile boolean cancelled;volatile AudioTrack track;}
 PcmCallAudio(Context context,boolean mutedPlayback){this.manager=(AudioManager)context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);this.mutedPlayback=mutedPlayback;}
 boolean focus(Runnable lost){
  focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(attributes()).setOnAudioFocusChangeListener(change->{if(change<0)lost.run();},new Handler(Looper.getMainLooper())).build();
  return manager.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
 }
 private static AudioAttributes attributes(){return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();}
 void startCapture(Capture listener){
  stopCapture();final int epoch=captureEpoch;
  worker.execute(()->{
   AudioRecord input=null;NoiseSuppressor noise=null;AcousticEchoCanceler echo=null;boolean commit=false;
   try{
    if(closed||epoch!=captureEpoch)return;
    long tailGuard=150-(SystemClock.elapsedRealtime()-lastPlaybackReleased);if(tailGuard>0)Thread.sleep(tailGuard);
    if(closed||epoch!=captureEpoch)return;
    int minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if(minimum<=0)throw new Exception();
    input=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum*2,4096));
    final CallSpeechGate gate=new CallSpeechGate();
    synchronized(lock){if(closed||epoch!=captureEpoch)return;if(input.getState()!=AudioRecord.STATE_INITIALIZED)throw new Exception();recorder=input;captureGate=gate;input.startRecording();}
    try{if(NoiseSuppressor.isAvailable()){noise=NoiseSuppressor.create(input.getAudioSessionId());if(noise!=null)noise.setEnabled(true);}if(AcousticEchoCanceler.isAvailable()){echo=AcousticEchoCanceler.create(input.getAudioSessionId());if(echo!=null)echo.setEnabled(true);}}catch(Exception unsupported){}
    byte[] data=new byte[640];int offset=0;
    while(!closed&&epoch==captureEpoch){
     int n=input.read(data,offset,data.length-offset);if(n<0){if(epoch!=captureEpoch)break;throw new Exception();}if(n==0)continue;offset+=n;if(offset<data.length)continue;offset=0;
     long level=0;for(int p=0;p<640;p+=2)level+=Math.abs((short)((data[p]&255)|(data[p+1]<<8)));boolean ended=gate.frame(level/320.0,SystemClock.elapsedRealtime());
     if(!listener.frame(data.clone()))break;
     if(ended){commit=true;break;}
    }
   }catch(Exception error){if(!closed&&epoch==captureEpoch)listener.error();}
   finally{if(noise!=null)noise.release();if(echo!=null)echo.release();if(input!=null){try{input.stop();}catch(Exception ignored){}input.release();}synchronized(lock){if(recorder==input)recorder=null;}}
   if(commit&&!closed&&epoch==captureEpoch)listener.committed();
  });
 }
 void speechEnded(){CallSpeechGate gate=captureGate;if(gate!=null)gate.speechEnded();}
 void stopCapture(){synchronized(lock){captureEpoch++;captureGate=null;AudioRecord input=recorder;if(input!=null)try{input.stop();}catch(Exception ignored){}}}
 void startPlayback(Played listener){
  stopCapture();stopPlayback();final Playback current=new Playback();playback=current;
  worker.execute(()->{
   AudioTrack output=null;
   try{
    if(closed||current.cancelled)return;
    int min=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);if(min<=0)throw new Exception();
    output=new AudioTrack(attributes(),new AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),Math.max(min,3200),AudioTrack.MODE_STREAM,AudioManager.AUDIO_SESSION_ID_GENERATE);
    openTracks.incrementAndGet();
    synchronized(lock){if(closed||current.cancelled)return;current.track=output;if(mutedPlayback)output.setVolume(0);}
    long written=0,last=SystemClock.elapsedRealtime();boolean ended=false,started=false;ArrayDeque<Envelope> levels=new ArrayDeque<>();long[] reported={0};
    while(!closed&&!current.cancelled){byte[] pcm=current.queue.poll(20,TimeUnit.MILLISECONDS);report(current,listener,written/2,levels,reported);if(pcm==null){if(SystemClock.elapsedRealtime()-last>8000)throw new Exception();continue;}last=SystemClock.elapsedRealtime();if(pcm==END){ended=true;if(!started&&written>0){output.play();started=true;listener.started();}break;}double sum=0;for(int i=0;i<pcm.length;i+=2){double v=(short)((pcm[i]&255)|(pcm[i+1]<<8))/32768.0;sum+=v*v;}levels.add(new Envelope((written+pcm.length)/2,Math.sqrt(sum/(pcm.length/2))));int at=0;while(at<pcm.length&&!current.cancelled){int n=output.write(pcm,at,pcm.length-at);if(n<=0){if(current.cancelled)break;throw new Exception();}at+=n;written+=n;if(!started&&written>=1920){output.play();started=true;listener.started();}report(current,listener,written/2,levels,reported);}}
    long deadline=SystemClock.elapsedRealtime()+3000;
    while(ended&&!closed&&!current.cancelled&&(output.getPlaybackHeadPosition()&0xffffffffL)<written/2&&SystemClock.elapsedRealtime()<deadline){report(current,listener,written/2,levels,reported);Thread.sleep(10);}
    if(ended&&!closed&&!current.cancelled){if((output.getPlaybackHeadPosition()&0xffffffffL)<written/2)throw new Exception();listener.done();}
   }catch(Exception error){if(!closed&&!current.cancelled)listener.error();}
   finally{if(output!=null){try{output.pause();output.flush();output.stop();}catch(Exception ignored){}output.release();lastPlaybackReleased=SystemClock.elapsedRealtime();openTracks.decrementAndGet();}synchronized(lock){current.track=null;if(playback==current)playback=null;}}
  });
 }
 private static final class Envelope {final long end;final double level;Envelope(long end,double level){this.end=end;this.level=level;}}
 private void report(Playback current,Played listener,long written,ArrayDeque<Envelope> levels,long[] reported){long now=SystemClock.elapsedRealtime();if(current.cancelled||current.track==null||now-reported[0]<50)return;reported[0]=now;long played=current.track.getPlaybackHeadPosition()&0xffffffffL;while(!levels.isEmpty()&&levels.peek().end<=played)levels.remove();double level=played==0||played>=written||levels.isEmpty()?0:levels.peek().level;listener.progress(played,written,level,current.track.getUnderrunCount());}
 boolean offer(byte[] pcm){Playback current=playback;return current!=null&&!current.cancelled&&current.queue.offer(pcm);}
 boolean endPlayback(){Playback current=playback;return current!=null&&!current.cancelled&&current.queue.offer(END);}
 void stopPlayback(){synchronized(lock){Playback current=playback;if(current==null)return;playback=null;current.cancelled=true;current.queue.clear();current.queue.offer(END);if(current.track!=null)try{current.track.pause();current.track.flush();current.track.stop();}catch(Exception ignored){}}}
 void stop(){stopCapture();stopPlayback();AudioFocusRequest old=focus;focus=null;if(old!=null)manager.abandonAudioFocusRequest(old);}
 boolean captureOpen(){return recorder!=null;}
 boolean playbackOpen(){return openTracks.get()>0;}
 void close(){closed=true;stop();worker.shutdownNow();}
}
