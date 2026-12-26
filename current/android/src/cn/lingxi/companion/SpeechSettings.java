package cn.lingxi.companion;
import android.app.*;
import android.content.*;
import android.text.InputType;
import android.widget.*;
import java.net.URI;

final class SpeechSettings {
    private final SharedPreferences preferences;
    private final CredentialStore credentials;
    SpeechSettings(Context context){preferences=context.getSharedPreferences("lingxi-speech",0);credentials=new CredentialStore(context);}
    String mode(){return preferences.getString("mode","online");}
    String endpoint(){return preferences.getString("endpoint","https://api.siliconflow.cn/v1/audio/transcriptions");}
    String model(){return preferences.getString("model","FunAudioLLM/SenseVoiceSmall");}
    String key(){return credentials.get("asr");}
    boolean configured(){return !key().isEmpty();}
    boolean fallback(){return preferences.getBoolean("fallback",true);}
    void show(Activity activity,Runnable saved){
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);int padding=(int)(18*activity.getResources().getDisplayMetrics().density);layout.setPadding(padding,8,padding,8);
        RadioGroup modes=new RadioGroup(activity);RadioButton online=new RadioButton(activity),offline=new RadioButton(activity);online.setId(10);offline.setId(11);online.setText("联网识别优先");offline.setText("仅在手机上识别");modes.addView(online);modes.addView(offline);modes.check("offline".equals(mode())?11:10);layout.addView(modes);
        EditText endpoint=new EditText(activity),model=new EditText(activity),key=new EditText(activity);endpoint.setSingleLine();model.setSingleLine();key.setSingleLine();endpoint.setText(endpoint());model.setText(model());endpoint.setHint("HTTPS 识别接口地址");model.setHint("模型名称");key.setHint(configured()?"服务密钥（留空保持已有密钥）":"语音识别服务密钥");key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);layout.addView(endpoint);layout.addView(model);layout.addView(key);
        CheckBox backup=new CheckBox(activity),clear=new CheckBox(activity);backup.setText("联网失败时转为离线备用");backup.setChecked(fallback());clear.setText("清除已保存的识别密钥");layout.addView(backup);layout.addView(clear);
        TextView notice=new TextView(activity);notice.setText("开启联网识别后，语音输入和通话将每段录音发送至所选服务，最长30秒，不保存录音。默认接入硅基流动 SenseVoice，需该服务的密钥；DeepSeek 密钥仅用于聊天。密钥在本机加密保存。");notice.setTextSize(12);layout.addView(notice);
        ScrollView scroll=new ScrollView(activity);scroll.addView(layout);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("语音输入设置").setView(scroll).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            try{
                URI uri=new URI(endpoint.getText().toString().trim());String selectedModel=model.getText().toString().trim(),secret=key.getText().toString().trim();
                if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null){endpoint.setError("请输入有效的 HTTPS 地址");return;}
                if(selectedModel.isEmpty()||selectedModel.length()>160||selectedModel.matches("(?s).*[\\r\\n].*")){model.setError("模型名称无效");return;}
                if(!secret.isEmpty()&&!secret.matches("[\\x21-\\x7e]{10,512}")){key.setError("服务密钥格式无效");return;}
                if(clear.isChecked())credentials.put("asr","");else if(!secret.isEmpty())credentials.put("asr",secret);
                preferences.edit().putString("mode",modes.getCheckedRadioButtonId()==11?"offline":"online").putString("endpoint",uri.toString()).putString("model",selectedModel).putBoolean("fallback",backup.isChecked()).commit();key.setText("");dialog.dismiss();saved.run();Toast.makeText(activity,configured()?"识别设置已保存。":"已保存。联网密钥尚未配置，当前可使用离线备用。",Toast.LENGTH_LONG).show();
            }catch(Exception error){key.setError("设置未能保存，请重试。");}
        }));KioskController.showDialog(activity,dialog);
    }
}
