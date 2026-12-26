package android.media;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
/** Synthetic signed 16-bit frames, one input queue per audio capture. */
public final class AudioRecord {
    public static final int STATE_INITIALIZED=1,RECORDSTATE_RECORDING=3;
    public static volatile AudioRecord current;
    public final AtomicInteger count=new AtomicInteger();
    private final BlockingQueue<Integer> frames=new LinkedBlockingQueue<>();
    private volatile boolean open;
    public AudioRecord(int source,int rate,int channel,int encoding,int buffer){}
    public static int getMinBufferSize(int rate,int channel,int encoding){return 1024;}
    public int getState(){return STATE_INITIALIZED;}
    public int getRecordingState(){return open?RECORDSTATE_RECORDING:0;}
    public int getAudioSessionId(){return 1;}
    public void startRecording(){open=true;current=this;}
    public void feed(int amplitude,int n){for(int i=0;i<n;i++)frames.add(amplitude);}
    public int read(byte[] data,int offset,int len){
        try{
            int sample=frames.take(); if(!open)return -1;
            for(int i=offset;i<offset+len;i+=2){data[i]=(byte)sample;data[i+1]=(byte)(sample>>8);}
            count.incrementAndGet();return len;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return -1;}
    }
    public void stop(){open=false;frames.offer(0);}
    public void release(){if(current==this)current=null;}
}
