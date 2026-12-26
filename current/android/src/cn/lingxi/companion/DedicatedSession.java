package cn.lingxi.companion;

import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.os.*;
import android.widget.Toast;

/** One user-initiated session. No root, accessibility, HOME replacement or startup logic in the app. */
final class DedicatedSession {
    static final String PKG="cn.lingxi.companion.next";
    private static final Handler HANDLER=new Handler(Looper.getMainLooper());
    private static final String PREFS="lingxi-verified-exits";
    private static volatile String mode="off";
    private static String last="none",ticket="";
    private static long deadline=0;
    private static boolean entered;
    private static Runnable timer;
    private static final int SAFETY=DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD|DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS;
    private DedicatedSession(){}
    static boolean next(Context c){return PKG.equals(c.getPackageName());}
    static boolean running(){return !"off".equals(mode);}
    static boolean restricted(Context c){return next(c)&&(running()||state(c)==ActivityManager.LOCK_TASK_MODE_LOCKED);}
    static int state(Context c){
        ActivityManager a=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        return a==null?-1:a.getLockTaskModeState();
    }
    static boolean unlocked(Context c){
        KeyguardManager k=(KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE);
        PowerManager p=(PowerManager)c.getSystemService(Context.POWER_SERVICE);
        UserManager users=(UserManager)c.getSystemService(Context.USER_SERVICE);
        return p!=null&&p.isInteractive()&&k!=null&&!k.isDeviceLocked()&&!k.isKeyguardLocked()&&users!=null&&users.isUserUnlocked();
    }
    static boolean persistedPermit(Context c){
        DevicePolicyManager d=(DevicePolicyManager)c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return d!=null && d.isLockTaskPermitted(PKG);
    }
    private static String proofKey(Context c){return AppVersion.name(c)+"/"+Build.FINGERPRINT;}
    static int proofs(Context c){return c.getSharedPreferences(PREFS,0).getInt(proofKey(c),0);}
    static boolean miuiHome(Context c){
        ResolveInfo h=c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0);
        return h!=null&&h.activityInfo!=null&&"com.miui.home".equals(h.activityInfo.packageName)&&"com.miui.home.launcher.Launcher".equals(h.activityInfo.name);
    }
    static void notice(Context c){Toast.makeText(c,"请先通过管理员退出专机，再打开系统界面",Toast.LENGTH_SHORT).show();}
    static String status(Context c){
        MainActivity main=MainActivity.activeForDebug;
        return "mode="+mode+" task="+state(c)+" proof="+proofs(c)+" pin="+AdminEntry.provisioned(c)+
            " ready="+(main!=null&&main.readyForDedicatedSession())+" dpm="+persistedPermit(c)+" taskId="+(main==null?-1:main.getTaskId())+" unlocked="+unlocked(c)+
            " home="+miuiHome(c)+" pad="+((main!=null&&main.adminShowing())||DeviceSettingsActivity.adminShowing())+
            " last="+last+" left="+Math.max(0,deadline-SystemClock.elapsedRealtime());
    }
    static String command(Context context, Intent request) {
        if(!next(context))return "wrong_package";
        String verb=request.getStringExtra("mode");
        if("status".equals(verb))return status(context);
        String id=request.getStringExtra("ticket");
        if("release".equals(verb)){
            if(id!=null && !id.equals(ticket))return "expired";
            if(!running() && state(context)==ActivityManager.LOCK_TASK_MODE_NONE)return status(context);
            release(context,"usb");return status(context);
        }
        MainActivity a=MainActivity.activeForDebug;
        if(id==null||!id.matches("[a-f0-9]{16}"))return "invalid_ticket";
        if(Build.VERSION.SDK_INT!=29||!"polaris".equals(Build.DEVICE)||!"MIX 2S".equals(Build.MODEL)
           ||!miuiHome(context))return "unsupported_device_or_home";
        // DPM reads persisted policy only. The authorized USB helper checks the live task and
        // its temporary ATM allowlist before attesting that exact task over the DUMP receiver.
        boolean attested=a!=null&&a.getTaskId()>0&&a.getTaskId()==request.getIntExtra("checkedTask",-1);
        String refusal=SessionGate.reject(verb,proofs(context),a!=null&&a.readyForDedicatedSession(),
            unlocked(context),AdminEntry.provisioned(context),attested,
            running()||state(context)!=ActivityManager.LOCK_TASK_MODE_NONE,request.getIntExtra("features",0)==SAFETY);
        if(refusal!=null)return "refused_"+refusal;
        mode=verb;ticket=id;entered=false;last="starting";
        int seconds="activate".equals(mode)?0:"trial".equals(mode)?55:22;
        if(seconds>0){
            deadline=SystemClock.elapsedRealtime()+seconds*1000L;
            timer=()->{if(id.equals(ticket)&&running())release(context,"timeout");};
            HANDLER.postDelayed(timer,seconds*1000L);
        }
        if(!"rehearse".equals(verb)){
            try{
                if(!unlocked(context)||!a.readyForDedicatedSession()||!attested)throw new IllegalStateException();
                a.startLockTask();
            }catch(RuntimeException refused){
                release(context,"failure");return "lock_rejected";
            }
        }
        HANDLER.postDelayed(()->{
            if(!id.equals(ticket)||!running())return;
            int expected="rehearse".equals(verb)?ActivityManager.LOCK_TASK_MODE_NONE:ActivityManager.LOCK_TASK_MODE_LOCKED;
            if(state(context)!=expected || a.isFinishing()||a.isDestroyed()){
                release(context,"failure");return;
            }
            entered=true;last="entered";
            a.dedicatedStateChanged(true);
            Toast.makeText(a,("rehearse".equals(verb)?"解锁演练":"trial".equals(verb)?"限时专机演练":"灵犀专机已开启")+
                " · 长按两个音量键可退出",Toast.LENGTH_LONG).show();
        },450);
        return "requested_"+verb;
    }
    static void checkDeadline(Context c){
        if(running()&&deadline!=0&&SystemClock.elapsedRealtime()>=deadline)release(c,"timeout");
    }
    static void release(Context context,String reason){
        final Context c=context.getApplicationContext();
        final MainActivity a=MainActivity.activeForDebug;
        if(!next(c))return;
        if(timer!=null){HANDLER.removeCallbacks(timer);timer=null;}
        String prior=mode;
        boolean verified=entered&&state(c)==("rehearse".equals(prior)?ActivityManager.LOCK_TASK_MODE_NONE:ActivityManager.LOCK_TASK_MODE_LOCKED);
        ticket="";deadline=0;entered=false;mode="off";last=reason;
        if(a!=null){
            a.closeAdmin();
            if(state(c)!=ActivityManager.LOCK_TASK_MODE_NONE){
                try{a.stopLockTask();}catch(RuntimeException ignored){}
            }
            a.dedicatedStateChanged(false);
        }
        DeviceSettingsActivity.closeAdmin();
        HANDLER.postDelayed(()->{
            if(running())return;
            if(state(c)!=ActivityManager.LOCK_TASK_MODE_NONE){
                last="release_failed";mode="recovery";
                if(a!=null&&!a.isDestroyed()){
                    a.dedicatedStateChanged(true);
                    Toast.makeText(a,"请重试管理员退出，或用电脑解除专机",Toast.LENGTH_LONG).show();
                }
                return;
            }
            if(verified&&miuiHome(c)){
                int history=SessionGate.proof(proofs(c),prior,reason);
                if(!c.getSharedPreferences(PREFS,0).edit().putInt(proofKey(c),history).commit())last="proof_failed";
            }
            if(a!=null&&!a.isFinishing()&&!a.isDestroyed())a.finishAndRemoveTask();
            if(unlocked(c)&&miuiHome(c)){
                try{c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .setClassName("com.miui.home","com.miui.home.launcher.Launcher").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
                catch(RuntimeException unavailable){last="home_failed";}
            }
        },260);
    }
}
