package dev.baresakuga.nativechrome;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Matrix;
import android.graphics.Path;
import android.util.Log;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;

/**
 * Actual image-sampling rounded lens. The source must represent the content
 * behind the lens in local coordinates, not a decorative image or a gradient
 * pretending to refract. GPU AGSL on API 33+, bounded real pixel-warp fallback
 * on older/unsupported renderers. All inputs are bounded.
 */
public final class GlassOptics {
    private Bitmap bitmap;
    private final RectF sourceArea=new RectF();
    private Object gpu;
    private boolean failed;
    private final CpuWarp cpu=new CpuWarp();
    private int lastBackend;
    int lastBackend(){return lastBackend;}
    private void gpuFailure(Throwable error){
        if(!failed)Log.w("BareOptics", "AGSL unavailable; using bounded sampled pixel warp",error);
        failed=true;gpu=null;
    }
    public void setSource(Bitmap b,RectF area){
        if(b==null || b.isRecycled() || b.getWidth()<2 || b.getHeight()<2 ||
           b.getWidth()>512 || b.getHeight()>256 || area==null ||
           !finite(area.left)||!finite(area.top)||!finite(area.right)||!finite(area.bottom)||
           area.width()<1||area.height()<1){
            clear();return;
        }
        bitmap=b;sourceArea.set(area);cpu.setSource(b,area);
        if(Build.VERSION.SDK_INT>=33&&!failed){
            try{
                if(gpu==null)gpu=new Api33();
                ((Api33)gpu).setSource(bitmap,sourceArea);
            }catch(RuntimeException|LinkageError e){gpuFailure(e);}
        }
    }
    public void clear(){bitmap=null;gpu=null;cpu.clear();sourceArea.setEmpty();lastBackend=0;}
    private static boolean finite(float v){return !Float.isNaN(v)&&!Float.isInfinite(v);}
    public boolean draw(Canvas c,RectF lens,float radius,boolean dark,float strength){
        lastBackend=0;
        if(bitmap==null||lens==null||!finite(lens.left)||!finite(lens.top)||!finite(lens.right)||!finite(lens.bottom)||
           lens.width()<2||lens.height()<2||!finite(radius)||!finite(strength)||!sourceArea.contains(lens))return false;
        radius=Math.max(0,Math.min(radius,Math.min(lens.width(),lens.height())/2));
        strength=Math.max(0,Math.min(strength,Math.min(lens.width(),lens.height())*.22f));
        if(Build.VERSION.SDK_INT>=33&&c.isHardwareAccelerated()&&!failed){
            try{
                if(gpu==null){gpu=new Api33();((Api33)gpu).setSource(bitmap,sourceArea);}
                ((Api33)gpu).draw(c,lens,radius,dark,strength);
                lastBackend=1;return true;
            }catch(RuntimeException|LinkageError e){gpuFailure(e);}
        }
        // This fallback also uses the real source pixels. Never substitute a
        // decorative gradient and call it refraction. CPU work is bounded.
        try{
            if(cpu.draw(c,lens,radius,dark,strength)){lastBackend=2;return true;}
        }catch(RuntimeException e){Log.w("BareOptics","Sampled lens unavailable",e);}
        return false;
    }
    /**
     * Keep Android 13-specific classes isolated, so API 29-32 can take the
     * inexpensive matte fallback without attempting to resolve RuntimeShader.
     */

    /**
     * Rounded-lens optical mapping with bilinear source sampling, rim bending
     * and mild chromatic separation. Maximum 96x64 samples per update.
     * Identical geometry/source reuses the cached bitmap and matrix.
     */
    static final class CpuWarp {
        static final int MAX_W=96,MAX_H=64;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final Matrix matrix=new Matrix();
        final RectF area=new RectF(),cached=new RectF();
        Bitmap source,output;
        BitmapShader shader;
        int[] pixels,warped;
        int sw,sh,ow,oh;
        float lastRadius,lastStrength;
        boolean lastDark,valid;
        void setSource(Bitmap b,RectF rect){
            clear();
            source=b;area.set(rect);sw=b.getWidth();sh=b.getHeight();
        }
        void clear(){
            source=null;output=null;shader=null;pixels=null;warped=null;valid=false;
            sw=sh=ow=oh=0;paint.setShader(null);area.setEmpty();cached.setEmpty();
        }
        static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
        static float smooth(float x){x=clamp(x,0,1);return x*x*(3-2*x);}
        int sample(float x,float y){
            // Coordinates are local canvas units, mapped to the actual bitmap.
            float sx=clamp((x-area.left)*sw/area.width()-.5f,0,sw-1);
            float sy=clamp((y-area.top)*sh/area.height()-.5f,0,sh-1);
            int x0=(int)sx,y0=(int)sy,x1=Math.min(sw-1,x0+1),y1=Math.min(sh-1,y0+1);
            float tx=sx-x0,ty=sy-y0;
            int a=pixels[y0*sw+x0],b=pixels[y0*sw+x1],c=pixels[y1*sw+x0],d=pixels[y1*sw+x1];
            int r=channel(a,b,c,d,16,tx,ty),g=channel(a,b,c,d,8,tx,ty),bl=channel(a,b,c,d,0,tx,ty);
            return 0xFF000000|(r<<16)|(g<<8)|bl;
        }
        static int channel(int a,int b,int c,int d,int bit,float x,float y){
            float top=((a>>>bit)&255)*(1-x)+((b>>>bit)&255)*x;
            float bottom=((c>>>bit)&255)*(1-x)+((d>>>bit)&255)*x;
            return Math.round(top*(1-y)+bottom*y);
        }
        static int color(int source,float tint,float mix,float highlight){
            return Math.round(clamp(source*(1-mix)+255*tint*mix+255*highlight,0,255));
        }
        boolean draw(Canvas c,RectF lens,float radius,boolean dark,float strength){
            if(source==null||source.isRecycled()||!area.contains(lens))return false;
            boolean same=valid&&cached.equals(lens)&&lastRadius==radius&&lastStrength==strength&&lastDark==dark;
            if(!same){
                if(pixels==null){
                    pixels=new int[sw*sh];source.getPixels(pixels,0,sw,0,0,sw,sh);
                }
                float scale=Math.min(1,Math.min(MAX_W/lens.width(),MAX_H/lens.height()));
                int w=Math.max(2,Math.round(lens.width()*scale)),h=Math.max(2,Math.round(lens.height()*scale));
                if(output==null||ow!=w||oh!=h){
                    ow=w;oh=h;output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                    warped=new int[w*h];shader=new BitmapShader(output,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                }
                float hw=lens.width()/2,hh=lens.height()/2,blend=dark?.78f:.74f;
                float tr=dark?.18f:.92f,tg=dark?.16f:.91f,tb=dark?.29f:.98f;
                for(int y=0;y<oh;y++)for(int x=0;x<ow;x++){
                    float px=lens.left+(x+.5f)*lens.width()/ow,py=lens.top+(y+.5f)*lens.height()/oh;
                    float dx=px-lens.centerX(),dy=py-lens.centerY();
                    float qx=Math.abs(dx)-hw+radius,qy=Math.abs(dy)-hh+radius;
                    float mx=Math.max(qx,0),my=Math.max(qy,0);
                    float len=(float)Math.sqrt(mx*mx+my*my);
                    float sd=len+Math.min(Math.max(qx,qy),0)-radius;
                    float nx,ny;
                    if(len>.0001f){nx=mx/len*Math.signum(dx);ny=my/len*Math.signum(dy);}
                    else if(qx>qy){nx=Math.signum(dx);ny=0;}else{nx=0;ny=Math.signum(dy);}
                    float rim=1-smooth(-sd/Math.max(2,radius*.8f));
                    float displacement=strength*rim*rim;
                    float xx=px-nx*displacement,yy=py-ny*displacement;
                    float fringe=Math.min(.9f,strength*.08f)*rim;
                    int center=sample(xx,yy);
                    int red=fringe==0?center:sample(xx-nx*fringe,yy-ny*fringe);
                    int blue=fringe==0?center:sample(xx+nx*fringe,yy+ny*fringe);
                    float light=Math.max(0,-nx*.4104f-ny*.9119f);
                    float highlight=light*light*light*rim*.16f;
                    int r=color((red>>>16)&255,tr,blend,highlight);
                    int g=color((center>>>8)&255,tg,blend,highlight);
                    int b=color(blue&255,tb,blend,highlight);
                    warped[y*ow+x]=0xFF000000|(r<<16)|(g<<8)|b;
                }
                output.setPixels(warped,0,ow,0,0,ow,oh);
                matrix.reset();matrix.setScale(lens.width()/ow,lens.height()/oh);matrix.postTranslate(lens.left,lens.top);
                shader.setLocalMatrix(matrix);paint.setShader(shader);
                cached.set(lens);lastRadius=radius;lastStrength=strength;lastDark=dark;valid=true;
            }
            c.drawRoundRect(lens,radius,radius,paint);
            return true;
        }
    }

    static final class Api33 {
        private static final String AGSL=
            "uniform shader backdrop;\n"+
            "uniform float4 sourceRect;\n"+
            "uniform float2 texSize;\n"+
            "uniform float4 lensRect;\n"+
            "uniform float radius;\n"+
            "uniform float strength;\n"+
            "uniform float4 material;\n"+
            "float distanceToRim(float2 p) {\n"+
            "  float2 q=abs(p-lensRect.xy)-lensRect.zw+float2(radius);\n"+
            "  return length(max(q,float2(0)))+min(max(q.x,q.y),0.0)-radius;\n"+
            "}\n"+
            "half4 sampleAt(float2 p) {\n"+
            "  float2 uv=(p-sourceRect.xy)/sourceRect.zw*texSize;\n"+
            "  return backdrop.eval(clamp(uv,float2(0.5),texSize-float2(0.5)));\n"+
            "}\n"+
            "half4 main(float2 p) {\n"+
            "  float sd=distanceToRim(p);\n"+
            "  float2 n=float2(distanceToRim(p+float2(0.7,0))-sd,distanceToRim(p+float2(0,0.7))-sd);\n"+
            "  n=n/max(length(n),0.0001);\n"+
            "  float rim=1.0-smoothstep(0.0,max(2.0,radius*0.8),-sd);\n"+
            "  float2 bend=-n*strength*rim*rim;\n"+
            "  float2 q=p+bend;\n"+
            "  float dispersion=min(0.9,strength*0.08)*rim;\n"+
            "  half3 color=half3(sampleAt(q-n*dispersion).r,sampleAt(q).g,sampleAt(q+n*dispersion).b);\n"+
            "  half3 diffuse=sampleAt(q).rgb;\n"+
            "  color=mix(color,diffuse,half(0.35));\n"+
            "  color=mix(color,half3(material.rgb),half(material.a));\n"+
            "  float highlight=pow(max(0.0,dot(n,normalize(float2(-0.45,-1.0)))),3.0)*rim*0.16;\n"+
            "  return half4(clamp(color+half(highlight),half3(0.0),half3(1.0)),half(1.0));\n"+
            "}\n";
        final android.graphics.RuntimeShader shader=new android.graphics.RuntimeShader(AGSL);
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        void setSource(Bitmap b,RectF rect){
            BitmapShader src=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            src.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("backdrop",src);
            shader.setFloatUniform("sourceRect",rect.left,rect.top,rect.width(),rect.height());
            shader.setFloatUniform("texSize",(float)b.getWidth(),(float)b.getHeight());
            paint.setShader(shader);
        }
        void draw(Canvas c,RectF rect,float r,boolean dark,float strength){
            shader.setFloatUniform("lensRect",rect.centerX(),rect.centerY(),rect.width()/2,rect.height()/2);
            shader.setFloatUniform("radius",r);
            shader.setFloatUniform("strength",strength);
            // Keep the underlying image legible as optical variation, without
            // allowing page colors to compromise the native icon contrast.
            if(dark)shader.setFloatUniform("material",.18f,.16f,.29f,.78f);
            else shader.setFloatUniform("material",.92f,.91f,.98f,.74f);
            c.drawRoundRect(rect,r,r,paint);
        }
    }
}
