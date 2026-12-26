package cn.lingxi.companion;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.util.Base64;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** A native keypad, independent of the web page, IME, account, and network. */
final class AdminEntry {
    static final int DIGITS=12, ITERATIONS=600000;
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Object VERIFY_LOCK=new Object();
    private final Activity activity;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final SessionGate.Chord chord=new SessionGate.Chord();
    private final Runnable held=()->{if(chord.fire(SystemClock.uptimeMillis()))show();};
    private boolean combination;
    private int fingers;
    private final Runnable touchHeld=()->{if(fingers==2)show();};
    private Dialog dialog;
    private char[] pin;
    private int n;
    private boolean verifying;
    private TextView field,feedback;
    private final Runnable expire=this::hide;
    AdminEntry(Activity a){activity=a;}

    static boolean provisioned(Context c) {
        SharedPreferences prefs=c.getSharedPreferences("lingxi-admin",0);
        try {
            return prefs.getBoolean("provisioned",false) && prefs.getInt("pin_version",0)==2 &&
                Base64.decode(prefs.getString("salt",""),Base64.NO_WRAP).length==24 &&
                Base64.decode(prefs.getString("password_hash",""),Base64.NO_WRAP).length==32;
        }catch(RuntimeException unavailable){return false;}
    }

    static String verify(Context c,char[] input){
        byte[] actual=null,reference=null,salt=null;
        PBEKeySpec request=null;
        try {
            synchronized(VERIFY_LOCK) {
                if(!provisioned(c) || input==null || input.length!=DIGITS)return "请使用本机管理员口令";
                SharedPreferences prefs=c.getSharedPreferences("lingxi-admin",0);
                long now=SystemClock.elapsedRealtime(),until=prefs.getLong("retry_tick",0);
                int boot=android.provider.Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
                if(boot==prefs.getInt("retry_boot",-2) && until>now && until-now<=30000)
                    return "请在 "+((until-now+999)/1000)+" 秒后重试";
                reference=Base64.decode(prefs.getString("password_hash",""),Base64.NO_WRAP);
                salt=Base64.decode(prefs.getString("salt",""),Base64.NO_WRAP);
                request=new PBEKeySpec(input,salt,ITERATIONS,256);
                actual=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(request).getEncoded();
                boolean ok=MessageDigest.isEqual(actual,reference);
                int failures=ok?0:prefs.getInt("failures",0)+1;
                boolean wait=failures>=5;
                if(!prefs.edit().putInt("failures",wait?0:failures).putInt("retry_boot",boot)
                    .putLong("retry_tick",wait?SystemClock.elapsedRealtime()+30000:0).commit())
                    return "无法写入验证状态，请使用 USB 救援";
                if(ok)return null;
                return wait?"请等待 30 秒后再试":"口令不正确，请重试";
            }
        } catch(Exception e){return "验证不可用，请使用 USB 救援";}
        finally{
            if(input!=null)Arrays.fill(input,'\0');
            if(request!=null)request.clearPassword();
            if(actual!=null)Arrays.fill(actual,(byte)0);
            if(reference!=null)Arrays.fill(reference,(byte)0);
            if(salt!=null)Arrays.fill(salt,(byte)0);
        }
    }

    boolean key(KeyEvent event){
        int k=event.getKeyCode(),bit=k==KeyEvent.KEYCODE_VOLUME_UP?1:k==KeyEvent.KEYCODE_VOLUME_DOWN?2:0;
        if(bit==0||!DedicatedSession.running())return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN) {
            if(event.getRepeatCount()==0){
                chord.press(bit,SystemClock.uptimeMillis());
                if(chord.both()){combination=true;ui.removeCallbacks(held);ui.postDelayed(held,SessionGate.Chord.HOLD);}
            }
        } else if(event.getAction()==KeyEvent.ACTION_UP){
            ui.removeCallbacks(held);chord.up(bit);
            if(!combination&&!event.isCanceled()){
                AudioManager audio=(AudioManager)activity.getSystemService(Context.AUDIO_SERVICE);
                if(audio!=null)audio.adjustSuggestedStreamVolume(bit==1?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,AudioManager.FLAG_SHOW_UI);
            }
            if(chord.empty())combination=false;
        }
        return true;
    }
    void touch(MotionEvent e){
        if(!DedicatedSession.running())return;
        if(e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount()==2) {
            int width=activity.getWindow().getDecorView().getWidth();
            float radius=dp(64);
            if(width>radius*3 && e.getY(0)<radius && e.getY(1)<radius &&
               Math.min(e.getX(0),e.getX(1))<radius && Math.max(e.getX(0),e.getX(1))>width-radius){
                fingers=2;ui.removeCallbacks(touchHeld);ui.postDelayed(touchHeld,2000);
            }
        } else if(e.getActionMasked()!=MotionEvent.ACTION_MOVE){
            fingers=0;ui.removeCallbacks(touchHeld);
        }
    }
    void cancelHold(){ui.removeCallbacks(held);ui.removeCallbacks(touchHeld);chord.clear();combination=false;fingers=0;}
    void hide(){cancelHold();if(dialog!=null)dialog.dismiss();clear();}
    private void clear(){
        ui.removeCallbacks(expire);
        if(pin!=null)Arrays.fill(pin,'\0');
        pin=null;n=0;dialog=null;field=feedback=null;verifying=false;
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private TextView label(String text,int size,int color){
        TextView v=new TextView(activity);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(dp(4),dp(3),dp(4),dp(3));return v;
    }
    private Button button(String label,boolean primary){
        Button b=new Button(activity);b.setAllCaps(false);b.setText(label);b.setTextColor(primary?Color.WHITE:0xff1b4050);
        b.setTextSize(16);b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinHeight(0);
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(13));bg.setColor(primary?0xff176477:0xffe4edf2);
        b.setBackground(bg);b.setFilterTouchesWhenObscured(true);
        b.setSoundEffectsEnabled(false);return b;
    }
    private LinearLayout.LayoutParams weight(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.setMargins(dp(3),dp(3),dp(3),dp(3));return p;}
    private void update(){
        if(field==null)return;
        StringBuilder mask=new StringBuilder();
        for(int i=0;i<DIGITS;i++){if(i>0&&i%4==0)mask.append(' ');mask.append(i<n?'●':'○');}
        field.setText(mask);ui.removeCallbacks(expire);ui.postDelayed(expire,60000);
    }
    private void enter(int value){
        if(verifying||pin==null)return;
        if(value==-2){
            if(n!=DIGITS){feedback.setText("请输入完整的 12 位数字");return;}
            verifying=true;
            final Dialog shown=dialog;
            final char[] work=pin.clone();Arrays.fill(pin,'\0');n=0;update();
            feedback.setText("正在本机验证…");
            WORK.execute(()->{
                String error=verify(activity.getApplicationContext(),work);
                ui.post(()->{
                    if(dialog!=shown||!shown.isShowing()||activity.isFinishing()||activity.isDestroyed())return;
                    verifying=false;
                    if(error==null){
                        hide();
                        DedicatedSession.release(activity,"local");
                    }else{feedback.setText(error);update();}
                });
            });return;
        }
        if(value<0){if(n>0)pin[--n]='\0';}
        else if(n<DIGITS)pin[n++]=(char)('0'+value);
        feedback.setText("输入 12 位数字后点确认");update();
    }
    boolean shown(){return dialog!=null&&dialog.isShowing();}
    void show(){
        if(shown()||activity.isFinishing()||activity.isDestroyed()||!activity.hasWindowFocus())return;
        if(!provisioned(activity)){Toast.makeText(activity,"尚未通过本机电脑配置专机口令",Toast.LENGTH_SHORT).show();return;}
        KeyguardManager keyguard=(KeyguardManager)activity.getSystemService(Context.KEYGUARD_SERVICE);
        if(keyguard==null||keyguard.isKeyguardLocked()||keyguard.isDeviceLocked())return;
        final Dialog d=new Dialog(activity,android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=d.getWindow();w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        w.setTitle("LingxiAdministrator");w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        pin=new char[DIGITS];n=0;dialog=d;
        LinearLayout root=new LinearLayout(activity);root.setBackgroundColor(0xfff6fafb);
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.setPadding(dp(18),dp(14),dp(18),dp(14));root.setGravity(Gravity.CENTER);
        LinearLayout left=new LinearLayout(activity);left.setOrientation(LinearLayout.VERTICAL);left.setGravity(Gravity.CENTER_VERTICAL);
        left.setPadding(dp(5),0,dp(12),0);
        left.addView(label("管理员退出",21,0xff15394d));
        left.addView(label("验证后回到 MIUI 桌面",14,0xff416476));
        field=label("",17,0xff176477);field.setSingleLine();field.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        left.addView(field,new LinearLayout.LayoutParams(-1,dp(51)));
        feedback=label("输入 12 位数字后点确认",13,0xff376075);left.addView(feedback,new LinearLayout.LayoutParams(-1,dp(51)));
        Button stay=button("留在灵犀",false);stay.setOnClickListener(v->hide());left.addView(stay,new LinearLayout.LayoutParams(-1,dp(47)));
        LinearLayout keys=new LinearLayout(activity);keys.setOrientation(LinearLayout.VERTICAL);
        for(int row=0;row<4;row++){
            LinearLayout line=new LinearLayout(activity);keys.addView(line,new LinearLayout.LayoutParams(-1,0,1));
            for(int col=0;col<3;col++){
                int i=row*3+col;final int v=i<9?i+1:i==9?-1:i==10?0:-2;
                Button b=button(v==-2?"确认":v==-1?"退格":Integer.toString(v),v==-2);
                b.setOnClickListener(view->enter(v));line.addView(b,weight());
            }
        }
        root.addView(left,new LinearLayout.LayoutParams(0,-1,.45f));
        root.addView(keys,new LinearLayout.LayoutParams(0,Math.min(dp(296),Math.round(activity.getResources().getDisplayMetrics().heightPixels*.88f)),.55f));
        d.setContentView(root);d.setOwnerActivity(activity);d.setCanceledOnTouchOutside(false);
        d.setOnDismissListener(ig->{if(dialog==d)clear();});
        d.setOnKeyListener((a,k,e)->k==KeyEvent.KEYCODE_VOLUME_UP||k==KeyEvent.KEYCODE_VOLUME_DOWN);
        d.show();update();
    }
}
