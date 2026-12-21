package app.voxaegis;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.projection.*;
import android.os.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

public final class Studio extends Activity {
    final int ink=0xff19191f,sub=0xff5b5d6c;
    final Handler ui=new Handler(Looper.getMainLooper());
    int mode=0,delay=2400;
    boolean device;
    TextView title,note,stats,location;
    Button[] tabs=new Button[3];
    Button start,mute,settings;
    Ribbon ribbon;
    SharedPreferences prefs;
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    GradientDrawable glass(boolean active){
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,active?
          new int[]{0xffd9ecff,0xfff0daff,0xfffff2df}:new int[]{0xfaffffff,0x99edeef5});
        bg.setCornerRadius(dp(32));bg.setStroke(dp(1),Color.WHITE);return bg;
    }
    TextView label(String text,int size,boolean bold){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setGravity(Gravity.CENTER);
        t.setTextColor(bold?ink:sub);t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        t.setPadding(dp(6),dp(5),dp(6),dp(5));return t;
    }
    Button button(String text,View.OnClickListener click){
        Button b=new Button(this); b.setText(text);b.setTextSize(15);b.setTextColor(ink);b.setAllCaps(false);
        b.setBackground(glass(false));b.setMinWidth(0);b.setMinimumWidth(0);b.setElevation(dp(3));
        b.setOnClickListener(click);return b;
    }
    void add(LinearLayout box,View v,int height,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,height<0?-2:dp(height));
        p.setMargins(dp(20),dp(gap),dp(20),0);box.addView(v,p);
    }
    void update(){
        boolean on=Capture.active;
        if(on)mode=Capture.mode;
        for(int n=0;n<3;n++){
            tabs[n].setBackground(glass(n==mode));tabs[n].setEnabled(!on);
            tabs[n].setTextColor(n==mode?0xff6441cb:sub);
        }
        title.setText(new String[]{"Live studio","Voice recorder","Screen recorder"}[mode]);
        note.setText(mode==0?"Use headphones to avoid feedback.":mode==1?"Microphone  ·  Filtered WAV":(device?"App playback where allowed":"Microphone")+"  ·  Filtered MP4");
        settings.setEnabled(!on);settings.setText("Center mute    ·    "+(delay/1000.0)+" s    ·    Settings");
        start.setBackground(glass(!on));
        start.setText(on?"■   Stop and save":new String[]{"Start live output","Start recording","Share screen"}[mode]);
        start.setEnabled(!Capture.finishing);
        mute.setVisibility(on?View.VISIBLE:View.GONE);
        mute.setText(Capture.muted?"Resume output":"Mute now");
        stats.setText(Capture.status);
        location.setText(Capture.detail);
    }
    final Runnable refresh=new Runnable(){public void run(){update();ui.postDelayed(this,400);}};
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("local",0);
        delay=prefs.getInt("delay",2400);device=prefs.getBoolean("device",false);mode=prefs.getInt("mode",0);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xfff0f1f6,0xffffffff,0xffebebef}));
        scroll.setFillViewport(true);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0,dp(24),0,dp(32));scroll.addView(box);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;
        });
        TextView brand=label("VoxAegis",21,true);brand.setCompoundDrawablesWithIntrinsicBounds(R.drawable.shield,0,0,0);
        brand.setGravity(Gravity.CENTER_VERTICAL);brand.setCompoundDrawablePadding(dp(8));add(box,brand,-1,0);
        LinearLayout row=new LinearLayout(this);row.setPadding(dp(3),dp(3),dp(3),dp(3));row.setBackground(glass(false));
        for(int i=0;i<3;i++){
            final int m=i;
            tabs[i]=button(new String[]{"Live","Voice","Screen"}[i],v->{
                mode=m;prefs.edit().putInt("mode",mode).apply();update();
            });
            row.addView(tabs[i],new LinearLayout.LayoutParams(0,-1,1));
        }
        add(box,row,54,16);
        add(box,title=label("",30,true),-1,26);add(box,note=label("",14,false),-1,0);
        ribbon=new Ribbon(this);box.addView(ribbon,-1,dp(158));
        add(box,start=button("",v->action()),58,0);
        add(box,mute=button("",v->Capture.mute()),46,10);
        add(box,settings=button("",v->configure()),52,18);
        add(box,stats=label("",16,true),-1,20);
        add(box,location=label("",14,false),-1,2);
        setContentView(scroll);update();
    }
    @Override protected void onResume(){super.onResume();ui.post(refresh);}
    @Override protected void onPause(){ui.removeCallbacks(refresh);super.onPause();}
    void configure(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(12),dp(20),0);
        Spinner delays=new Spinner(this);
        delays.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"1.2 s","2.4 s","3.6 s"}));
        delays.setSelection(delay/1200-1);box.addView(delays);
        CheckBox play=new CheckBox(this);play.setText("Screen mode uses app audio instead of mic");
        play.setChecked(device);box.addView(play);
        box.addView(label("English words to filter",15,true));
        EditText words=new EditText(this);words.setText(prefs.getString("words",Filter.WORDS));
        words.setMinLines(3);words.setMaxLines(5);box.addView(words);
        new AlertDialog.Builder(this).setTitle("Filter settings").setView(box).setPositiveButton("Save",(d,b)->{
            delay=(delays.getSelectedItemPosition()+1)*1200;device=play.isChecked();
            String list=words.getText().toString().trim();if(list.isEmpty())list=Filter.WORDS;
            prefs.edit().putString("words",list).putInt("delay",delay).putBoolean("device",device).apply();update();
        }).setNeutralButton("Restore words",(d,b)->prefs.edit().remove("words").apply()).setNegativeButton("Cancel",null).show();
    }
    void action(){
        if(Capture.active){Capture.stopCapture();return;}
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},7);return;
        }
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0&&!prefs.getBoolean("asked",false)){
            prefs.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9);return;
        }
        if(mode==2){
            MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
            startActivityForResult(manager.createScreenCaptureIntent(),8);
        }else begin(null);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] results){
        if(req==9||req==7&&results.length>0&&results[0]==0)action();
        else Toast.makeText(this,"Allow audio recording to start.",Toast.LENGTH_LONG).show();
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        if(req==8&&result==RESULT_OK&&data!=null)begin(data);
    }
    void begin(Intent data){
        if(Capture.active)return;
        Intent i=new Intent(this,Capture.class).putExtra("mode",mode).putExtra("consent",data)
            .putExtra("delay",delay).putExtra("words",prefs.getString("words",Filter.WORDS)).putExtra("device",device);
        startForegroundService(i);
    }
    static final class Ribbon extends View {
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path=new Path(); Shader colors;
        Ribbon(Context c){super(c);p.setStyle(Paint.Style.STROKE);}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            colors=new LinearGradient(0,0,Math.max(1,w),0,new int[]{0x0028dfff,0xff1977ff,0xff953aff,0xffff3085,0xffff9231,0x00ffffcc},null,Shader.TileMode.CLAMP);
        }
        @Override protected void onDraw(Canvas c){
            double phase=SystemClock.elapsedRealtime()*.0013;
            int w=getWidth(),h=getHeight();
            p.setShader(colors);p.setStrokeWidth(Math.max(1,w/810f));p.setAlpha(94);
            for(int s=0;s<2;s++)for(int i=0;i<30;i++){
                path.reset();double t=i/29.0;
                for(int x=0;x<=w;x+=4){
                    double u=x/(double)w, a=Math.sin(Math.PI*u);
                    double y=(.22+Capture.level*.0016)*a*(Math.sin(13*u+phase+t*1.5+s*3)+.4*Math.cos(22*u-phase+t*3));
                    if(x==0)path.moveTo(0,h*.5f);else path.lineTo(x,(float)(h*(.5+y)));
                }
                c.drawPath(path,p);
            }
            postInvalidateDelayed(Capture.active?70:50);
        }
    }
}
