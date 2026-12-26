package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;
/** Writes only a fixed non-secret storage probe; never reads user credentials. */
public final class CredentialSmokeTest extends Instrumentation {
 @Override public void onCreate(Bundle args){super.onCreate(args);start();}
 @Override public void onStart(){Bundle out=new Bundle();CredentialStore store=new CredentialStore(getTargetContext());try{
  store.put("storage-probe","fixed-non-secret-probe");if(!"fixed-non-secret-probe".equals(store.get("storage-probe")))throw new Exception("round-trip mismatch");out.putString("result","Encrypted credential probe passed");finish(0,out);
 }catch(Exception e){StringBuilder message=new StringBuilder();for(Throwable t=e;t!=null;t=t.getCause()){message.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("; ");}out.putString("error",message.toString());finish(1,out);}finally{try{store.put("storage-probe","");}catch(Exception ignored){}}}
}
