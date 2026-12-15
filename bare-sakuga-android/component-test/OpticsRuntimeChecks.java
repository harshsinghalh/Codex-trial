package dev.baresakuga.nativechrome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.Switch;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.chromium.chrome.browser.compositor.CompositorView;

/** Real Android 13 GPU/SurfaceView and WebView tests. Synthetic local content only. */
final class OpticsRuntimeChecks {
    private final NativeUiTest test;
    private final ProbeActivity activity;
    private final Handler main=new Handler(Looper.getMainLooper());
    OpticsRuntimeChecks(NativeUiTest t,ProbeActivity a){test=t;activity=a;}
    void ui(Runnable r){test.runOnMainSync(r);}
    static void sleep(long n)throws InterruptedException{Thread.sleep(n);}
    static class LensView extends View {
        final GlassOptics optics=new GlassOptics();
        final RectF all=new RectF(),lens=new RectF();
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final Bitmap source=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888);
        volatile boolean drawn,hardware;
        volatile int backend;
        float strength;
        LensView(Activity a){
            super(a);Canvas c=new Canvas(source);
            for(int i=0;i<32;i++){
                p.setColor(i%2==0?0xFF222238:0xFFFFC8E1);
                c.drawRect(i*8,0,(i+1)*8,128,p);
            }
            p.setColor(0xFF27A8B9);c.drawRect(0,56,256,72,p);
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            all.set(0,0,w,h);lens.set(w*.12f,h*.16f,w*.88f,h*.84f);
            optics.setSource(source,all);
        }
        @Override protected void onDraw(Canvas c){
            c.drawBitmap(source,null,all,p);
            hardware=c.isHardwareAccelerated();
            drawn=optics.draw(c,lens,Math.min(getWidth(),getHeight())*.12f,false,strength);
            backend=optics.lastBackend();
        }
    }
    Bitmap copy(View v)throws Exception{
        final Rect[] area={null};
        ui(new Runnable(){@Override public void run(){
            int[] xy=new int[2];v.getLocationInWindow(xy);
            area[0]=new Rect(xy[0],xy[1],xy[0]+v.getWidth(),xy[1]+v.getHeight());
        }});
        test.ok(area[0].width()>20&&area[0].height()>20,"visible GPU test region");
        final Bitmap b=Bitmap.createBitmap(area[0].width(),area[0].height(),Bitmap.Config.ARGB_8888);
        CountDownLatch done=new CountDownLatch(1);final int[] result={-1};
        ui(new Runnable(){@Override public void run(){
            PixelCopy.request(activity.getWindow(),area[0],b,new PixelCopy.OnPixelCopyFinishedListener(){
                @Override public void onPixelCopyFinished(int status){result[0]=status;done.countDown();}
            },main);
        }});
        test.ok(done.await(5,TimeUnit.SECONDS)&&result[0]==PixelCopy.SUCCESS,"real hardware window PixelCopy succeeded");
        return b;
    }
    static int diff(int a,int b){
        return Math.abs(Color.red(a)-Color.red(b))+Math.abs(Color.green(a)-Color.green(b))+Math.abs(Color.blue(a)-Color.blue(b));
    }

    void softwareStress()throws Exception{
        final long[] times=new long[240];final int[] rendered={0};final long[] hashes=new long[2];
        ui(new Runnable(){@Override public void run(){
            Bitmap src=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888);
            Canvas sc=new Canvas(src);Paint p=new Paint();
            for(int i=0;i<32;i++){p.setColor(i%2==0?0xFF101020:0xFFF6D5FE);sc.drawRect(i*8,0,(i+1)*8,128,p);}
            GlassOptics optics=new GlassOptics();
            optics.setSource(src,new RectF(0,0,256,128));
            Bitmap dst=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(dst);
            RectF lens=new RectF(20,16,200,112);
            optics.draw(c,lens,20,false,0);hashes[0]=NativeUiTest.hash(dst);
            dst.eraseColor(0);optics.draw(c,lens,20,false,18);hashes[1]=NativeUiTest.hash(dst);
            for(int i=0;i<times.length;i++){
                lens.set(12+(i%20),10,198+(i%20),115);
                long start=System.nanoTime();
                if(optics.draw(c,lens,18,(i&1)!=0,8+(i%13))&&optics.lastBackend()==2)rendered[0]++;
                times[i]=System.nanoTime()-start;
            }
            optics.clear();dst.recycle();src.recycle();
        }});
        test.ok(hashes[0]!=hashes[1],"software fallback refracts real pixels rather than drawing a static material");
        test.ok(rendered[0]==times.length,"240 bounded CPU warp operations succeeded across materials and geometries");
        java.util.Arrays.sort(times);
        android.util.Log.i("BareOpticsTest","CPU renderer-only p50="+(times[times.length/2]/1e6)+" ms p95="+(times[(int)(times.length*.95)]/1e6)+" ms; emulator, not phone frame timing");
    }

    void gpu()throws Exception{
        final LensView[] ref={null};
        ui(new Runnable(){@Override public void run(){
            FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
            float d=activity.getResources().getDisplayMetrics().density;
            LensView v=new LensView(activity);ref[0]=v;
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.round(300*d),Math.round(140*d),Gravity.CENTER);
            root.addView(v,lp);
        }});
        LensView v=ref[0];
        for(int i=0;i<30&&!v.drawn;i++)sleep(100);
        test.ok(v.hardware&&v.drawn&&v.backend!=0,"actual pixel lens on hardware Canvas: hardware="+v.hardware+" drawn="+v.drawn+" backend="+v.backend);
        android.util.Log.i("BareOpticsTest","Lens backend="+(v.backend==1?"AGSL":"bounded CPU warp"));
        sleep(250);
        Bitmap identity=copy(v);
        ui(new Runnable(){@Override public void run(){v.strength=18;v.invalidate();}});
        sleep(250);Bitmap warped=copy(v);
        test.ok(v.drawn,"refracted frame actually rendered");
        int inner=0,outer=0,innerArea=0,outerArea=0;
        for(int y=0;y<warped.getHeight();y++)for(int x=0;x<warped.getWidth();x++){
            boolean inside=v.lens.contains(x,y);
            boolean far=x<v.lens.left-4||x>v.lens.right+4||y<v.lens.top-4||y>v.lens.bottom+4;
            if(inside){innerArea++;if(diff(identity.getPixel(x,y),warped.getPixel(x,y))>18)inner++;}
            else if(far){outerArea++;if(diff(identity.getPixel(x,y),warped.getPixel(x,y))>18)outer++;}
        }
        test.ok(inner>Math.max(60,innerArea/200),"real backdrop pixels displaced by the lens");
        test.ok(outer<=Math.max(8,outerArea/1000),"outside-lens source pixels remain unchanged");
        android.util.Log.i("BareOpticsTest","Optical refraction: "+inner+" displaced pixels, "+outer+" changed outside lens, backend="+v.backend);
        identity.recycle();warped.recycle();
        ui(new Runnable(){@Override public void run(){
            v.optics.clear();v.invalidate();activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }});
        sleep(100);
        final boolean[] blocked={false};ui(new Runnable(){@Override public void run(){
            blocked[0]=!BackdropGlass.permitted(v);activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }});
        test.ok(blocked[0],"protected window cannot be sampled");
    }
    static class SurfaceLensView extends View{
        final BackdropGlass.Session session=new BackdropGlass.Session();
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r=new RectF();
        volatile boolean refracted;
        SurfaceLensView(Activity a){super(a);}
        @Override protected void onDraw(Canvas c){
            r.set(2,2,getWidth()-2,getHeight()-2);
            refracted=session.draw(this,c,r,Math.min(getWidth(),getHeight())*.2f,false,
                getResources().getDisplayMetrics().density);
            if(!refracted){paint.setColor(0xFFE2DDF4);c.drawRoundRect(r,12,12,paint);}
        }
        @Override protected void onDetachedFromWindow(){session.end();super.onDetachedFromWindow();}
    }
    void surface()throws Exception{
        final CountDownLatch painted=new CountDownLatch(1);
        final SurfaceLensView[] target={null};
        ui(new Runnable(){@Override public void run(){
            SakugaStyle.setGlass(activity,true);
            FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
            float d=activity.getResources().getDisplayMetrics().density;
            CompositorView comp=new CompositorView(activity);
            root.addView(comp,new FrameLayout.LayoutParams(-1,Math.round(260*d),Gravity.TOP));
            SurfaceView sv=new SurfaceView(activity);
            comp.addView(sv,new FrameLayout.LayoutParams(-1,-1));
            sv.getHolder().addCallback(new SurfaceHolder.Callback(){
                void draw(SurfaceHolder h){
                    Canvas c=null;
                    try{
                        c=h.lockCanvas();if(c==null)return;
                        Paint p=new Paint();
                        int w=c.getWidth(),height=c.getHeight();
                        for(int i=0;i<20;i++){
                            p.setColor(i%2==0?0xFF502F7C:0xFF65D2D7);c.drawRect(i*w/20f,0,(i+1)*w/20f,height,p);
                        }
                    }finally{if(c!=null){h.unlockCanvasAndPost(c);painted.countDown();}}
                }
                @Override public void surfaceCreated(SurfaceHolder h){draw(h);}
                @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int ht){draw(h);}
                @Override public void surfaceDestroyed(SurfaceHolder h){}
            });
            SurfaceLensView v=new SurfaceLensView(activity);target[0]=v;
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.round(92*d),Math.round(54*d),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            lp.topMargin=Math.round(75*d);root.addView(v,lp);
        }});
        test.ok(painted.await(5,TimeUnit.SECONDS),"synthetic local compositor surface ready");
        sleep(300);
        final SurfaceLensView v=target[0];final boolean[] permitted={false};
        ui(new Runnable(){@Override public void run(){permitted[0]=BackdropGlass.permitted(v);v.session.begin(v);v.invalidate();}});
        test.ok(permitted[0],"focused local nonsecure overlapping control permits sample");
        for(int i=0;i<25&&!v.refracted;i++){sleep(50);ui(new Runnable(){@Override public void run(){v.invalidate();}});}
        test.ok(v.refracted,"real SurfaceView pixels enter native glass shader");
        final boolean[] dimensions={false};
        ui(new Runnable(){@Override public void run(){
            dimensions[0]=v.session.width==v.getWidth()&&v.session.height==v.getHeight();
            v.session.end();v.invalidate();
        }});
        test.ok(dimensions[0],"sample aligned to actual overlapping control");
        sleep(100);test.ok(!v.refracted,"end of gesture discards sampled backdrop");
        ui(new Runnable(){@Override public void run(){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();
            lp.topMargin=Math.round(320*activity.getResources().getDisplayMetrics().density);v.setLayoutParams(lp);
        }});
        sleep(150);
        ui(new Runnable(){@Override public void run(){v.session.begin(v);v.invalidate();}});
        sleep(350);test.ok(!v.refracted,"nonoverlapping compositor is not sampled");
        ui(new Runnable(){@Override public void run(){
            v.session.end();activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);v.session.begin(v);
        }});
        sleep(50);test.ok(!v.session.active,"secure surface starts no capture session");
        ui(new Runnable(){@Override public void run(){activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);}});
    }
    void controls()throws Exception{
        final LinearLayout[] root={null};final Switch[] sw={null};final CheckBox[] cb={null};
        final RadioButton[] rb={null};final SeekBar[] seek={null};
        final Object owner=new Object();
        ui(new Runnable(){@Override public void run(){
            LinearLayout l=new LinearLayout(activity);l.setOrientation(LinearLayout.VERTICAL);root[0]=l;activity.setContentView(l);
            sw[0]=new Switch(activity);sw[0].setText("Switch");l.addView(sw[0]);
            cb[0]=new CheckBox(activity);cb[0].setText("Checkbox");l.addView(cb[0]);
            rb[0]=new RadioButton(activity);rb[0].setText("Radio");l.addView(rb[0]);
            seek[0]=new SeekBar(activity);seek[0].setMax(100);l.addView(seek[0]);
            ComponentMotion.bindPreference(l,owner);
        }});
        sleep(200);
        final int[] n={-1};
        ui(new Runnable(){@Override public void run(){
            n[0]=ComponentMotion.activeForTest(root[0]);
            sw[0].setChecked(true);cb[0].setChecked(true);rb[0].setChecked(true);seek[0].setProgress(70);root[0].invalidate();
        }});
        test.ok(n[0]==0,"initial preference bind does not fake a state change");
        sleep(75);ui(new Runnable(){@Override public void run(){n[0]=ComponentMotion.activeForTest(root[0]);}});
        test.ok(n[0]>=4,"actual toggle, checkbox, radio and slider changes trigger distinct motion");
        sleep(480);ui(new Runnable(){@Override public void run(){n[0]=ComponentMotion.activeForTest(root[0]);}});
        test.ok(n[0]==0,"native setting effects stop after their bounded lifetime");
        // Repeated actual state changes, in both material styles, without intercepting events.
        for(int batch=0;batch<12;batch++){
            final int b=batch;
            ui(new Runnable(){@Override public void run(){
                SakugaStyle.setGlass(activity,(b&1)==1);
                for(int i=0;i<20;i++){
                    sw[0].setChecked((i&1)==0);cb[0].setChecked((i&1)!=0);
                    rb[0].setChecked((i&1)==0);seek[0].setProgress((b*17+i*7)%101);
                }
                root[0].invalidate();
            }});
            sleep(35);
        }
        sleep(500);
        ui(new Runnable(){@Override public void run(){n[0]=ComponentMotion.activeForTest(root[0]);}});
        test.ok(n[0]==0,"960 setting state writes under rapid style changes settle without persistent effects");
        ui(new Runnable(){@Override public void run(){activity.setContentView(new FrameLayout(activity));}});
    }
    String eval(WebView web,String js)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        ui(new Runnable(){@Override public void run(){web.evaluateJavascript(js,new android.webkit.ValueCallback<String>(){
            @Override public void onReceiveValue(String value){result.set(value);done.countDown();}
        });}});
        if(!done.await(5,TimeUnit.SECONDS))throw new AssertionError("WebView JS callback timeout");
        return result.get();
    }
    void library()throws Exception{
        final WebView[] ref={null};
        ui(new Runnable(){@Override public void run(){
            WebView web=SakugaLibrary.createView(activity);ref[0]=web;activity.setContentView(web);
        }});
        final WebView web=ref[0];
        final boolean[] restricted={false};
        ui(new Runnable(){@Override public void run(){
            restricted[0]=web.getSettings().getBlockNetworkLoads()&&!web.getSettings().getAllowFileAccess()&&
                !web.getSettings().getAllowContentAccess()&&!web.getSettings().getAllowUniversalAccessFromFileURLs();
        }});
        test.ok(restricted[0],"offline component WebView cannot access network, filesystem or content providers");
        test.ok(!SakugaLibrary.localAsset(Uri.parse("https://example.com"))&&
            !SakugaLibrary.localAsset(Uri.parse("file:///sdcard/secret"))&&
            !SakugaLibrary.localAsset(Uri.parse("content://media/external")), "exact local asset allowlist");
        int loaded=0;
        try{
            for(int night=0;night<2;night++)for(int glass=0;glass<2;glass++)for(int i=0;i<SakugaLibrary.IDS.length;i++){
                final String url=SakugaLibrary.url(i,glass==1,night==1),name=SakugaLibrary.IDS[i];
                ui(new Runnable(){@Override public void run(){web.loadUrl(url);}});
                boolean ok=false;
                for(int poll=0;poll<34;poll++){
                    sleep(100);
                    String out=eval(web,"(()=>{let e=document.querySelector('#el');return location.href==="+org.json.JSONObject.quote(url)+
                        "&&document.readyState==='complete'&&!!(e&&e.shadowRoot&&e.shadowRoot.children.length&&customElements.get(e.localName));})()");
                    if("true".equals(out)){ok=true;break;}
                }
                test.ok(ok,"original "+name+" mounted offline on Android night="+night+" glass="+glass);
                loaded++;
            }
            test.ok(loaded==120,"all 120 actual Android WebView component/appearance/style cases loaded");
        }finally{
            ui(new Runnable(){@Override public void run(){web.stopLoading();activity.setContentView(new FrameLayout(activity));web.removeAllViews();web.destroy();}});
        }
    }
}
