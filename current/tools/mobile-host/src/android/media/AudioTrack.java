package android.media;
import java.util.concurrent.atomic.AtomicInteger;
public final class AudioTrack {
    public static final int MODE_STREAM=1;
    public static final AtomicInteger playing=new AtomicInteger(),starts=new AtomicInteger();
    public static volatile boolean failNextWrite,hold;
    private int written;private boolean started;
    public AudioTrack(AudioAttributes a,AudioFormat f,int size,int mode,int session){}
    public static int getMinBufferSize(int rate,int channel,int encoding){return 1024;}
    public void setVolume(float n){}
    public int write(byte[] b,int offset,int n){
        if(failNextWrite){failNextWrite=false;return -1;}
        written+=n;return n;
    }
    public void play(){started=true;starts.incrementAndGet();playing.incrementAndGet();}
    public int getPlaybackHeadPosition(){return started&&!hold?written/2:0;}
    public int getUnderrunCount(){return 0;}
    public void pause(){}public void flush(){}public void stop(){}
    public void release(){if(started)playing.decrementAndGet();}
}
