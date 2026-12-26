package cn.lingxi.companion;
import android.content.Context;
import java.io.IOException;
import org.json.*;

public final class RouteTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static final String PRO="deepseek-v4-pro", FLASH="deepseek-flash";
    static int failures;
    interface Case {void run()throws Exception;}
    static void test(String label,Case body) {
        Wire.status=200;Wire.localOk=true; Wire.cloud.clear(); Wire.local.clear();
        try{body.run();System.out.println("PASS "+label);}
        catch(Exception|AssertionError e){failures++;System.err.println("FAIL "+label+": "+e);}
    }
    static ApiEngine start(Context ctx)throws Exception{return new ApiEngine(ctx,Wire::new);}
    static void connect(ApiEngine e,String provider,String model)throws Exception{
        JSONObject body=new JSONObject().put("provider",provider).put("remember",true);
        if("deepseek".equals(provider))body.put("key","test-fixture-only");
        if(model!=null)body.put("model",model);
        ApiEngine.Result r=e.handle("connect",body.toString());
        check(r.status==200,"connect "+provider+" returned "+r.status);
    }
    static void dial(ApiEngine e,String expected)throws Exception{
        JSONObject setup=e.callConfiguration("oliya");
        ApiEngine.Result r=e.mobileReply(new ApiEngine.Call(),"oliya",setup,new JSONArray(),"你好");
        check(r.status==200,"call rejected");
        JSONObject payload=Wire.cloud.remove();
        check(expected.equals(payload.getString("model")),"wrong voice model "+payload.getString("model"));
        check(!setup.toString().contains("test-fixture-only"),"credential in call config");
    }
    static String chat(){
        return new JSONObject().put("character","oliya").put("messages",new JSONArray()
            .put(new JSONObject().put("role","user").put("content","今天的心情如何"))).toString();
    }
    public static void main(String[] args)throws Exception{
        Wire.install();
        for(String mode:new String[]{"local","auto"}){
            test(mode+" preserves selected cloud model for calls across restarts",()->{
                Context ctx=new Context(args[0]);ApiEngine e=start(ctx);
                connect(e,"deepseek",PRO); Wire.cloud.clear();
                connect(e,mode,FLASH);
                check("lingxi-local".equals(Wire.local.remove().getString("model")),"local model");
                dial(e,PRO);
                e.close();e=start(ctx);dial(e,PRO);
                check("local".equals(e.handle("status","{}").body.getString("active")),"active chat route changed");
                e.close();
            });
        }
        test("auto local outage uses previous cloud selection",()->{
            Context ctx=new Context(args[0]);ApiEngine e=start(ctx);
            connect(e,"deepseek",PRO);Wire.cloud.clear();connect(e,"auto",null);Wire.localOk=false;
            check(e.handle("chat",chat()).status==200,"no fallback");
            check(PRO.equals(Wire.cloud.remove().getString("model")),"local id leaked into cloud fallback");
        });
        test("legacy local model preference does not poison a call",()->{
            Context ctx=new Context(args[0]);ctx.credentials.put("deepseek","test-fixture-only");
            ctx.getSharedPreferences("lingxi-ai",0).edit().putString("model","lingxi-local")
                .putString("provider","local").putBoolean("localReady",true).apply();
            dial(start(ctx),FLASH);
        });
        test("pure local loss never sends conversation to cloud",()->{
            ApiEngine e=start(new Context(args[0]));connect(e,"deepseek",FLASH);Wire.cloud.clear();
            connect(e,"local",null);Wire.localOk=false;
            check(e.handle("chat",chat()).status!=200,"local loss not surfaced");check(Wire.cloud.isEmpty(),"cloud send");
        });
        test("new phone call excludes local context unless specifically included",()->{
            for(String provider:new String[]{"local","auto","deepseek"}){
                ApiEngine e=start(new Context(args[0]));connect(e,"deepseek",FLASH);
                if(!"deepseek".equals(provider))connect(e,provider,null);
                JSONObject raw=new JSONObject().put("memory","fixture-memory").put("messages",new JSONArray()
                    .put(new JSONObject().put("role","user").put("content","fixture-history")));
                for(int choice:new int[]{-1,0,1}){
                    if(choice>=0)raw.put("include_context",choice==1);
                    boolean allowed=choice==1||choice==-1&&"deepseek".equals(provider);
                    JSONObject cfg=e.callConfiguration("oliya",raw);
                    Wire.cloud.clear();
                    e.mobileReply(new ApiEngine.Call(),"oliya",cfg,cfg.getJSONArray("history"),"current");
                    String body=Wire.cloud.remove().toString();
                    check(body.contains("current"),"current turn missing");
                    check(allowed==body.contains("fixture-history"),provider+" sent incorrect history");
                    check(allowed==body.contains("fixture-memory"),provider+" sent incorrect memory");
                }
            }
        });
        test("native pre-call history is capped at the advertised six messages",()->{
            ApiEngine e=start(new Context(args[0]));connect(e,"deepseek",FLASH);
            JSONArray rows=new JSONArray();
            for(int i=0;i<10;i++)rows.put(new JSONObject().put("role",i%2==0?"user":"assistant").put("content","prior-"+i));
            JSONObject cfg=e.callConfiguration("oliya",new JSONObject().put("include_context",true).put("messages",rows));
            JSONArray kept=cfg.getJSONArray("history");
            check(kept.length()==6&&"prior-4".equals(kept.getJSONObject(0).getString("content")),"wrong pre-call limit");
        });
        test("first auto setup validates an explicit cloud key and retains local chat",()->{
            Context ctx=new Context(args[0]);ApiEngine e=start(ctx);
            JSONObject input=new JSONObject().put("key","mock-user-token").put("provider","auto").put("remember",true).put("model",PRO);
            ApiEngine.Result r=e.handle("connect",input.toString());
            check(r.status==200&&Wire.cloud.size()==1&&Wire.local.size()==1,"new key silently ignored");
            check("local".equals(r.body.optString("active"))&&PRO.equals(r.body.optString("cloudModel")),"wrong selected model");
            check(!Wire.local.remove().toString().contains("mock-user-token"),"cloud key passed to local model");
            check(PRO.equals(Wire.cloud.remove().optString("model")),"wrong probe");
            dial(e,PRO);e.close();e=start(ctx);dial(e,PRO);
            check(e.handle("chat",chat()).status==200&&Wire.local.size()==1&&Wire.cloud.isEmpty(),"auto failed to prefer local");
        });
        test("failed auto key replacement keeps the working connection",()->{
            Context ctx=new Context(args[0]);ApiEngine e=start(ctx);connect(e,"deepseek",PRO);Wire.cloud.clear();Wire.status=401;
            JSONObject input=new JSONObject().put("key","mock-invalid-token").put("provider","auto").put("model",FLASH);
            check(e.handle("connect",input.toString()).status!=200,"invalid key reported connected");
            check("deepseek".equals(e.handle("status","{}").body.getString("provider")),"previous route changed");
            Wire.status=200;Wire.cloud.clear();dial(e,PRO);
            check("test-fixture-only".equals(ctx.credentials.get("deepseek")),"previous key changed");
        });
        test("remember off survives auto fallback and a fresh session has no key",()->{
            Context ctx=new Context(args[0]);ApiEngine e=start(ctx);
            JSONObject input=new JSONObject().put("key","temporary-key-only").put("provider","deepseek").put("remember",false).put("model",FLASH);
            check(e.handle("connect",input.toString()).status==200,"initial session key");
            Wire.localOk=false;connect(e,"auto",null);Wire.cloud.clear();dial(e,FLASH);e.close();
            ApiEngine again=start(ctx);check(!again.handle("status","{}").body.optBoolean("remembered"),"persisted temporary key");
            try{again.callConfiguration("oliya");throw new AssertionError("temporary key survived restart");}catch(IOException expected){}
        });
        test("auto without a key or a cloud request does not probe the cloud",()->{
            ApiEngine e=start(new Context(args[0]));connect(e,"auto",FLASH);
            check(Wire.cloud.isEmpty()&&Wire.local.size()==1,"unexpected cloud test");
        });
        test("local outage during auto setup clears stale local readiness",()->{
            ApiEngine e=start(new Context(args[0]));connect(e,"deepseek",FLASH);connect(e,"local",null);
            Wire.localOk=false;connect(e,"auto",null);JSONObject state=e.handle("status","{}").body;
            check("deepseek".equals(state.optString("active"))&&!state.optBoolean("localReady"),"stale local readiness");
        });
        test("disconnect clears authorization for voice",()->{
            ApiEngine e=start(new Context(args[0]));connect(e,"deepseek",FLASH);Wire.cloud.clear();
            e.handle("disconnect","{}");try{e.callConfiguration("oliya");throw new AssertionError("call with no key");}
            catch(IOException expected){check(Wire.cloud.isEmpty(),"cloud send without credentials");}
        });
        if(failures>0) throw new AssertionError(failures+" route failure(s)");
    }
}
