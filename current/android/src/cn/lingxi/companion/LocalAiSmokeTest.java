package cn.lingxi.companion;
import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
/** Local llama-server connect + short Chinese chat; restores prior provider prefs. */
public final class LocalAiSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){
  Bundle output=new Bundle();ApiEngine api=null;
  SharedPreferences prefs=getTargetContext().getSharedPreferences("lingxi-ai",0);
  String oldProvider=prefs.getString("provider","deepseek");
  String oldModel=prefs.getString("model","deepseek-flash");
  boolean oldLocal=prefs.getBoolean("localReady",false);
  try{
   api=new ApiEngine(getTargetContext());
   ApiEngine.Result connect=api.handle("connect",new JSONObject().put("provider","local").toString());
   if(connect.status!=200)throw new Exception("local connect "+connect.status+":"+connect.body.optString("error"));
   JSONObject chatBody=new JSONObject().put("character","cyannyan").put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content","用中文简短说你好，不超过15字。")));
   long before=android.os.SystemClock.elapsedRealtime();
   ApiEngine.Result chat=api.handle("chat",chatBody.toString());
   long ms=android.os.SystemClock.elapsedRealtime()-before;
   if(chat.status!=200)throw new Exception("local chat "+chat.status+":"+chat.body.optString("error"));
   String reply=chat.body.optString("reply","");
   if(reply.isEmpty())throw new Exception("empty local reply");
   ApiEngine.Result status=api.handle("status","{}");
   output.putString("result",new JSONObject().put("provider",status.body.optString("provider")).put("active",status.body.optString("active")).put("version",status.body.optString("version")).put("chatMs",ms).put("reply",reply).toString());
   finish(0,output);
  }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
  finally{
   prefs.edit().putString("provider",oldProvider).putString("model",oldModel).putBoolean("localReady",oldLocal).commit();
   if(api!=null)api.close();
  }
 }
}