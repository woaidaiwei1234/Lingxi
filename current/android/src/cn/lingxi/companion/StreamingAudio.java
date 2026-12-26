package cn.lingxi.companion;
import android.media.MediaDataSource;
import java.io.IOException;
import java.util.Arrays;
/** Bounded in-memory MP3 source; readers wait for network bytes instead of a file. */
final class StreamingAudio extends MediaDataSource {
 private byte[] bytes=new byte[65536];private int length;private boolean ended,cancelled;
 synchronized void append(byte[] data,int offset,int size)throws IOException{
   if(cancelled)return;if(length+size>3000000)throw new IOException("Speech buffer limit");
   if(length+size>bytes.length)bytes=Arrays.copyOf(bytes,Math.min(3000000,Math.max(length+size,bytes.length*2)));
   System.arraycopy(data,offset,bytes,length,size);length+=size;notifyAll();
 }
 synchronized void end(){ended=true;notifyAll();}
 synchronized void cancel(){cancelled=true;notifyAll();}
 synchronized byte[] complete(){return Arrays.copyOf(bytes,length);}
 @Override public synchronized int readAt(long position,byte[] target,int offset,int size)throws IOException{
   if(position<0||position>3000000)throw new IOException("Speech read position");if(size==0)return 0;long deadline=System.currentTimeMillis()+30000;
   while(position>=length&&!ended&&!cancelled){long left=deadline-System.currentTimeMillis();if(left<=0)throw new IOException("Speech stream timeout");try{wait(Math.min(1000,left));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Speech stream cancelled");}}
   if(cancelled||position>=length)return -1;int n=Math.min(size,length-(int)position);System.arraycopy(bytes,(int)position,target,offset,n);return n;
 }
 @Override public synchronized long getSize(){return ended?length:-1;}
 @Override public void close(){cancel();}
}
