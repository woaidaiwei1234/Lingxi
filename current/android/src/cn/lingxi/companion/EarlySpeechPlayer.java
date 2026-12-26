package cn.lingxi.companion;
import android.media.*;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Decode complete MPEG-2 Layer III frames directly. MediaPlayer is the pre-start fallback. */
final class EarlySpeechPlayer {
    static int frameBytes(byte[] frame){
        if((frame[0]&255)!=255||(frame[1]&254)!=0xf2||(frame[2]&252)!=0x64||(frame[3]&192)!=192)return -1;
        return 144+((frame[2]>>1)&1); // 48 kb/s, 24 kHz, 576 mono samples
    }
    static int read(MediaDataSource src,long offset,byte[] frame,int from,int to)throws IOException{
        while(from<to){
            int n=src.readAt(offset+from,frame,from,to-from);
            if(n<=0)break;
            from+=n;
        }
        return from;
    }
    static void run(MediaDataSource src,boolean muted,BooleanSupplier live,Runnable started,java.util.function.DoubleConsumer envelope)throws Exception{
        MediaCodec codec=MediaCodec.createDecoderByType("audio/mpeg");
        AudioTrack track=null;
        try{
            codec.configure(MediaFormat.createAudioFormat("audio/mpeg",24000,1),null,null,0);
            codec.start();
            int min=AudioTrack.getMinBufferSize(24000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IOException("no output");
            track=new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),Math.max(min,11520),AudioTrack.MODE_STREAM,AudioManager.AUDIO_SESSION_ID_GENERATE);
            if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("output");
            if(muted&&track.setVolume(0)!=AudioTrack.SUCCESS)throw new IOException("mute");
            byte[] frame=new byte[145];
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean eof=false,playing=false;
            long pos=0,pts=0,written=0,progress=SystemClock.elapsedRealtime(),nextLevel=0;
            while(live.getAsBoolean()){
                if(SystemClock.elapsedRealtime()-progress>5000)throw new IOException("decoder timeout");
                if(!eof){
                    int i=codec.dequeueInputBuffer(2000);
                    if(i>=0){
                        int count=read(src,pos,frame,0,4);
                        if(!live.getAsBoolean())return;
                        if(count==0){
                            codec.queueInputBuffer(i,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            eof=true;
                        }else{
                            int size=frameBytes(frame);
                            if(count!=4||size<0||read(src,pos,frame,4,size)!=size)throw new IOException("unexpected frame");
                            ByteBuffer input=codec.getInputBuffer(i);input.clear();input.put(frame,0,size);
                            codec.queueInputBuffer(i,0,size,pts,0);pos+=size;pts+=24000;
                        }
                        progress=SystemClock.elapsedRealtime();
                    }
                }
                int o=codec.dequeueOutputBuffer(info,eof?10000:2500);
                if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat fmt=codec.getOutputFormat();
                    if(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)!=24000||fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)!=1
                       ||fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)&&fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)!=AudioFormat.ENCODING_PCM_16BIT)
                        throw new IOException("unexpected PCM");
                }
                if(o<0)continue;
                boolean last=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                if(info.size>0){
                    ByteBuffer out=codec.getOutputBuffer(o);
                    out.position(info.offset);out.limit(info.offset+info.size);
                    if(playing&&written>=nextLevel){
                        ByteBuffer samples=out.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
                        double sum=0;int count=samples.remaining()/2;
                        for(int i=0;i<count;i++){double v=samples.getShort()/32768.0;sum+=v*v;}
                        if(count>0)envelope.accept(Math.sqrt(sum/count));
                        nextLevel=written+2400;
                    }
                    while(out.hasRemaining()&&live.getAsBoolean()){
                        int n=track.write(out,out.remaining(),AudioTrack.WRITE_NON_BLOCKING);
                        if(n<0)throw new IOException("track write");
                        if(n==0){
                            if(SystemClock.elapsedRealtime()-progress>3000)throw new IOException("stalled");
                            SystemClock.sleep(4);continue;
                        }
                        written+=n;progress=SystemClock.elapsedRealtime();
                    }
                }
                codec.releaseOutputBuffer(o,false);
                if(!live.getAsBoolean())return;
                if(!playing&&written>0&&(written>=4608||last)){
                    track.play();playing=true;started.run();
                }
                if(last)break;
            }
            if(!live.getAsBoolean())return;
            if(!playing)throw new IOException("empty audio");
            long limit=SystemClock.elapsedRealtime()+2400;
            while(live.getAsBoolean()&&track.getPlaybackHeadPosition()<written/2){
                if(SystemClock.elapsedRealtime()>limit)throw new IOException("track drain");
                SystemClock.sleep(8);
            }
        }finally{
            if(track!=null){try{track.pause();track.flush();}catch(Exception ignored){}track.release();}
            codec.release();
        }
    }
}
