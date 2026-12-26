package android.net;
public final class NetworkCapabilities {
    public static boolean online=true;
    public static final int NET_CAPABILITY_INTERNET=12;
    public boolean hasCapability(int value){return online;}
}
