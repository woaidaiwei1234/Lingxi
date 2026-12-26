package cn.lingxi.companion;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/** Durable companion memory mirrored from the WebView; survives WebView storage wipes better. */
final class MemoryStore {
    private static final Object LOCK=new Object();
    private static final int MAX_BLOB=48000;
    private final SharedPreferences preferences;
    MemoryStore(Context context){preferences=context.getSharedPreferences("lingxi-durable-memory",0);}
    String load(){synchronized(LOCK){String value=preferences.getString("blob","");return value==null?"":value;}}
    boolean save(String json){synchronized(LOCK){
        if(json==null)json="";
        if(json.length()>MAX_BLOB)json=json.substring(0,MAX_BLOB);
        if(json.isEmpty())return preferences.edit().remove("blob").commit();
        try{
            JSONObject root=new JSONObject(json);
            if(root.has("facts")&&!(root.get("facts") instanceof JSONArray))return false;
            return preferences.edit().putString("blob",root.toString()).commit();
        }catch(Exception error){return false;}
    }}
    boolean clear(){synchronized(LOCK){return preferences.edit().clear().commit();}}
}
