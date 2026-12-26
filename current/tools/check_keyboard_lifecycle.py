"""Run the actual MainActivity keyboard code with a small fake Android view tree on a JDK."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os, subprocess

root = Path(__file__).resolve().parents[1]
source = (root/'android/src/cn/lingxi/companion/MainActivity.java').read_text('utf-8')
start = source.find('    private FrameLayout keyboardRoot;')
if start < 0:
    start = source.index('    private void fitWebAboveKeyboard(')
methods = source[start:source.index('    private void hideSystemKeyboardNow(', start)]
destroy = source[source.index('    @Override protected void onDestroy(){'):]
detach = 'detachKeyboardFit();' if 'detachKeyboardFit();' in destroy.split('web.destroy()')[0] else ''
test = '''
class KeyboardCheck {
    static final class Rect { int bottom; }
    static final class ViewTreeObserver {
        interface OnGlobalLayoutListener {void onGlobalLayout();}
        OnGlobalLayoutListener listener;
        boolean alive=true;
        boolean isAlive(){return alive;}
        void addOnGlobalLayoutListener(OnGlobalLayoutListener l){if(listener!=null)throw new AssertionError();listener=l;}
        void removeOnGlobalLayoutListener(OnGlobalLayoutListener l){
            if(!alive||listener!=l)throw new AssertionError();listener=null;
        }
    }
    static final class FrameLayout {
        static class LayoutParams { int bottomMargin; }
        final ViewTreeObserver observer=new ViewTreeObserver();
        int bottom=1080;
        int getHeight(){return 1080;}
        void getWindowVisibleDisplayFrame(Rect r){r.bottom=bottom;}
        void getLocationOnScreen(int[] p){p[1]=0;}
        ViewTreeObserver getViewTreeObserver(){return observer;}
    }
    static final class WebView {
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams();
        FrameLayout parent;
        int changes;
        boolean released;
        WebView(FrameLayout p){parent=p;}
        FrameLayout getParent(){return parent;}
        FrameLayout.LayoutParams getLayoutParams(){if(released)throw new AssertionError("stale WebView");return layout;}
        void setLayoutParams(FrameLayout.LayoutParams l){changes++;layout=l;}
    }
    WebView web;
    boolean finishing,destroyed;
    boolean isFinishing(){return finishing;}
    boolean isDestroyed(){return destroyed;}
    float density=2.75f;
    KeyboardCheck getResources(){return this;}
    KeyboardCheck getDisplayMetrics(){return this;}
''' + methods + '''
    void onDestroy(){''' + detach + '''web.released=true;web=null;destroyed=true;}
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    void exercise(boolean live){
        FrameLayout root=new FrameLayout();
        WebView first=web=new WebView(root);
        fitWebAboveKeyboard(root);
        ViewTreeObserver.OnGlobalLayoutListener queued=root.observer.listener;
        root.bottom=1020;queued.onGlobalLayout();check(web.changes==0);
        root.bottom=680;queued.onGlobalLayout();queued.onGlobalLayout();
        check(web.changes==1&&web.layout.bottomMargin==400);
        root.bottom=1080;queued.onGlobalLayout();check(web.changes==2&&web.layout.bottomMargin==0);
        root.observer.alive=live;
        onDestroy();
        root.bottom=630;queued.onGlobalLayout();
        check(!live||root.observer.listener==null);
        check(first.changes==2);
        destroyed=false;
        FrameLayout next=new FrameLayout();
        web=new WebView(next);fitWebAboveKeyboard(next);
        queued.onGlobalLayout();check(web.changes==0);
        next.bottom=620;next.observer.listener.onGlobalLayout();check(web.layout.bottomMargin==460);
        finishing=true;next.bottom=790;next.observer.listener.onGlobalLayout();check(web.changes==1);
        onDestroy();check(next.observer.listener==null);
    }
    public static void main(String[] args){
        new KeyboardCheck().exercise(true);
        new KeyboardCheck().exercise(false);
        System.out.println("PASS keyboard open/close, delayed callback, destroyed activity, new window and dead observer");
    }
}
'''
jdk = Path(os.environ['JAVA_HOME'])/'bin'
with TemporaryDirectory(prefix='lingxi-ime-') as folder:
    path = Path(folder)/'KeyboardCheck.java'
    path.write_text(test, encoding='utf-8')
    subprocess.run([jdk/'javac', '-encoding','UTF-8','-proc:none','-d',folder,path],check=True,timeout=30)
    raise SystemExit(subprocess.run([jdk/'java','-cp',folder,'KeyboardCheck'],timeout=30).returncode)
