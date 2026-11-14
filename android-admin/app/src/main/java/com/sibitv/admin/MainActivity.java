package com.sibitv.admin;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.view.WindowManager;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final String ORIGIN="https://app.sibitv.local";
    private static final int FOLDER=41;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService requests=Executors.newFixedThreadPool(2);
    private android.widget.FrameLayout container;private android.view.View fullscreen;private WebChromeClient.CustomViewCallback fullscreenCallback;private MediaServer localMedia;private WebView web;private AdminController admin;private boolean destroyed;
    private final Runnable monitor=new Runnable(){public void run(){if(destroyed)return;web.evaluateJavascript("window.serverTick&&window.serverTick()",null);main.postDelayed(this,2500);}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);admin=AdminController.get(this);localMedia=new MediaServer(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        web=new WebView(this);web.setBackgroundColor(Color.rgb(9,9,11));web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);web.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(android.view.View view,CustomViewCallback callback){if(fullscreen!=null){callback.onCustomViewHidden();return;}fullscreen=view;fullscreenCallback=callback;container.addView(view,new android.widget.FrameLayout.LayoutParams(-1,-1));web.setVisibility(android.view.View.GONE);}
            @Override public void onHideCustomView(){hideFullscreen();}
        });
        web.getSettings().setUserAgentString(web.getSettings().getUserAgentString()+" SibiTVAdmin");
        web.addJavascriptInterface(new NativeBridge(),"SibiNative");
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return !ORIGIN.equals(request.getUrl().getScheme()+"://"+request.getUrl().getHost());}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                Uri url=request.getUrl();if(!"app.sibitv.local".equals(url.getHost())){
                    if(Arrays.asList("image.tmdb.org","sibitv-tmdb-gateway.sibitv-tmdb-gateway.workers.dev").contains(url.getHost())&&"https".equals(url.getScheme()))return null;
                    return empty(403);
                }
                String path=url.getPath();try{
                    if(path!=null&&(path.startsWith("/dav/")||path.startsWith("/api/v1/subtitles/"))){
                        Map<String,String> h=new HashMap<>();for(Map.Entry<String,String> e:request.getRequestHeaders().entrySet())h.put(e.getKey().toLowerCase(java.util.Locale.ROOT),e.getValue());h.put("cookie","sibi_session="+Credentials.get(MainActivity.this,"session"));
                        MediaServer.Response media=localMedia.serve(new MediaServer.Request(path,request.getMethod(),h,""));
                        if(media.length>=0)media.headers.put("Content-Length",Long.toString(media.length));
                        return new WebResourceResponse(media.mime,null,media.status.code,"Media response",media.headers,media.input);
                    }
                    if(path!=null&&path.matches("/images/(movie|series)-[0-9]+-(poster|backdrop)\\.jpg")){
                        File file=new File(new File(getFilesDir(),"images"),path.substring(8));if(file.isFile())return new WebResourceResponse("image/jpeg",null,new FileInputStream(file));return empty(404);
                    }
                    String asset=("/watch".equals(path)||"/watch/".equals(path))?"watch.html":path==null||path.equals("/")||path.equals("/index.html")?"index.html":path.substring(1);
                    if(!asset.matches("watch-art/(movie|tv)-[0-9]+\\.jpg")&&!Arrays.asList("index.html","app.js","app.css","lucide.js","watch.html","watch.js","watch.css","ui.js","subtitles.js","playback.js","fonts/Vazirmatn.ttf").contains(asset))return empty(404);
                    String mime=asset.endsWith("ttf")?"font/ttf":asset.endsWith("jpg")?"image/jpeg":asset.endsWith("css")?"text/css":asset.endsWith("js")?"application/javascript":"text/html";
                    WebResourceResponse r=new WebResourceResponse(mime,"UTF-8",getAssets().open(asset));
                    Map<String,String> headers=new HashMap<>();headers.put("Content-Security-Policy",MediaServer.CSP);headers.put("Cache-Control","no-store");r.setResponseHeaders(headers);return r;
                }catch(Exception ex){return empty(404);}
            }
        });
        container=new android.widget.FrameLayout(this); container.setBackgroundColor(Color.rgb(9,9,11));
        container.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets.consumeSystemWindowInsets();});
        container.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));
        setContentView(container);web.loadUrl(ORIGIN+"/index.html");
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
        if(admin.prefs.getBoolean("serverWanted",true))startServer();main.postDelayed(monitor,2500);
    }
    private WebResourceResponse empty(int status){return new WebResourceResponse("text/plain","UTF-8",status,status==404?"Not found":"Forbidden",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
    private void startServer(){try{startForegroundService(new Intent(this,MediaService.class));}catch(RuntimeException ex){MediaService.failure="Server could not start. Reopen the app and try again.";}}
    final class NativeBridge {
        @JavascriptInterface public void request(String id,String text){
            if(id==null||!id.matches("r[0-9]+")||text==null||text.length()>131072)return;
            requests.execute(()->{
                try{
                    JSONObject request=new JSONObject(text),input=request.optJSONObject("body");if(input==null)input=new JSONObject();String path=request.getString("path"),method=request.optString("method","GET");
                    JSONObject response;
                    if(path.equals("/native/folder")){
                        main.post(()->{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);startActivityForResult(intent,FOLDER);});response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/server")){
                        boolean start=input.getBoolean("start");admin.prefs.edit().putBoolean("serverWanted",start).apply();main.post(()->{if(start)startServer();else stopService(new Intent(MainActivity.this,MediaService.class));});response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/copy")){
                        String value=input.getString("text");if(value.length()>4096)throw new IllegalArgumentException("Text too long");
                        ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("SibiTV",value));response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/preview")){
                        JSONObject file=admin.library.get(input.getString("id"),true);if(file==null)throw new IllegalArgumentException("File unavailable");Uri uri=Uri.parse(file.getString("uri"));String mime=file.getString("mime");
                        try(android.content.res.AssetFileDescriptor afd=getContentResolver().openAssetFileDescriptor(uri,"r")){if(afd==null)throw new FileNotFoundException();}
                        main.post(()->{try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(ActivityNotFoundException ex){notifyUi("No video player installed for this file.");}});response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/watch")){
                        main.post(()->web.loadUrl(ORIGIN+"/watch"));response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/watch/close")){
                        main.post(()->web.loadUrl(ORIGIN+"/index.html"));response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/playback")){
                        String fileId=input.getString("id");if(admin.library.get(fileId,false)==null)throw new IllegalArgumentException("File unavailable");admin.library.update(fileId,input,true);response=new JSONObject().put("ok",true);
                    }else if(path.equals("/native/close")){main.post(()->finish());response=new JSONObject().put("ok",true);}
                    else if(path.startsWith("/api/admin/"))response=admin.handle(method,path,input);
                    else throw new IllegalArgumentException("Unknown app action");
                    answer(id,new JSONObject().put("ok",true).put("data",response));
                }catch(Exception ex){try{answer(id,new JSONObject().put("ok",false).put("error",ex instanceof SecurityException?"Folder access was lost. Choose the folder again.":ex.getMessage()==null?"Operation failed":ex.getMessage()));}catch(JSONException ignored){}}
            });
        }
    }
    private void answer(String id,JSONObject response){main.post(()->{if(!destroyed)web.evaluateJavascript("window.nativeResult&&window.nativeResult("+JSONObject.quote(id)+","+response+")",null);});}
    private void notifyUi(String message){if(!destroyed)web.evaluateJavascript("window.showToast&&window.showToast("+JSONObject.quote(message)+")",null);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=FOLDER)return;
        if(result!=RESULT_OK||data==null||data.getData()==null){web.evaluateJavascript("window.folderCancelled&&window.folderCancelled()",null);return;}
        Uri folder=data.getData();requests.execute(()->{try{getContentResolver().takePersistableUriPermission(folder,Intent.FLAG_GRANT_READ_URI_PERMISSION);admin.selectFolder(folder);main.post(()->{if(!destroyed)web.evaluateJavascript("window.folderSelected&&window.folderSelected()",null);});}catch(Exception ex){main.post(()->notifyUi("Cannot keep access to this folder. Select a folder on this phone."));}});
    }
    @Override protected void onStart(){super.onStart();main.removeCallbacks(monitor);main.postDelayed(monitor,2500);if(admin!=null&&!admin.prefs.getBoolean("background",true)&&admin.prefs.getBoolean("serverWanted",true))startServer();}
    @Override protected void onStop(){super.onStop();main.removeCallbacks(monitor);if(admin!=null&&!admin.prefs.getBoolean("background",true))stopService(new Intent(this,MediaService.class));}
    private void hideFullscreen(){if(fullscreen!=null){container.removeView(fullscreen);fullscreen=null;web.setVisibility(android.view.View.VISIBLE);if(fullscreenCallback!=null)fullscreenCallback.onCustomViewHidden();fullscreenCallback=null;}}
    @Override public void onBackPressed(){if(fullscreen!=null){hideFullscreen();return;}if(web!=null)web.evaluateJavascript("window.appBack&&window.appBack()",null);else super.onBackPressed();}
    @Override protected void onDestroy(){destroyed=true;main.removeCallbacks(monitor);web.removeJavascriptInterface("SibiNative");web.destroy();if(localMedia!=null)localMedia.stop();requests.shutdown();super.onDestroy();}
}
