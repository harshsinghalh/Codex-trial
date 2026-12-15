package dev.baresakuga.nativechrome;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Optional, offline component reference. This is not the browser renderer.
 * The 30 original JS files are copied verbatim from the pinned MIT repository.
 * One example runs at a time; no page data, native command bridge or network.
 */
public final class SakugaLibrary {
    static final String ROOT="file:///android_asset/baresakuga/";
    static final String[] IDS={"button","toggle","slider","checkbox","radio","input","tabs","progress",
        "rating","toast","tooltip","dropzone","command","agent-status","select","pull-refresh",
        "swipe-deck","stepper","copy","accordion","segmented","composer","otp","dialog",
        "hold-button","star-rating","notify-stack","popover","sortable","dial"};
    private static final Set<String> ALLOWED=new HashSet<>();
    static {
        ALLOWED.add("/android_asset/baresakuga/theme.js");
        ALLOWED.add("/android_asset/baresakuga/theme.css");
        for(String id:IDS){
            ALLOWED.add("/android_asset/baresakuga/"+id+"/index.html");
            ALLOWED.add("/android_asset/baresakuga/"+id+"/"+id+".js");
        }
    }
    private SakugaLibrary(){}
    static boolean localAsset(Uri uri){
        return uri!=null && "file".equals(uri.getScheme()) &&
            (uri.getAuthority()==null||uri.getAuthority().isEmpty()) &&
            ALLOWED.contains(uri.getPath()) && !uri.getPath().contains("..");
    }
    static String url(int index,boolean glass,boolean dark){
        if(index<0||index>=IDS.length)throw new IllegalArgumentException("Unknown component");
        return ROOT+IDS[index]+"/index.html?glass="+(glass?"1":"0")+"&night="+(dark?"1":"0");
    }
    static WebView createView(Context c){
        WebView web=new WebView(c);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setBlockNetworkLoads(true);
        s.setDomStorageEnabled(false);
        s.setDatabaseEnabled(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setGeolocationEnabled(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSaveFormData(false);
        s.setTextZoom(100);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
            @Override public boolean shouldOverrideUrlLoading(WebView v,String u){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                if(localAsset(r.getUrl())&&"GET".equals(r.getMethod()))return null;
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",null,
                        new ByteArrayInputStream(new byte[0]));
            }
        });
        return web;
    }
    public static void show(final Context c){
        try{
            final boolean dark=(c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
            final float d=c.getResources().getDisplayMetrics().density;
            final LinearLayout layout=new LinearLayout(c);layout.setOrientation(LinearLayout.VERTICAL);
            int pad=Math.round(16*d);layout.setPadding(pad,0,pad,Math.round(8*d));
            TextView subtitle=new TextView(c);
            subtitle.setText("30 original interactive components. Preview motion only; the browser's native controls keep their real actions.");
            subtitle.setTextSize(13);subtitle.setTextColor(dark?0xFFDBD7ED:0xFF49435F);
            layout.addView(subtitle,new LinearLayout.LayoutParams(-1,-2));
            final Spinner spinner=new Spinner(c);
            String[] labels=new String[IDS.length];
            for(int i=0;i<IDS.length;i++) {
                String id=IDS[i].replace('-',' ');
                labels[i]=(i+1)+". "+Character.toUpperCase(id.charAt(0))+id.substring(1);
            }
            ArrayAdapter<String> adapter=new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,labels);
            spinner.setAdapter(adapter);
            layout.addView(spinner,new LinearLayout.LayoutParams(-1,Math.round(48*d)));
            final CheckBox glass=new CheckBox(c);glass.setText("Liquid Glass preview");
            glass.setChecked(SakugaStyle.isGlass(c));
            layout.addView(glass,new LinearLayout.LayoutParams(-1,Math.round(48*d)));
            final WebView web=createView(c);
            web.setBackgroundColor(dark?0xFF232036:0xFFF7F6FC);
            layout.addView(web,new LinearLayout.LayoutParams(-1,Math.round(390*d)));
            final Runnable load=new Runnable(){@Override public void run(){
                int index=spinner.getSelectedItemPosition();
                if(index>=0)web.loadUrl(url(index,glass.isChecked(),dark));
            }};
            spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                @Override public void onItemSelected(AdapterView<?> p,View v,int i,long id){load.run();}
                @Override public void onNothingSelected(AdapterView<?> p){}
            });
            glass.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener(){
                @Override public void onCheckedChanged(android.widget.CompoundButton b,boolean checked){load.run();}
            });
            final AlertDialog dialog=new AlertDialog.Builder(c).setTitle("Sakuga motion library")
                .setView(layout).setPositiveButton("Close",(DialogInterface.OnClickListener)null).create();
            dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
                @Override public void onDismiss(DialogInterface ignored){
                    web.stopLoading();web.onPause();layout.removeView(web);web.removeAllViews();web.destroy();
                }
            });
            dialog.show();
            Window w=dialog.getWindow();
            if(w!=null)w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            load.run();
        }catch(RuntimeException|LinkageError e){
            new AlertDialog.Builder(c).setTitle("Motion library unavailable")
                .setMessage("The offline component preview could not start. Browser controls and your selected UI style are unchanged.")
                .setPositiveButton("OK",(DialogInterface.OnClickListener)null).show();
        }
    }
}
