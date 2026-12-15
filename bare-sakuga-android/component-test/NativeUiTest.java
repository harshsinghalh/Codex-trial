package dev.baresakuga.nativechrome;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RadioGroup;
import java.lang.reflect.Constructor;
import java.util.zip.CRC32;

/**
 * Android 13 real ART/Canvas test of the exact native helper sources.
 * This disposable package uses signature-only Chromium stubs. It is not a
 * browser, and does not certify the actual ARM64 DEX graft or browser startup.
 */
public final class NativeUiTest extends Instrumentation {
    private Bundle arguments;
    private int checks;
    private static final int ORIGINAL_ID=0x00c02001,GLASS_ID=0x00c02002;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        arguments=args;
        start();
    }
    void ok(boolean b,String name){checks++;if(!b)throw new AssertionError(name);}
    static void layout(View v,int w,int h){
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
    }
    static long hash(Bitmap b) {
        CRC32 c=new CRC32();
        int[] pixels=new int[b.getWidth()*b.getHeight()];
        b.getPixels(pixels,0,b.getWidth(),0,0,b.getWidth(),b.getHeight());
        for(int p:pixels){c.update(p>>>24);c.update(p>>>16);c.update(p>>>8);c.update(p);}
        return c.getValue();
    }
    static int painted(Bitmap b) {
        int count=0;
        for(int y=0;y<b.getHeight();y++)for(int x=0;x<b.getWidth();x++)if((b.getPixel(x,y)>>>24)!=0)count++;
        return count;
    }
    static Context appearance(Activity a,boolean dark) {
        Configuration c=new Configuration(a.getResources().getConfiguration());
        c.uiMode=(c.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|
                (dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
        return a.createConfigurationContext(c);
    }
    static StylePicker picker(Context c,Runnable changed)throws Exception {
        Constructor<StylePicker> ctor=StylePicker.class.getDeclaredConstructor(Context.class,Runnable.class);
        ctor.setAccessible(true);
        return ctor.newInstance(c,changed);
    }
    void runChecks(ProbeActivity a)throws Exception {
        ok(Build.VERSION.SDK_INT==33,"Android 13 runtime");
        ok(ValueAnimator.areAnimatorsEnabled(),"animations enabled on test device");
        if("verify".equals(arguments.getString("mode"))) {
            ok(SakugaStyle.isGlass(a),"saved Glass style survives process restart");
            return;
        }
        int[] changed={0};
        long[] pickerHashes=new long[4],pullHashes=new long[4],buttonHashes=new long[4];
        for(int night=0;night<2;night++){
            Context c=appearance(a,night==1);
            float d=c.getResources().getDisplayMetrics().density;
            int w=Math.round(330*d), h=Math.round(88*d);
            SakugaStyle.setGlass(c,false);
            StylePicker p=picker(c,new Runnable(){@Override public void run(){changed[0]++;}});
            layout(p,w,h);
            ok(p.getCheckedRadioButtonId()==ORIGINAL_ID,"initial Original radio");
            Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            p.draw(new Canvas(b));ok(painted(b)>w*h/4,"Original picker rendered");
            pickerHashes[night*2]=hash(b);b.recycle();
            p.check(GLASS_ID);
            ok(SakugaStyle.isGlass(c)&&p.getCheckedRadioButtonId()==GLASS_ID,"real radio changed Glass preference");
            // Recreate the same selector: the selected material is loaded, not an ephemeral paint toggle.
            p=picker(c,null);layout(p,w,h);
            ok(p.getCheckedRadioButtonId()==GLASS_ID,"new selector reads Glass setting");
            b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            p.draw(new Canvas(b));ok(painted(b)>w*h/4,"Glass picker rendered");
            pickerHashes[night*2+1]=hash(b);b.recycle();
            for(int style=0;style<2;style++){
                SakugaStyle.setGlass(c,style==1);
                FrameLayout group=new FrameLayout(c);
                ImageView spinner=new ImageView(c);
                int diameter=Math.round(40*d),H=Math.round(160*d),Y=Math.round(42*d);
                group.addView(spinner,new FrameLayout.LayoutParams(diameter,diameter));
                layout(group,w,H);
                spinner.layout((w-diameter)/2,Y,(w+diameter)/2,Y+diameter);
                Bitmap pull=Bitmap.createBitmap(w,H,Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(pull);
                RefreshMotion.before(group,canvas,spinner,38,80,false,false);
                ok(painted(pull)==0,"no liquid surface without a drag");
                RefreshMotion.before(group,canvas,spinner,62,80,true,false);
                ok(painted(pull)>0,"real liquid contour rendered");
                pullHashes[night*2+style]=hash(pull);
                pull.eraseColor(0);
                RefreshMotion.accepted(group,false,true,false);
                RefreshMotion.after(group,canvas,spinner);
                ok(painted(pull)==0,"programmatic reload does not splash");
                RefreshMotion.accepted(group,true,true,true);
                RefreshMotion.after(group,canvas,spinner);
                ok(painted(pull)==0,"duplicate accepted state does not splash");
                RefreshMotion.accepted(group,false,true,true);
                RefreshMotion.after(group,canvas,spinner);
                ok(painted(pull)>0,"accepted native refresh draws liquid jets");
                RefreshMotion.detach(group);pull.eraseColor(0);
                RefreshMotion.after(group,canvas,spinner);
                ok(painted(pull)==0,"detach clears refresh state");
                pull.recycle();

                FrameLayout control=new FrameLayout(c);control.setClickable(true);
                ImageView icon=new ImageView(c);
                icon.setImageTintList(ColorStateList.valueOf(night==1?0xFFF4EEFF:0xFF221C42));
                control.addView(icon,new FrameLayout.LayoutParams(-1,-1));
                int size=Math.round(54*d);layout(control,size,size);
                Bitmap plate=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
                Canvas cc=new Canvas(plate);
                int save=ChromeMotion.before(control,cc);cc.restoreToCount(save);
                ok(painted(plate)>0,"native toolbar material rendered");
                buttonHashes[night*2+style]=hash(plate);plate.eraseColor(0);
                long now=android.os.SystemClock.uptimeMillis();
                MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,size/2f,size/2f,0);
                MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,size/2f,size/2f,0);
                ChromeMotion.touch(control,down,true);ChromeMotion.touch(control,cancel,true);
                ChromeMotion.after(control,cc);ok(painted(plate)==0,"cancelled toolbar press does not burst");
                MotionEvent up=MotionEvent.obtain(now,now,MotionEvent.ACTION_UP,size/2f,size/2f,0);
                ChromeMotion.touch(control,down,true);ChromeMotion.touch(control,up,true);
                ChromeMotion.after(control,cc);ok(painted(plate)>0,"accepted toolbar release draws burst");
                ChromeMotion.detach(control);plate.eraseColor(0);
                ChromeMotion.after(control,cc);ok(painted(plate)==0,"detach clears toolbar state");
                down.recycle();cancel.recycle();up.recycle();plate.recycle();
            }
        }
        ok(changed[0]==2,"exactly one real selection callback per appearance");
        for(long[] hashes:new long[][]{pickerHashes,pullHashes,buttonHashes}){
            ok(hashes[0]!=hashes[1]&&hashes[2]!=hashes[3],"both materials visually distinct");
            ok(hashes[0]!=hashes[2]&&hashes[1]!=hashes[3],"light and dark visually distinct");
        }
        SakugaStyle.setGlass(a,true);
        ok(SakugaStyle.isGlass(a),"final Glass selection");
    }
    @Override public void onStart(){
        final Bundle report=new Bundle();
        try {
            Intent i=new Intent(getTargetContext(),ProbeActivity.class);i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            final ProbeActivity a=(ProbeActivity)startActivitySync(i);
            final Throwable[] error={null};
            runOnMainSync(new Runnable(){@Override public void run(){try{runChecks(a);}catch(Throwable t){error[0]=t;}}});
            if(error[0]!=null)throw error[0];
            if(!"verify".equals(arguments.getString("mode"))){
                OpticsRuntimeChecks checks=new OpticsRuntimeChecks(this,a);
                checks.softwareStress();checks.gpu();checks.surface();checks.controls();checks.library();
                runOnMainSync(new Runnable(){@Override public void run(){SakugaStyle.setGlass(a,true);}});
            }
            report.putString("stream","PASS: "+checks+" real Android 13 native component checks\n");
            finish(Activity.RESULT_OK,report);
        }catch(Throwable e){
            report.putString("stream","FAIL: "+android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,report);
        }
    }
}
