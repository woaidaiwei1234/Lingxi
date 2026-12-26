package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
/** Verifies durable memory round-trip and that chat prompt path accepts memory budget. */
public final class MemorySmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){
  Bundle output=new Bundle();ApiEngine api=null;
  try{
   MemoryStore store=new MemoryStore(getTargetContext());
   if(!store.clear())throw new Exception("clear failed");
   JSONObject blob=new JSONObject().put("v",3).put("autoMemory",true)
    .put("memory",new JSONObject().put("name","测测").put("preferences","回答短一点"))
    .put("facts",new JSONArray().put(new JSONObject().put("id","f1").put("text","喜欢喝茶").put("source","manual").put("at",1)))
    .put("digest","最近在忙项目；喜欢喝茶");
   if(!store.save(blob.toString()))throw new Exception("save failed");
   String loaded=store.load();
   JSONObject again=new JSONObject(loaded);
   if(!"测测".equals(again.getJSONObject("memory").optString("name")))throw new Exception("name missing");
   if(again.getJSONArray("facts").length()!=1)throw new Exception("facts missing");
   if(!again.optString("digest").contains("喜欢喝茶"))throw new Exception("digest missing");
   api=new ApiEngine(getTargetContext());
   String memoryPayload=new JSONObject().put("name","测测").put("preferences","回答短一点").put("digest","最近在忙项目").put("facts",new JSONArray().put("喜欢喝茶")).toString();
   if(memoryPayload.length()>1200)throw new Exception("payload too large for test");
   // Dry-run message build via connect-local + chat with marker memory (local may be slow; still validates path)
   ApiEngine.Result connect=api.handle("connect",new JSONObject().put("provider","local").toString());
   if(connect.status!=200)throw new Exception("local connect "+connect.status+":"+connect.body.optString("error"));
   JSONObject chatBody=new JSONObject().put("character","cyannyan")
    .put("memory",memoryPayload)
    .put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content","用中文一句话说明你记得我喜欢什么，不超过20字。")));
   ApiEngine.Result chat=api.handle("chat",chatBody.toString());
   if(chat.status!=200)throw new Exception("chat "+chat.status+":"+chat.body.optString("error"));
   String reply=chat.body.optString("reply","");
   output.putString("result",new JSONObject().put("stored",true).put("reply",reply).put("memoryChars",memoryPayload.length()).toString());
   store.clear();
   finish(0,output);
  }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
  finally{if(api!=null)api.close();}
 }
}
