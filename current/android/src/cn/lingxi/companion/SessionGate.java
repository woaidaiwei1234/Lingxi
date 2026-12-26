package cn.lingxi.companion;

/** A rehearsal never starts Android lock task. Only successful releases earn a proof bit. */
final class SessionGate {
    static final int READY=63;
    static String reject(String mode,int history,boolean foreground,boolean unlocked,
                         boolean provisioned,boolean allowed,boolean occupied,boolean keyguardPolicy) {
        if(!"rehearse".equals(mode) && !"trial".equals(mode) && !"activate".equals(mode))return "unknown";
        if(occupied)return "occupied";
        if(!foreground)return "background";
        if(!unlocked)return "locked";
        if(!provisioned)return "missing_pin";
        if("rehearse".equals(mode))return null;
        if(!allowed)return "not_allowlisted";
        if(!keyguardPolicy)return "missing_keyguard_policy";
        if((history & 7)!=7)return "missing_rehearsals";
        if("activate".equals(mode) && (history & READY)!=READY)return "missing_trials";
        return null;
    }
    static int proof(int old,String mode,String reason) {
        int b="local".equals(reason)?1:"usb".equals(reason)?2:"timeout".equals(reason)?4:0;
        return old | ("rehearse".equals(mode)?b:"trial".equals(mode)?b<<3:0);
    }
    static final class Chord {
        static final long HOLD=1500L;
        private int down;
        private boolean used;
        private long start=-1;
        void press(int bit,long now){
            if((down & bit)!=0)return;
            down|=bit;
            if(down==3){start=now;used=false;}
        }
        boolean fire(long now){
            if(used||down!=3||start<0||now-start<HOLD)return false;
            used=true;
            return true;
        }
        boolean both(){return down==3;}
        boolean empty(){return down==0;}
        void up(int bit){down&=~bit;start=-1;}
        void clear(){used=false;down=0;start=-1;}
    }
    private SessionGate(){}
}
