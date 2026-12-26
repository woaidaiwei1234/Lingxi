package cn.lingxi.companion;
import android.content.*;

/** USB development/recovery only: permission DUMP excludes ordinary third-party apps. */
public final class KioskMaintenanceReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(!InstallVariant.maintenanceAction(context.getPackageName()).equals(intent.getAction()))return;
        if(DedicatedSession.next(context)){
            try{setResultData(DedicatedSession.command(context,intent));}
            catch(RuntimeException rejected){setResultData("command_failed");}
            return;
        }
        KioskController kiosk=new KioskController(context);kiosk.setEnabled(intent.getBooleanExtra("enabled",false));
        // The root guard sets the HOME role before opening the HOME intent.
        // Starting a plain Activity here creates a second MIUI task and model.
    }
}
