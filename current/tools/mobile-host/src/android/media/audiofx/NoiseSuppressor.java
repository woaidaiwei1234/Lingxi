package android.media.audiofx;
public final class NoiseSuppressor {
    public static boolean isAvailable(){return false;}
    public static NoiseSuppressor create(int session){return null;}
    public void setEnabled(boolean enabled){}
    public void release(){}
}
