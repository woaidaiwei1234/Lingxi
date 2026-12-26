package cn.lingxi.companion;

/** Serial voice phases for DIY kiosk: listen → think → speak, never full-blast overlap. */
final class VoiceGate {
    enum Phase { IDLE, LISTENING, THINKING, SPEAKING }
    private Phase phase = Phase.IDLE;
    private String detail = "";

    synchronized Phase phase(){ return phase; }
    synchronized String detail(){ return detail; }
    synchronized boolean isListening(){ return phase == Phase.LISTENING; }
    synchronized boolean isThinking(){ return phase == Phase.THINKING; }
    synchronized boolean isSpeaking(){ return phase == Phase.SPEAKING; }
    synchronized boolean busy(){ return phase != Phase.IDLE; }

    /** Begin mic capture. Caller must stop TTS and endSpeak first. Refuses while thinking/speaking. */
    synchronized boolean beginListen(){
        if(phase == Phase.THINKING || phase == Phase.SPEAKING){
            detail = phase == Phase.THINKING ? "thinking" : "speaking";
            return false;
        }
        phase = Phase.LISTENING; detail = "listen"; return true;
    }
    synchronized void endListen(){
        if(phase == Phase.LISTENING){ phase = Phase.IDLE; detail = ""; }
    }
    synchronized void beginThink(){
        // Chat owns the pipe after ASR released listen.
        if(phase == Phase.LISTENING) return;
        phase = Phase.THINKING; detail = "think";
    }
    synchronized void endThink(){
        if(phase == Phase.THINKING){ phase = Phase.IDLE; detail = ""; }
    }
    /** Begin TTS. Refuses while mic is owned. May take over from THINKING (reply just arrived). */
    synchronized boolean beginSpeak(){
        if(phase == Phase.LISTENING){ detail = "listening"; return false; }
        phase = Phase.SPEAKING; detail = "speak"; return true;
    }
    synchronized void endSpeak(){
        if(phase == Phase.SPEAKING){ phase = Phase.IDLE; detail = ""; }
    }
    synchronized void reset(){ phase = Phase.IDLE; detail = ""; }

    synchronized org.json.JSONObject snapshot(){
        org.json.JSONObject info = new org.json.JSONObject();
        try{
            info.put("phase", phase.name().toLowerCase(java.util.Locale.ROOT));
            info.put("busy", phase != Phase.IDLE);
            info.put("detail", detail == null ? "" : detail);
        }catch(Exception ignored){}
        return info;
    }
}
