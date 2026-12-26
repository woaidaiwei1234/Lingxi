package cn.lingxi.companion;
import android.media.AudioRecord;
import android.os.Handler;
import org.vosk.Recognizer;
import org.json.*;
import static cn.lingxi.companion.RouteTest.check;

public final class CaptureTest {
    static void ignored(AudioRecord in,int label)throws Exception{
        int blocks=Recognizer.blocks.get();
        in.feed(label,15);
        Handler.await(()->Recognizer.blocks.get()>=blocks+3,"consume synthetic frames");
        check(AudioRecord.current==in,"unexpected endpoint for label "+label);
    }
    public static void main(String[] args)throws Exception{
        MobileSession.install();
        try(MobileSession s=new MobileSession(args[0],"oliya")){
            AudioRecord in=s.mic();
            ignored(in,66);ignored(in,88);ignored(in,25);
            check(Wire.cloud.isEmpty(),"draft or empty final sent");
            s.say();Handler.await(()->!s.speech.id.isEmpty(),"first reply");
            check(Wire.cloud.size()==1,"duplicate voice request");
            JSONArray messages=Wire.cloud.remove().getJSONArray("messages");
            check("你好".equals(messages.getJSONObject(messages.length()-1).getString("content")),"wrong transcript");
            check(s.turns.isEmpty(),"unplayed answer saved");
            String old=s.speech.id;
            s.call.interrupt();s.call.speechEvent("end",old,0);AudioRecord second=s.mic();
            check(s.turns.isEmpty(),"old playback entered new turn");
            s.call.mute(true);Handler.await(()->AudioRecord.current==null,"muted capture");
            check("muted".equals(s.state()),"muted state missing");
            s.call.mute(false);AudioRecord third=s.mic();check(third!=second,"old capture reused");
            System.out.println("PASS low-amplitude final, partial/empty suppression, interrupt and mute");
            // An endpoint is ready in the old recognizer but hasn't arrived on
            // the main looper when the caller interrupts.
            int n=Recognizer.endpoints.get();third.feed(111,5);
            long until=System.nanoTime()+2_000_000_000L;
            while(Recognizer.endpoints.get()==n&&System.nanoTime()<until)Thread.yield();
            check(Recognizer.endpoints.get()!=n,"old recognizer did not consume fixture");
            s.call.interrupt();Handler.await(()->AudioRecord.current!=null&&AudioRecord.current!=third,"new turn");
            AudioRecord next=s.mic();ignored(next,25);ignored(next,25);
            check(Wire.cloud.isEmpty()&&s.turns.isEmpty(),"old recognition committed");
            s.say();Handler.await(()->!s.speech.id.isEmpty(),"next turn starts");s.endSpeech();
            check(s.turns.size()==1,"expected exactly one completed turn");
            s.mic();s.call.stop("test stop");
            Handler.await(()->AudioRecord.current==null,"hangup");
            check(!s.call.active()&&"ended".equals(s.state()),"hangup ignored");
            System.out.println("PASS delayed callbacks, committed history and hangup");
        }
        try(MobileSession s=new MobileSession(args[0],"oliya")){
            java.util.Set<String> ids=new java.util.HashSet<>();
            for(int i=0;i<20;i++){
                if(i%4==0){
                    AudioRecord previous=s.mic();
                    s.call.mute(true);s.call.mute(false);
                    check(s.mic()!=previous,"unmute retained stopped capture");
                }
                if(i%5==0){
                    AudioRecord previous=s.mic();
                    s.call.interrupt();
                    check(s.mic()!=previous,"interrupt retained stopped capture");
                }
                AudioRecord before=s.mic();s.say();
                check(before.count.get()<600,"waited for hard cap");
                Handler.await(()->!s.speech.id.isEmpty(),"delayed answer");
                check(s.turns.size()==i,"saved unplayed answer");
                check(Wire.cloud.size()==1,"expected one synthetic request");
                JSONArray prompt=Wire.cloud.remove().getJSONArray("messages");
                check(prompt.length()<=14,"unbounded context");
                s.endSpeech();s.mic();
                check(s.turns.size()==i+1&&ids.add(s.turns.get(i).getString("id")),"turn duplication");
            }
            s.call.stop("test stop");
            check(!s.call.active()&&s.call.snapshot().optString("transcript").isEmpty(),"stale transcript");
            System.out.println("PASS 20 quiet synthetic turns, no hard cap, duplicate requests or unplayed turns");
        }
    }
}
