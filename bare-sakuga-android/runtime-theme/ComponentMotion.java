package dev.baresakuga.nativechrome;

import android.animation.ValueAnimator;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.SeekBar;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.WeakHashMap;

/**
 * Native motion adaptations for existing controls, not replacements for
 * Chromium's event handlers. Each kind reacts to its own real state change.
 * No touch listeners, fake clicks, global animations or changed hit targets.
 */
public final class ComponentMotion {
    static final int TOGGLE=1,CHECK=2,RADIO=3,SLIDER=4,INPUT=5,TAB=6,PROGRESS=7;
    private static final WeakHashMap<View,Monitor> MONITORS=new WeakHashMap<>();
    private static final WeakHashMap<View,Track> TRACKS=new WeakHashMap<>();
    private ComponentMotion(){}
    public static void bindPreference(View root,Object preference){bind(root,preference,false);}
    public static void bindAddress(View root){bind(root,root,false);}
    public static void bindTab(View root){bind(root,root,true);}
    private static void bind(View root,Object identity,boolean tab){
        if(root==null)return;
        try{
            Monitor m=MONITORS.get(root);
            if(m==null){m=new Monitor(root);MONITORS.put(root,m);root.addOnAttachStateChangeListener(m);}
            m.bind(identity,tab);
        }catch(RuntimeException e){ /* Existing native binding remains authoritative. */ }
    }
    static int kind(View v){
        if(v instanceof RadioButton)return RADIO;
        if(v instanceof CheckBox)return CHECK;
        if(v instanceof CompoundButton)return TOGGLE;
        if(v instanceof SeekBar)return SLIDER;
        if(v instanceof EditText)return INPUT;
        if(v instanceof ProgressBar && !((ProgressBar)v).isIndeterminate())return PROGRESS;
        return 0;
    }
    static int value(View v,int kind){
        if(kind==TOGGLE||kind==CHECK||kind==RADIO)return ((CompoundButton)v).isChecked()?1:0;
        if(kind==SLIDER||kind==PROGRESS){
            ProgressBar bar=(ProgressBar)v;
            int min=bar.getMin(),max=bar.getMax();
            return max<=min?0:Math.max(0,Math.min(1000,Math.round(1000f*(bar.getProgress()-min)/(max-min))));
        }
        if(kind==INPUT)return v.hasFocus()?1:0;
        if(kind==TAB)return (v.isPressed()?1:0)|(v.isSelected()?2:0);
        return 0;
    }
    private static final class Monitor implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> root;
        WeakReference<Object> owner=new WeakReference<>(null);
        final ArrayList<Entry> controls=new ArrayList<>();
        ViewTreeObserver observer;
        boolean scan=true,tab;
        Monitor(View root){this.root=new WeakReference<>(root);}
        void bind(Object identity,boolean isTab){
            if(owner.get()!=identity||tab!=isTab){clear();owner=new WeakReference<>(identity);tab=isTab;}
            scan=true;View v=root.get();if(v!=null&&v.isAttachedToWindow())attach(v);
        }
        void attach(View v){
            ViewTreeObserver now=v.getViewTreeObserver();
            if(observer==now&&now.isAlive())return;
            removeObserver();observer=now;if(now.isAlive())now.addOnPreDrawListener(this);
        }
        void removeObserver(){
            if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(this);
            observer=null;
        }
        void clear(){for(Entry e:controls)e.clear();controls.clear();scan=true;}
        @Override public void onViewAttachedToWindow(View v){scan=true;attach(v);}
        @Override public void onViewDetachedFromWindow(View v){removeObserver();clear();}
        void add(View v,int kind){
            for(Entry e:controls)if(e.view.get()==v&&e.kind==kind)return;
            controls.add(new Entry(v,kind));
        }
        void search(View v,int depth,int[] budget){
            if(v==null||depth>9||--budget[0]<0)return;
            int k=kind(v);if(k!=0)add(v,k);
            if(v instanceof ViewGroup){
                ViewGroup g=(ViewGroup)v;
                for(int i=0;i<g.getChildCount()&&budget[0]>0;i++)search(g.getChildAt(i),depth+1,budget);
            }
        }
        @Override public boolean onPreDraw(){
            View v=root.get();if(v==null||!v.isAttachedToWindow()){removeObserver();clear();return true;}
            if(scan){scan=false;if(tab)add(v,TAB);else search(v,0,new int[]{64});}
            Iterator<Entry> it=controls.iterator();
            while(it.hasNext()){
                Entry e=it.next();View control=e.view.get();
                if(control==null||!control.isAttachedToWindow()){e.clear();it.remove();continue;}
                e.observe(control);
            }
            return true;
        }
    }
    private static final class Entry {
        final WeakReference<View> view;final int kind;
        int last;
        Pulse effect;
        Entry(View v,int k){view=new WeakReference<>(v);kind=k;last=value(v,k);}
        void clear(){View v=view.get();if(effect!=null&&v!=null)v.getOverlay().remove(effect);effect=null;}
        void observe(View v){
            int now=value(v,kind);
            if(now!=last){
                int from=last;last=now;
                if(!v.isEnabled()||!v.isShown()||!ValueAnimator.areAnimatorsEnabled()){clear();return;}
                clear();
                effect=new Pulse(v,kind,from,now);
                effect.setBounds(0,0,v.getWidth(),v.getHeight());
                v.getOverlay().add(effect);
                v.postInvalidateOnAnimation();
            }else if(effect!=null&&!effect.active()){clear();}
        }
    }
    private static boolean dark(View v){
        return (v.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private static final class Pulse extends Drawable {
        final WeakReference<View> view;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final RectF rect=new RectF();
        final float d;
        final boolean dark,glass;
        final int kind,from,to;
        final long start=SystemClock.uptimeMillis(),duration;
        Pulse(View v,int kind,int from,int to){
            this.view=new WeakReference<>(v);this.kind=kind;this.from=from;this.to=to;
            d=v.getResources().getDisplayMetrics().density;dark=dark(v);glass=SakugaStyle.isGlass(v.getContext());
            duration=kind==SLIDER||kind==PROGRESS?200:kind==TAB?320:360;
        }
        boolean active(){return ValueAnimator.areAnimatorsEnabled()&&MotionMath.active(SystemClock.uptimeMillis()-start,duration);}
        void line(Canvas c,float x1,float y1,float x2,float y2,float alpha,float width){
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width*d);p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(dark?0xFFD7C8FF:0xFF8971D9);p.setAlpha(Math.round(240*alpha));
            c.drawLine(x1,y1,x2,y2,p);
        }
        void wedge(Canvas c,float x,float y,float angle,float len,float alpha){
            float dx=(float)Math.cos(angle),dy=(float)Math.sin(angle);
            path.reset();path.moveTo(x,y);
            path.lineTo(x+dx*len-dy*2.5f*d,y+dy*len+dx*2.5f*d);
            path.lineTo(x+dx*len*.45f+dy*1.6f*d,y+dy*len*.45f-dx*1.6f*d);
            path.close();p.setStyle(Paint.Style.FILL);p.setColor(dark?0xFFD7C8FF:0xFFA997EF);
            p.setAlpha(Math.round(alpha*235));c.drawPath(path,p);
        }
        @Override public void draw(Canvas c){
            View v=view.get();if(v==null||!active())return;
            Rect b=getBounds();if(b.width()<3||b.height()<3)return;
            float t=(SystemClock.uptimeMillis()-start)/(float)duration,a=(1-t)*(1-t);
            float w=b.width(),h=b.height(),cx=w*.5f,cy=h*.5f;
            float r=Math.min(16*d,Math.min(w,h)*.34f);
            p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth((glass?1.2f:1.65f)*d);
            p.setColor(dark?0xFFE7DDFF:0xFF8E76D8);p.setAlpha(Math.round(235*a));
            if(kind==TOGGLE){
                // Elastic flip: lateral smear, curling arc and tiny brake ticks.
                float direction=to==1?1:-1;
                rect.set(cx-r*(1.6f+.35f*t),cy-r*.8f,cx+r*(1.6f+.35f*t),cy+r*.8f);
                c.drawArc(rect,to==1?200:20,110*(1-t),false,p);
                for(int j=0;j<3;j++)line(c,cx-direction*(r*.5f+j*4*d),cy+(j-1)*4*d,
                    cx-direction*(r*.9f+j*5*d+10*t*d),cy+(j-1)*4*d,a,1.3f);
            }else if(kind==CHECK){
                // Crisp ink lock radiates diagonal shards from the actual check transition.
                for(int i=0;i<4;i++){float angle=(float)((i+.5)*Math.PI/2);wedge(c,cx+(float)Math.cos(angle)*r*(.72f+.35f*t),
                    cy+(float)Math.sin(angle)*r*(.72f+.35f*t),angle,(5+5*t)*d,a);}
            }else if(kind==RADIO){
                c.drawCircle(cx,cy,r*(.62f+.58f*t),p);
                p.setAlpha(Math.round(170*a));c.drawCircle(cx,cy,r*(.42f+.43f*t),p);
            }else if(kind==SLIDER||kind==PROGRESS){
                float startX=Math.max(2*d,Math.min(w-2*d,w*from/1000f));
                float endX=Math.max(2*d,Math.min(w-2*d,w*to/1000f));
                if(v.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL){startX=w-startX;endX=w-endX;}
                float direction=endX>=startX?1:-1;
                float lead=startX+(endX-startX)*Math.min(1,t*2.5f);
                line(c,lead-direction*Math.min(18*d,Math.abs(endX-startX)+4*d),cy,lead,cy,a,kind==PROGRESS?1.1f:2f);
                if(kind==SLIDER&&h>=12*d){wedge(c,lead,cy-4*d,-1.1f,6*d,a);wedge(c,lead,cy+4*d,1.1f,5*d,a);}
            }else if(kind==INPUT){
                // Focus-only edge underline, never echoes or reads entered text.
                if(to!=0)line(c,cx-(w*.44f)*Math.min(1,t*3),h-2*d,cx+(w*.44f)*Math.min(1,t*3),h-2*d,a,1.8f);
            }else if(kind==TAB){
                float in=3*d;rect.set(in,in,w-in,h-in);
                if(to!=0)c.drawRoundRect(rect,12*d,12*d,p);
                else {
                    // Landing brackets and a short rail streak, preserving the thumbnail.
                    line(c,in,h-in,in+(w-2*in)*Math.min(1,t*2.4f),h-in,a,1.6f);
                    wedge(c,in+8*d,in+8*d,-2.2f,7*d,a);
                    wedge(c,w-in-8*d,in+8*d,-.9f,7*d,a);
                }
            }
            p.setAlpha(255);
            if(v.isAttachedToWindow())v.postInvalidateOnAnimation();
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private static final class Track {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        long started=-1000;
        float last=Float.NaN,previous;
    }
    public static void drawTrack(View v,Canvas c,float value,RectF filled,boolean progress){
        if(v==null||!v.isShown()||!ValueAnimator.areAnimatorsEnabled()||
           Float.isNaN(value)||Float.isInfinite(value)||v.getWidth()<3||v.getHeight()<1)return;
        value=Math.max(0,Math.min(1,value));
        Track s=TRACKS.get(v);if(s==null){s=new Track();TRACKS.put(v,s);}
        long now=SystemClock.uptimeMillis();
        if(Float.isNaN(s.last)){s.last=value;return;}
        if(Math.abs(s.last-value)>.002f){s.previous=s.last;s.last=value;s.started=now;}
        if(!MotionMath.active(now-s.started,210)||value<=0)return;
        float t=(now-s.started)/210f,d=v.getResources().getDisplayMetrics().density;
        float x=filled!=null?filled.right:v.getWidth()*value;
        if(progress&&v.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)x=v.getWidth()-x;
        float cy=filled!=null?filled.centerY():v.getHeight()*.5f;
        float height=filled!=null?Math.max(1,filled.height()):v.getHeight();
        float direction=value>=s.previous?1:-1;
        s.p.setColor(dark(v)?0xFFE7E0FF:0xFFFFFFFF);
        s.p.setAlpha(Math.round(220*(1-t)*(1-t)));
        s.p.setStrokeWidth(Math.max(1,Math.min(height*.65f,1.6f*d)));
        s.p.setStrokeCap(Paint.Cap.ROUND);
        int save=c.save();
        if(filled!=null)c.clipRect(filled);else c.clipRect(0,0,v.getWidth(),v.getHeight());
        c.drawLine(x-direction*(4+12*t)*d,cy,x,cy,s.p);
        c.restoreToCount(save);s.p.setAlpha(255);
        if(v.isAttachedToWindow())v.postInvalidateOnAnimation();
    }
    static int activeForTest(View root){
        Monitor m=MONITORS.get(root);int n=0;
        if(m!=null)for(Entry e:m.controls)if(e.effect!=null&&e.effect.active())n++;
        return n;
    }
}
