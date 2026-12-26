package android.content;
import java.util.HashMap;
import java.util.Map;

/** In-memory app preferences, shared across simulated process restarts. */
public final class SharedPreferences {
    private final Map<String,Object> data=new HashMap<>();
    public String getString(String key,String fallback){return (String)data.getOrDefault(key,fallback);}
    public boolean getBoolean(String key,boolean fallback){return (Boolean)data.getOrDefault(key,fallback);}
    public Editor edit(){return new Editor();}
    public final class Editor {
        private final Map<String,Object> patch=new HashMap<>();
        public Editor putString(String key,String value){patch.put(key,value);return this;}
        public Editor putBoolean(String key,boolean value){patch.put(key,value);return this;}
        public void apply(){data.putAll(patch);}
    }
}
