package cn.lingxi.companion;
import android.content.Context;
import org.json.JSONObject;

final class AppVersion { static String name(Context c){return "fixture";} }
final class CredentialStore {
    private final Context app;
    CredentialStore(Context context){app=context;}
    String get(String name){return app.credentials.getOrDefault(name,"");}
    void put(String name,String value){app.credentials.put(name,value);}
    String mode(String name){return "memory-only";}
}
final class IotClient {
    IotClient(Context c){}
    static boolean maybeControl(String s){return false;}
    JSONObject overview(ApiEngine.Call call){throw new AssertionError("unexpected device probe");}
    JSONObject control(String text,String ticket,ApiEngine.Call call){throw new AssertionError("unexpected device action");}
}
final class HomeAssistantClient {
    HomeAssistantClient(CredentialStore config){}
    ApiEngine.Result handle(String path,JSONObject body,ApiEngine.Call call){throw new AssertionError("unexpected home action");}
}
final class PhoneActionExecutor {
    PhoneActionExecutor(Context c){}
    void attachWindow(android.view.Window w){}
    JSONObject execute(JSONObject json){throw new AssertionError("unexpected phone action");}
}
