package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.*;
import org.json.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
/** A fixed, short cloud conversation followed by muted online speech. */
public final class ConversationSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){Bundle output=new Bundle();ApiEngine api=null;OnlineTts tts=null;CountDownLatch done=new CountDownLatch(1);AtomicBoolean passed=new AtomicBoolean();AtomicLong start=new AtomicLong(),first=new AtomicLong();try{
  api=new ApiEngine(getTargetContext());ApiEngine.Result status=api.handle("status","{}");if(!status.body.optBoolean("connected")||!status.body.optBoolean("remembered"))throw new Exception("Saved connection not restored");
  JSONObject body=new JSONObject().put("character","cyannyan").put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content","用中文简短打个招呼，不超过15字。")));long before=SystemClock.elapsedRealtime();ApiEngine.Result chat=api.handle("chat",body.toString());long chatMs=SystemClock.elapsedRealtime()-before;
  if(chat.status!=200)throw new Exception("Cloud chat failed, status "+chat.status);String reply=chat.body.optString("reply","");if(reply.isEmpty())throw new Exception("Empty cloud reply");
  tts=new OnlineTts((state,id,level)->{if("conversation-check".equals(id)){if("start".equals(state))first.set(SystemClock.elapsedRealtime()-start.get());if("end".equals(state)||"error".equals(state)){passed.set(state.equals("end"));done.countDown();}}},true);
  start.set(SystemClock.elapsedRealtime());tts.speak(reply,"girl",1.0,"conversation-check");if(!done.await(45,TimeUnit.SECONDS)||!passed.get())throw new Exception("Generated reply voice failed");
  output.putString("result",new JSONObject().put("restoredCredential",true).put("chatMs",chatMs).put("replyChars",reply.length()).put("voiceStartMs",first.get()).put("voicePlayback","passed-muted").toString());finish(0,output);
 }catch(Exception error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}finally{if(tts!=null)tts.close();if(api!=null)api.close();}}
}
