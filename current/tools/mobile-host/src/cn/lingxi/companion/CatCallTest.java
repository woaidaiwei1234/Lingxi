package cn.lingxi.companion;
import android.media.*;
import android.os.Handler;
import org.json.*;
import static cn.lingxi.companion.RouteTest.check;
import static cn.lingxi.companion.RouteTest.test;

public final class CatCallTest {
    static final String JSON="{\"meow\":\"喵喵\",\"translation\":\"纸箱给我。\",\"emotion\":\"happy\"}";
    static void verifyHistory(JSONArray rows,int count){
        check(rows.length()==count*2+2,"unexpected history length "+rows.length());
        for(int i=2;i<rows.length()-1;i+=2){
            JSONObject example=rows.getJSONObject(i);
            check("assistant".equals(example.getString("role")),"role order");
            JSONObject reply=new JSONObject(example.getString("content"));
            check("喵喵".equals(reply.getString("meow"))&&"纸箱给我。".equals(reply.getString("translation")),"invalid cat example");
        }
    }
    static void successful(MobileSession s)throws Exception{
        int before=s.turns.size();
        Wire.response=JSON;s.say();
        Handler.await(()->s.turns.size()>before||!s.call.active(),"successful turn");
        check(s.turns.size()==before+1,"success not committed");
        check("喵喵（纸箱给我。）".equals(s.turns.get(before).getString("reply")),"caption not meant for display");
        check(s.speech.id.isEmpty(),"translation must not be spoken");s.mic();
    }
    public static void main(String[] args)throws Exception{
        MobileSession.install();
        test("12 mobile cat turns always keep bounded JSON examples",()->{
            try(MobileSession s=new MobileSession(args[0],"tororo")){
                for(int i=0;i<12;i++){
                    successful(s);
                    verifyHistory(Wire.cloud.remove().getJSONArray("messages"),Math.min(i,6));
                }
            }
        });
        for(boolean badAudio:new boolean[]{false,true}){
            test("second turn recovers from "+(badAudio?"pre-play failure":"invalid reply"),()->{
                try(MobileSession s=new MobileSession(args[0],"tororo")){
                    successful(s);Wire.cloud.clear();
                    AudioTrack.failNextWrite=badAudio;Wire.response=badAudio?JSON:"not JSON";
                    s.say();Handler.await(()->!s.call.active()||AudioRecord.current!=null,"recover to listening");
                    check(s.call.active()&&s.turns.size()==1,"recoverable turn dropped call or saved an unheard reply");
                    check(!s.call.snapshot().optString("message").isEmpty(),"no recovery notice");
                    check(s.call.snapshot().optString("reply").isEmpty(),"failed caption retained");
                    Wire.cloud.clear();successful(s);
                    verifyHistory(Wire.cloud.remove().getJSONArray("messages"),1);
                }
            });
        }
        test("malformed initial history discarded, legacy captions normalized",()->{
            try(MobileSession s=new MobileSession(args[0],"tororo")){
                JSONArray lines=new JSONArray();
                for(String caption:new String[]{"喵喵（纸箱给我。）","garbage",JSON}){
                    lines.put(new JSONObject().put("role","user").put("content","上一句话"));
                    lines.put(new JSONObject().put("role","assistant").put("content",caption));
                }
                JSONObject cfg=s.api.callConfiguration("tororo",new JSONObject().put("messages",lines));
                Wire.response=JSON;
                s.api.mobileReply(new ApiEngine.Call(),"tororo",cfg,cfg.getJSONArray("history"),"你好");
                verifyHistory(Wire.cloud.remove().getJSONArray("messages"),2);
            }
        });
        test("authorization error ends call instead of silently listening",()->{
            try(MobileSession s=new MobileSession(args[0],"tororo")){
                Wire.status=401;s.say();
                Handler.await(()->!s.call.active(),"auth error");
                check("error".equals(s.state())&&s.turns.isEmpty()&&AudioRecord.current==null,"wrong auth failure behavior");
            }
        });
        test("interrupt during PCM play discards reply and releases playback",()->{
            try(MobileSession s=new MobileSession(args[0],"tororo")){
                AudioTrack.hold=true;Wire.response=JSON;s.say();
                Handler.await(()->AudioTrack.playing.get()>0,"playback");s.call.interrupt();s.mic();
                check(AudioTrack.playing.get()==0&&s.turns.isEmpty(),"stale cat voice or committed fiction");
            }
        });
        if(RouteTest.failures>0)throw new AssertionError(RouteTest.failures+" mobile cat failure(s)");
    }
}
