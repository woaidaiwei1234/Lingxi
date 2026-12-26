package cn.lingxi.companion;
import android.accessibilityservice.AccessibilityService;
import android.graphics.*;
import android.view.*;
import android.widget.ImageView;
/** Covers MIUI's empty transient-bar scrim with our own header, never another app. */
final class TopBarShield {
 private final AccessibilityService service;private final WindowManager windows;private ImageView view;private Bitmap bitmap;
 TopBarShield(AccessibilityService service){this.service=service;windows=(WindowManager)service.getSystemService(android.content.Context.WINDOW_SERVICE);}
 void update(MainActivity activity){
   if(activity==null||!activity.topShieldAllowed()){hide();return;}
   Bitmap next=activity.copyOwnTopBar();if(next==null)return;
   try{
     if(view==null){
       view=new ImageView(service);view.setScaleType(ImageView.ScaleType.FIT_XY);view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
       view.setOnTouchListener((v,event)->{MainActivity current=MainActivity.activeForDebug;return current!=null&&current.forwardOwnTopTouch(event);});
       WindowManager.LayoutParams params=new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,next.getHeight(),WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);
       params.gravity=Gravity.TOP|Gravity.LEFT;params.setTitle("灵犀顶部保护");windows.addView(view,params);
     }
     Bitmap previous=bitmap;bitmap=next;view.setImageBitmap(next);if(previous!=null)view.postDelayed(previous::recycle,500);
   }catch(Exception error){next.recycle();hide();}
 }
 void hide(){if(view!=null){try{windows.removeViewImmediate(view);}catch(Exception ignored){}view=null;}Bitmap previous=bitmap;bitmap=null;if(previous!=null)new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(previous::recycle,500);}
}
