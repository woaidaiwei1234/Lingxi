package cn.lingxi.companion;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Fully drains PCM chunks, distinguishing cancellation from an unusable audio device. */
final class PcmWriter {
    interface Sink {int write(short[] samples,int offset,int length);}
    interface Progress {void wrote(int offset,int length);}
    static boolean write(short[] samples,Sink sink,BooleanSupplier cancelled,Progress progress)throws IOException {
        for(int offset=0;offset<samples.length;){
            if(cancelled.getAsBoolean())return false;
            int requested=Math.min(2048,samples.length-offset),count;
            try{count=sink.write(samples,offset,requested);}catch(RuntimeException failure){if(cancelled.getAsBoolean())return false;throw new IOException("Audio output unavailable",failure);}
            if(cancelled.getAsBoolean())return false;
            if(count<=0||count>requested)throw new IOException("Audio output write failed: "+count);
            progress.wrote(offset,count);offset+=count;
        }
        return true;
    }
}
