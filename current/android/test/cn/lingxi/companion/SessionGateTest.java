package cn.lingxi.companion;

import java.lang.reflect.*;

public final class SessionGateTest {
    static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
    static String verdict(String command,int history,boolean foreground,boolean unlocked,boolean hasPin,boolean allowed,boolean occupied,boolean ready){
        return SessionGate.reject(command,history,foreground,unlocked,hasPin,allowed,occupied,ready);
    }
    static void decisions(){
        for (int h=0;h<64;h++) {
            final boolean trained=(h&7)==7;
            check(verdict("rehearse",h,true,true,true,false,false,true)==null,"can rehearse unlocked");
            check((verdict("trial",h,true,true,true,true,false,true)==null)==trained,"trial needs all three unlocked exits "+h);
            check((verdict("activate",h,true,true,true,true,false,true)==null)==(h==63),"active requires six real exits "+h);
        }
        for(String c:new String[]{"trial","activate"}){
            check(verdict(c,63,true,true,true,false,false,true)!=null,"never allow pinning");
            check(verdict(c,63,true,true,true,true,false,false)!=null,"no keyguard or unrestricted power menu");
        }
        for(String c:new String[]{"rehearse","trial","activate"}){
            check(verdict(c,63,false,true,true,true,false,true)!=null,"background launch");
            check(verdict(c,63,true,false,true,true,false,true)!=null,"keyguard or screen off");
            check(verdict(c,63,true,true,false,true,false,true)!=null,"no local exit PIN");
            check(verdict(c,63,true,true,true,true,true,true)!=null,"existing lock");
        }
        check(verdict("true",63,true,true,true,true,false,true)!=null,"unknown command");
        check(SessionGate.proof(0,"rehearse","local")==1,"local preflight");
        check(SessionGate.proof(1,"rehearse","usb")==3,"usb preflight");
        check(SessionGate.proof(3,"rehearse","timeout")==7,"timeout preflight");
        check(SessionGate.proof(7,"trial","local")==15,"local in trial");
        check(SessionGate.proof(15,"trial","usb")==31,"usb in trial");
        check(SessionGate.proof(31,"trial","timeout")==63,"timeout in trial");
        check(SessionGate.proof(31,"trial","failure")==31,"an error is not an exit test");
        check(SessionGate.proof(0,"activate","usb")==0,"no promotion by production mode");
    }
    static void keys(){
        SessionGate.Chord c=new SessionGate.Chord();
        c.press(1,100);check(!c.fire(5000),"single key opened admin");
        c.press(2,5010);check(!c.fire(6300),"chord fired too soon");
        c.press(2,6400);check(c.fire(6620),"repeated downs cannot delay hold");
        check(!c.fire(8700),"should open once per hold");c.clear();
        c.press(2,10000);c.press(1,10005);c.up(1);check(!c.fire(12000),"released key left a callback");
        c.press(1,12005);check(!c.fire(12008),"must restart timer");check(c.fire(13600),"reverse order");
        c.clear();c.press(1,14000);c.press(2,14005);c.clear();check(!c.fire(20000),"focus loss retained old chord");
    }
    public static void main(String[] args){decisions();keys();System.out.println("PASS unlocked training, locked trials, one-shot session, authorization and volume chord");}
}
