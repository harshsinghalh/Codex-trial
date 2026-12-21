package app.voxaegis;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import java.io.*;
import java.util.*;
import org.vosk.Model;

public final class Capture extends Service {
    static volatile boolean active,finishing,muted,stop;
    static volatile int mode,level;
    static volatile String status="Ready", detail="Offline English recognition  ·  Save to Downloads";
    static volatile Filter filter;
    // A package-private device adapter for instrumentation. Only the test APK
    // supplies an implementation. No external Intent can select a test source.
    interface TestPort {
        int read(short[] pcm) throws Exception;
        void sent(short[] pcm,int n) throws Exception;
    }
    static volatile TestPort testPort;
    int count,late;
    MediaProjection projection;
    VirtualDisplay display;
    MediaRecorder recorder;
    boolean recording;
    @Override public IBinder onBind(Intent intent){return null;}
    static void stopCapture(){stop=true;if(active){finishing=true;status="Finishing recording…";}}
    static void mute(){
        muted=!muted;
        Filter f=filter;if(f!=null)f.mute=muted;
    }
    @Override public int onStartCommand(Intent request,int flags,int id){
        if(request==null)return START_NOT_STICKY;
        if("stop".equals(request.getAction())){stopCapture();return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        mode=request.getIntExtra("mode",1);muted=stop=finishing=false;active=true;
        count=late=0;status="Preparing speech model…";detail="Wait for the timer before speaking.";
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("record","Capture",NotificationManager.IMPORTANCE_LOW));
        int opts=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        Notification n=new Notification.Builder(this,"record").setSmallIcon(R.drawable.shield)
          .setContentTitle("VoxAegis").setContentText("Filtering audio on this device").setOngoing(true)
          .setContentIntent(PendingIntent.getActivity(this,0,new Intent(this,Studio.class),opts))
          .addAction(new Notification.Action.Builder(null,"Stop and save",
              PendingIntent.getService(this,1,new Intent(this,Capture.class).setAction("stop"),opts)).build()).build();
        int types=mode==2?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION:0;
        if(mode!=2||!request.getBooleanExtra("device",false))types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        try{startForeground(42,n,types);}
        catch(Exception e){active=false;status="Capture unavailable";detail=e.toString();stopSelf();return START_NOT_STICKY;}
        new Thread(()->{
            try{runSession(request);}
            catch(Throwable e){
                status="Capture stopped";detail=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
            }finally{
                releaseScreen();filter=null;muted=false;level=0;finishing=false;active=false;
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
            }
        },"Filtered capture").start();
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){stop=true;super.onDestroy();}
    private void unpack(String name, File target)throws Exception{
        String[] entries=getAssets().list(name);
        if(entries!=null&&entries.length>0){
            target.mkdirs();
            for(String child:entries)unpack(name+"/"+child,new File(target,child));
        }else{
            try(InputStream in=getAssets().open(name);OutputStream out=new FileOutputStream(target)){copy(in,out);}
        }
    }
    static void copy(InputStream in,OutputStream out)throws IOException{
        byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
    }
    void runSession(Intent request)throws Exception{
        File dir=new File(getFilesDir(),"model-015"),done=new File(dir,"ready");
        if(!done.exists()){unpack("model",dir);done.createNewFile();}
        int ms=request.getIntExtra("delay",2400);
        boolean device=mode==2&&request.getBooleanExtra("device",false);
        String title="VoxAegis-"+System.currentTimeMillis();
        File wav=new File(getCacheDir(),title+".wav"),picture=new File(getCacheDir(),title+"-video.mp4");
        File movie=new File(getCacheDir(),title+".mp4");
        try{
            try(Model model=new Model(dir.getAbsolutePath());Wave output=new Wave(wav)){
                if(stop)throw new IOException("Stopped before capture began.");
                if(mode==2){
                    Intent consent=request.getParcelableExtra("consent");
                    projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,consent);
                    projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){stopCapture();}},new Handler(getMainLooper()));
                }
                AudioRecord.Builder input=new AudioRecord.Builder().setAudioFormat(new AudioFormat.Builder()
                     .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Filter.RATE)
                     .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(65536);
                if(device){
                    AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                     .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                     .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
                    input.setAudioPlaybackCaptureConfig(config);
                }else input.setAudioSource(MediaRecorder.AudioSource.MIC);
                TestPort deviceTest=testPort;
                AudioRecord mic=deviceTest==null?input.build():null;
                AudioTrack monitor=mode==0?new AudioTrack.Builder().setAudioFormat(new AudioFormat.Builder()
                  .setSampleRate(Filter.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                  .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                  .setBufferSizeInBytes(Math.max(8192,AudioTrack.getMinBufferSize(Filter.RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)))
                  .setTransferMode(AudioTrack.MODE_STREAM).build():null;
                try(Filter live=new Filter(model,request.getStringExtra("words"),ms,(pcm,n)->{
                    output.write(pcm,n);
                    if(monitor!=null){
                        for(int at=0;at<n;){
                            int put=monitor.write(pcm,at,n-at,AudioTrack.WRITE_BLOCKING);
                            if(put<=0)throw new IOException("Audio output disconnected.");
                            at+=put;
                        }
                        if(deviceTest!=null)deviceTest.sent(pcm,n);
                    }
                },(word,s,e,a,b,miss)->{
                    if(miss)late++;else count++;
                    detail=miss?"Late match. Try a longer delay.":word+"  ·  "+((e-s-a-b)/16)+" ms muted";
                })){
                    filter=live;live.mute=muted;
                    if(mode==2)prepareScreen(picture);
                    if(stop)throw new IOException("Sharing ended during setup.");
                    if(monitor!=null)monitor.play();
                    if(recorder!=null){recorder.start();recording=true;}
                    if(mic!=null)mic.startRecording();
                    if(mic!=null&&mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone unavailable.");
                    long frames=0;
                    detail=mode==2?"Stop here or from the recording notification.":"Recording filtered sound to Downloads.";
                    short[] data=new short[Filter.BLOCK];
                    while(!stop){
                        int n=mic==null?deviceTest.read(data):mic.read(data,0,data.length,AudioRecord.READ_BLOCKING);
                        if(n<=0)throw new IOException("Audio input stopped.");
                        frames+=n;level=Filter.level(data,n);live.accept(data,n);
                        long seconds=frames/Filter.RATE;
                        status=muted?"Output muted":String.format(Locale.US,"%02d:%02d   ·   %d cuts   ·   %d late",seconds/60,seconds%60,count,late);
                    }
                    finishing=true;status="Finishing recording…";
                    if(mic!=null)mic.stop();
                    if(recording){recorder.stop();recording=false;}
                    live.finish();
                    if(monitor!=null){monitor.stop();SystemClock.sleep(300);}
                }finally{
                    if(mic!=null)mic.release();if(monitor!=null)monitor.release();releaseScreen();
                }
            }
            if(wav.length()<1000)throw new IOException("Try a longer recording.");
            if(mode==2){
                try{
                    Movie.join(picture,wav,movie);
                    save(movie,"video/mp4");
                }catch(Exception e){
                    save(wav,"audio/wav");
                    status="Video unavailable. Filtered audio saved.";
                    detail="Downloads / VoxAegis / "+wav.getName();return;
                }
            }else save(wav,"audio/wav");
            status="Saved  ·  "+count+" cuts  ·  "+late+" late";
            detail="Downloads / VoxAegis / "+(mode==2?movie:wav).getName();
        }finally{picture.delete();wav.delete();movie.delete();}
    }
    void prepareScreen(File out)throws Exception{
        DisplayMetrics dm=getResources().getDisplayMetrics();
        double scale=Math.min(1,1280.0/Math.max(dm.widthPixels,dm.heightPixels));
        int w=Math.max(16,((int)(dm.widthPixels*scale)/16)*16);
        int h=Math.max(16,((int)(dm.heightPixels*scale)/16)*16);
        recorder=new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setOutputFile(out.getAbsolutePath());
        recorder.setVideoSize(w,h);recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoEncodingBitRate(3500000);recorder.setVideoFrameRate(24);
        recorder.prepare();
        display=projection.createVirtualDisplay("VoxAegis",w,h,dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,recorder.getSurface(),null,null);
    }
    void releaseScreen(){
        if(display!=null){display.release();display=null;}
        if(recorder!=null){recorder.release();recorder=null;recording=false;}
        if(projection!=null){projection.stop();projection=null;}
    }
    void save(File source,String type)throws IOException{
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,source.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE,type);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/VoxAegis");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        ContentResolver resolver=getContentResolver();
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new IOException("Downloads unavailable.");
        try{
            try(InputStream in=new FileInputStream(source);OutputStream out=resolver.openOutputStream(uri)){copy(in,out);}
            values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);resolver.update(uri,values,null,null);
        }catch(Exception e){resolver.delete(uri,null,null);throw new IOException("Could not save to Downloads.",e);}
    }
}
