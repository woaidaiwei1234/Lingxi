package cn.lingxi.companion;
import java.io.InterruptedIOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
public final class AsrCancellationRegressionTest {
 public static void main(String[] args)throws Exception{
  CloudFirstAsr.CancellationScope old=new CloudFirstAsr.CancellationScope(),fresh=new CloudFirstAsr.CancellationScope();
  AtomicInteger disconnected=new AtomicInteger(),freshClosed=new AtomicInteger();
  CountDownLatch bind=new CountDownLatch(1);
  ExecutorService executor=Executors.newSingleThreadExecutor();
  try{
   Future<?> late=executor.submit(()->{try{bind.await();old.bindConnection(disconnected::incrementAndGet);throw new AssertionError("cancel-before-bind accepted");}catch(InterruptedIOException expected){}catch(InterruptedException e){throw new AssertionError(e);}});
   fresh.bindConnection(freshClosed::incrementAndGet);old.cancel();bind.countDown();late.get(2,TimeUnit.SECONDS);
   if(disconnected.get()!=1||freshClosed.get()!=0)throw new AssertionError("wrong connection ownership");
   CountDownLatch running=new CountDownLatch(1),interrupted=new CountDownLatch(1);
   Future<?> fallback=executor.submit(()->{running.countDown();try{new CountDownLatch(1).await();}catch(InterruptedException expected){interrupted.countDown();}});
   running.await(2,TimeUnit.SECONDS);fresh.bindFallback(fallback);fresh.cancel();fresh.cancel();
   if(!interrupted.await(2,TimeUnit.SECONDS)||!fallback.isCancelled()||freshClosed.get()!=1)throw new AssertionError("fallback survives cancellation");
   FutureTask<Void> after=new FutureTask<>(()->null);try{old.bindFallback(after);throw new AssertionError();}catch(InterruptedIOException expected){}
   if(!after.isCancelled())throw new AssertionError("late fallback not cancelled");
   System.out.println("PASS cancel-before-bind, running/late fallback, old/new ownership, repeated cancel");
  }finally{executor.shutdownNow();}
 }
}
