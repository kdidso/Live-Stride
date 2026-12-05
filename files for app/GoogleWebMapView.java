package com.kdidso.livestride;

import android.app.Activity;
import android.webkit.*;
import com.google.android.gms.maps.model.LatLng;
import org.json.*;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;

/** Google JavaScript display fallback; no recording, auth, or storage bridge. */
final class GoogleWebMapView extends WebView {
    interface Listener { void gesture(); void loaded(); void error(String message); }
    private final Listener listener;
    private boolean ready,disposed;
    volatile boolean tilesLoaded;
    private final ArrayList<LatLng> route=new ArrayList<>();
    private int sent;
    private LatLng position,viewer;
    private boolean following,fit;
    private int zoom;
    GoogleWebMapView(Activity activity,boolean hybrid,Listener listener)throws Exception{
        super(activity);this.listener=listener;
        getSettings().setJavaScriptEnabled(true);getSettings().setAllowFileAccess(false);getSettings().setAllowContentAccess(false);getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        setWebChromeClient(new WebChromeClient(){@Override public boolean onConsoleMessage(ConsoleMessage message){android.util.Log.d("LiveStrideGoogleWeb",message.message().replaceAll("AIza[\\w-]+","[key]"));return true;}});
        setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
            if(request.isForMainFrame()){
                android.net.Uri uri=request.getUrl();if(request.hasGesture()&&"https".equals(uri.getScheme()))activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,uri));return true;
            }return false;
        }});
        addJavascriptInterface(new Object(){
            @JavascriptInterface public void ready(){post(()->{if(!disposed){ready=true;sent=0;send(true);}});}
            @JavascriptInterface public void loaded(){post(()->{if(!disposed){tilesLoaded=true;listener.loaded();}});}
            @JavascriptInterface public void gesture(){post(()->{if(!disposed){following=false;listener.gesture();}});}
            @JavascriptInterface public void error(String error){post(()->{if(!disposed)listener.error(error);});}
        },"NativeMap");
        String html;
        try(java.io.InputStream input=activity.getAssets().open("native-maps/google.html");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];int count;while((count=input.read(buffer))!=-1)out.write(buffer,0,count);html=new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
        loadDataWithBaseURL("https://app.livestride.run/",html.replace("MAPTYPE",hybrid?"'hybrid'":"'satellite'"),"text/html","UTF-8","https://app.livestride.run/");
    }
    void route(ArrayList<LatLng> points){
        boolean replace=points.size()<route.size()||(!route.isEmpty()&&!points.get(route.size()-1).equals(route.get(route.size()-1)));
        route.clear();route.addAll(points);if(replace)sent=0;send(replace);
    }
    void position(LatLng point,boolean follow,int zoom){position=point;following=follow;this.zoom=zoom;send(false);}
    void viewer(LatLng point){viewer=point;following=false;send(false);}
    void fit(){fit=true;send(false);}
    private JSONObject point(LatLng point)throws JSONException{return new JSONObject().put("lat",point.latitude).put("lng",point.longitude);}
    private void send(boolean replace){
        if(!ready||disposed)return;
        try{
            JSONArray points=new JSONArray();for(int i=replace?0:sent;i<route.size();i++)points.put(point(route.get(i)));
            JSONObject state=new JSONObject().put("points",points).put("replace",replace).put("position",position==null?JSONObject.NULL:point(position)).put("follow",following).put("zoom",zoom).put("fit",fit);
            if(viewer!=null)state.put("viewer",point(viewer));
            evaluateJavascript("render("+state+")",null);sent=route.size();zoom=0;fit=false;viewer=null;
        }catch(JSONException error){listener.error("Invalid map coordinates");}
    }
    void dispose(){if(getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)getParent()).removeView(this);disposed=true;removeJavascriptInterface("NativeMap");stopLoading();destroy();}
}
