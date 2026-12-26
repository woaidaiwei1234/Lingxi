package cn.lingxi.companion;
import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Intercept requests below the production model routing, parsing and commit logic. */
final class Wire extends HttpsURLConnection {
    static volatile boolean localOk=true;
    static final BlockingQueue<JSONObject> cloud=new LinkedBlockingQueue<>();
    static final BlockingQueue<JSONObject> local=new LinkedBlockingQueue<>();
    static volatile String response="好，我们继续。";
    static volatile int status=200;
    private final ByteArrayOutputStream sent=new ByteArrayOutputStream();
    private final boolean phone;
    Wire()throws IOException{this(new URL("https://fixture.invalid/"),false);}
    Wire(URL url,boolean local){super(url);phone=local;}
    static void install(){
        URL.setURLStreamHandlerFactory(scheme->"http".equals(scheme)?new URLStreamHandler(){
            protected URLConnection openConnection(URL u) {
                if(!"127.0.0.1".equals(u.getHost()) || u.getPort()!=18080)throw new AssertionError("unexpected URL");
                return new Wire(u,true);
            }
        }:null);
    }
    public String getCipherSuite(){return "fixture";}
    public Certificate[] getLocalCertificates(){return null;}
    public Certificate[] getServerCertificates(){return null;}
    public void connect(){}
    public void disconnect(){}
    public boolean usingProxy(){return false;}
    public OutputStream getOutputStream(){return sent;}
    public int getResponseCode()throws IOException{
        if(phone&&!localOk)throw new ConnectException("synthetic local loss");
        if(sent.size()>0)(phone?local:cloud).add(new JSONObject(sent.toString("UTF-8")));
        return phone?200:status;
    }
    public String getContentType(){return "application/json";}
    public InputStream getInputStream()throws IOException{
        JSONObject message=new JSONObject().put("content",response);
        JSONObject body=new JSONObject().put("choices",new JSONArray().put(new JSONObject().put("message",message)));
        return new ByteArrayInputStream(body.toString().getBytes("UTF-8"));
    }
}
