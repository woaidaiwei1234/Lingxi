package cn.lingxi.companion;

public final class SpeechQueueTest {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        SpeechQueue q=new SpeechQueue();
        String first="到家了啊。",next="先坐下。",whole=first+next;
        for(boolean early:new boolean[]{true,false}){
            q.reset();
            require(q.offer("到家了").isEmpty());
            require(q.offer(first).equals(first));
            require(q.offer(whole).isEmpty());
            if(early)require(q.ended().isEmpty()&&!q.complete());
            String pending=q.finish(whole);
            require((early?pending:q.ended()).equals(next));
            require(!q.complete()&&q.ended().isEmpty()&&q.complete());
            require(q.finish(whole).isEmpty());
        }
        q.reset();require(q.finish("嗯。").equals("嗯。"));
        require(!q.complete()&&q.ended().isEmpty()&&q.complete());
        q.reset();q.offer(first);require(q.finish("刚才说错了。")==null);
        q.reset();q.offer(first);q.finish(whole);q.reset();require(q.ended().isEmpty()&&!q.complete());
        String raw="**"+first+"**|||"+next+"[mood:happy]";
        require(SpeechQueue.clean(raw).equals(first+" "+next));
        require(SpeechQueue.clean(first+"[act:ha").equals(first));
        System.out.println("PASS mobile speech ordering, cancellation, formatting and revised replies");
    }
}
