package app.voxaegis;

import javax.sound.sampled.*;
import javax.sound.sampled.spi.MixerProvider;
import javax.swing.*;
import java.awt.Window;
import java.nio.file.*;
import java.lang.reflect.Proxy;
import java.net.Socket;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Java Sound SPI for the disposable Windows runner only. The installed EXE
 * sees a paced 16 kHz microphone and a loopback broadcast output. The APK,
 * shipped Windows application and installer never contain this provider.
 */
public final class VirtualMixer extends MixerProvider {
    static final Mixer.Info device=new Mixer.Info("CI PCM","VoxAegis tests","Realtime","1"){};
    static final AtomicBoolean started=new AtomicBoolean();
    static final Path dir=Paths.get(System.getenv("VOX_QA"));
    static volatile int session;
    static volatile Studio ui;
    static final AudioFormat format=new AudioFormat(16000,16,1,true,false);
    static void report(String s){
        try{Files.writeString(dir.resolve("driver.log"),s+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(Exception ignored){}
    }
    public VirtualMixer(){
        if(started.compareAndSet(false,true)){
            new Thread(()->{
                try{automate();System.exit(0);}catch(Throwable e){
                    StringWriter s=new StringWriter();e.printStackTrace(new PrintWriter(s));report(s.toString());System.exit(2);
                }
            },"VoxAegis QA").start();
        }
    }
    static void automate()throws Exception{
        for(int n=0;n<150&&ui==null;n++){
            Thread.sleep(100);
            SwingUtilities.invokeAndWait(()->{
                for(Window w:Window.getWindows())if(w instanceof Studio&&w.isShowing())ui=(Studio)w;
            });
        }
        if(ui==null)throw new IOException("Studio not shown");
        for(int ix:new int[]{0,2}){
            session=ix;
            SwingUtilities.invokeAndWait(()->{
                ui.tabs[ix].doClick();
                for(JComboBox<Studio.Device> list:java.util.List.of(ui.input,ui.output)){
                    for(int j=1;j<list.getItemCount();j++)if(list.getItemAt(j).toString().equals("CI PCM"))list.setSelectedIndex(j);
                    if(!list.getSelectedItem().toString().equals("CI PCM"))throw new IllegalStateException("Test mixer unavailable");
                }
                ui.action.doClick();
            });
            long start=System.nanoTime();
            while(ui.running&&(System.nanoTime()-start)<105000000000L)Thread.sleep(150);
            if(ui.running)throw new IOException("Recording timeout");
            SwingUtilities.invokeAndWait(()->report("Mode "+ix+" "+ui.status.getText()));
            if(!ui.status.getText().startsWith("Saved"))throw new IOException("Recording failed");
            Files.copy(ui.latest.toPath(),dir.resolve(ix==0?"live.wav":"screen.avi"));
        }
    }
    public Mixer.Info[] getMixerInfo(){return new Mixer.Info[]{device};}
    public Mixer getMixer(Mixer.Info d){
        if(d!=device)throw new IllegalArgumentException("Unknown mixer");
        return (Mixer)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{Mixer.class},(p,m,a)->{
            switch(m.getName()){
                case "getMixerInfo":return device;
                case "isLineSupported":return true;
                case "getLine":return line(((Line.Info)a[0]).getLineClass());
                case "getMaxLines":return 1;
                case "getTargetLineInfo":return new Line.Info[]{new DataLine.Info(TargetDataLine.class,format)};
                case "getSourceLineInfo":return new Line.Info[]{new DataLine.Info(SourceDataLine.class,format)};
                case "toString":return "CI PCM";
                default:return null;
            }
        });
    }
    Line line(Class<?> type)throws Exception{
        boolean input=type==TargetDataLine.class;
        byte[] data=input?Files.readAllBytes(dir.resolve("test.pcm")):null;
        class State {int pos=0;long epoch;Socket client;boolean open;}
        State state=new State();
        return (Line)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{type},(p,m,a)->{
            switch(m.getName()){
                case "open":
                    state.open=true;
                    if(!input){state.client=new Socket("127.0.0.1",Integer.parseInt(Files.readString(dir.resolve("port")).trim()));state.client.setTcpNoDelay(true);}
                    return null;
                case "isOpen":return state.open;
                case "start":state.epoch=System.nanoTime();return null;
                case "stop":case "drain":return null;
                case "close":
                    if(state.client!=null)state.client.close();
                    state.open=false;return null;
                case "getFormat":return format;
                case "read":case "write":
                    byte[] b=(byte[])a[0];int off=(Integer)a[1],n=(Integer)a[2];
                    if(!input&&state.pos==0)state.epoch=System.nanoTime();
                    long due=state.epoch+(state.pos+(input?n:0))*31250L;
                    while(System.nanoTime()<due)LockSupport.parkNanos(due-System.nanoTime());
                    if(input){
                        System.arraycopy(data,state.pos,b,off,n);
                        if(state.pos+n==data.length)ui.stop=true;
                    }else state.client.getOutputStream().write(b,off,n);
                    state.pos+=n;
                    return n;
                default:throw new UnsupportedOperationException(m.getName());
            }
        });
    }
}
