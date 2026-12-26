package cn.lingxi.companion;

import android.app.*;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.text.InputType;
import android.util.Base64;
import android.view.WindowManager;
import android.widget.*;
import java.security.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** User-authorized appliance mode. Credentials and the guard's state are kept separately. */
final class KioskController {
    static final String STATE="lingxi-kiosk-state";
    private final Context context;
    private final SharedPreferences state,admin;
    private static final Object CREDENTIAL_LOCK = new Object();
    // Recognize the previous default only to require migration of existing installations.
    private static final String LEGACY_DEFAULT = "abc123";
    private Boolean provisioned;
    KioskController(Context context){
        this.context=context.getApplicationContext();state=context.getSharedPreferences(STATE,0);admin=context.getSharedPreferences("lingxi-admin",0);
        // An independent installation starts as an ordinary app until the user opts in.
        // Do not add a default write here: a boot receiver and the guard can construct this
        // class concurrently, and writing on read would race an explicit disable.
        if(!state.contains("original_home")){
            ResolveInfo home=context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0);
            if(home!=null&&!home.activityInfo.packageName.equals(context.getPackageName()))state.edit().putString("original_home",new ComponentName(home.activityInfo.packageName,home.activityInfo.name).flattenToString()).commit();
        }
    }
    boolean enabled(){if(DedicatedSession.next(context))return DedicatedSession.running();return state.getBoolean("enabled",InstallVariant.defaultKiosk(context.getPackageName()));}
    boolean maintenance(){return state.getLong("maintenance_until",0)>System.currentTimeMillis();}
    void setEnabled(boolean value){state.edit().putBoolean("enabled",value).putLong("maintenance_until",0).commit();}
    void temporaryMaintenance(){state.edit().putLong("maintenance_until",System.currentTimeMillis()+120000).commit();}
    void finishMaintenance(){if(maintenance())state.edit().putLong("maintenance_until",0).commit();}
    private void stopTaskLock(Activity activity){try{activity.stopLockTask();}catch(Exception ignored){}}
    void applyWindow(Activity activity){boolean value=!DedicatedSession.next(activity)&&enabled();activity.setShowWhenLocked(value);if(value)activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);else activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);}
    static void showDialog(Activity activity,AlertDialog dialog){
        if(!DedicatedSession.next(activity)&&activity.getSharedPreferences(STATE,0).getBoolean("enabled",InstallVariant.defaultKiosk(activity.getPackageName())))dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.setOwnerActivity(activity);dialog.show();
    }
    private static byte[] derive(String password,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,100000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}finally{spec.clearPassword();}
    }
    private boolean matches(String password){
        if(password.length()<6||password.length()>64)return false;
        try{
            byte[] salt=Base64.decode(admin.getString("salt",""),Base64.NO_WRAP);
            byte[] hash=Base64.decode(admin.getString("password_hash",""),Base64.NO_WRAP);
            return salt.length==24&&hash.length==32&&MessageDigest.isEqual(hash,derive(password,salt));
        }catch(Exception error){return false;}
    }

    boolean hasPassword(){
        synchronized(CREDENTIAL_LOCK){
            if(admin.getBoolean("provisioned",false))return true;
            if(provisioned==null){
                provisioned=admin.contains("salt")&&admin.contains("password_hash")&&!matches(LEGACY_DEFAULT);
                if(provisioned)admin.edit().putBoolean("provisioned",true).commit();
            }
            return provisioned;
        }
    }

    String verify(String password){
        if(DedicatedSession.next(context))return "请使用管理员原生键盘。";
        synchronized(CREDENTIAL_LOCK){
            if(!hasPassword())return "请先设置管理员密码。";
            long now=System.currentTimeMillis(),lockedUntil=admin.getLong("locked_until",0);
            if(lockedUntil>now)return "请等待 "+((lockedUntil-now+999)/1000)+" 秒再试。";
            if(matches(password)){
                return admin.edit().putInt("failures",0).putLong("locked_until",0).commit()
                        ? null : "无法保存验证状态，请重试。";
            }
            int failures=(lockedUntil>0?0:admin.getInt("failures",0))+1;
            if(!admin.edit().putInt("failures",failures).putLong("locked_until",failures>=5?now+30000:0).commit())
                return "无法保存验证状态，请重试。";
            return failures>=5 ? "密码错误次数过多，请 30 秒后重试。" : "管理员密码不正确。";
        }
    }

    String setupPassword(String password){
        synchronized(CREDENTIAL_LOCK){
            if(hasPassword())return "管理员密码已设置。";
            if(password==null||password.length()<8||password.length()>64||LEGACY_DEFAULT.equals(password))
                return "请设置 8～64 位管理员密码。";
            try{
                byte[] salt=new byte[24];
                new SecureRandom().nextBytes(salt);
                if(!admin.edit().putString("salt",Base64.encodeToString(salt,Base64.NO_WRAP))
                        .putString("password_hash",Base64.encodeToString(derive(password,salt),Base64.NO_WRAP))
                        .putInt("failures",0).putLong("locked_until",0).putBoolean("provisioned",true).commit())
                    return "无法保存管理员密码，请重试。";
                provisioned=true;
                return null;
            }catch(Exception error){return "无法保存管理员密码，请重试。";}
        }
    }
    void authenticate(Activity activity,Runnable success){
        if(!hasPassword()){Toast.makeText(activity,"请先在灵犀设置中配置管理员密码。",Toast.LENGTH_SHORT).show();return;}
        long remaining=admin.getLong("locked_until",0)-System.currentTimeMillis();
        if(remaining>0){Toast.makeText(activity,"请等待 "+((remaining+999)/1000)+" 秒再试。",Toast.LENGTH_SHORT).show();return;}
        EditText input=new EditText(activity);input.setSingleLine();input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);input.setHint("管理员密码");
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);int padding=(int)(24*activity.getResources().getDisplayMetrics().density);layout.setPadding(padding,8,padding,0);layout.addView(input);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("离开灵犀").setMessage("请输入管理员密码，确认退出当前专用界面。").setView(layout).setNegativeButton("留在灵犀",null).setPositiveButton("确认退出",null).create();
        dialog.setOnShowListener(ignored->{
            android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();surface.setColor(0xfffffefa);surface.setCornerRadius(20*activity.getResources().getDisplayMetrics().density);dialog.getWindow().setBackgroundDrawable(surface);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xff31594b);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xff7e8f76);input.setTextColor(0xff31594b);input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff78916b));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            String error=verify(input.getText().toString());
            input.setText("");
            if(error==null){dialog.dismiss();success.run();}
            else input.setError(error);
        });});showDialog(activity,dialog);
    }
    void settings(MainActivity activity){activity.openSettingsPage();}
    void openExternal(MainActivity activity,Intent intent){
        if(DedicatedSession.restricted(activity)){DedicatedSession.notice(activity);return;}
        if(DedicatedSession.next(activity)){
            new AlertDialog.Builder(activity).setTitle("打开外部链接？").setMessage(intent.getDataString())
                .setNegativeButton("取消",null).setPositiveButton("打开",(d,v)->{
                    if(DedicatedSession.restricted(activity)){DedicatedSession.notice(activity);return;}
                    try{activity.startActivity(intent);}catch(Exception error){Toast.makeText(activity,"链接未能打开。",Toast.LENGTH_SHORT).show();}
                }).show();
            return;
        }
        authenticate(activity,()->{temporaryMaintenance();stopTaskLock(activity);activity.setShowWhenLocked(false);try{activity.startActivity(intent);}catch(Exception error){Toast.makeText(activity,"链接未能打开。",Toast.LENGTH_SHORT).show();}});}
    void exit(Activity activity){
        setEnabled(false);stopTaskLock(activity);activity.setShowWhenLocked(false);activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try{context.getPackageManager().clearPackagePreferredActivities(context.getPackageName());}catch(Exception ignored){}
        try{ComponentName home=ComponentName.unflattenFromString(state.getString("original_home","com.miui.home/.launcher.Launcher"));activity.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){activity.startActivity(new Intent(Settings.ACTION_SETTINGS));}
        activity.finishAndRemoveTask();
    }
}
