package dev.baresakuga.nativechrome;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.lang.ref.WeakReference;

/**
 * Bounded, local-only refraction input for the actual browser compositor.
 * Only during a physical press, only when the control overlaps its own visible
 * compositor SurfaceView, only in a focused non-secure Activity. No Window
 * screenshots, no offscreen sampling, no persistent bitmap or page capture.
 * One asynchronous PixelCopy in flight per process; max 128x96 pixels.
 */
final class BackdropGlass {
    static final int MAX_W=128,MAX_H=96;
    static final long MIN_INTERVAL_MS=110,MAX_AGE_MS=240;
    private static boolean copying;
    private static long lastRequest=-1000;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private BackdropGlass(){}
    static Activity activity(Context c) {
        for(int i=0;i<16&&c!=null;i++){
            if(c instanceof Activity)return (Activity)c;
            if(!(c instanceof ContextWrapper))return null;
            Context next=((ContextWrapper)c).getBaseContext();
            if(next==c)return null;c=next;
        }return null;
    }
    static boolean permitted(View v){
        if(Build.VERSION.SDK_INT<33||v==null||!v.isAttachedToWindow()||
           !v.isShown()||!v.hasWindowFocus()||v.getWidth()<2||v.getHeight()<2||
           !SakugaStyle.isGlass(v.getContext()))return false;
        Activity a=activity(v.getContext());if(a==null||a.isFinishing()||a.isDestroyed())return false;
        Window w=a.getWindow();
        return w!=null&&w.getDecorView()==v.getRootView()&&
            (w.getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0;
    }
    static boolean compositor(View v,boolean parent){
        String name=v.getClass().getName();
        return parent||name.equals("org.chromium.chrome.browser.compositor.CompositorView")||
            name.equals("org.chromium.chrome.browser.compositor.CompositorViewHolder");
    }
    static SurfaceView find(View node,Rect wanted,boolean inside,int depth,int[] budget){
        if(node==null||depth>32||--budget[0]<0||node.getVisibility()!=View.VISIBLE)return null;
        boolean here=compositor(node,inside);
        if(here&&node instanceof SurfaceView){
            SurfaceView sv=(SurfaceView)node;
            Rect visible=new Rect();
            if(sv.isShown()&&sv.getGlobalVisibleRect(visible)&&visible.contains(wanted)&&
               sv.getHolder().getSurface().isValid())return sv;
        }
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=group.getChildCount()-1;i>=0;i--){
                SurfaceView sv=find(group.getChildAt(i),wanted,here,depth+1,budget);
                if(sv!=null)return sv;
            }
        }return null;
    }
    static Rect fullVisible(View v) {
        Rect rect=new Rect();
        if(!v.getGlobalVisibleRect(rect)||rect.width()!=v.getWidth()||rect.height()!=v.getHeight())return null;
        return rect;
    }
    /** A session has no strong reference to a View or Activity. */
    static final class Session {
        final GlassOptics optics=new GlassOptics();
        final RectF local=new RectF();
        long generation,ready=-2000;
        int width,height;
        boolean active;
        void end(){generation++;active=false;ready=-2000;optics.clear();}
        void begin(View v){
            end();
            if(!permitted(v)||!v.isHardwareAccelerated())return;
            active=true;
            capture(v);
        }
        void capture(View v){
            long now=SystemClock.uptimeMillis();
            if(!active||!permitted(v)||copying||now-lastRequest<MIN_INTERVAL_MS)return;
            Rect wanted=fullVisible(v);if(wanted==null)return;
            SurfaceView surface=find(v.getRootView(),wanted,false,0,new int[]{384});
            if(surface==null)return;
            Rect screen=new Rect();
            if(!surface.getGlobalVisibleRect(screen)||!screen.contains(wanted)||
               screen.width()!=surface.getWidth()||screen.height()!=surface.getHeight())return;
            Rect frame=surface.getHolder().getSurfaceFrame();
            if(frame.width()<=0||frame.height()<=0)return;
            Rect src=new Rect(
                Math.round((wanted.left-screen.left)*frame.width()/(float)screen.width()),
                Math.round((wanted.top-screen.top)*frame.height()/(float)screen.height()),
                Math.round((wanted.right-screen.left)*frame.width()/(float)screen.width()),
                Math.round((wanted.bottom-screen.top)*frame.height()/(float)screen.height()));
            if(src.width()<2||src.height()<2||src.left<0||src.top<0||
               src.right>frame.width()||src.bottom>frame.height())return;
            final int w=v.getWidth(),h=v.getHeight();
            final float scale=Math.min(1,Math.min(MAX_W/(float)w,MAX_H/(float)h));
            final Bitmap pixels=Bitmap.createBitmap(Math.max(2,Math.round(w*scale)),
                Math.max(2,Math.round(h*scale)),Bitmap.Config.ARGB_8888);
            final WeakReference<View> target=new WeakReference<>(v);
            final WeakReference<SurfaceView> capturedSurface=new WeakReference<>(surface);
            final long token=generation;
            copying=true;lastRequest=now;
            try{
                PixelCopy.request(surface,src,pixels,new PixelCopy.OnPixelCopyFinishedListener(){
                    @Override public void onPixelCopyFinished(int result){
                        copying=false;
                        View view=target.get();SurfaceView sv=capturedSurface.get();
                        Rect live=view==null?null:fullVisible(view);
                        if(result!=PixelCopy.SUCCESS||!active||token!=generation||
                           !permitted(view)||sv==null||!sv.isShown()||
                           live==null||!wanted.equals(live)||view.getWidth()!=w||view.getHeight()!=h){
                            // PixelCopy has finished and no GPU shader has seen this failed image.
                            pixels.recycle();return;
                        }
                        local.set(0,0,w,h);width=w;height=h;
                        optics.setSource(pixels,local);
                        ready=SystemClock.uptimeMillis();
                        view.invalidate();
                    }
                },MAIN);
            }catch(IllegalArgumentException|IllegalStateException e){
                copying=false;pixels.recycle();
            }
        }
        boolean draw(View v,Canvas canvas,RectF lens,float radius,boolean dark,float d){
            if(!active||!permitted(v)){end();return false;}
            long now=SystemClock.uptimeMillis();
            if(now-ready>MAX_AGE_MS||width!=v.getWidth()||height!=v.getHeight()){
                optics.clear();ready=-2000;
                // No frame loop: only another existing interaction-driven draw can sample.
                capture(v);return false;
            }
            return optics.draw(canvas,lens,radius,dark,7.5f*d);
        }
    }
}
