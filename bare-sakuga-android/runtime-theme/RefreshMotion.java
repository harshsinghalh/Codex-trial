package dev.baresakuga.nativechrome;

import android.animation.ValueAnimator;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import java.util.WeakHashMap;

/**
 * Native translation of the pinned Sakuga pull-refresh single-contour waist,
 * two-tone liquid jet and separated droplets. The original Bare spinner, page
 * offset, gesture acceptance, reload and completion remain authoritative.
 * MIT reference: finktheartist/sakuga-vfx@7528b254 / pull-refresh.
 */
public final class RefreshMotion {
    private static final long LIFE=520;
    private static final WeakHashMap<ViewGroup,State> STATES=new WeakHashMap<>();
    private static final float K=.55228475f;
    private static final class State {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        long accepted=-2000;
        float cx,cy,r;
        Shader shader;
        boolean dark;
        int gradientHeight;
    }
    private RefreshMotion() {}
    private static State get(ViewGroup group) {
        State state=STATES.get(group);
        if(state==null){state=new State();STATES.put(group,state);}
        return state;
    }
    private static boolean dark(ViewGroup g) {
        return (g.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
    public static void accepted(ViewGroup group,boolean old,boolean now,boolean notify) {
        // This hook is after Chromium's actual h(refreshing, notify) transition.
        // Manual/programmatic refresh and cancelled gestures must never emit a splash.
        if(!MotionMath.accepted(old,now,notify)||!ValueAnimator.areAnimatorsEnabled())return;
        State s=get(group);
        s.accepted=SystemClock.uptimeMillis();
        group.postInvalidateOnAnimation();
    }

    private static boolean geometry(State s, ViewGroup g, View spinner) {
        if(spinner==null || spinner.getVisibility()!=View.VISIBLE || spinner.getWidth()<=0 ||
                spinner.getHeight()<=0 || g.getWidth()<=0 || g.getHeight()<=0)return false;
        float density=g.getResources().getDisplayMetrics().density;
        s.cx=spinner.getLeft()+spinner.getTranslationX()+spinner.getWidth()*.5f;
        s.cy=spinner.getTop()+spinner.getTranslationY()+spinner.getHeight()*.5f;
        s.r=Math.min(19*density,Math.min(spinner.getWidth(),spinner.getHeight())*.47f);
        return s.r>=3*density&&s.cx>s.r&&s.cx<g.getWidth()-s.r&&s.cy>=0&&s.cy<g.getHeight();
    }

    public static void before(ViewGroup g,Canvas c,View spinner,float motion,float threshold,
                              boolean dragging,boolean refreshing) {
        if(!dragging || refreshing || !g.isEnabled())return;
        float fraction=MotionMath.progress(motion,threshold);
        if(fraction<=0)return;
        State s=get(g);
        s.accepted=-2000; // a new physical pull supersedes the previous burst
        if(!geometry(s,g,spinner))return;
        final float d=g.getResources().getDisplayMetrics().density;
        final float cx=s.cx,cy=s.cy,r=s.r;
        final float top=0,span=cy-r*.35f;
        if(span<4*d)return;
        final float waist=MotionMath.waist(r,fraction);
        final float mid=span*.51f, neck=span*.25f, shoulder=r*1.42f;
        Path p=s.path;p.reset();
        p.moveTo(cx-shoulder,top);p.lineTo(cx+shoulder,top);
        // One continuous contour, with a waist that narrows as the actual pull progresses.
        p.cubicTo(cx+r*.62f,top,cx+waist,mid-neck,cx+waist,mid);
        p.cubicTo(cx+waist,mid+neck,cx+r,cy-r*.95f,cx+r,cy);
        p.cubicTo(cx+r,cy+K*r,cx+K*r,cy+r,cx,cy+r);
        p.cubicTo(cx-K*r,cy+r,cx-r,cy+K*r,cx-r,cy);
        p.cubicTo(cx-r,cy-r*.95f,cx-waist,mid+neck,cx-waist,mid);
        p.cubicTo(cx-waist,mid-neck,cx-r*.62f,top,cx-shoulder,top);
        p.close();
        boolean dark=dark(g), glass=SakugaStyle.isGlass(g.getContext());
        int save=c.save();
        try {
            // Clip the effect to the existing native refresh gap; never cover the webpage.
            c.clipRect(0,0,g.getWidth(),Math.min(g.getHeight(),cy+r+3*d));
            Paint q=s.paint;q.setShader(null);q.setStyle(Paint.Style.FILL);
            if(!glass){
                q.setColor(dark?0xFF7770AE:0xFFB9ADF6);
                c.translate(d,1.7f*d);c.drawPath(p,q);c.translate(-d,-1.7f*d);
                q.setColor(dark?0xFF454067:0xFFF9F8FF);
            }else{
                int h=Math.max(1,Math.round(g.getHeight()));
                // Gradient is rebuilt only on size/night changes, never for each gesture frame.
                if(s.shader==null||s.dark!=dark||s.gradientHeight!=h){
                    s.dark=dark;s.gradientHeight=h;
                    s.shader=new LinearGradient(0,0,0,Math.max(1,96*d),
                            dark?0xE84C486B:0xF3FFFFFF,dark?0xE5322E4C:0xDBD5D0F2,Shader.TileMode.CLAMP);
                }
                q.setShader(s.shader);
            }
            c.drawPath(p,q);
            q.setShader(null);q.setStyle(Paint.Style.STROKE);q.setStrokeWidth((glass?1f:1.5f)*d);
            q.setColor(dark?(glass?0xFFB8B3DC:0xFFB5A7F6):(glass?0xEEFFFFFF:0xFF30274F));
            c.drawPath(p,q);
            // Small cel-shaded crescent along the right liquid fillet.
            q.setStyle(Paint.Style.FILL);q.setColor(dark?0x506F64AE:0x38A89AEA);
            p.reset();p.moveTo(cx+shoulder,0);
            p.cubicTo(cx+r*.62f,0,cx+waist,mid-neck,cx+waist,mid);
            p.cubicTo(cx+waist,mid+neck,cx+r,cy-r*.95f,cx+r,cy);
            p.cubicTo(cx+r-2*d,cy-r*.9f,cx+Math.max(d,waist-2*d),mid+neck,
                    cx+Math.max(d,waist-2*d),mid);
            p.cubicTo(cx+Math.max(d,waist-2*d),mid-neck,cx+r*.5f,0,cx+shoulder,0);
            p.close();c.drawPath(p,q);
        } finally {s.paint.setShader(null);s.paint.setAlpha(255);c.restoreToCount(save);}
    }
    public static void after(ViewGroup g,Canvas c,View spinner) {
        State s=STATES.get(g);
        if(s==null||!ValueAnimator.areAnimatorsEnabled())return;
        long elapsed=SystemClock.uptimeMillis()-s.accepted;
        if(!MotionMath.active(elapsed,LIFE))return;
        if(!geometry(s,g,spinner)){s.accepted=-2000;return;}
        float t=elapsed/(float)LIFE;
        float d=g.getResources().getDisplayMetrics().density;
        boolean dark=dark(g),glass=SakugaStyle.isGlass(g.getContext());
        float opacity=(1-t)*(1-t),r=s.r,cx=s.cx,cy=s.cy;
        int save=c.save();
        try{
            c.clipRect(0,0,g.getWidth(),Math.min(g.getHeight(),cy+r+5*d));
            Paint q=s.paint;Path p=s.path;q.setShader(null);q.setStyle(Paint.Style.FILL);
            for(int sign=-1;sign<=1;sign+=2){
                // Tapered jets emerge beside the disc, not over the existing arrow/spinner.
                float start=cx+sign*(r+2*d);
                float reach=(10+30*t)*d, lift=(12+16*t)*d;
                p.reset();p.moveTo(start,cy+3*d);
                p.cubicTo(start+sign*reach*.35f,cy-lift*.65f,
                        start+sign*reach*.82f,cy-lift,start+sign*reach,cy-lift*.70f);
                p.cubicTo(start+sign*reach*.53f,cy-lift*.43f,
                        start+sign*reach*.32f,cy+5*d,start,cy+3*d);p.close();
                q.setColor(dark?0xFFB1A5F8:0xFFCBC1FF);q.setAlpha(Math.round(235*opacity));c.drawPath(p,q);
                q.setStyle(Paint.Style.STROKE);q.setStrokeWidth(d);q.setColor(dark?0xFFEBE4FF:0xFF54477E);
                q.setAlpha(Math.round(205*opacity));c.drawPath(p,q);q.setStyle(Paint.Style.FILL);
                for(int i=0;i<3;i++){
                    float x=cx+sign*(r+(5+7*i+26*t)*d);
                    float y=cy-(6+8*i+42*t-36*t*t)*d;
                    float a=(4.4f-i*.6f)*(1-.44f*t)*d;
                    p.reset();p.moveTo(x-sign*a*.6f,y-a*1.7f);
                    p.cubicTo(x+sign*a*1.25f,y-a*.5f,x+sign*a,y+a*.75f,x,y+a);
                    p.cubicTo(x-sign*a,y+a*.9f,x-sign*a,y-a*.15f,x-sign*a*.6f,y-a*1.7f);p.close();
                    q.setColor(glass?0xFFD9DDFF:0xFFCEC3FF);q.setAlpha(Math.round(255*opacity));c.drawPath(p,q);
                    q.setColor(0xFFFDFBFF);q.setAlpha(Math.round(225*opacity));c.drawCircle(x-sign*a*.2f,y-a*.12f,a*.37f,q);
                }
            }
        } finally {s.paint.setAlpha(255);s.paint.setShader(null);s.paint.setStyle(Paint.Style.FILL);c.restoreToCount(save);}
        if(g.isAttachedToWindow())g.postInvalidateOnAnimation();
    }
    public static void detach(ViewGroup group){STATES.remove(group);}
}
