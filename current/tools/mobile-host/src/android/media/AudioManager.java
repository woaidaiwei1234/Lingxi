package android.media;
public final class AudioManager {
    public static final int AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE=4,AUDIOFOCUS_REQUEST_GRANTED=1,AUDIO_SESSION_ID_GENERATE=0;
    public int requestAudioFocus(AudioFocusRequest f){return AUDIOFOCUS_REQUEST_GRANTED;}
    public void abandonAudioFocusRequest(AudioFocusRequest f){}
}
