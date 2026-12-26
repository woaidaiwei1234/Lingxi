package cn.lingxi.companion;
import android.app.Activity;
import android.view.WindowManager;
/** LINGXI-DEVICE-2026-11-02: app-window brightness without WRITE_SETTINGS. */
final class DisplaySettings {
    static final String PREFS="lingxi-display";
    private DisplaySettings(){}
    static int get(Activity activity){return activity.getSharedPreferences(PREFS,0).getInt("brightness",-1);}
    static void apply(Activity activity){
        WindowManager.LayoutParams params=activity.getWindow().getAttributes();
        int value=get(activity);
        params.screenBrightness=value<0?WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE:Math.max(.05f,Math.min(1f,value/100f));
        activity.getWindow().setAttributes(params);
    }
    static void set(Activity activity,int percent){
        activity.getSharedPreferences(PREFS,0).edit().putInt("brightness",percent<0?-1:Math.max(5,Math.min(100,percent))).apply();
        apply(activity);
    }
    static int systemPercent(Activity activity){
        try{int value=android.provider.Settings.System.getInt(activity.getContentResolver(),android.provider.Settings.System.SCREEN_BRIGHTNESS,128);return Math.max(5,Math.min(100,Math.round(value*100f/255f)));}
        catch(Exception error){return 80;}
    }
}
