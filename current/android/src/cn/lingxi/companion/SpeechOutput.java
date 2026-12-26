package cn.lingxi.companion;
import android.content.*;
/** Online by default, with the existing offline model available as fallback.
 *  LINGXI-VOICE-2026-11-03: unload Kokoro after offline utterance when online is preferred,
 *  so local LLM + Kokoro + Vosk do not stay peaked together. */
final class SpeechOutput {
 private final Context context;private final NativeTts.Listener listener;private final SharedPreferences preferences;
 private final OnlineTts online;private volatile NativeTts offline;private volatile String engine="edge-online";private Utterance active;private boolean closed;
 private static final class Utterance {
   final String id,text,preset;final double speed;boolean played,fallback;
   Utterance(String id,String text,String preset,double speed){this.id=id;this.text=text;this.preset=preset;this.speed=speed;}
 }
 SpeechOutput(Context context,NativeTts.Listener listener){this.context=context.getApplicationContext();this.listener=listener;preferences=context.getSharedPreferences("lingxi-tts",0);online=new OnlineTts(this::onlineEvent);if(!onlineMode()){engine="kokoro-offline";offline();}}
 boolean onlineMode(){return preferences.getBoolean("online",true);}
 synchronized void prepare(){if(!closed&&onlineMode())online.prepare();}
 synchronized void prime(String text,String preset,double speed,String id){
   if(!closed&&onlineMode()&&active!=null&&!active.fallback&&active.id.equals(id))online.prime(text,preset,speed);
 }
 synchronized void setOnline(boolean value){if(closed)return;stop();preferences.edit().putBoolean("online",value).apply();engine=value?"edge-online":"kokoro-offline";if(value)unloadOffline();else offline();listener.event("ready","",0);}
 private synchronized NativeTts offline(){if(offline==null)offline=new NativeTts(context,this::offlineEvent);return offline;}
 private synchronized void unloadOffline(){if(offline==null)return;NativeTts old=offline;offline=null;old.close();}
 boolean ready(){return onlineMode()||offline!=null&&offline.ready();}
 String state(){return onlineMode()?"ready":offline==null?"loading":offline.state();}
 String engine(){return engine;}
 synchronized void speak(String text,String preset,double speed,String id){if(closed)return;stop();if(id==null||id.isEmpty())return;active=new Utterance(id,text,preset,speed);if(onlineMode()){engine="edge-online";online.speak(text,preset,speed,id);}else{engine="kokoro-offline";active.fallback=true;offline().speak(text,preset,speed,id);}}
 private synchronized void onlineEvent(String state,String id,double level){
   Utterance current=active;if(closed||current==null||!current.id.equals(id)||current.fallback)return;
   if("error".equals(state)){online.stop();if(current.played){active=null;listener.event("error",id,0);return;}current.fallback=true;engine="kokoro-fallback";listener.event("fallback",id,0);offline().speak(current.text,current.preset,current.speed,id);}
   else{if("start".equals(state))current.played=true;if("end".equals(state))active=null;listener.event(state,id,level);}
 }
 private synchronized void offlineEvent(String state,String id,double level){
   if(closed)return;
   if("ready".equals(state)||"unavailable".equals(state)){listener.event(state,id,level);return;}
   if(active==null||!active.fallback||!active.id.equals(id))return;
   if("end".equals(state)||"error".equals(state)){
     boolean wasFallback="kokoro-fallback".equals(engine)||onlineMode();
     active=null;listener.event(state,id,level);
     // Free Kokoro after one-shot fallback so the next local LLM turn has RAM.
     if(wasFallback&&onlineMode())unloadOffline();
     return;
   }
   listener.event(state,id,level);
 }
 synchronized void stop(){active=null;online.stop();if(offline!=null)offline.stop();}
 synchronized void close(){if(closed)return;closed=true;stop();online.close();unloadOffline();}
}
