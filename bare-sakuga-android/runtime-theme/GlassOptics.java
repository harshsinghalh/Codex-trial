package dev.baresakuga.nativechrome;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;

/**
 * Actual image-sampling rounded lens. The source must represent the content
 * behind the lens in local coordinates, not a decorative image or a gradient
 * pretending to refract. API 33+ hardware rendering. All inputs are bounded.
 */
public final class GlassOptics {
    private Bitmap bitmap;
    private final RectF sourceArea=new RectF();
    private Object gpu;
    private boolean failed;
    public void setSource(Bitmap b,RectF area){
        if(b==null || b.isRecycled() || b.getWidth()<2 || b.getHeight()<2 ||
           b.getWidth()>512 || b.getHeight()>256 || area==null ||
           !finite(area.left)||!finite(area.top)||!finite(area.right)||!finite(area.bottom)||
           area.width()<1||area.height()<1){
            clear();return;
        }
        bitmap=b;sourceArea.set(area);
        if(Build.VERSION.SDK_INT>=33&&!failed){
            try{
                if(gpu==null)gpu=new Api33();
                ((Api33)gpu).setSource(bitmap,sourceArea);
            }catch(RuntimeException|LinkageError e){failed=true;gpu=null;}
        }
    }
    public void clear(){bitmap=null;gpu=null;sourceArea.setEmpty();}
    private static boolean finite(float v){return !Float.isNaN(v)&&!Float.isInfinite(v);}
    public boolean draw(Canvas c,RectF lens,float radius,boolean dark,float strength){
        if(bitmap==null||failed||Build.VERSION.SDK_INT<33||!c.isHardwareAccelerated()||
           lens==null||!finite(lens.left)||!finite(lens.top)||!finite(lens.right)||!finite(lens.bottom)||
           lens.width()<2||lens.height()<2||!finite(radius)||!finite(strength))return false;
        if(!sourceArea.contains(lens))return false;
        try{
            if(gpu==null){gpu=new Api33();((Api33)gpu).setSource(bitmap,sourceArea);}
            ((Api33)gpu).draw(c,lens,Math.max(0,Math.min(radius,Math.min(lens.width(),lens.height())/2)),
                    dark,Math.max(0,Math.min(strength,Math.min(lens.width(),lens.height())*.22f)));
            return true;
        }catch(RuntimeException|LinkageError e){
            failed=true;gpu=null;return false;
        }
    }
    /**
     * Keep Android 13-specific classes isolated, so API 29-32 can take the
     * inexpensive matte fallback without attempting to resolve RuntimeShader.
     */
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
            "  return half4(clamp(color+half(highlight),half3(0),half3(1)),1);\n"+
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
