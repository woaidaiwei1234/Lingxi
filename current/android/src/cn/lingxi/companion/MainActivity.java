package cn.lingxi.companion;

import android.Manifest;
import android.widget.Toast;
import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.FrameLayout;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static volatile MainActivity activeForDebug;
    static volatile boolean webViewForeground;
    static final String HOST="appassets.androidplatform.net", HOME="https://"+HOST+"/index.html";
    private WebView web;
    private static final String FCITX_PACKAGE = "org.fcitx.fcitx5.android";
    // LINGXI-UI-2026-11-02: the native top-bar shield must not cover the nickname welcome screen.
    private volatile boolean welcomeVisible;
    private volatile boolean activityResumed;
    private volatile long mediaEpoch;
    private volatile boolean mediaDestroyed;
    private ApiEngine api;
    private MemoryStore memoryStore;
    private SpeechOutput tts;
    private MobileCall callAudio;
    private OfflineAsr asr;
    private CloudFirstAsr speechInput;
    private SpeechSettings speechSettings;
    private final VoiceGate voiceGate=new VoiceGate();
    private KioskController kiosk;
    private AdminEntry adminEntry;
    boolean readyForDedicatedSession(){
        return activityResumed && web!=null && hasWindowFocus() && !isFinishing() && !isDestroyed()
            && adminEntry!=null && !adminShowing() && appearancePicker==null && deviceConfirmation==null;
    }
    boolean adminShowing(){return adminEntry!=null&&adminEntry.shown();}
    void closeAdmin(){if(adminEntry!=null)adminEntry.hide();}
    void dedicatedStateChanged(boolean on){
        if(web!=null&&!isDestroyed())event("lingxi-kiosk-updated",ApiEngine.object("enabled",on));
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(adminEntry!=null&&adminEntry.key(e))return true;
        return super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(adminEntry!=null)adminEntry.touch(e);
        return super.dispatchTouchEvent(e);
    }
    private AuthStore auth;
    private static final int PICK_APPEARANCE_PHOTO = 120;
    private AppearancePhoto appearancePhoto;
    private volatile ComponentName appearancePicker;
    private boolean appearanceImporting;
    private WifiController wifi;
    private VisionCameraController vision;
    private K230UsbController k230;
    private volatile boolean k230LiveSubscribed;
    private FaceTrackController faceTrack;
    private DeviceMotionController motion;
    private DiagLogger diagLog;
    private FrameLayout visionPreviewContainer;
    private TextureView visionTextureView;
    private VisionOverlayView visionOverlayView;
    private AlertDialog deviceConfirmation;
    // LINGXI-BOOT-AUTOSTART-2026-11-02: screen-on / unlock must surface Lingxi again,
    // including while the keyguard is showing. KioskGuardService is preferred because it
    // is exempt from Android 10+ background activity-start limits; the receiver is best effort.
    private final BroadcastReceiver screenReceiver=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
        if(!DedicatedSession.next(MainActivity.this)&&kiosk!=null&&kiosk.enabled()&&!kiosk.maintenance())KioskGuardService.bringHome(MainActivity.this);
        resumeUi();
    }};
    private boolean screenReceiverRegistered;
    private final ExecutorService executor=Executors.newFixedThreadPool(3);
    private final ConcurrentHashMap<String,ApiEngine.Call> requests=new ConcurrentHashMap<>();
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        activeForDebug=this;
        if(DedicatedSession.next(this))adminEntry=new AdminEntry(this);
        kiosk=new KioskController(this);kiosk.applyWindow(this);speechSettings=new SpeechSettings(this);
        auth=new AuthStore(this);wifi=new WifiController(this);diagLog=DiagLogger.get(this);vision=new VisionCameraController(this);k230=new K230UsbController(this);faceTrack=new FaceTrackController(this);motion=new DeviceMotionController(this);
        diagLog.installCrashHandler();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xfff5f2f9);getWindow().setNavigationBarColor(0xfff5f2f9);
        memoryStore=new MemoryStore(this);
        appearancePhoto=new AppearancePhoto(this);
        try{api=new ApiEngine(this);api.attachPhoneWindow(getWindow());}catch(Exception e){new AlertDialog.Builder(this).setMessage("本机资源未能读取，请重新安装灵犀。").setPositiveButton("关闭",(d,w)->finish()).show();return;}
        web=new WebView(this){
            @Override public InputConnection onCreateInputConnection(EditorInfo outAttrs){
                InputConnection connection=super.onCreateInputConnection(outAttrs);
                if(connection!=null){
                    outAttrs.imeOptions|=EditorInfo.IME_FLAG_NO_FULLSCREEN|EditorInfo.IME_FLAG_NO_EXTRACT_UI;
                    int type=outAttrs.inputType&(InputType.TYPE_MASK_CLASS|InputType.TYPE_MASK_VARIATION);
                    switch(type){
                        case InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:
                        case InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
                        case InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
                        case InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD:
                            outAttrs.imeOptions|=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                    }
                }
                return connection;
            }
        };
        web.setBackgroundColor(0xfff5f2f9);
        FrameLayout rootContainer=new FrameLayout(this);
        rootContainer.setBackgroundColor(0xfff5f2f9);
        rootContainer.addView(web,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

        // Hardware 30 FPS camera preview + native lavender YOLO overlay (positioned precisely over dialog slot)
        visionPreviewContainer=new FrameLayout(this);
        visionPreviewContainer.setVisibility(View.GONE);
        visionPreviewContainer.setClipToOutline(true);
        visionPreviewContainer.setOutlineProvider(new ViewOutlineProvider(){
            @Override public void getOutline(View view,android.graphics.Outline outline){
                float r=14f*getResources().getDisplayMetrics().density;
                outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),r);
            }
        });
        visionTextureView=new TextureView(this);
        visionOverlayView=new VisionOverlayView(this);
        visionPreviewContainer.addView(visionTextureView,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        visionPreviewContainer.addView(visionOverlayView,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        rootContainer.addView(visionPreviewContainer,new FrameLayout.LayoutParams(1,1));
        vision.attachViews(visionTextureView,visionOverlayView);
        setContentView(rootContainer);
        fitWebAboveKeyboard(rootContainer);
        // LINGXI-DEVICE-2026-11-02: restore the user's window brightness before the first frame.
        DisplaySettings.apply(this);
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);settings.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(),"LingxiAndroid");
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){return asset(request);}
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                Uri uri=request.getUrl();if("https".equals(uri.getScheme())&&HOST.equals(uri.getHost()))return false;
                if(request.isForMainFrame()&&Arrays.asList("https","http").contains(uri.getScheme()))kiosk.openExternal(MainActivity.this,new Intent(Intent.ACTION_VIEW,uri));
                return true;
            }
            @Override public void onPageFinished(WebView view,String url){immersive();}
        });
        web.setWebChromeClient(new WebChromeClient(){
            // LINGXI-HAND-2026-11-02: only video capture is allowed; everything else stays denied.
            @Override public void onPermissionRequest(PermissionRequest request){runOnUiThread(()->{
                String[] resources=request.getResources();boolean video=false;
                if(resources!=null)for(String resource:resources)if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource))video=true;
                Uri origin=request.getOrigin();
                if(!video||!canUseMedia()||!"https".equals(origin.getScheme())||!HOST.equals(origin.getHost())){
                    request.deny();
                    return;
                }
                if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED){request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});return;}
                request.deny();
                requestPermissions(new String[]{Manifest.permission.CAMERA},11);
            });}
            @Override public boolean onConsoleMessage(ConsoleMessage message){
                if(diagLog!=null&&message.messageLevel()==ConsoleMessage.MessageLevel.ERROR){
                    diagLog.error("WEB_CONSOLE","SCRIPT_ERROR","line="+message.lineNumber());
                }
                return true;
            }
        });
        tts=new SpeechOutput(this,this::speechEvent);
        asr=new OfflineAsr(this,this::recognition);
        speechInput=new CloudFirstAsr(speechSettings,asr,this::recognition);
        callAudio=new MobileCall(this,api,asr,speechInput,speechSettings,tts,
            data->event("audio".equals(data.optString("kind"))?"lingxi-call-audio":"turn".equals(data.optString("kind"))?"lingxi-call-turn":"lingxi-call",data));
        web.loadUrl(HOME);immersive();
        k230.start(new K230UsbController.Listener(){
            @Override public void onStatusChanged(JSONObject status){event("lingxi-k230-status",status);}
            @Override public void onDetection(JSONObject visionData){
                event("lingxi-k230-det",visionData);
                if(k230LiveSubscribed)event("lingxi-vision-result",visionData);
            }
            @Override public void onDeviceEvent(JSONObject eventData){event("lingxi-k230-event",eventData);}
        });
        k230.onNewIntent(getIntent());
        IntentFilter screenFilter=new IntentFilter(Intent.ACTION_SCREEN_ON);screenFilter.addAction(Intent.ACTION_USER_PRESENT);registerReceiver(screenReceiver,screenFilter);screenReceiverRegistered=true;
    }
    private void speechEvent(String state,String id,double level){
        if(id!=null&&id.startsWith("mobile-call-")){
            if(callAudio!=null)callAudio.speechEvent(state,id,level);
            return;
        }
        if("end".equals(state)||"error".equals(state))voiceGate.endSpeak();
        JSONObject detail=ApiEngine.object("state",state);try{detail.put("id",id);detail.put("level",level);detail.put("voicePhase",voiceGate.phase().name().toLowerCase(java.util.Locale.ROOT));}catch(Exception ignored){}event("lingxi-native-speech",detail);
    }
    private WebResourceResponse asset(WebResourceRequest request){
        Uri uri=request.getUrl();String path=uri.getPath();
        if(!"https".equals(uri.getScheme())||!HOST.equals(uri.getHost())||!"GET".equals(request.getMethod())||path==null||path.contains("..")||path.contains("\\")||path.indexOf('\0')>=0)return denied(403);
        if (AppearancePhoto.URL.equals(path)) {
            if (!authed()) return denied(403);
            try {
                return new WebResourceResponse("image/jpeg", null, 200, "OK",
                        Collections.singletonMap("Cache-Control", "no-store"), appearancePhoto.open());
            } catch (IOException error) {
                return denied(404);
            }
        }
        if(path.equals("/"))path="/index.html";
        try {
            InputStream in=getAssets().open("www"+path);
            String mime=path.endsWith(".js")||path.endsWith(".mjs")?"application/javascript":path.endsWith(".css")?"text/css":path.endsWith(".html")?"text/html":path.endsWith(".json")?"application/json":path.endsWith(".png")?"image/png":path.endsWith(".mp3")?"audio/mpeg":path.endsWith(".wav")?"audio/wav":path.endsWith(".wasm")?"application/wasm":path.endsWith(".task")?"application/octet-stream":"application/octet-stream";
            Map<String,String> headers=new HashMap<>();headers.put("Cache-Control","no-cache");headers.put("X-Content-Type-Options","nosniff");
            // LINGXI-HAND-2026-11-02: MediaPipe needs WASM and worker sources from our own origin.
            headers.put("Content-Security-Policy","default-src 'self'; script-src 'self' 'unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob:; connect-src 'self'; worker-src 'self' blob:; object-src 'none'; frame-src 'none'; base-uri 'self'");
            return new WebResourceResponse(mime,"UTF-8",200,"OK",headers,in);
        }catch(IOException e){return denied(404);}
    }
    private WebResourceResponse denied(int status){return new WebResourceResponse("text/plain","UTF-8",status,"Unavailable",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
    private void js(String script){runOnUiThread(()->{if(web!=null&&!isFinishing())web.evaluateJavascript(script,null);});}
    private void event(String name,JSONObject data){js("window.dispatchEvent(new CustomEvent("+JSONObject.quote(name)+",{detail:"+data.toString()+"}));");}
    private void immersive(){if(web!=null)web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);}
    private void finishNativeRequest(String id,ApiEngine.Call call,ApiEngine.Result result){
        // Queue settlement behind previously queued deltas; removing on the worker would drop those deltas.
        runOnUiThread(()->{
            if(!requests.remove(id,call)||web==null||isFinishing()||mediaDestroyed)return;
            ApiEngine.Result settled=call.cancelled?ApiEngine.error(499,"请求已取消。"):result;
            try{
                JSONObject body=new JSONObject(settled.body.toString()); // Never mutate the dedup cache.
                if(call.streamRequested){
                    body.put("streamId",id).put("streamed",call.streamed);
                    body.put("firstDeltaMs",call.firstDeltaMs).put("elapsedMs",(System.nanoTime()-call.startedNanos)/1000000);
                    if(!call.streamFallback.isEmpty())body.put("streamFallback",call.streamFallback);
                    if(call.streamed){
                        JSONObject terminal=ApiEngine.object("id",id);
                        if(settled.status==200)terminal.put("done",true);
                        else{terminal.put("error",body.optString("error","回答已中断。"));body.put("retryable",false);}
                        if(!call.cancelled)web.evaluateJavascript("window.lingxiNativeStream&&window.lingxiNativeStream("+terminal.toString()+");",null);
                    }
                    if(diagLog!=null)diagLog.info("CHAT","STREAM_SETTLED","streamed="+call.streamed+" first_ms="+call.firstDeltaMs+" total_ms="+(System.nanoTime()-call.startedNanos)/1000000+" fallback="+call.streamFallback);
                }
                web.evaluateJavascript("window.lingxiNativeResult("+JSONObject.quote(id)+","+settled.status+","+body.toString()+");",null);
            }catch(Exception failure){web.evaluateJavascript("window.lingxiNativeResult("+JSONObject.quote(id)+",500,{error:'请求结算失败。',retryable:false});",null);}
        });
    }
    private void streamNativeDelta(String id,ApiEngine.Call call,long session,String requestId,String userPrompt,String delta){
        runOnUiThread(()->{
            if(requests.get(id)!=call||!requestCurrent(call,session)||mediaDestroyed||web==null)return;
            try{
                JSONObject detail=ApiEngine.object("id",id).put("requestId",requestId).put("userPrompt",userPrompt).put("delta",delta);
                web.evaluateJavascript("window.lingxiNativeStream&&window.lingxiNativeStream("+detail.toString()+");",null);
            }catch(Exception ignored){}
        });
    }
    private boolean requestCurrent(ApiEngine.Call call,long session){
        return !call.cancelled&&auth!=null&&auth.isCurrent(session)&&!isFinishing();
    }

    private void cancelNativeRequests(){
        if(api!=null)requests.forEach((id,call)->{
            api.cancel(call);
            finishNativeRequest(id,call,ApiEngine.error(499,"请求已取消。"));
        });
    }

    private void submitNativeRequest(String id,String route,String payload,ApiEngine.Call call,long session,boolean allowConfirm){
        try{executor.execute(()->{
            if(!requestCurrent(call,session)){
                finishNativeRequest(id,call,ApiEngine.error(499,"请求已取消。"));
                return;
            }
            ApiEngine.Result result=api.handle(route,payload,call);
            if(!requestCurrent(call,session)){
                finishNativeRequest(id,call,ApiEngine.error(499,"请求已取消。"));
                return;
            }
            if(allowConfirm&&result.body.optBoolean("need_confirm",false)&&!result.body.optString("confirm_ticket","").isEmpty()){
                final ApiEngine.Result pending=result;
                runOnUiThread(()->{
                    if(!requestCurrent(call,session)||!activityResumed||deviceConfirmation!=null){
                        finishNativeRequest(id,call,ApiEngine.error(499,"设备操作已取消，请在前台重新发起。"));
                        return;
                    }
                    JSONObject intent=pending.body.optJSONObject("intent");
                    String detail=pending.body.optString("translation",pending.body.optString("reply","请确认设备操作"));
                    if(intent!=null){
                        String action=intent.optString("action");
                        if("on".equals(action))action="打开";else if("off".equals(action))action="关闭";
                        else if("unlock".equals(action))action="解锁";else if("lock".equals(action))action="上锁";
                        else if("set_temperature".equals(action))action="设置温度";
                        detail+="\n操作："+action+(intent.isNull("value")?"":"\n数值："+intent.optString("value"));
                    }
                    Runnable cancel=()->finishNativeRequest(id,call,new ApiEngine.Result(200,ApiEngine.object("reply","已取消设备操作。")));
                    AlertDialog confirmation=new AlertDialog.Builder(MainActivity.this).setTitle("确认设备操作").setMessage(detail)
                        .setNegativeButton("取消",(dialog,which)->cancel.run())
                        .setOnCancelListener(dialog->cancel.run())
                        .setPositiveButton("确认执行",(dialog,which)->{
                            if(!requestCurrent(call,session)||!activityResumed){cancel.run();return;}
                            try{
                                JSONObject confirmed=new JSONObject(payload);
                                confirmed.put("iotConfirmTicket",pending.body.getString("confirm_ticket"));
                                // A distinct request ID avoids reusing the cached need_confirm response.
                                confirmed.put("requestId",UUID.randomUUID().toString());
                                submitNativeRequest(id,route,confirmed.toString(),call,session,false);
                            }catch(Exception ex){finishNativeRequest(id,call,ApiEngine.error(400,"确认信息无效，请重新发起操作。"));}
                        }).create();
                    deviceConfirmation=confirmation;
                    confirmation.setOnDismissListener(dialog->{if(deviceConfirmation==confirmation)deviceConfirmation=null;});
                    confirmation.show();
                });
            }else finishNativeRequest(id,call,result);
        });}catch(RejectedExecutionException closed){finishNativeRequest(id,call,ApiEngine.error(499,"请求已取消。"));}
    }
    private void appearancePhotoEvent(String state, String message) {
        JSONObject detail = ApiEngine.object("state", state);
        try { detail.put("message", message); } catch (JSONException ignored) {}
        event("lingxi-appearance-photo", detail);
    }

    private void openAppearancePicker() {
        if (!authed() || appearancePicker != null || appearanceImporting) return;
        if (DedicatedSession.restricted(this)) {appearancePhotoEvent("error","请先退出专机，再选择系统照片。");return;}
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        android.content.pm.ResolveInfo handler = getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (handler == null || handler.activityInfo == null
                || (handler.activityInfo.applicationInfo.flags
                    & (android.content.pm.ApplicationInfo.FLAG_SYSTEM | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) {
            appearancePhotoEvent("error", "系统照片选择器不可用。");
            return;
        }
        appearancePicker = new ComponentName(handler.activityInfo.packageName, handler.activityInfo.name);
        try {
            startActivityForResult(intent.setComponent(appearancePicker), PICK_APPEARANCE_PHOTO);
        } catch (ActivityNotFoundException | SecurityException error) {
            appearancePicker = null;
            appearancePhotoEvent("error", "系统照片选择器没能打开。");
        }
    }

    static boolean isActiveAppearancePicker(String packageName) {
        MainActivity activity = activeForDebug;
        ComponentName picker = activity == null ? null : activity.appearancePicker;
        return picker != null && picker.getPackageName().equals(packageName);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_APPEARANCE_PHOTO) return;
        appearancePicker = null;
        Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || uri == null || !authed()) {
            appearancePhotoEvent("cancelled", "");
            return;
        }
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            appearancePhotoEvent("error", "照片来源不可用。");
            return;
        }
        appearanceImporting = true;
        appearancePhotoEvent("loading", "");
        executor.execute(() -> {
            boolean imported = false;
            try {
                appearancePhoto.importImage(getContentResolver(), uri);
                imported = true;
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("LingxiAppearance", "Photo import failed: " + error.getClass().getSimpleName());
            }
            final boolean success = imported;
            runOnUiThread(() -> {
                appearanceImporting = false;
                appearancePhotoEvent(success ? "saved" : "error",
                        success ? "照片背景已应用。" : "无法读取这张照片，请换一张重试。");
            });
        });
    }

    private boolean authed(){return auth!=null&&auth.isLoggedIn();}
    private boolean canUseMedia(){return activityResumed&&!isFinishing()&&authed();}
    private static String operationResult(String error){
        JSONObject out=ApiEngine.object("ok",error==null);
        try{if(error!=null)out.put("message",error);}catch(JSONException ignored){}
        return out.toString();
    }
    private FrameLayout keyboardRoot;
    private ViewTreeObserver.OnGlobalLayoutListener keyboardLayout;
    private void detachKeyboardFit(){
        FrameLayout root=keyboardRoot;
        ViewTreeObserver.OnGlobalLayoutListener listener=keyboardLayout;
        keyboardRoot=null;
        keyboardLayout=null;
        if(root==null||listener==null)return;
        ViewTreeObserver observer=root.getViewTreeObserver();
        if(observer.isAlive())observer.removeOnGlobalLayoutListener(listener);
    }
    private void fitWebAboveKeyboard(FrameLayout root){
        detachKeyboardFit();
        keyboardRoot=root;
        Rect visible=new Rect();
        int[] location=new int[2];
        int minKeyboardHeight=Math.round(72*getResources().getDisplayMetrics().density);
        keyboardLayout=()->{
            // An already-dispatched layout can outlive the decor during a MIUI navigation change.
            WebView current=web;
            if(keyboardRoot!=root||current==null||isFinishing()||isDestroyed()||current.getParent()!=root)return;
            root.getWindowVisibleDisplayFrame(visible);
            root.getLocationOnScreen(location);
            int covered=location[1]+root.getHeight()-visible.bottom;
            // Immersive Android 10 can report the smaller visible frame without resizing the view.
            int bottomMargin=covered>minKeyboardHeight&&covered<root.getHeight()?covered:0;
            FrameLayout.LayoutParams layout=(FrameLayout.LayoutParams)current.getLayoutParams();
            if(layout!=null&&layout.bottomMargin!=bottomMargin){
                layout.bottomMargin=bottomMargin;
                current.setLayoutParams(layout);
            }
        };
        root.getViewTreeObserver().addOnGlobalLayoutListener(keyboardLayout);
    }
    private void hideSystemKeyboardNow(){runOnUiThread(()->{try{InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);View v=getCurrentFocus();if(v==null)v=web;if(imm!=null&&v!=null)imm.hideSoftInputFromWindow(v.getWindowToken(),0);}catch(Exception ignored){}});}
    private JSONObject imeStatusJson(){
        JSONObject info=new JSONObject();
        try{
            String current=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
            boolean registered=false,active=false;
            InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(imm!=null){
                for(InputMethodInfo m:imm.getInputMethodList()){
                    if(FCITX_PACKAGE.equals(m.getPackageName())){registered=true;break;}
                }
            }
            if(current!=null&&current.startsWith(FCITX_PACKAGE+"/"))active=true;
            info.put("registered",registered);info.put("systemDefault",active);info.put("current",current==null?"":current);
        }catch(Exception ignored){}
        return info;
    }
    public final class Bridge {
        @JavascriptInterface public String authState(){return auth==null?"{}":auth.snapshot().toString();}
        @JavascriptInterface public void saveOobeProgress(String step,String locale,String region){if(auth!=null)auth.saveOobeProgress(step,locale,region);}
        @JavascriptInterface public String createAccount(String username,String password,String displayName){return auth==null?"{\"ok\":false}":auth.createAccount(username,password,displayName).toString();}
        @JavascriptInterface public String loginAccount(String username,String password){
            if(auth==null)return "{\"ok\":false}";
            JSONObject res=auth.login(username,password);
            if(res.optBoolean("ok",false))runOnUiThread(()->{welcomeVisible=false;KioskGuardService.updateShield(MainActivity.this);if(activityResumed&&motion!=null)motion.start(data->event("lingxi-device-motion",data));});
            return res.toString();
        }
        @JavascriptInterface public String changeAccountPassword(String oldPassword,String newPassword){return auth==null?"{\"ok\":false}":auth.changePassword(oldPassword,newPassword).toString();}
        @JavascriptInterface public void updateDisplayName(String displayName){if(auth!=null&&authed())auth.updateDisplayName(displayName);}
        @JavascriptInterface public void lockAccount(){
            if(auth!=null&&!auth.lockSession())diagLog.error("AUTH","LOCK_SAVE_FAILED","");
            cancelNativeRequests();
            runOnUiThread(()->{
                if(deviceConfirmation!=null)deviceConfirmation.dismiss();
                if(vision!=null){vision.stopLive();vision.clearLastResult();}
                if(faceTrack!=null)faceTrack.stop();
                if(motion!=null)motion.stop();
                if(visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
                welcomeVisible=true;KioskGuardService.hideShield();
                if(callAudio!=null&&callAudio.active())callAudio.stop("已锁定设备");
                if(tts!=null)tts.stop();
                if(speechInput!=null)speechInput.cancel();
                voiceGate.reset();
                event("lingxi-auth-locked",auth==null?new JSONObject():auth.snapshot());
            });
        }
        @JavascriptInterface public String wifiStatus(){return wifi==null?"{}":wifi.status().toString();}
        @JavascriptInterface public void openWifiSettings(){
            runOnUiThread(()->{
                if(!activityResumed||isFinishing())return;
                if(DedicatedSession.restricted(MainActivity.this)){DedicatedSession.notice(MainActivity.this);return;}
                kiosk.temporaryMaintenance();
                try{stopLockTask();}catch(IllegalStateException ignored){}
                try{
                    Intent panel=Build.VERSION.SDK_INT>=29?new Intent(Settings.Panel.ACTION_WIFI):new Intent(Settings.ACTION_WIFI_SETTINGS);
                    startActivity(panel);
                }catch(ActivityNotFoundException unavailable){
                    try{startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));}
                    catch(ActivityNotFoundException missing){
                        kiosk.finishMaintenance();resumeUi();
                        event("lingxi-wifi-error",ApiEngine.object("message","系统 Wi-Fi 设置未能打开。"));
                    }
                }
            });
        }
        @JavascriptInterface public void hideSystemIme(){hideSystemKeyboardNow();}
        @JavascriptInterface public String imeStatus(){return imeStatusJson().toString();}
        @JavascriptInterface public void showSystemIme(){
            runOnUiThread(()->{
                if(web==null||!activityResumed||!web.hasFocus())return;
                InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                if(imm!=null)imm.showSoftInput(web,InputMethodManager.SHOW_IMPLICIT);
            });
        }
        @JavascriptInterface public String k230Status(){return (!authed()||k230==null)?"{}":k230.status().toString();}
        @JavascriptInterface public String k230Scan(){return (!authed()||k230==null)?"{}":k230.scanAndConnect(true).toString();}
        @JavascriptInterface public void k230RequestSnapshot(){
            if(!authed()||k230==null)return;
            k230.requestSnapshot(320,240,58,2500L,data->event("lingxi-vision-result",data));
        }
        @JavascriptInterface public void k230SendState(String role,String mood,String focusText,boolean speaking){
            if(!authed()||k230==null)return;
            k230.sendCompanionState(role,mood,focusText,speaking);
        }
        @JavascriptInterface public String visionConfig(){
            if(!authed()||vision==null)return "{}";
            JSONObject cfg=vision.config();
            try{cfg.put("k230Connected",k230!=null&&k230.isConnected());cfg.put("k230Ready",k230!=null&&k230.isReady());}catch(Exception ignored){}
            return cfg.toString();
        }
        @JavascriptInterface public void visionSetConfig(String source,String externalUrl){if(authed()&&vision!=null)vision.setConfig(source,externalUrl);}
        @JavascriptInterface public String visionPacks(){return (!authed()||vision==null)?"{}":vision.listPacksJson().toString();}
        @JavascriptInterface public String visionSelectPack(String packId){return (!authed()||vision==null)?"{\"ok\":false}":vision.selectPack(packId).toString();}
        @JavascriptInterface public String visionLastResult(){
            if(!authed()||vision==null)return "{}";
            JSONObject local=vision.lastResult();
            if(k230!=null&&k230.isReady()){
                JSONObject k=k230.lastVisionResult();
                if(k.optBoolean("ok",false)&&k.optLong("capturedAt",0L)>=local.optLong("capturedAt",0L))return k.toString();
            }
            return local.toString();
        }
        @JavascriptInterface public void visionCaptureOnce(String source,String externalUrl){
            runOnUiThread(()->{
                if(!canUseMedia()||vision==null){
                    JSONObject err=ApiEngine.object("ok",false);
                    try{err.put("once",true);err.put("message","当前无法使用快速识物。");}catch(Exception ignored){}
                    event("lingxi-vision-once",err);return;
                }
                boolean useK230="k230".equals(source)||(k230!=null&&k230.isReady()&&!"external".equals(source));
                if(useK230&&k230!=null&&k230.isConnected()){
                    k230.requestSnapshot(320,240,58,2200L,data->{
                        if(data!=null&&data.optBoolean("ok",false)){
                            try{data.put("once",true);}catch(Exception ignored){}
                            event("lingxi-vision-once",data);
                        }else if(!"k230".equals(source)){
                            runOnUiThread(()->captureWithPhoneCamera(source,externalUrl));
                        }else{
                            JSONObject err=data!=null?data:ApiEngine.object("ok",false);
                            try{err.put("once",true);}catch(Exception ignored){}
                            event("lingxi-vision-once",err);
                        }
                    });
                    return;
                }
                captureWithPhoneCamera("k230".equals(source)?"back":source,externalUrl);
            });
        }
        @SuppressWarnings("deprecation")
        @JavascriptInterface public void haptic(String pattern){
            if(!authed())return;
            try{
                Vibrator v=(Vibrator)getSystemService(VIBRATOR_SERVICE);
                if(v==null||!v.hasVibrator())return;
                String p=pattern==null?"tap":pattern;
                if(Build.VERSION.SDK_INT>=26){
                    if("pat".equals(p))v.vibrate(VibrationEffect.createOneShot(18,75));
                    else if("poke".equals(p))v.vibrate(VibrationEffect.createOneShot(28,135));
                    else if("heartbeat".equals(p))v.vibrate(VibrationEffect.createWaveform(new long[]{0,24,110,36},new int[]{0,80,0,120},-1));
                    else if("alert".equals(p))v.vibrate(VibrationEffect.createWaveform(new long[]{0,42,90,42,90,65},new int[]{0,130,0,130,0,170},-1));
                    else v.vibrate(VibrationEffect.createOneShot(14,55));
                }else{
                    v.vibrate("poke".equals(p)?28:"alert".equals(p)?90:18);
                }
            }catch(Exception ignored){}
        }
        @JavascriptInterface public void visionStartLive(String source,String externalUrl){
            runOnUiThread(()->{
                if(!canUseMedia()||vision==null)return;
                if("k230".equals(source)){
                    vision.stopLive();
                    vision.setConfig("k230",externalUrl);
                    if(visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
                    k230LiveSubscribed=true;
                    if(k230!=null&&k230.isConnected()){
                        JSONObject latest=k230.lastVisionResult();
                        if(latest.optBoolean("ok",false))event("lingxi-vision-result",latest);
                        k230.requestSnapshot(320,240,58,2400L,data->{if(k230LiveSubscribed&&data!=null&&data.optBoolean("ok",false))event("lingxi-vision-result",data);});
                    }else{
                        if(k230!=null)k230.scanAndConnect(false);
                        JSONObject err=ApiEngine.object("ok",false);
                        try{err.put("live",true);err.put("source","k230");err.put("message","等待接入 K230D BOX（请用 Type-C OTG 线插入手机侧边口）…");}catch(Exception ignored){}
                        event("lingxi-vision-result",err);
                    }
                    return;
                }
                k230LiveSubscribed=false;
                if(!"external".equals(source)&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                    requestPermissions(new String[]{Manifest.permission.CAMERA},14);
                    return;
                }
                if(faceTrack!=null&&faceTrack.isActive())faceTrack.pauseForLifecycle();
                if("external".equals(source)&&visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
                vision.startLive(source,externalUrl,data->event("lingxi-vision-result",data));
            });
        }
        @JavascriptInterface public void startFaceTrack(){
            runOnUiThread(()->{
                if(!canUseMedia()||faceTrack==null)return;
                if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                    requestPermissions(new String[]{Manifest.permission.CAMERA},15);
                    return;
                }
                if(vision!=null&&vision.isLive()){
                    vision.stopLive();
                    if(visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
                }
                faceTrack.start(data->event("lingxi-face-track",data));
            });
        }
        @JavascriptInterface public void stopFaceTrack(){
            runOnUiThread(()->{
                if(faceTrack!=null)faceTrack.stop();
                event("lingxi-face-track",ApiEngine.object("state","off"));
            });
        }
        @JavascriptInterface public void logError(){
            if(diagLog!=null)diagLog.error("WEB","SCRIPT_ERROR","");
        }
        @JavascriptInterface public void logErrorEvent(String module,String message,String detail){
            if(diagLog!=null)diagLog.webError(module,message,detail);
        }
        @JavascriptInterface public String diagLogs(int maxLines){
            if(!authed()||diagLog==null)return "{}";
            return diagLog.recent(Math.max(10,Math.min(200,maxLines))).toString();
        }
        @JavascriptInterface public void clearDiagLogs(){
            if(authed()&&diagLog!=null)diagLog.clear();
        }
        @JavascriptInterface public void visionSetPreviewRect(int x,int y,int w,int h,boolean visible){
            runOnUiThread(()->{
                if(visionPreviewContainer==null)return;
                if(!canUseMedia()||!visible||w<10||h<10){visionPreviewContainer.setVisibility(View.GONE);return;}
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w,h);
                lp.leftMargin=x;lp.topMargin=y;
                visionPreviewContainer.setLayoutParams(lp);
                visionPreviewContainer.setVisibility(View.VISIBLE);
                visionPreviewContainer.bringToFront();
            });
        }
        @JavascriptInterface public void visionStopLive(){
            runOnUiThread(()->{
                k230LiveSubscribed=false;
                if(vision!=null)vision.stopLive();
                if(visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
                if(activityResumed&&authed()&&faceTrack!=null&&faceTrack.shouldResume()&&web!=null){
                    web.postDelayed(()->{if(activityResumed&&authed()&&faceTrack!=null&&faceTrack.shouldResume()&&(vision==null||!vision.isLive()))faceTrack.resumeFromLifecycle();},300);
                }
            });
        }
        @JavascriptInterface public boolean kioskHasPassword(){return authed()&&kiosk.hasPassword();}
        @JavascriptInterface public String setupKioskPassword(String accountPassword,String adminPassword){
            if(DedicatedSession.next(MainActivity.this))return operationResult("专机口令由本机电脑管理。");
            synchronized(auth){
                JSONObject verified=auth.reauthenticate(accountPassword);
                if(!verified.optBoolean("ok"))return verified.toString();
                return operationResult(kiosk.setupPassword(adminPassword));
            }
        }
        @JavascriptInterface public String verifyKioskExit(String password){
            if(DedicatedSession.next(MainActivity.this))return operationResult("请使用管理员原生键盘。");
            long session=auth.session();
            if(session<0)return operationResult("请先登录灵犀。");
            String error=kiosk.verify(password==null?"":password);
            if(error==null)runOnUiThread(()->{
                if(!activityResumed||!auth.isCurrent(session))return;
                if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.reset();
                kiosk.exit(MainActivity.this);
            });
            return operationResult(error);
        }
        @JavascriptInterface public void request(String id,String route,String payload){
            long session=auth.session();
            if(session<0){js("window.lingxiNativeResult("+JSONObject.quote(id)+",401,{error:'请先登录灵犀后再使用。',retryable:false});");return;}
            if("chat".equals(route)&&callAudio!=null&&callAudio.active()){js("window.lingxiNativeResult("+JSONObject.quote(id)+",409,{error:'请先结束通话，再发送普通聊天。',retryable:false});");return;}
            if(id==null||!id.matches("[A-Za-z0-9_-]{1,80}")||route==null||payload==null)return;
            if(payload.length()>65536){js("window.lingxiNativeResult("+JSONObject.quote(id)+",413,{error:'内容过长，请精简后重试。'});");return;}
            ApiEngine.Call call=new ApiEngine.Call();
            if("chat".equals(route))try{
                JSONObject body=new JSONObject(payload);
                if(body.optBoolean("stream",false)){
                    JSONArray history=body.optJSONArray("messages");
                    String prompt=history==null||history.length()==0?"":history.getJSONObject(history.length()-1).optString("content","");
                    String requestId=body.optString("requestId","");
                    call.streamRequested=true;
                    call.streamListener=delta->streamNativeDelta(id,call,session,requestId,prompt,delta);
                }
            }catch(Exception ignored){} // ApiEngine performs normal payload validation.
            if(requests.putIfAbsent(id,call)!=null)return;
            submitNativeRequest(id,route,payload,call,session,true);
        }
        @JavascriptInterface public void cancelRequest(String id){if(id==null)return;ApiEngine.Call call=requests.remove(id);if(call!=null)api.cancel(call);}
        @JavascriptInterface public String capabilities(){
            JSONObject info=ApiEngine.object("tts",tts!=null&&tts.ready());
            try{info.put("ttsState",tts==null?"loading":tts.state());info.put("ttsOnline",tts==null||tts.onlineMode());info.put("ttsEngine",tts==null?"edge-online":tts.engine());info.put("asr",speechSettings.configured()||asr!=null&&asr.ready());info.put("asrState",asr==null?"loading":asr.state());info.put("asrMode",speechSettings.mode());info.put("asrOnlineConfigured",speechSettings.configured());info.put("asrEngine",speechInput==null?"offline":speechInput.activeEngine());info.put("kiosk",kiosk.enabled());info.put("usbKiosk",DedicatedSession.next(MainActivity.this));info.put("version",AppVersion.name(MainActivity.this));info.put("memory",true);info.put("iotPhone",true);info.put("voiceSerial",true);info.put("voicePhase",voiceGate.phase().name().toLowerCase(java.util.Locale.ROOT));info.put("voiceBusy",voiceGate.busy());info.put("loggedIn",authed());info.put("ime",imeStatusJson());}catch(Exception ignored){}return info.toString();
        }
        @JavascriptInterface public void speak(String text,String preset,double speed,String id){
            final long session=auth==null?-1:auth.session(),epoch=mediaEpoch;
            runOnUiThread(()->{
            if(!canUseMedia()||mediaDestroyed||epoch!=mediaEpoch||auth==null||!auth.isCurrent(session)||callAudio!=null&&callAudio.active()){
                speechEvent("cancelled",id,0);return;
            }
            if(speechInput!=null)speechInput.cancel();
            voiceGate.endListen();
            if(!voiceGate.beginSpeak()){recognition("error","请先结束录音，再朗读。");return;}
            if(tts!=null)tts.speak(text,preset,speed,id); else voiceGate.endSpeak();
        });}
        @JavascriptInterface public void stopSpeech(){runOnUiThread(()->{if(tts!=null&&(callAudio==null||!callAudio.active()))tts.stop();voiceGate.endSpeak();});}
        @JavascriptInterface public void setOnlineVoice(boolean value){if(authed()&&tts!=null&&(callAudio==null||!callAudio.active()))tts.setOnline(value);}
        @JavascriptInterface public void primeSpeech(String text,String preset,double speed,String id){
            final long epoch=mediaEpoch;
            runOnUiThread(()->{
              if(authed()&&canUseMedia()&&!mediaDestroyed&&epoch==mediaEpoch&&tts!=null&&(callAudio==null||!callAudio.active()))
                tts.prime(text,preset,speed,id);
            });
        }
        @JavascriptInterface public void prepareSpeech(){if(authed()&&(callAudio==null||!callAudio.active())&&tts!=null)tts.prepare();}
        @JavascriptInterface public String callInfo(){if(!authed())return "{}";return callAudio==null?"{}":callAudio.snapshot().toString();}
        @JavascriptInterface public void configureCall(String context){if(authed()&&callAudio!=null)callAudio.configure(context);}
        @JavascriptInterface public void startCall(){if(!authed())return;runOnUiThread(()->beginCall());}
        @JavascriptInterface public void setCallCharacter(String character){if(authed()&&callAudio!=null)callAudio.character(character);}
        @JavascriptInterface public void stopCall(){if(callAudio!=null)callAudio.stop("通话已挂断");}
        @JavascriptInterface public void interruptCall(){if(authed()&&callAudio!=null)callAudio.interrupt();}
        @JavascriptInterface public void muteCall(boolean value){if(authed()&&callAudio!=null)callAudio.mute(value);}
        /** LINGXI-VOICE-2026-11-03: chat marks think phase so mic/TTS stay serial with local LLM. */
        @JavascriptInterface public void setVoiceThink(boolean thinking){runOnUiThread(()->{if(callAudio!=null&&callAudio.active())return;if(thinking){if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.endListen();voiceGate.endSpeak();voiceGate.beginThink();}else voiceGate.endThink();});}
        @JavascriptInterface public String voicePhase(){return voiceGate.snapshot().toString();}
        @JavascriptInterface public void refreshTopBar(){runOnUiThread(()->KioskGuardService.updateShield(MainActivity.this));}
        // LINGXI-UI-2026-11-02: battery level for the header/shield.
        @JavascriptInterface public String battery(){
            try{
                Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int level=-1,scale=100;boolean charging=false;
                if(battery!=null){level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,100);int status=battery.getIntExtra(BatteryManager.EXTRA_STATUS,-1);charging=status==BatteryManager.BATTERY_STATUS_CHARGING||status==BatteryManager.BATTERY_STATUS_FULL;}
                int percent=level<0||scale<=0?-1:Math.round(level*100f/scale);
                JSONObject info=ApiEngine.object("level",percent);info.put("charging",charging);return info.toString();
            }catch(Exception error){return "{}";}
        }
        // LINGXI-UI-2026-11-02: hide the native top-bar shield while the welcome/auth screen is visible.
        @JavascriptInterface public void setWelcomeVisible(boolean value){runOnUiThread(()->{
            welcomeVisible=value;
            if(value)KioskGuardService.hideShield();
            else if(web!=null)web.postDelayed(()->{if(web!=null&&!isFinishing())KioskGuardService.updateShield(MainActivity.this);},250);
        });}
        @JavascriptInterface public void startRecognition(){if(!authed())return;runOnUiThread(()->{
            if(!canUseMedia())return;
            if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},10);return;}
            beginRecognition();
        });}
        @JavascriptInterface public void finishRecognition(){runOnUiThread(()->{if(speechInput!=null)speechInput.finish();});}
        @JavascriptInterface public void stopRecognition(){runOnUiThread(()->{if(speechInput!=null)speechInput.cancel();voiceGate.endListen();});}
        
        // LINGXI-MEMORY-2026-11-03: durable facts/preferences mirrored outside WebView storage.
        @JavascriptInterface public String loadMemory(){if(!authed())return "";try{return memoryStore==null?"":memoryStore.load();}catch(Exception error){return "";}}
        @JavascriptInterface public boolean saveMemory(String json){if(!authed())return false;try{return memoryStore!=null&&memoryStore.save(json==null?"":json);}catch(Exception error){return false;}}
        @JavascriptInterface public boolean clearMemory(){if(!authed())return false;try{return memoryStore!=null&&memoryStore.clear();}catch(Exception error){return false;}}
        @JavascriptInterface public void settings(){if(!authed())return;runOnUiThread(()->{if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.reset();kiosk.settings(MainActivity.this);});}
        @JavascriptInterface public void deviceSettings(){if(!authed())return;runOnUiThread(()->startActivity(new Intent(MainActivity.this,DeviceSettingsActivity.class)));}
        @JavascriptInterface public void speechSettings(){if(!authed())return;runOnUiThread(()->showSpeechSettings());}
        @JavascriptInterface public String displayInfo(){try{return ApiEngine.object("brightness",DisplaySettings.get(MainActivity.this)).put("system",DisplaySettings.systemPercent(MainActivity.this)).toString();}catch(Exception unavailable){return "{}";}}
        @JavascriptInterface public long appearancePhotoVersion() {
            return authed() ? appearancePhoto.version() : 0;
        }
        @JavascriptInterface public void chooseAppearancePhoto() {
            if (authed()) runOnUiThread(() -> openAppearancePicker());
        }
        @JavascriptInterface public void removeAppearancePhoto() {
            if (!authed()) return;
            runOnUiThread(() -> {
                if (appearancePicker != null || appearanceImporting) return;
                boolean removed = appearancePhoto.remove();
                appearancePhotoEvent(removed ? "removed" : "error", removed ? "" : "背景未能移除。");
            });
        }
        @JavascriptInterface public void setBrightness(int value){if(!authed())return;runOnUiThread(()->DisplaySettings.set(MainActivity.this,value));}
        @JavascriptInterface public boolean usbKiosk(){return DedicatedSession.next(MainActivity.this);}
        @JavascriptInterface public void exitKiosk(){
            if(DedicatedSession.next(MainActivity.this)){
                runOnUiThread(()->{
                    if(!activityResumed||isFinishing())return;
                    if(DedicatedSession.restricted(MainActivity.this)){adminEntry.show();return;}
                    moveTaskToBack(true);
                });
                return;
            }
            if(!authed())return;runOnUiThread(()->{if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.reset();js("window.lingxiOpenExitDialog && window.lingxiOpenExitDialog();");});}
        @JavascriptInterface public void enableKiosk(){
            if(DedicatedSession.next(MainActivity.this)){
                runOnUiThread(()->Toast.makeText(MainActivity.this,"请连接本机电脑开启专机",Toast.LENGTH_SHORT).show());return;
            }
            if(!authed())return;runOnUiThread(()->{kiosk.setEnabled(true);kiosk.applyWindow(MainActivity.this);resumeUi();event("lingxi-kiosk-updated",ApiEngine.object("enabled",true));});}
    }
    private void captureWithPhoneCamera(String source,String externalUrl){
        if(!canUseMedia()||vision==null)return;
        if(faceTrack!=null&&faceTrack.isActive())faceTrack.pauseForLifecycle();
        vision.captureOnce(source,externalUrl,data->{
            event("lingxi-vision-once",data);
            runOnUiThread(()->{
                if(activityResumed&&authed()&&faceTrack!=null&&faceTrack.shouldResume()&&web!=null){
                    web.postDelayed(()->{if(activityResumed&&authed()&&faceTrack!=null&&faceTrack.shouldResume()&&(vision==null||!vision.isLive()))faceTrack.resumeFromLifecycle();},320);
                }
            });
        });
    }
    private void recognition(String state,String text){
        if("result".equals(state)||"error".equals(state)||"idle".equals(state)||"unavailable".equals(state))voiceGate.endListen();
        JSONObject data=ApiEngine.object("state",state);try{data.put("text",text);data.put("engine",speechInput==null?"offline":speechInput.activeEngine());data.put("voicePhase",voiceGate.phase().name().toLowerCase(java.util.Locale.ROOT));}catch(Exception ignored){}event("lingxi-native-recognition",data);
    }
    void openSettingsPage(){js("window.lingxiUi&&window.lingxiUi.navigate('settings');");}
    void showSpeechSettings(){speechSettings.show(this,()->event("lingxi-speech-settings",ApiEngine.object("updated",true)));}
    private void beginRecognition(){
        if(callAudio!=null&&callAudio.active()){recognition("error","通话正在使用麦克风。");return;}
        if(tts!=null)tts.stop();
        voiceGate.endSpeak();
        if(voiceGate.isThinking()){recognition("error","正在生成回复，请稍后再录音。");return;}
        if(!voiceGate.beginListen()){recognition("error","语音通道正忙，请稍后再试。");return;}
        if(speechInput!=null)speechInput.start();
        else voiceGate.endListen();
    }
    private void beginCall(){
        if(!canUseMedia()||callAudio==null||callAudio.active())return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},12);return;}
        for(ApiEngine.Call pending:requests.values())api.cancel(pending);
        if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.reset();
        if(callAudio!=null)callAudio.start();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);
        boolean granted=grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED;
        if(!authed())return;
        if(request==10)recognition(granted?"idle":"error",granted?"麦克风权限已开启，请再次点击录音。":"麦克风权限未开启，可在设备设置中修改。");
        if(request==12&&granted){beginCall();return;}
        if(request==12){JSONObject info=ApiEngine.object("state",grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED?"idle":"error");try{info.put("message",grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED?"麦克风权限已开启，请点击开始通话。":"麦克风权限未开启。");}catch(Exception ignored){}event("lingxi-call",info);}
        if(request==14){
            JSONObject info=ApiEngine.object("ok",false);
            try{info.put("message",granted?"相机权限已开启，请再次点击开始识别。":"摄像头权限未开启，无法识别物品。");}catch(JSONException ignored){}
            event("lingxi-vision-result",info);
        }
        if(request==15){
            JSONObject info=ApiEngine.object("state","error");
            try{info.put("message",granted?"相机权限已开启，请再次点击面部跟随。":"摄像头权限未开启，无法开启面部跟随。");}catch(JSONException ignored){}
            event("lingxi-face-track",info);
        }
    }
    boolean topShieldAllowed(){return !DedicatedSession.next(this)&&web!=null&&!isFinishing()&&!welcomeVisible&&authed()&&hasWindowFocus()&&kiosk.enabled()&&!kiosk.maintenance()&&((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getLockTaskModeState()==ActivityManager.LOCK_TASK_MODE_LOCKED;}
    android.graphics.Bitmap copyOwnTopBar(){if(web==null||web.getWidth()<2)return null;int resource=getResources().getIdentifier("status_bar_height","dimen","android"),height=resource>0?getResources().getDimensionPixelSize(resource):(int)(28*getResources().getDisplayMetrics().density);height=Math.min(web.getHeight(),height+2);if(height<2)return null;android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(web.getWidth(),height,android.graphics.Bitmap.Config.ARGB_8888);web.draw(new android.graphics.Canvas(image));return image;}
    boolean forwardOwnTopTouch(MotionEvent event){if(!topShieldAllowed())return false;int[] location=new int[2];web.getLocationOnScreen(location);MotionEvent own=MotionEvent.obtain(event);own.offsetLocation(event.getRawX()-event.getX()-location[0],event.getRawY()-event.getY()-location[1]);try{web.dispatchTouchEvent(own);}finally{own.recycle();}return true;}
    private boolean taskLockReady(){if(Settings.Global.getInt(getContentResolver(),"lingxi_lock_task_ready",0)!=1)return false;try(BufferedReader reader=new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))){return reader.readLine().equals(Settings.Global.getString(getContentResolver(),"lingxi_lock_task_boot"));}catch(Exception unavailable){int current=Settings.Global.getInt(getContentResolver(),"boot_count",-2),ready=Settings.Global.getInt(getContentResolver(),"lingxi_lock_task_boot_count",-1);return current>=0&&current==ready;}}
    private void resumeUi(){if(web==null||isFinishing())return;web.onResume();immersive();try{if(!DedicatedSession.next(this)&&kiosk.enabled()&&!kiosk.maintenance()&&taskLockReady())startLockTask();}catch(Exception error){android.util.Log.w("LingxiKiosk","Native task lock: "+error.getClass().getSimpleName());}web.requestLayout();web.postDelayed(()->{if(web!=null&&!isFinishing()){web.requestLayout();event("lingxi-device-resume",ApiEngine.object("active",true));KioskGuardService.updateShield(this);}},250);}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)resumeUi();else KioskGuardService.hideShield();}
    @Override protected void onResume(){super.onResume();DedicatedSession.checkDeadline(this);activityResumed=true;webViewForeground=true;if(kiosk!=null){kiosk.finishMaintenance();kiosk.applyWindow(this);}DisplaySettings.apply(this);resumeUi();if(k230!=null&&!k230.isConnected())k230.scanAndConnect(false);if(authed()&&motion!=null)motion.start(data->event("lingxi-device-motion",data));if(authed()&&faceTrack!=null&&faceTrack.shouldResume()){if(web!=null)web.postDelayed(()->{if(activityResumed&&authed()&&faceTrack!=null)faceTrack.resumeFromLifecycle();},350);}}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(k230!=null)k230.onNewIntent(intent);if(kiosk!=null)kiosk.applyWindow(this);resumeUi();}
    @Override public void onBackPressed(){
        if(!authed()){js("window.lingxiAuthBack && window.lingxiAuthBack();");return;}
        if(web!=null&&web.getUrl()!=null&&!web.getUrl().equals(HOME)){web.loadUrl(HOME);return;}
        js("window.lingxiPhoneBack && window.lingxiPhoneBack();");
    }
    @Override protected void onPause(){
        closeAdmin();mediaEpoch++;
        activityResumed=false;webViewForeground=false;
        if(deviceConfirmation!=null)deviceConfirmation.cancel();
        k230LiveSubscribed=false;
        if(vision!=null)vision.stopLive();
        if(faceTrack!=null)faceTrack.pauseForLifecycle();
        if(motion!=null)motion.stop();
        if(visionPreviewContainer!=null)visionPreviewContainer.setVisibility(View.GONE);
        KioskGuardService.hideShield();hideSystemKeyboardNow();super.onPause();
        if(callAudio!=null&&callAudio.active())callAudio.stop("离开界面，通话已结束");
        if(tts!=null)tts.stop();if(speechInput!=null)speechInput.cancel();voiceGate.reset();
        if(web!=null){
            try{web.evaluateJavascript("window.lingxiSpeech&&window.lingxiSpeech.stop();",null);}
            catch(Exception ignored){}
            web.onPause();
        }
    }
    @Override protected void onDestroy(){
        detachKeyboardFit();
        closeAdmin();
        mediaDestroyed=true;mediaEpoch++;activityResumed=false;
        if(deviceConfirmation!=null)deviceConfirmation.cancel();
        if(k230!=null)k230.close();
        if(vision!=null)vision.close();
        if(faceTrack!=null)faceTrack.close();
        if(motion!=null)motion.stop();
        if(screenReceiverRegistered)unregisterReceiver(screenReceiver);if(activeForDebug==this)activeForDebug=null;if(callAudio!=null)callAudio.close();if(tts!=null)tts.close();if(speechInput!=null)speechInput.close();if(asr!=null)asr.close();if(api!=null){for(ApiEngine.Call call:requests.values())api.cancel(call);requests.clear();api.close();}executor.shutdownNow();
        if(web!=null){
            web.removeJavascriptInterface("LingxiAndroid");
            if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);
            web.destroy();
            web=null;
        }
        super.onDestroy();
    }
}
