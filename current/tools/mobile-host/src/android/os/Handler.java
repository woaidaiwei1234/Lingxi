package android.os;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Only the test's main thread runs the main queue. No sleeping to guess async completion. */
public final class Handler {
    private static final BlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
    private static final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"fixture-clock"); t.setDaemon(true);return t;
    });
    private final Map<Runnable,Future<?>> scheduled=new ConcurrentHashMap<>();
    public Handler(Looper owner){}
    public Looper getLooper(){return Looper.getMainLooper();}
    public boolean post(Runnable r){return main.add(r);}
    public boolean postDelayed(Runnable r,long ms){
        if(ms==0)return post(r);
        scheduled.put(r,timer.schedule(()->{scheduled.remove(r);post(r);},ms,TimeUnit.MILLISECONDS));return true;
    }
    public void removeCallbacks(Runnable r){
        Future<?> f=scheduled.remove(r);if(f!=null)f.cancel(false);main.remove(r);
    }
    public static void drain(){Runnable r;while((r=main.poll())!=null)r.run();}
    public static void await(BooleanSupplier condition,String label)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(!condition.getAsBoolean()){
            if(System.nanoTime()>until)throw new AssertionError("timeout: "+label);
            Runnable r=main.poll(5,TimeUnit.MILLISECONDS);if(r!=null)r.run();
        }
        drain();
    }
}
