package dev.baresakuga.nativechrome;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/**
 * Original Sakuga segmented choreography, translated from the pinned MIT component:
 * https://github.com/finktheartist/sakuga-vfx/blob/7528b254aad27dbb60273ad37961457139da6680/segmented/segmented.js
 *
 * Launch 0-72 ms; three afterimages 72-172 ms; brake/rebound 172-375 ms;
 * small final sparkle 375-620 ms. Native, bounded canvas drawing; no idle frame loop.
 * Real RadioButtons provide touch, keyboard, TalkBack, selected state and actual setting changes.
 */
public final class StylePicker extends RadioGroup {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final RadioButton original, glass;
    private final float d;
    private final boolean dark;
    private final Runnable changed;
    private boolean chosen, prior;
    private long launched = -2000;
    private Shader glassShader;
    private final GlassOptics railLens=new GlassOptics();
    private final RectF railArea=new RectF();
    private final Paint railPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Bitmap rail;
    private int railW,railH;
    private int shaderW, shaderH;
    private static final int[] GHOST_LIGHT={0xFFE3E0FF,0xFFC5C0FF,0xFFB6ACF3};
    private static final int[] GHOST_DARK={0xFF4D456F,0xFF62588D,0xFF70649B};
    private static final int ORIGINAL_ID = 0x00c02001, GLASS_ID = 0x00c02002;

    static void show(Context c, Runnable changed) {
        StylePicker picker = new StylePicker(c, changed);
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * picker.d);
        body.setPadding(pad, Math.round(10*picker.d), pad, Math.round(6*picker.d));
        TextView hint = new TextView(c);
        hint.setText("Choose your browser controls. Both use the same Sakuga motion; light, dark and system appearance stay independent.");
        hint.setTextSize(14);
        hint.setTextColor(picker.dark ? 0xFFE4E1F3 : 0xFF3B3750);
        body.addView(hint, new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, Math.round(88*picker.d));
        row.topMargin = Math.round(10*picker.d);
        body.addView(picker,row);
        TextView note = new TextView(c);
        note.setText("Glass refracts its actual underlay on Android 13+. Browser backdrop sampling is limited to safe, overlapping surfaces; elsewhere it uses a matte optical material.");
        note.setTextSize(12);
        note.setTextColor(picker.dark ? 0xFFCEC9E4 : 0xFF565169);
        body.addView(note,new LinearLayout.LayoutParams(-1,-2));
        new AlertDialog.Builder(c)
                .setTitle("UI style")
                .setView(body)
                .setPositiveButton("Done", (android.content.DialogInterface.OnClickListener) null)
                .show();
    }

    private StylePicker(Context c, Runnable changed) {
        super(c);
        this.changed=changed;
        d=getResources().getDisplayMetrics().density;
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        chosen=SakugaStyle.isGlass(c);
        prior=chosen;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Math.round(5*d),Math.round(9*d),Math.round(5*d),Math.round(9*d));
        setWillNotDraw(false);
        original=option(c,"Original\nSakuga", ORIGINAL_ID);
        glass=option(c,"Liquid Glass\nSakuga", GLASS_ID);
        addView(original,new RadioGroup.LayoutParams(0,-1,1));
        addView(glass,new RadioGroup.LayoutParams(0,-1,1));
        check(chosen?GLASS_ID:ORIGINAL_ID);
        updateColors();
        setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
          @Override public void onCheckedChanged(RadioGroup group,int id) {
            if(id!=ORIGINAL_ID && id!=GLASS_ID) return;
            boolean next=id==GLASS_ID;
            if(next==chosen)return;
            prior=chosen;
            chosen=next;
            launched=ValueAnimator.areAnimatorsEnabled()?SystemClock.uptimeMillis():-2000;
            SakugaStyle.setGlass(getContext(),chosen);
            updateColors();
            invalidate();
            if(changed!=null) changed.run();
          }
        });
    }

    private RadioButton option(Context c,String label,int id) {
        RadioButton b=new RadioButton(c);
        b.setId(id);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setButtonDrawable((android.graphics.drawable.Drawable)null);
        b.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        b.setPadding(Math.round(5*d),0,Math.round(5*d),0);
        b.setMinimumHeight(Math.round(48*d));
        return b;
    }

    private void updateColors() {
        int color=dark?0xFFF2F0FC:0xFF211C40;
        original.setTextColor(color);
        glass.setTextColor(color);
    }

    private void capsule(Canvas c,float cx,float cy,float w,float h,int color,float tilt,boolean selected) {
        paint.setShader(null);paint.setColor(color);paint.setStyle(Paint.Style.FILL);
        if(selected && chosen) {
            if(glassShader==null || shaderW!=getWidth() || shaderH!=getHeight()) {
                shaderW=getWidth();shaderH=getHeight();
                glassShader=new LinearGradient(0,0,getWidth(),getHeight(),
                        dark?0xFF615B8F:0xFFFDFDFF,dark?0xFF35314D:0xFFD2CEF3,Shader.TileMode.CLAMP);
            }
            paint.setShader(glassShader);
        }
        rect.set(cx-w/2,cy-h/2,cx+w/2,cy+h/2);
        int save=c.save();c.rotate(tilt,cx,cy+h*.35f);
        boolean refracted=selected&&chosen&&railLens.draw(c,rect,13*d,dark,7.5f*d);
        if(!refracted)c.drawRoundRect(rect,13*d,13*d,paint);
        paint.setShader(null);
        if(selected) {
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.1f*d);
            paint.setColor(chosen?0xFFD9D6FF:0xFFB5A8F8);
            c.drawRoundRect(rect,13*d,13*d,paint);
        }
        c.restoreToCount(save);paint.setStyle(Paint.Style.FILL);
    }

    private void drawWedge(Canvas c,float x,float y,float dir,float a) {
        path.reset();path.moveTo(x,y);path.lineTo(x-dir*11*d,y-4*d);path.lineTo(x-dir*5*d,y+3*d);path.close();
        paint.setColor(0xFFB09AF8);paint.setAlpha(Math.round(255*a));c.drawPath(path,paint);paint.setAlpha(255);
    }


    private void drawRail(Canvas canvas) {
        int w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        if(rail==null||railW!=w||railH!=h){
            railW=w;railH=h;
            int bw=Math.max(2,Math.min(384,w)),bh=Math.max(2,Math.min(128,h));
            rail=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(rail);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0,0,bw,bh,
                dark?0xFF302C49:0xFFF2F0FC,dark?0xFF51496E:0xFFC6C7EE,Shader.TileMode.CLAMP));
            c.drawRect(0,0,bw,bh,p);
            p.setShader(null);
            // This restrained aurora is the actual visible rail beneath the moving selector.
            // The lens samples the exact same rendered bitmap, rather than fabricating content.
            p.setColor(dark?0xFF645878:0xFFD7CEEF);
            c.drawOval(-bw*.12f,bh*.39f,bw*.83f,bh*1.45f,p);
            p.setColor(dark?0xFF3D586A:0xFFD8E9F0);
            c.drawOval(bw*.48f,-bh*.62f,bw*1.14f,bh*.76f,p);
            p.setColor(dark?0xFF776E9A:0xFFFDFBFF);
            p.setStrokeWidth(Math.max(1,bh*.018f));c.drawLine(0,bh*.63f,bw,bh*.24f,p);
            railArea.set(0,0,w,h);railLens.setSource(rail,railArea);
        }
        int save=canvas.save();
        path.reset();path.addRoundRect(1*d,6*d,w-d,h-6*d,18*d,18*d,Path.Direction.CW);
        canvas.clipPath(path);
        canvas.drawBitmap(rail,null,railArea,railPaint);
        canvas.restoreToCount(save);
    }

    @Override protected void dispatchDraw(Canvas c) {
        float cy=getHeight()/2f, mid=getWidth()/2f;
        float x0=mid/2f, x1=mid+mid/2f, w=mid-11*d,h=getHeight()-23*d;
        if(w<=0 || h<=0){super.dispatchDraw(c);return;}
        paint.setShader(null);paint.setStyle(Paint.Style.FILL);
        paint.setColor(dark?0xFF28263C:0xFFEDEBF7);
        rect.set(1*d,6*d,getWidth()-1*d,getHeight()-6*d);
        c.drawRoundRect(rect,18*d,18*d,paint);
        if(chosen)drawRail(c);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.1f*d);
        paint.setColor(dark?0xFF77718F:0xFFB0A6D0);
        c.drawRoundRect(rect,18*d,18*d,paint);
        paint.setStyle(Paint.Style.FILL);
        float end=chosen?x1:x0, from=prior?x1:x0,dir=chosen?1:-1;
        long elapsed=SystemClock.uptimeMillis()-launched;
        boolean moving=ValueAnimator.areAnimatorsEnabled() && elapsed>=0 && elapsed<620;
        if(!moving) {
            capsule(c,end,cy,w,h,(dark?0xFF454067:0xFFD4CAF7),0,true);
        } else if(elapsed<72) {
            float t=elapsed/72f;
            capsule(c,from+(end-from)*.22f*t,cy,w*(1+.16f*t),h*(1-.18f*t),(dark?0xFF454067:0xFFD4CAF7),0,true);
            paint.setColor(0xFFE4DEFF);
            c.drawCircle(from-dir*w*.38f,cy+9*d,4*d*(1-t),paint);
            c.drawCircle(from-dir*w*.38f,cy-9*d,4*d*(1-t),paint);
        } else if(elapsed<172) {
            float t=(elapsed-72)/100f;
            float shrink=1-Math.max(0,t-.72f)/.28f;
            int[] colors=dark?GHOST_DARK:GHOST_LIGHT;
            for(int i=0;i<3;i++) capsule(c,from+(end-from)*i/2f,cy,w*.98f,h*Math.max(.12f,shrink),colors[i],0,false);
            drawWedge(c,from+(end-from)*t,cy-13*d,dir,1-t*.7f);
        } else {
            float t=Math.min(1,(elapsed-172)/203f);
            float decay=(float)(Math.exp(-5*t)*Math.cos(8*t));
            capsule(c,end,cy-4*d*decay,w*(1-.08f*decay),h*(1+.05f*decay),(dark?0xFF454067:0xFFD4CAF7),dir*9*decay,true);
            if(elapsed<375) {
                drawWedge(c,end+dir*w*.46f,cy-12*d,dir,1-t);
                drawWedge(c,end+dir*w*.44f,cy+13*d,dir,1-t);
                paint.setColor(0xFFDAD3FF);paint.setAlpha(Math.round(200*(1-t)));
                c.drawCircle(end-dir*w*.41f,cy+11*d,5*d*(1-t),paint);paint.setAlpha(255);
            } else {
                float a=Math.max(0,1-(elapsed-375)/245f);
                float x=end+dir*w*.34f,y=cy-h*.34f,s=5*d*a;
                paint.setColor(0xFFF1D8FF);paint.setStrokeWidth(1.6f*d);
                c.drawLine(x-s,y,x+s,y,paint);c.drawLine(x,y-s,x,y+s,paint);
            }
        }
        super.dispatchDraw(c);
        if(moving)postInvalidateOnAnimation();
    }
}
