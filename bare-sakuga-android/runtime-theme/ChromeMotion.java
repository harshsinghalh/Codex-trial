package dev.baresakuga.nativechrome;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import java.util.WeakHashMap;

/**
 * Native-only visual feedback on the existing Bare bottom-bar action views.
 * No new permissions, network traffic, or click dispatch. The live lens only
 * samples the same visible, non-secure compositor under a physical press.
 */
public final class ChromeMotion {
    private static final String BUTTON = "org.chromium.chrome.browser.ui.bottombar.BottomBarButtonContainer";
    private static final WeakHashMap<View, State> STATES = new WeakHashMap<>();
    private ChromeMotion() {}

    private static final class State {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path shard = new Path();
        final BackdropGlass.Session backdrop=new BackdropGlass.Session();
        final RectF lensRect=new RectF();
        Shader gradient;
        int w, h;
        boolean dark, pressed, dragged;
        long down, start, released = -1000;
        float x, y, from = 1, to = 1;
        long duration = 1;
    }

    private static boolean nested(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent())
            if (BUTTON.equals(p.getClass().getName())) return true;
        return false;
    }

    private static State state(View v) {
        State s = STATES.get(v);
        if (s == null) { s = new State(); STATES.put(v, s); }
        return s;
    }

    private static ColorStateList tint(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof ImageView) {
            ColorStateList t = ((ImageView)v).getImageTintList();
            if (t != null && v.isEnabled()) return t;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i=0;i<g.getChildCount();i++) {
                ColorStateList t = tint(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private static boolean dark(View v) {
        ColorStateList t = tint(v);
        if (t != null) {
            int c = t.getDefaultColor();
            // Use the real action icon tint, not the wallpaper or system theme alone.
            return 299*((c>>>16)&255)+587*((c>>>8)&255)+114*(c&255) >= 135000;
        }
        return (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static boolean enabled(View v) {
        if (!v.isEnabled() || v.getVisibility() != View.VISIBLE) return false;
        if (v.isClickable() || v.isLongClickable()) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) if(enabled(g.getChildAt(i))) return true;
        }
        return false;
    }

    private static float scale(State s, long now) {
        if (!ValueAnimator.areAnimatorsEnabled()) return 1;
        float t = Math.max(0, Math.min(1, (now-s.start)/(float)s.duration));
        // Short anticipation and critically bounded rebound; no layout or hitbox change.
        float ease;
        if(s.to<1) ease=1-(1-t)*(1-t);
        else { float a=t-1; ease=1+1.8f*a*a*a+0.8f*a*a; }
        return s.from+(s.to-s.from)*ease;
    }

    private static void animate(View v, State s, long now, float target, long duration) {
        s.from=scale(s,now); s.to=target; s.start=now; s.duration=duration;
        v.postInvalidateOnAnimation();
    }

    public static void touch(View v, MotionEvent event, boolean handled) {
        if (nested(v)) return;
        int action=event.getActionMasked();
        long now=SystemClock.uptimeMillis();
        State s=state(v);
        if(action==MotionEvent.ACTION_DOWN) {
            s.pressed=handled && enabled(v); s.dragged=false; s.released=-1000;
            s.down=now; s.x=event.getX(); s.y=event.getY();
            if(s.pressed) { s.backdrop.begin(v); animate(v,s,now,.88f,85); }
            else s.backdrop.end();
        } else if(s.pressed && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_POINTER_DOWN)) {
            float dx=event.getX()-s.x,dy=event.getY()-s.y;
            float slop=ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
            if(action==MotionEvent.ACTION_POINTER_DOWN || dx*dx+dy*dy>slop*slop) {
                s.dragged=true; s.backdrop.end(); animate(v,s,now,1,90);
            }
        } else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
            s.backdrop.end();
            if(s.pressed) {
                s.pressed=false;
                animate(v,s,now,1,260);
                if(action==MotionEvent.ACTION_UP && handled && !s.dragged
                        && now-s.down<ViewConfiguration.getLongPressTimeout()
                        && event.getX()>=0 && event.getX()<v.getWidth()
                        && event.getY()>=0 && event.getY()<v.getHeight()
                        && ValueAnimator.areAnimatorsEnabled()) s.released=now;
                else s.released=-1000;
            }
        }
    }

    public static int before(View v, Canvas canvas) {
        int save=canvas.save();
        if(nested(v) || v.getWidth()<12 || v.getHeight()<12) return save;
        State s=state(v);
        float d=v.getResources().getDisplayMetrics().density;
        float w=v.getWidth(),h=v.getHeight();
        if(w<16*d || h<16*d) return save;
        boolean dark=dark(v);
        boolean GLASS=SakugaStyle.isGlass(v.getContext());
        float sc=scale(s,SystemClock.uptimeMillis());
        canvas.scale(1+(1-sc)*.30f,sc,w*.5f,h*.5f);
        float in=3*d, r=Math.min(13*d,Math.min(w,h)*.28f);
        Paint p=s.paint;
        p.setShader(null);p.setStyle(Paint.Style.FILL);p.setAlpha(255);
        if(!GLASS) {
            p.setColor(dark?0xFF7770AE:0xFFB9ADF6);
            canvas.drawRoundRect(in+d,in+2.3f*d,w-in,h-in,r,r,p);
            p.setColor(dark?0xFF454067:0xFFF9F8FF);
        } else {
            if(s.gradient==null || s.w!=(int)w || s.h!=(int)h || s.dark!=dark) {
                s.gradient=new LinearGradient(0,0,w,h,
                    dark?0xF34A4666:0xF9FFFFFF,dark?0xED29283F:0xE9DBDDF3,Shader.TileMode.CLAMP);
                s.w=(int)w;s.h=(int)h;s.dark=dark;
            }
            p.setShader(s.gradient);
        }
        s.lensRect.set(in,in,w-in-d,h-in-d);
        boolean refracted=GLASS && s.backdrop.draw(v,canvas,s.lensRect,r,dark,d);
        if(!refracted)canvas.drawRoundRect(s.lensRect,r,r,p);
        p.setShader(null);p.setStyle(Paint.Style.STROKE);
        p.setColor(dark?(GLASS?0xFF9290B2:0xFFB0A4F5):(GLASS?0xDFFFFFFF:0xFF251D49));
        p.setStrokeWidth((GLASS?.9f:1.55f)*d);
        canvas.drawRoundRect(in,in,w-in-d,h-in-d,r,r,p);
        if(GLASS && w>22*d) {
            p.setColor(dark?0x508F91BE:0xEDFFFFFF);p.setStrokeWidth(.9f*d);
            canvas.drawLine(in+5*d,in+d,w-in-7*d,in+d,p);
        }
        return save;
    }

    public static void after(View v, Canvas canvas) {
        if(nested(v))return;
        State s=STATES.get(v);
        if(s==null || !ValueAnimator.areAnimatorsEnabled())return;
        long now=SystemClock.uptimeMillis();
        float t=(now-s.released)/340f;
        if(t>=0 && t<1) {
            float d=v.getResources().getDisplayMetrics().density;
            float alpha=(1-t)*(1-t);
            float w=v.getWidth(),h=v.getHeight();
            Paint p=s.paint;
            p.setShader(null);p.setStyle(Paint.Style.FILL);
            float dist=Math.min(w,h)*(.23f+.17f*t),rad=(2.6f+t)*d;
            for(int i=0;i<4;i++) {
                double ang=(i+.5)*Math.PI/2;
                float dx=(float)Math.cos(ang),dy=(float)Math.sin(ang);
                float x=w/2+dx*dist,y=h/2+dy*dist;
                p.setColor(0xFFDDD7FF);p.setAlpha(Math.round(220*alpha));
                canvas.drawCircle(x,y,rad,p);
                canvas.drawCircle(x-dy*rad*.75f,y+dx*rad*.75f,rad*.70f,p);
                p.setColor(0xFFFFFFFF);p.setAlpha(Math.round(245*alpha));
                canvas.drawCircle(x-dx*.25f*rad,y-dy*.25f*rad,rad*.60f,p);
                p.setColor(0xFF8C75EC);p.setAlpha(Math.round(255*alpha));
                Path q=s.shard;q.reset();
                q.moveTo(x+dx*rad,y+dy*rad);
                q.lineTo(x+dx*rad*3-dy*rad*.40f,y+dy*rad*3+dx*rad*.40f);
                q.lineTo(x+dx*rad*1.6f+dy*rad*.35f,y+dy*rad*1.6f-dx*rad*.35f);
                q.close();canvas.drawPath(q,p);
            }
            p.setAlpha(255);p.setStyle(Paint.Style.FILL);
        }
        if((t>=0 && t<1) || now-s.start<s.duration) v.postInvalidateOnAnimation();
    }

    public static void detach(View v) { State s=STATES.remove(v); if(s!=null)s.backdrop.end(); }

    public static void invalidateStyle() {
        // Main-thread only. Weak keys never keep an Activity alive.
        for (View v : new java.util.ArrayList<>(STATES.keySet())) {
            if (v != null) { State s=STATES.get(v); if(s!=null)s.backdrop.end(); if(v.isAttachedToWindow())v.invalidate(); }
        }
    }
}
