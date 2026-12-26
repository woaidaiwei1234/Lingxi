package cn.lingxi.companion;
import android.app.Instrumentation;
import android.os.Bundle;

/** Pure gate sequencing check; no mic/TTS models required. */
public final class VoiceSerialSmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle output=new Bundle();
        try{
            VoiceGate gate=new VoiceGate();
            if(!gate.beginListen())throw new Exception("listen");
            if(gate.beginSpeak())throw new Exception("speak-while-listen");
            gate.endListen();
            gate.beginThink();
            if(gate.beginListen())throw new Exception("listen-while-think");
            // reply path: speak may take over thinking without explicit endThink
            if(!gate.beginSpeak())throw new Exception("speak-from-think");
            if(gate.beginListen())throw new Exception("listen-while-speak");
            gate.endSpeak();
            if(!gate.beginListen())throw new Exception("listen-after");
            gate.endListen();
            output.putString("result","serial-ok");
            finish(0,output);
        }catch(Exception error){
            output.putString("error",error.getMessage());
            finish(1,output);
        }
    }
}
