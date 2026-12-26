package android.media;
import android.os.Handler;
import java.util.function.IntConsumer;
public final class AudioFocusRequest {
    public static final class Builder {
        public Builder(int kind){}
        public Builder setAudioAttributes(AudioAttributes a){return this;}
        public Builder setOnAudioFocusChangeListener(IntConsumer cb,Handler h){return this;}
        public AudioFocusRequest build(){return new AudioFocusRequest();}
    }
}
