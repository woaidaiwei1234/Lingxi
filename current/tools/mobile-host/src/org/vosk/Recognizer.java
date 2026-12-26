package org.vosk;
import java.util.concurrent.atomic.AtomicInteger;
/** A 100 ms block labelled 111 yields final words, 88 yields an empty
 * endpoint, 66 yields a partial. Provides no actual speech recognition. */
public final class Recognizer implements AutoCloseable {
    public static final AtomicInteger blocks=new AtomicInteger(),endpoints=new AtomicInteger();
    private int label;
    public Recognizer(Model m,float hz){}
    public boolean acceptWaveForm(byte[] frame,int len){
        label=frame[0]&255;blocks.incrementAndGet();return label==111||label==88;
    }
    public String getResult(){
        endpoints.incrementAndGet();
        return label==111?"{\"text\":\"你 好\"}":"{\"text\":\"\"}";
    }
    public String getPartialResult(){return label==66?"{\"partial\":\"你\"}":"{}";}
    public String getFinalResult(){return "{}";}
    public void close(){}
}
