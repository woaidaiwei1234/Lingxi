package cn.lingxi.companion;
import java.util.concurrent.Future;
/** External voice services are endpoints. MobileCall, OfflineAsr, speech
 * gating, PCM audio, SpeechQueue and the API request stack all run as built. */
final class SpeechSettings {
    String mode(){return "offline";}
    boolean configured(){return false;}
    boolean fallback(){return true;}
}
final class SpeechOutput {
    String id="",text="";
    void prepare(){}
    void prime(String text,String profile,double speed,String id){}
    void speak(String text,String profile,double speed,String token){this.id=token;this.text=text;}
    void stop(){id="";text="";}
}
final class CloudFirstAsr {
    static final class CancellationScope {
        void cancel(){}
        void check(){}
        void bindFallback(Future<?> task){}
        void unbindFallback(Future<?> task){}
    }
    String transcribe(byte[] pcm,CancellationScope scope){throw new AssertionError("unexpected network audio");}
}
