package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
/** Persists a conversation digest and verifies credentials mode untouched. */
public final class DigestRestartSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){
  Bundle output=new Bundle();
  try{
   MemoryStore store=new MemoryStore(getTargetContext());
   String before=store.load();
   CredentialStore creds=new CredentialStore(getTargetContext());
   String modeBefore=creds.mode("deepseek");
   JSONObject blob=new JSONObject().put("v",3).put("autoMemory",true)
    .put("memory",new JSONObject().put("name","小测").put("preferences","回答短一点"))
    .put("facts",new JSONArray()
      .put(new JSONObject().put("id","f1").put("text","喜欢喝茶").put("source","auto").put("at",System.currentTimeMillis()))
      .put(new JSONObject().put("id","f2").put("text","职业/身份：市场运维").put("source","auto").put("at",System.currentTimeMillis())))
    .put("digest","最近在忙灵犀项目；喜欢喝茶；职业/身份：市场运维");
   if(!store.save(blob.toString()))throw new Exception("save failed");
   String loaded=store.load();
   JSONObject again=new JSONObject(loaded);
   if(!again.optString("digest").contains("灵犀项目"))throw new Exception("digest missing after save");
   if(again.getJSONArray("facts").length()<2)throw new Exception("facts missing");
   String modeAfter=creds.mode("deepseek");
   if(!modeBefore.equals(modeAfter))throw new Exception("credential mode changed");
   output.putString("result",new JSONObject()
     .put("digest",again.optString("digest"))
     .put("facts",again.getJSONArray("facts").length())
     .put("credentialMode",modeAfter)
     .put("priorBlobChars",before==null?0:before.length())
     .toString());
   finish(0,output);
  }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
 }
}
