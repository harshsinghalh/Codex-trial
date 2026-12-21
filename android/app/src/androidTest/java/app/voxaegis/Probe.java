package app.voxaegis;
import android.app.*;
import android.content.*;
import android.os.*;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.*;
import java.util.concurrent.locks.LockSupport;

/** Runs against the installed, signed app. The simulated microphone is the only substituted input. */
public final class Probe extends Instrumentation {
    Studio studio;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Intent intent=new Intent(getTargetContext(),Studio.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            studio=(Studio)startActivitySync(intent);
            waitForIdleSync();
            exercise(0);
            exercise(2);
            result.putString("result","VOX_TEST_OK");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            Log.e("VoxQA","Capture failure",e);
            result.putString("result","VOX_TEST_ERROR "+Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    void exercise(int mode)throws Exception{
        try(InputStream source=getContext().getAssets().open("fixture.pcm");
            ByteArrayOutputStream file=new ByteArrayOutputStream();
            LocalSocket sink=new LocalSocket()){
            Capture.copy(source,file);
            byte[] bytes=file.toByteArray();
            if(mode==0)sink.connect(new LocalSocketAddress("voxaegis_ci",LocalSocketAddress.Namespace.ABSTRACT));
            Capture.testPort=new Capture.TestPort(){
                int pos;
                long origin;
                final byte[] packet=new byte[Filter.BLOCK*2];
                @Override public int read(short[] data)throws Exception{
                    if(pos==0)origin=System.nanoTime();
                    for(int j=0;j<data.length;j++,pos+=2)data[j]=(short)((bytes[pos]&255)|(bytes[pos+1]<<8));
                    long due=origin+pos*31250L;
                    while(System.nanoTime()<due)LockSupport.parkNanos(due-System.nanoTime());
                    if(pos==bytes.length)Capture.stopCapture();
                    return data.length;
                }
                @Override public void sent(short[] pcm,int n)throws Exception{
                    Wave.bytes(pcm,n,packet);
                    sink.getOutputStream().write(packet,0,n*2);
                }
            };
            runOnMainSync(()->{studio.tabs[mode].performClick();studio.start.performClick();});
            for(int i=0;i<160&&!Capture.active;i++){
                if(mode==2){
                    // Confirm the stock screen share dialog on the fresh test emulator.
                    AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
                    if(root!=null&&"com.android.systemui".contentEquals(String.valueOf(root.getPackageName()))){
                        for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText("Start now"))
                            node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByViewId("android:id/button1"))
                            node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    }
                }
                SystemClock.sleep(200);
            }
            if(!Capture.active)throw new IOException("Service did not start for mode "+mode);
            for(int j=0;j<750&&Capture.active;j++){
                if(j%25==0)Log.i("VoxQA",Capture.status+" "+Capture.detail);
                SystemClock.sleep(200);
            }
            Log.i("VoxQA","Finish "+mode+" "+Capture.status+" "+Capture.detail);
            if(Capture.active||!Capture.status.startsWith("Saved")||!Capture.detail.endsWith(mode==0?".wav":".mp4"))
                throw new IOException(Capture.status+" "+Capture.detail);
            SystemClock.sleep(800);
        }finally{Capture.testPort=null;}
    }
}
