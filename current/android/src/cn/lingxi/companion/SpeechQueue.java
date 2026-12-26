package cn.lingxi.companion;

/** The first phrase and the complete text can arrive in either order
 * relative to the first audio completion. Never enqueue either part twice. */
final class SpeechQueue {
    private String head="";
    String tail="";
    private boolean finished,playing;
    static String clean(String raw){
        return raw.replaceAll("(?i)\\[(?:mood|act|expr)\\s*[:：][^\\]]*\\]","")
            .replaceAll("\\[[^\\]]*$","").replaceAll("\\|{1,3}"," ")
            .replaceAll("[*\\x60#]","").replaceAll("\\s+"," ").trim();
    }
    void reset(){head=tail="";finished=playing=false;}
    String offer(String text){
        if(!head.isEmpty()||finished||text.startsWith("{")||text.contains("://"))return "";
        for(int i=0;i<Math.min(text.length(),56);i++){
            char c=text.charAt(i);
            if("（(“\"[".indexOf(c)>=0)return "";
            if(i>=3&&"。！？!?".indexOf(c)>=0||i>=12&&"，；".indexOf(c)>=0){
                head=text.substring(0,i+1);playing=true;return head;
            }
        }
        return "";
    }
    String finish(String text){
        if(finished)return "";
        if(!text.startsWith(head))return null;
        finished=true;tail=text.substring(head.length()).trim();
        return playing?"":take();
    }
    private String take(){
        String part=tail;tail="";playing=!part.isEmpty();return part;
    }
    String ended(){playing=false;return take();}
    boolean complete(){return finished&&!playing&&tail.isEmpty();}
}
