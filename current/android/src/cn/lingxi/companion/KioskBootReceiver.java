package cn.lingxi.companion;
import android.content.*;
/** LINGXI-BOOT-AUTOSTART-2026-11-02: restore Lingxi after boot / user unlock in appliance mode. */
public final class KioskBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(DedicatedSession.next(context))return;
        // Use this installation's own setting and variant default.
        KioskController kiosk=new KioskController(context);
        if(!kiosk.enabled()||kiosk.maintenance())return;
        try{context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));}catch(Exception ignored){}
    }
}
