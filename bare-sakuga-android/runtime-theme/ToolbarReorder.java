package dev.baresakuga.nativechrome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewParent;
import java.util.WeakHashMap;
import org.chromium.chrome.browser.bare.settings.BareToolbarPreviewPreference;

/** Pinned real toolbar settings preview. Existing tap-to-choose remains unchanged.
 * Drag is local-only. Fixed menu, new-tab, and address shortcut are not movable.
 * Valid drops use Bare's own action validation, key builder and preference writer.
 */
public final class ToolbarReorder {
    // Exact IDs and slot indices from the pinned original PreviewBinder DEX.
    private static final int[] IDS={2130772471,2130772470,2130772472,2130772461,2130772464};
    private static final int[] SLOTS={0,1,3,0,3};
    private static final WeakHashMap<View,Boolean> INSTALLED=new WeakHashMap<>();
    private ToolbarReorder(){}
    private static final class Session {
        final View root, source;
        final int from;
        final float alpha;
        final boolean activated;
        boolean committed, finished;
        Session(View root,View source,int from){
            this.root=root;this.source=source;this.from=from;alpha=source.getAlpha();activated=source.isActivated();
        }
        void finish(){if(!finished){finished=true;source.setAlpha(alpha);source.setActivated(activated);}}
    }
    private static boolean visible(View child,View root){
        for(View v=child;v!=null;){
            if(v.getVisibility()!=View.VISIBLE)return false;
            if(v==root)return true;
            ViewParent p=v.getParent();
            v=p instanceof View?(View)p:null;
        }
        return false;
    }
    private static final class Shadow extends View.DragShadowBuilder{
        final View source;final float scale;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Shadow(View v){super(v);source=v;scale=ValueAnimator.areAnimatorsEnabled()?1.08f:1f;}
        @Override public void onProvideShadowMetrics(Point size,Point touch){
            size.set(Math.round(source.getWidth()*scale)+4,Math.round(source.getHeight()*scale)+4);
            touch.set(size.x/2,size.y/2);
        }
        @Override public void onDrawShadow(Canvas c){
            int save=c.save();c.translate(2,2);c.scale(scale,scale);
            source.draw(c);c.restoreToCount(save);
        }
    }
    public static void install(final BareToolbarPreviewPreference owner,final View root){
        if(root==null)return;
        for(int n=0;n<IDS.length;n++){
            final View v=root.findViewById(IDS[n]);final int slot=SLOTS[n];
            if(v==null)continue;
            if(!v.isClickable()||!v.hasOnClickListeners()||!visible(v,root)){
                if(INSTALLED.remove(v)!=null){v.setOnLongClickListener(null);v.setOnDragListener(null);v.setLongClickable(false);}
                continue;
            }
            if(v.isLongClickable()&&!INSTALLED.containsKey(v))continue; // preserve upstream long presses
            INSTALLED.put(v,Boolean.TRUE);
            CharSequence cd=v.getContentDescription();
            if(cd!=null&&!cd.toString().endsWith("Long press to move."))v.setContentDescription(cd+". Long press to move.");
            v.setOnLongClickListener(new View.OnLongClickListener(){
                @Override public boolean onLongClick(View source){
                    if(!visible(source,root)||source.getWidth()<1||source.getHeight()<1)return false;
                    Session s=new Session(root,source,slot);
                    boolean started=source.startDragAndDrop(ClipData.newPlainText("Toolbar action",""),
                            new Shadow(source),s,0);
                    if(started){source.setAlpha(.42f);source.setActivated(true);}
                    return started;
                }
            });
            v.setOnDragListener(new View.OnDragListener(){
                Brackets bracket;
                void clear(View target){if(bracket!=null){target.getOverlay().remove(bracket);bracket=null;}}
                @Override public boolean onDrag(final View target,DragEvent event){
                    Object state=event.getLocalState();if(!(state instanceof Session))return false;
                    final Session s=(Session)state;if(s.root!=root)return false;
                    switch(event.getAction()){
                    case DragEvent.ACTION_DRAG_STARTED:
                        return visible(target,root);
                    case DragEvent.ACTION_DRAG_ENTERED:
                        if(slot!=s.from&&visible(target,root)){
                            clear(target);bracket=new Brackets(target);
                            bracket.setBounds(0,0,target.getWidth(),target.getHeight());
                            target.getOverlay().add(bracket);target.invalidate();
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        clear(target);return true;
                    case DragEvent.ACTION_DROP:
                        clear(target);
                        if(slot==s.from||s.committed||s.finished||!visible(target,root))return false;
                        try {
                            int[] a=ToolbarBridge.actions();
                            if(a==null||a.length!=5||!MotionMath.slot(s.from)||!MotionMath.slot(slot))return false;
                            int moved=a[s.from],displaced=a[slot];
                            if(!MotionMath.distinctSwap(s.from,slot,moved,displaced)||
                               !ToolbarBridge.slotAllowed(s.from)||!ToolbarBridge.slotAllowed(slot)||
                               !ToolbarBridge.actionAllowed(moved)||!ToolbarBridge.actionAllowed(displaced))return false;
                            String dest=ToolbarBridge.key(slot),source=ToolbarBridge.key(s.from);
                            if(dest==null||source==null||dest.equals(source))return false;
                            // Same ordering as Bare's original assignPrimaryAction callback.
                            ToolbarBridge.writeSwap(moved,dest,displaced,source);
                            s.committed=true;s.finish();
                            root.post(new Runnable(){@Override public void run(){
                                if(owner.g0==root && root.isAttachedToWindow()){
                                    owner.X(root);
                                    if(target.isAttachedToWindow())land(root,target);
                                }
                            }});
                            return true;
                        }catch(RuntimeException|LinkageError e){Log.e("BareSakuga","Native toolbar swap failed",e);return false;}
                    case DragEvent.ACTION_DRAG_ENDED:
                        clear(target);s.finish();return true;
                    default:return true;
                    }
                }
            });
        }
    }
    private static final class Brackets extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final float d;
        Brackets(View v){d=v.getResources().getDisplayMetrics().density;}
        @Override public void draw(Canvas c){
            Rect b=getBounds();float i=2*d,len=8*d;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2*d);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(0xFFDF8DE8);
            float l=b.left+i,r=b.right-i,t=b.top+i,bt=b.bottom-i;
            c.drawLine(l,t,l+len,t,p);c.drawLine(l,t,l,t+len,p);
            c.drawLine(r,t,r-len,t,p);c.drawLine(r,t,r,t+len,p);
            c.drawLine(l,bt,l+len,bt,p);c.drawLine(l,bt,l,bt-len,p);
            c.drawLine(r,bt,r-len,bt,p);c.drawLine(r,bt,r,bt-len,p);
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private static void land(final View root,View target){
        if(!ValueAnimator.areAnimatorsEnabled())return;
        int[] a=new int[2],b=new int[2];target.getLocationOnScreen(a);root.getLocationOnScreen(b);
        final Landing fx=new Landing(target);
        float d=target.getResources().getDisplayMetrics().density;
        int pad=Math.round(25*d),x=a[0]-b[0],y=a[1]-b[1];
        fx.setBounds(x-pad,y-pad,x+target.getWidth()+pad,y+target.getHeight()+pad);
        root.getOverlay().add(fx);
        ValueAnimator anim=ValueAnimator.ofFloat(0,1);anim.setDuration(410);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
            @Override public void onAnimationUpdate(ValueAnimator a){fx.t=(Float)a.getAnimatedValue();fx.invalidateSelf();}
        });
        anim.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){root.getOverlay().remove(fx);}
        });
        anim.start();
    }
    private static final class Landing extends Drawable{
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();final float d;
        float t;
        Landing(View v){d=v.getResources().getDisplayMetrics().density;}
        @Override public void draw(Canvas c){
            Rect b=getBounds();float x=b.exactCenterX(),y=b.exactCenterY(),a=(1-t)*(1-t);
            p.setStyle(Paint.Style.FILL);
            // Short symmetrical mecha-lock exhaust and angular lavender shards.
            for(int sign=-1;sign<=1;sign+=2){
                float px=x+sign*(20+21*t)*d,py=y+3*d;
                p.setColor(0xFFCCC3FF);p.setAlpha(Math.round(230*a));
                c.drawCircle(px,py,(5+2*t)*d,p);
                c.drawCircle(px+sign*5*d,py+3*d,3.7f*d,p);
                p.setColor(0xFFFDFBFF);p.setAlpha(Math.round(240*a));c.drawCircle(px,py-1.5f*d,3.3f*d,p);
                for(int top=-1;top<=1;top+=2){
                    float qx=x+sign*(16+11*t)*d,qy=y+top*(14+8*t)*d;
                    path.reset();path.moveTo(qx,qy);path.lineTo(qx+sign*10*d,qy+top*5*d);
                    path.lineTo(qx+sign*3*d,qy+top*9*d);path.close();
                    p.setColor(0xFFB28AF4);p.setAlpha(Math.round(255*a));c.drawPath(path,p);
                }
            }
            p.setAlpha(255);
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
