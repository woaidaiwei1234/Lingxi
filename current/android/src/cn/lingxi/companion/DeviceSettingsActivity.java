package cn.lingxi.companion;
import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.net.Inet4Address;
import java.net.InetAddress;

/** LINGXI-DEVICE-2026-11-02: device page for window brightness and network access. */
public final class DeviceSettingsActivity extends Activity {
    private KioskController kiosk;
    private AdminEntry adminEntry;
    private static DeviceSettingsActivity active;
    static boolean adminShowing(){return active!=null&&active.adminEntry!=null&&active.adminEntry.shown();}
    static void closeAdmin(){if(active!=null&&active.adminEntry!=null)active.adminEntry.hide();}
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){
        if(adminEntry!=null&&adminEntry.key(e))return true;
        return super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
        if(adminEntry!=null)adminEntry.touch(e);
        return super.dispatchTouchEvent(e);
    }
    @Override protected void onPause(){if(adminEntry!=null)adminEntry.hide();super.onPause();}
    @Override protected void onDestroy(){
        if(adminEntry!=null)adminEntry.hide();
        if(active==this)active=null;
        super.onDestroy();
    }
    private TextView brightnessValue,networkStatus,networkDetail;
    private SeekBar brightnessBar;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(DedicatedSession.next(this)){active=this;adminEntry=new AdminEntry(this);}
        kiosk=new KioskController(this);kiosk.applyWindow(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xff121217);getWindow().setNavigationBarColor(0xff121217);
        setContentView(build());
        immersive();
        DisplaySettings.apply(this);
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}

    private LinearLayout card(){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(18);card.setPadding(pad,dp(16),pad,dp(16));
        GradientDrawable background=new GradientDrawable();background.setColor(0xff1b1b24);background.setCornerRadius(dp(16));background.setStroke(dp(1),0x18f5f0eb);card.setBackground(background);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);params.bottomMargin=dp(12);card.setLayoutParams(params);
        return card;
    }

    private TextView text(String value,int size,int color){
        TextView view=new TextView(this);view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setLineSpacing(0,1.15f);return view;
    }

    private View build(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xff121217);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(26),dp(14),dp(26),dp(20));scroll.addView(root);

        LinearLayout top=new LinearLayout(this);top.setOrientation(LinearLayout.HORIZONTAL);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back=text("← 返回",15,0xffb99df2);back.setPadding(dp(4),dp(10),dp(16),dp(10));back.setOnClickListener(view->finish());top.addView(back);
        TextView title=text("设备设置",22,0xfff5f0eb);title.setPadding(dp(4),dp(6),0,dp(6));top.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        root.addView(top);
        TextView subtitle=text("网络与亮度",12,0xff9f98ad);subtitle.setPadding(dp(4),0,0,dp(14));root.addView(subtitle);

        LinearLayout brightnessCard=card();
        TextView brightnessTitle=text("屏幕亮度",16,0xfff5f0eb);
        brightnessValue=text("",13,0xffb99df2);
        LinearLayout brightnessHeader=new LinearLayout(this);brightnessHeader.setOrientation(LinearLayout.HORIZONTAL);brightnessHeader.setGravity(Gravity.CENTER_VERTICAL);
        brightnessHeader.addView(brightnessTitle,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        brightnessHeader.addView(brightnessValue);brightnessCard.addView(brightnessHeader);

        brightnessBar=new SeekBar(this);brightnessBar.setMax(100);
        int stored=DisplaySettings.get(this),current=stored<0?DisplaySettings.systemPercent(this):stored;
        brightnessBar.setProgress(current);
        brightnessValue.setText(stored<0?"跟随系统":current+"%");
        brightnessBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){
                if(!fromUser)return;int value=Math.max(5,progress);brightnessValue.setText(value+"%");DisplaySettings.set(DeviceSettingsActivity.this,value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        brightnessCard.addView(brightnessBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(48)));

        Button reset=new Button(this);reset.setText("恢复系统亮度");reset.setAllCaps(false);reset.setOnClickListener(view->{DisplaySettings.set(this,-1);int value=DisplaySettings.systemPercent(this);brightnessBar.setProgress(value);brightnessValue.setText("跟随系统");});
        brightnessCard.addView(reset,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(brightnessCard);

        LinearLayout networkCard=card();
        networkCard.addView(text("网络",16,0xfff5f0eb));
        networkStatus=text("正在读取…",19,0xff7bd8a8);networkStatus.setPadding(0,dp(8),0,dp(2));networkCard.addView(networkStatus);
        networkDetail=text("",12,0xff9f98ad);networkCard.addView(networkDetail);
        LinearLayout networkButtons=new LinearLayout(this);networkButtons.setOrientation(LinearLayout.HORIZONTAL);networkButtons.setPadding(0,dp(12),0,0);
        Button refresh=new Button(this);refresh.setText("刷新");refresh.setAllCaps(false);refresh.setOnClickListener(view->updateNetwork());
        Button open=new Button(this);open.setText("打开网络设置");open.setAllCaps(false);open.setOnClickListener(view->openNetwork());
        networkButtons.addView(refresh);networkButtons.addView(open);networkCard.addView(networkButtons);
        networkCard.addView(text("网络配置由 Android 系统面板完成，不在应用内保存 Wi-Fi 密码。",11,0xff89998b));
        root.addView(networkCard);

        TextView footer=text("临时维护窗口为 2 分钟；返回灵犀后会自动恢复专用终端。",11,0xff89998b);footer.setPadding(dp(4),dp(4),0,0);root.addView(footer);
        return scroll;
    }

    private void updateNetwork(){
        if(networkStatus==null)return;
        try{
            ConnectivityManager manager=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            Network network=manager.getActiveNetwork();NetworkCapabilities capabilities=manager.getNetworkCapabilities(network);
            String type="未连接";
            if(capabilities!=null){
                if(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))type="Wi-Fi";
                else if(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))type="移动网络";
                else if(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))type="有线网络";
                else type="其他网络";
            }
            networkStatus.setText(type);
            String address="";
            LinkProperties properties=manager.getLinkProperties(network);
            if(properties!=null)for(LinkAddress link:properties.getLinkAddresses()){
                InetAddress inet=link.getAddress();
                if(inet instanceof Inet4Address&&!inet.isLoopbackAddress()){address=inet.getHostAddress();break;}
            }
            networkDetail.setText(address.isEmpty()?"未读取到 IPv4 地址":"IP 地址 "+address);
        }catch(Exception error){
            networkStatus.setText("网络状态不可用");networkDetail.setText("请打开系统网络设置检查连接。");
        }
    }

    private void openNetwork(){
        if(DedicatedSession.restricted(this)){DedicatedSession.notice(this);return;}
        kiosk.temporaryMaintenance();
        try{stopLockTask();}catch(Exception ignored){}
        setShowWhenLocked(false);
        Intent intent;
        if(Build.VERSION.SDK_INT>=29)intent=new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
        else intent=new Intent(Settings.ACTION_WIFI_SETTINGS);
        try{startActivity(intent);}
        catch(Exception first){try{startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));}catch(Exception second){Toast.makeText(this,"系统网络设置未能打开。",Toast.LENGTH_SHORT).show();}}
    }

    private void immersive(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override protected void onResume(){
        super.onResume();DedicatedSession.checkDeadline(this);
        if(kiosk!=null)kiosk.applyWindow(this);
        DisplaySettings.apply(this);immersive();updateNetwork();
    }
}
