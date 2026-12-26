package cn.lingxi.companion;

import android.app.Instrumentation;
import android.content.*;
import android.os.Bundle;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic regression checks. Uses isolated preferences and fake HTTP, never user credentials. */
public final class ReviewRegressionTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static final class IsolatedContext extends ContextWrapper {
        final String prefix="lingxi-review-"+UUID.randomUUID()+"-";
        final Set<String> names=new HashSet<>();
        IsolatedContext(Context context){super(context);}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){names.add(prefix+name);return super.getSharedPreferences(prefix+name,mode);}
        void clean(){for(String name:names)getBaseContext().deleteSharedPreferences(name);}
    }
    private static final class Wire extends HttpsURLConnection {
        final int status;final String reply;final boolean blocked;
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        volatile boolean disconnected;
        Wire(int status,String reply,boolean blocked)throws Exception{super(new URL("https://review.invalid/fixture"));this.status=status;this.reply=reply;this.blocked=blocked;}
        public void connect(){}public boolean usingProxy(){return false;}public void disconnect(){disconnected=true;}
        public String getCipherSuite(){return "fixture";}public Certificate[] getLocalCertificates(){return null;}public Certificate[] getServerCertificates(){return new Certificate[0];}
        @Override public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
        @Override public int getResponseCode()throws IOException{entered.countDown();if(blocked)try{if(!release.await(15,TimeUnit.SECONDS))throw new IOException("fixture timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}if(disconnected)throw new IOException("fixture cancelled");return status;}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(("{\"choices\":[{\"message\":{\"content\":"+JSONObject.quote(reply)+"}}]}").getBytes(StandardCharsets.UTF_8));}
    }
    private static final class Wires implements ApiEngine.ConnectionFactory {
        final Queue<Wire> values=new ConcurrentLinkedQueue<>();final AtomicInteger opened=new AtomicInteger();
        Wire add(int status,String reply,boolean blocked)throws Exception{Wire wire=new Wire(status,reply,blocked);values.add(wire);return wire;}
        public HttpsURLConnection open()throws IOException{Wire wire=values.poll();if(wire==null)throw new IOException("unexpected network attempt");opened.incrementAndGet();return wire;}
    }
    private static String connect()throws Exception{return new JSONObject().put("key","fixed-review-fixture-credential").put("model","deepseek-flash").put("remember",false).toString();}
    private static String chat(String id)throws Exception{return new JSONObject().put("requestId",id).put("character","cyannyan").put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content","固定测试"))).toString();}
    @Override public void onStart(){
        Bundle output=new Bundle();IsolatedContext context=new IsolatedContext(getTargetContext());ApiEngine api=null;SpeechOutput speech=null;ExecutorService threads=Executors.newFixedThreadPool(2);List<Wire> blocked=new ArrayList<>();
        try{
            Wires wires=new Wires();api=new ApiEngine(context,wires);final ApiEngine tested=api;
            wires.add(200,"connected",false);require(api.handle("connect",connect()).status==200,"fixture connect");
            String request=chat("review-retry-0001");wires.add(503,"",false);require(api.handle("chat",request).status==502,"first transient failure");
            wires.add(200,"fresh",false);require("fresh".equals(api.handle("chat",request).body.optString("reply")),"failure must not poison retry cache");
            int before=wires.opened.get();require(api.handle("chat",request).status==200&&wires.opened.get()==before,"successful retry must be idempotent");
            wires.add(200,"reconnected",false);require(api.handle("connect",connect()).status==200,"fixture reconnect");
            wires.add(200,"new connection",false);require("new connection".equals(api.handle("chat",request).body.optString("reply")),"reconnect must invalidate prior reply cache");
            require(api.handle("disconnect","{}").status==200,"fixture disconnect");require(api.handle("chat",request).status==400,"disconnect must not return cached replies");
            wires.add(200,"connected again",false);require(api.handle("connect",connect()).status==200,"fixture reconnect before cancellation");
            ApiEngine.Call first=new ApiEngine.Call(),second=new ApiEngine.Call();
            Wire old=wires.add(200,"obsolete",true);blocked.add(old);String firstBody=chat("review-cancel-0001");
            Future<ApiEngine.Result> firstResult=threads.submit(()->tested.handle("chat",firstBody,first));
            require(old.entered.await(5,TimeUnit.SECONDS),"first request started");api.cancel(first);require(old.disconnected,"cancel disconnects actual transport");
            Wire replacement=wires.add(200,"replacement",true);blocked.add(replacement);String secondBody=chat("review-cancel-0002");
            Future<ApiEngine.Result> secondResult=threads.submit(()->tested.handle("chat",secondBody,second));
            require(replacement.entered.await(5,TimeUnit.SECONDS),"cancel allows immediate replacement request");
            old.release.countDown();require(firstResult.get(5,TimeUnit.SECONDS).status==499,"cancelled request discarded");
            require(api.handle("chat",chat("review-busy-00001")).status==429,"old completion must not release replacement busy slot");
            replacement.release.countDown();require(secondResult.get(5,TimeUnit.SECONDS).status==200,"replacement completes normally");
            context.getSharedPreferences("lingxi-tts",0).edit().putBoolean("online",false).commit();
            speech=new SpeechOutput(context,(state,id,level)->{});long deadline=android.os.SystemClock.elapsedRealtime()+60000;
            while(!speech.ready()&&android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(200);
            require(speech.ready()&&!speech.onlineMode(),"saved offline mode initializes on application reopen");
            require("kokoro-offline".equals(speech.engine()),"saved offline engine reported accurately");
            output.putString("result","PASS: transient retry, idempotent success, reconnect/disconnect cache isolation, real transport cancellation, replacement request race, saved offline voice initialization; isolated fixtures only.");finish(0,output);
        }catch(Throwable error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
        finally{for(Wire wire:blocked)wire.release.countDown();threads.shutdownNow();if(speech!=null)speech.close();if(api!=null)api.close();context.clean();}
    }
}
