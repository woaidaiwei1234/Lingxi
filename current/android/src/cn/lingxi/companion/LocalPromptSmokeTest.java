package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
/** Asserts local promptLocal cards are much shorter than cloud prompts (TTFT). */
public final class LocalPromptSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){
  Bundle output=new Bundle();ApiEngine api=null;
  try{
   ByteArrayOutputStream buf=new ByteArrayOutputStream();
   try(InputStream in=getTargetContext().getAssets().open("private/character-runtime.json")){
    byte[] chunk=new byte[4096];int n;while((n=in.read(chunk))>0)buf.write(chunk,0,n);
   }
   JSONObject chars=new JSONObject(new String(buf.toByteArray(),"UTF-8"));
   JSONArray summary=new JSONArray();
   java.util.Iterator<String> it=chars.keys();
   while(it.hasNext()){
    String id=it.next();
    JSONObject card=chars.getJSONObject(id);
    if(!card.has("promptLocal"))throw new Exception(id+" missing promptLocal");
    String cloud=card.getString("prompt");
    String local=card.getString("promptLocal");
    if(local.length()<40)throw new Exception(id+" local too short");
    if(local.length()>900)throw new Exception(id+" local too long: "+local.length());
    if(local.length()>=(int)(cloud.length()*0.55))throw new Exception(id+" not slim enough: "+local.length()+"/"+cloud.length());
    summary.put(new JSONObject().put("id",id).put("cloud",cloud.length()).put("local",local.length()));
   }
   api=new ApiEngine(getTargetContext());
   JSONObject report=api.promptLengthReport();
   // Live chat path must still accept local connect (health) without throwing on prompt build.
   ApiEngine.Result connect=api.handle("connect",new JSONObject().put("provider","local").toString());
   if(connect.status!=200)throw new Exception("local connect "+connect.status+":"+connect.body.optString("error"));
   ApiEngine.Result chat=api.handle("chat",new JSONObject().put("character","cyannyan").put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content","用中文说你好，不超过10字。"))).toString());
   if(chat.status!=200)throw new Exception("local chat "+chat.status+":"+chat.body.optString("error"));
   String reply=chat.body.optString("reply","");
   if(reply.isEmpty())throw new Exception("empty reply");
   output.putString("result",new JSONObject().put("prompts",summary).put("engine",report).put("reply",reply).put("version","0.5.2").toString());
   finish(0,output);
  }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
  finally{if(api!=null)api.close();}
 }
}