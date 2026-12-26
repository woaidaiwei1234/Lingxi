package cn.lingxi.companion;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.*;
import java.util.*;

/** Observes only foreground window identities; never retrieves screen contents. */
public final class KioskGuardService extends AccessibilityService {
    private static KioskGuardService active;
    private TopBarShield shield;
    private KioskController kiosk;
    private final Set<String> keyboards=new HashSet<>();
    private long lastLaunch=0;
    // LINGXI-BOOT-AUTOSTART-2026-11-02: keep screen-on recovery even if the activity died
    // while the accessibility service stayed alive.
    private final BroadcastReceiver screenOn=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
        android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);
        if(kiosk!=null&&kiosk.enabled()&&!kiosk.maintenance()&&power.isInteractive())launchHome();
    }};
    @Override protected void onServiceConnected(){
        active=this;shield=new TopBarShield(this);
        kiosk=new KioskController(this);InputMethodManager manager=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        for(InputMethodInfo method:manager.getInputMethodList())keyboards.add(method.getPackageName());
        IntentFilter screenFilter=new IntentFilter(Intent.ACTION_SCREEN_ON);screenFilter.addAction(Intent.ACTION_USER_PRESENT);
        try{registerReceiver(screenOn,screenFilter);}catch(Exception ignored){}
        // LINGXI-BOOT-AUTOSTART-2026-11-02: an accessibility service is system-bound and can
        // launch the home activity at boot even when the app process was not started yet.
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            updateShield(MainActivity.activeForDebug);
            if(kiosk!=null&&kiosk.enabled()&&!kiosk.maintenance()&&MainActivity.activeForDebug==null)launchHome();
        },500);
    }
    private void launchHome(){
        try{startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));}catch(Exception ignored){}
    }
    // LINGXI-BOOT-AUTOSTART-2026-11-02: the activity's screen-on receiver prefers this path,
    // because Android 10+ blocks background activity starts from a normal receiver.
    static void bringHome(Context context){
        KioskGuardService service=active;
        if(service!=null){service.launchHome();return;}
        try{context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));}catch(Exception ignored){}
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event){
        if(kiosk==null||!kiosk.enabled()||kiosk.maintenance()){if(shield!=null)shield.hide();return;}
        CharSequence name=event.getPackageName(),type=event.getClassName();if(name==null)return;
        String pkg=name.toString(),kind=type==null?"":type.toString();
        // System UI owns display transitions and the keyboard/navigation surfaces.
        // Interrupting those animations can leave MIUI's foreground window black.
        if(pkg.equals(getPackageName())||keyboards.contains(pkg))return;
        if (MainActivity.isActiveAppearancePicker(pkg)) {
            if (shield != null) shield.hide();
            return;
        }
        if(pkg.equals("com.android.systemui")&&!kind.contains("RecentsActivity"))return;
        if((pkg.equals("com.android.permissioncontroller")||pkg.equals("com.google.android.permissioncontroller")||pkg.equals("com.lbe.security.miui")||pkg.equals("com.miui.securitycenter"))&&(kind.contains("GrantPermissions")||kind.contains("PermissionDialog")||kind.contains("PermissionRequest")))return;
        if(kind.contains("GlobalActions")||kind.contains("PowerDialog"))return;
        android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);if(!power.isInteractive())return;
        long now=android.os.SystemClock.elapsedRealtime();if(now-lastLaunch<700)return;lastLaunch=now;
        launchHome();
    }
    @Override public void onInterrupt(){}
    static void updateShield(MainActivity activity){if(active!=null&&active.shield!=null)active.shield.update(activity);}
    static void hideShield(){if(active!=null&&active.shield!=null)active.shield.hide();}
    @Override public void onDestroy(){try{unregisterReceiver(screenOn);}catch(Exception ignored){}if(shield!=null)shield.hide();if(active==this)active=null;super.onDestroy();}
}
