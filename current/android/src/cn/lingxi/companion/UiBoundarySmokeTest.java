package cn.lingxi.companion;

import android.app.*;
import android.content.*;
import android.os.*;
import android.webkit.WebView;
import android.view.accessibility.AccessibilityNodeInfo;
import android.graphics.Bitmap;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;

/** Checks navigation and PIN presentation without entering a password or leaving kiosk mode. */
public final class UiBoundarySmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private MainActivity activity;
    private String evaluate(String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);String[] value={null};
        runOnMainSync(()->{try{Field field=MainActivity.class.getDeclaredField("web");field.setAccessible(true);((WebView)field.get(activity)).evaluateJavascript(script,result->{value[0]=result;done.countDown();});}catch(Exception error){done.countDown();}});
        if(!done.await(10,TimeUnit.SECONDS))throw new Exception("WebView evaluation timed out");return value[0];
    }
    private boolean password(AccessibilityNodeInfo node){
        if(node==null)return false;if(node.isPassword()&&"android.widget.EditText".contentEquals(node.getClassName()))return true;
        for(int i=0;i<node.getChildCount();i++)if(password(node.getChild(i)))return true;return false;
    }
    private void screenshot(String name)throws Exception{
        Bitmap bitmap=getUiAutomation().takeScreenshot();if(bitmap==null)throw new Exception("Screenshot unavailable");
        File file=new File(getTargetContext().getExternalFilesDir(null),name);
        try(FileOutputStream out=new FileOutputStream(file)){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
    }
    private boolean cancelExit(){
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();if(root==null)return false;
        for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText("留在灵犀"))if("留在灵犀".contentEquals(node.getText()))return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        return false;
    }
    @Override public void onStart(){Bundle output=new Bundle();boolean shown=false;try{
        KioskController kiosk=new KioskController(getTargetContext());boolean enabled=kiosk.enabled();
        getTargetContext().startActivity(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        for(int i=0;i<100&&MainActivity.activeForDebug==null;i++)Thread.sleep(100);
        activity=MainActivity.activeForDebug;if(activity==null)throw new Exception("MainActivity unavailable");
        boolean ready=false;for(int i=0;i<100;i++){if("true".equals(evaluate("Boolean(window.lingxiUi)"))){ready=true;break;}Thread.sleep(100);}if(!ready)throw new Exception("UI shell unavailable");
        evaluate("LingxiAndroid.settings();true");Thread.sleep(500);
        if(!"\"settings\"".equals(evaluate("window.lingxiUi.page()")))throw new Exception("Settings entry did not open settings page");
        if(password(getUiAutomation().getRootInActiveWindow()))throw new Exception("Settings unexpectedly requires a PIN");
        screenshot("ui-settings-v062.png");
        evaluate("document.getElementById('lx-exit').click();true");
        for(int i=0;i<50;i++){if(password(getUiAutomation().getRootInActiveWindow())){shown=true;break;}Thread.sleep(100);}if(!shown)throw new Exception("Exit must show a password field");
        if(kiosk.enabled()!=enabled)throw new Exception("Opening exit prompt changed kiosk state");
        screenshot("ui-exit-v062.png");if(!cancelExit())throw new Exception("Cannot cancel exit");shown=false;Thread.sleep(300);
        if(kiosk.enabled()!=enabled)throw new Exception("Cancel changed kiosk state");
        evaluate("window.lingxiUi.navigate('iot');true");Thread.sleep(1800);
        if(!"\"online\"".equals(evaluate("document.getElementById('lx-gateway').dataset.state")))throw new Exception("Gateway registry unavailable in UI");
        screenshot("ui-iot-v062.png");
        evaluate("window.lingxiUi.navigate('companion');true");Thread.sleep(500);screenshot("ui-companion-v062.png");
        output.putString("result","PASS: ordinary settings has no PIN; only exit displays password; cancel preserves kiosk; real gateway registry shown; returned to companion. No password entered, no device action executed.");finish(0,output);
    }catch(Throwable error){output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());finish(1,output);}
    finally{if(shown)cancelExit();}
    }
}
