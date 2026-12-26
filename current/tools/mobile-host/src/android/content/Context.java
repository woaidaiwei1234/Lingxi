package android.content;
import java.util.*;
import java.io.*;
import java.nio.file.*;

public final class Context {
    public static final String AUDIO_SERVICE="audio",CONNECTIVITY_SERVICE="network";
    public Object getSystemService(String key){return AUDIO_SERVICE.equals(key)?new android.media.AudioManager():new android.net.ConnectivityManager();}
    public Context getApplicationContext(){return this;}
    public File getFilesDir(){return new File(".");}
    final Map<String,SharedPreferences> store=new HashMap<>();
    public final Map<String,String> credentials=new HashMap<>();
    private final Path assets;
    public Context(String source){assets=Paths.get(source);}
    public SharedPreferences getSharedPreferences(String k,int m){return store.computeIfAbsent(k,x->new SharedPreferences());}
    public Context getAssets(){return this;}
    public InputStream open(String path)throws IOException{
        if("www/audio/tororo.wav".equals(path))return new ByteArrayInputStream(new byte[60044]);
        return Files.newInputStream(assets.resolve(path));
    }
}
