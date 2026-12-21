package app.voxaegis;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Capture the primary display on a separate clock. One MJPEG frame for each
 * 80 ms audio interval. No unfiltered samples are ever written to the movie.
 */
final class Screen implements AutoCloseable {
    final RandomAccessFile out;
    final Robot camera;
    final Rectangle area;
    final int w,h;
    final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    final AtomicReference<byte[]> latest=new AtomicReference<>();
    final ArrayDeque<byte[]> delayed=new ArrayDeque<>();
    final ArrayList<Integer> entries=new ArrayList<>();
    final byte[] pcm=new byte[Filter.BLOCK*2];
    long totalFrames,videoLength,audioLength,movi;
    int frames,samples;
    volatile Exception failed;
    Screen(File dest)throws Exception{
        camera=new Robot();
        area=GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration().getBounds();
        double scale=Math.min(1,Math.min(1280.0/area.width,720.0/area.height));
        w=Math.max(2,((int)(area.width*scale))&~1);
        h=Math.max(2,((int)(area.height*scale))&~1);
        ImageIO.setUseCache(false);
        snap();
        if(failed!=null)throw failed;
        out=new RandomAccessFile(dest,"rw");out.setLength(0);
        tag("RIFF");i(0);tag("AVI ");
        long hd=list("hdrl");
        tag("avih");i(56);i(80000);i(8000000);i(0);i(0x110);
        totalFrames=pos();i(0);i(0);i(2);i(0);i(w);i(h);i(0);i(0);i(0);i(0);
        long vs=list("strl");
        tag("strh");i(56);tag("vids");tag("MJPG");
        i(0);i(0);i(0);i(2);i(25);i(0);
        videoLength=pos();i(0);i(w*h*3);i(-1);i(0);s(0);s(0);s(w);s(h);
        tag("strf");i(40);i(40);i(w);i(h);s(1);s(24);tag("MJPG");i(w*h*3);
        i(0);i(0);i(0);i(0);endList(vs);
        long as=list("strl");
        tag("strh");i(56);tag("auds");i(0);i(0);i(0);i(0);i(2);i(32000);i(0);
        audioLength=pos();i(0);i(2560);i(-1);i(2);i(0);i(0);
        tag("strf");i(16);s(1);s(1);i(16000);i(32000);s(2);s(16);
        endList(as);endList(hd);movi=list("movi");
        worker.scheduleAtFixedRate(this::snap,0,80,TimeUnit.MILLISECONDS);
    }
    void snap(){
        try{
            BufferedImage grab=camera.createScreenCapture(area);
            BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g=img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(grab,0,0,w,h,null);g.dispose();
            ByteArrayOutputStream b=new ByteArrayOutputStream(90000);
            ImageIO.write(img,"jpg",b);latest.set(b.toByteArray());
        }catch(Exception e){failed=e;}
    }
    void mark()throws Exception{
        if(failed!=null)throw failed;
        delayed.add(latest.get());
    }
    void write(short[] data,int n)throws Exception{
        if(pos()>1900000000L)throw new IOException("AVI size limit reached. Start a new take.");
        byte[] frame=delayed.isEmpty()?latest.get():delayed.remove();
        chunk("00dc",frame,frame.length);
        Wave.bytes(data,n,pcm);
        chunk("01wb",pcm,n*2);
        samples+=n;frames++;
    }
    long pos()throws IOException{return out.getFilePointer();}
    void tag(String t)throws IOException{out.writeBytes(t);}
    void i(int n)throws IOException{out.writeInt(Integer.reverseBytes(n));}
    void s(int n)throws IOException{out.writeShort(Short.reverseBytes((short)n));}
    void patch(long p,int n)throws IOException{long cur=pos();out.seek(p);i(n);out.seek(cur);}
    long list(String type)throws IOException{tag("LIST");long p=pos();i(0);tag(type);return p;}
    void endList(long p)throws IOException{patch(p,(int)(pos()-p-4));}
    void chunk(String type,byte[] b,int n)throws IOException{
        entries.add((int)(pos()-movi-4));entries.add(n);tag(type);i(n);out.write(b,0,n);if((n&1)!=0)out.write(0);
    }
    @Override public void close()throws IOException{
        worker.shutdownNow();
        try{
            endList(movi);tag("idx1");i(entries.size()*8);
            for(int j=0;j<entries.size();j+=2){
                tag(j%4==0?"00dc":"01wb");i(16);i(entries.get(j));i(entries.get(j+1));
            }
            patch(totalFrames,frames);patch(videoLength,frames);patch(audioLength,samples);patch(4,(int)pos()-8);
        }finally{out.close();}
    }
}
