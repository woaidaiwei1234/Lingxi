package cn.lingxi.companion;
/** Host fixture executes the unchanged mute/ready source blocks extracted by lifecycle_fixture.py. */
public final class CallLifecycleRegressionTest {
 public static void main(String[] args)throws Exception{
  CallTransitionFixture c=new CallTransitionFixture();c.mute(true);
  if(!c.sent.isEmpty())throw new AssertionError("mute sent before ready/configuration");
  c.ready();if(c.sent.size()!=1||!c.sent.get(0).optBoolean("value"))throw new AssertionError("queued mute not delivered after ready");
  if(c.audio.captures!=0)throw new AssertionError("capture opened while applying mute");
  c=new CallTransitionFixture();c.mute(true);c.mute(false);c.ready();
  if(c.audio.captures!=1||!c.sent.isEmpty())throw new AssertionError("pre-ready mute/unmute did not preserve final intent");
  System.out.println("PASS source-extracted mute/ready: no pre-config message, ordered mute, no accidental capture, latest intent");
 }
}
