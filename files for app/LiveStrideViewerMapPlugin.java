package com.kdidso.livestride;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import android.view.*;
import android.widget.*;
import com.getcapacitor.*;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.android.gms.maps.*;
import com.google.android.gms.maps.model.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;

/** A display-only Google Hybrid panel, fed by the existing WebView viewer. */
@CapacitorPlugin(name="LiveStrideViewerMap")
public class LiveStrideViewerMapPlugin extends Plugin {
    private Dialog dialog;
    private MapView view;
    private GoogleMap map;
    private final ArrayList<Polyline> routes=new ArrayList<>();
    private int renderedCount;
    private boolean pointsDirty;
    private Marker marker;
    private TextView stats,status;
    private LinearLayout splits,splitRows;
    private ScrollView splitScroll;
    private String splitSignature="";
    private final ArrayList<LatLng> points=new ArrayList<>();
    private LatLng position;
    private String runId="";
    private long recenterRevision;
    private boolean resetZoom;
    private final ViewerMapFollowState followState=new ViewerMapFollowState();

    private LatLng coordinate(JSONObject p) throws Exception {
        double lat=p.getDouble("lat"),lon=p.getDouble("lon");
        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IllegalArgumentException("Invalid coordinate");
        return new LatLng(lat,lon);
    }
    private void accept(PluginCall call) throws Exception {
        JSONArray incoming=call.getArray("points",new JSArray());
        ArrayList<LatLng> batch=new ArrayList<>();
        for(int i=0;i<incoming.length();i++)batch.add(coordinate(incoming.getJSONObject(i)));
        JSObject location=call.getObject("position");
        LatLng nextPosition=location==null?null:coordinate(location);
        String nextRun=call.getString("runId","");
        if(call.getBoolean("replace",false)||!runId.equals(nextRun)){
            points.clear();for(Polyline line:routes)line.remove();routes.clear();renderedCount=0;pointsDirty=true;
        }
        if(!batch.isEmpty())pointsDirty=true;
        points.addAll(batch);runId=nextRun;position=nextPosition;
        followState.apply(call.getLong("followRevision",0L),call.getBoolean("follow",true));
        long requestedRecenter=call.getLong("recenterRevision",0L);
        if(requestedRecenter!=recenterRevision){recenterRevision=requestedRecenter;resetZoom=true;}
        stats.setText(ViewerMapDisplayText.compactStats(call.getArray("statsRows"),call.getString("stats","")));
        status.setText(call.getString("status",""));
        updateSplitRows(call.getArray("splitRows"));
        status.setVisibility(status.getText().length()>0?View.VISIBLE:View.GONE);
        if(dialog!=null&&dialog.getWindow()!=null){
            if(followState.following)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        render();
    }
    private int dp(int value){return Math.round(value*getContext().getResources().getDisplayMetrics().density);}
    private GradientDrawable background(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private void updateSplitRows(JSONArray rows) throws Exception {
        String signature=rows==null?"":rows.toString();
        int count=rows==null?0:rows.length();
        splits.setVisibility(count>0?View.VISIBLE:View.GONE);
        if(signature.equals(splitSignature))return;
        boolean scrollToLatest=count>splitRows.getChildCount();
        splitSignature=signature;splitRows.removeAllViews();
        if(rows!=null)for(int i=0;i<rows.length();i++){
            JSONObject data=rows.getJSONObject(i);
            LinearLayout row=new LinearLayout(getActivity());row.setOrientation(LinearLayout.HORIZONTAL);row.setPadding(dp(10),dp(7),dp(10),dp(7));
            TextView label=new TextView(getActivity());label.setText(data.optString("label"));label.setTextColor(Color.BLACK);label.setTextSize(13);
            TextView value=new TextView(getActivity());value.setText(data.optString("value"));value.setTextColor(Color.BLACK);value.setTextSize(13);value.setTypeface(null,Typeface.BOLD);value.setGravity(Gravity.END);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));row.addView(value,new LinearLayout.LayoutParams(-2,-2));splitRows.addView(row);
        }
        splitScroll.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(Math.min(120,count*35))));
        if(scrollToLatest)splitScroll.post(()->splitScroll.fullScroll(View.FOCUS_DOWN));
    }
    private TextView label(int color,int background) {
        TextView t=new TextView(getActivity());t.setTextColor(color);t.setBackgroundColor(background);t.setTextSize(15);t.setPadding(dp(10),dp(7),dp(10),dp(7));return t;
    }
    private void render() {
        if(map==null)return;
        if(pointsDirty){
            // Keep Binder parcels bounded for multi-hour runs. Adjacent chunks
            // share their endpoint, so they form one visually continuous path.
            int chunks=points.size()<2?0:(points.size()-2)/1000+1;
            for(int i=Math.max(0,(renderedCount-2)/1000);i<chunks;i++){
                if(i>=routes.size())routes.add(map.addPolyline(new PolylineOptions().color(Color.rgb(176,0,255)).width(7)));
                routes.get(i).setPoints(new ArrayList<>(points.subList(i*1000,Math.min(points.size(),i*1000+1001))));
            }
            renderedCount=points.size();pointsDirty=false;
        }
        if(position==null){if(marker!=null)marker.setVisible(false);return;}
        if(marker==null)marker=map.addMarker(new MarkerOptions().position(position).title("Runner"));
        else {marker.setPosition(position);marker.setVisible(true);}
        if(followState.following){
            map.moveCamera(resetZoom?CameraUpdateFactory.newLatLngZoom(position,16):CameraUpdateFactory.newLatLng(position));
            resetZoom=false;
        }
    }
    @PluginMethod public void open(PluginCall call) {
        getActivity().runOnUiThread(()->{
            try {
                closePanel();points.clear();runId="";followState.reset();recenterRevision=call.getLong("recenterRevision",0L);resetZoom=false;
                final Dialog panel=new Dialog(getActivity(),android.R.style.Theme_Material_Light_NoActionBar);
                dialog=panel;
                LinearLayout layout=new LinearLayout(getActivity());layout.setOrientation(LinearLayout.VERTICAL);
                WindowCompat.setDecorFitsSystemWindows(panel.getWindow(),false);
                ViewCompat.setOnApplyWindowInsetsListener(layout,(v,insets)->{
                    androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
                    v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
                });
                final String[] selectedStyle={null};
                JSONArray mapOptions=call.getArray("mapOptions",new JSArray());
                ArrayList<String> styleIds=new ArrayList<>(),styleNames=new ArrayList<>();
                for(int i=0;i<mapOptions.length();i++){
                    JSONObject option=mapOptions.getJSONObject(i);styleIds.add(option.getString("value"));styleNames.add(option.getString("label"));
                }
                if(!styleIds.contains("googleHybrid")){styleIds.add("googleHybrid");styleNames.add("Google Hybrid");}
                LinearLayout header=new LinearLayout(getActivity());header.setGravity(Gravity.CENTER_VERTICAL);
                TextView mapLabel=label(Color.BLACK,Color.TRANSPARENT);mapLabel.setText("Map:");header.addView(mapLabel);
                Spinner selector=new Spinner(getActivity());
                ArrayAdapter<String> adapter=new ArrayAdapter<>(getActivity(),android.R.layout.simple_spinner_dropdown_item,styleNames);
                selector.setAdapter(adapter);selector.setSelection(styleIds.indexOf("googleHybrid"));
                selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                    @Override public void onItemSelected(AdapterView<?> parent,View item,int index,long id){
                        String style=styleIds.get(index);
                        if(!style.equals("googleHybrid")){selectedStyle[0]=style;panel.dismiss();}
                    }
                    @Override public void onNothingSelected(AdapterView<?> parent){}
                });
                header.addView(selector,new LinearLayout.LayoutParams(0,dp(48),1));layout.addView(header);
                FrameLayout mapArea=new FrameLayout(getActivity());layout.addView(mapArea,new LinearLayout.LayoutParams(-1,0,1));
                view=new MapView(getActivity());view.onCreate(null);view.onStart();view.onResume();
                mapArea.addView(view,new FrameLayout.LayoutParams(-1,-1));
                splits=new LinearLayout(getActivity());splits.setOrientation(LinearLayout.VERTICAL);splits.setBackground(background(Color.WHITE,8));splits.setElevation(dp(4));
                TextView title=label(Color.BLACK,Color.TRANSPARENT);title.setText("Mile Splits");title.setTextSize(14);title.setTypeface(null,Typeface.BOLD);splits.addView(title);
                splitScroll=new ScrollView(getActivity());splitRows=new LinearLayout(getActivity());splitRows.setOrientation(LinearLayout.VERTICAL);splitScroll.addView(splitRows);splits.addView(splitScroll);splitSignature="";
                int cardWidth=Math.min(dp(190),getContext().getResources().getDisplayMetrics().widthPixels-dp(120));
                FrameLayout.LayoutParams card=new FrameLayout.LayoutParams(cardWidth,-2,Gravity.TOP|Gravity.END);card.setMargins(dp(8),dp(8),dp(8),0);mapArea.addView(splits,card);
                status=label(Color.WHITE,Color.rgb(90,90,90));layout.addView(status);
                LinearLayout footer=new LinearLayout(getActivity());footer.setGravity(Gravity.CENTER_VERTICAL);footer.setBackgroundColor(Color.rgb(55,55,55));
                stats=label(Color.WHITE,Color.TRANSPARENT);stats.setTextSize(13);footer.addView(stats,new LinearLayout.LayoutParams(0,-2,1));
                Button recenter=new Button(getActivity());recenter.setText("Recenter");recenter.setTextColor(Color.WHITE);recenter.setTextSize(13);recenter.setBackground(background(Color.rgb(37,160,79),6));
                LinearLayout.LayoutParams recenterSize=new LinearLayout.LayoutParams(dp(94),dp(44));recenterSize.setMargins(0,dp(6),dp(8),dp(6));footer.addView(recenter,recenterSize);
                recenter.setOnClickListener(v->{long revision=followState.recenter();resetZoom=true;panel.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);render();JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapRecenter",event);});layout.addView(footer);
                panel.setContentView(layout);panel.setOnDismissListener(d->{
                    if(dialog==panel){closePanel();JSObject event=new JSObject();if(selectedStyle[0]!=null)event.put("style",selectedStyle[0]);notifyListeners("viewerMapClosed",event);}
                });
                panel.show();panel.getWindow().setLayout(-1,-1);ViewCompat.requestApplyInsets(layout);
                accept(call);
                final MapView requested=view;
                view.getMapAsync(google->{
                    if(dialog!=panel||view!=requested)return;
                    map=google;map.setMapType(GoogleMap.MAP_TYPE_HYBRID);
                    map.getUiSettings().setMapToolbarEnabled(false);map.getUiSettings().setZoomControlsEnabled(true);
                    JSObject camera=call.getObject("camera",new JSObject());
                    LatLng initial=position==null?new LatLng(camera.optDouble("lat",37),camera.optDouble("lon",-113)):position;
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(initial,position==null?(float)camera.optDouble("zoom",16):16));
                    map.setOnCameraMoveStartedListener(reason->{
                        if(reason==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE||reason==GoogleMap.OnCameraMoveStartedListener.REASON_API_ANIMATION){
                            long revision=followState.gesture();panel.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapGesture",event);
                        }
                    });render();
                });call.resolve();
            }catch(Exception e){closePanel();call.reject("Google Hybrid could not open",e);}
        });
    }
    @PluginMethod public void update(PluginCall call) {
        getActivity().runOnUiThread(()->{try{if(dialog!=null)accept(call);call.resolve();}catch(Exception e){call.reject("Google Hybrid update failed",e);}});
    }
    @PluginMethod public void close(PluginCall call) {getActivity().runOnUiThread(()->{closePanel();call.resolve();});}
    private void closePanel() {
        Dialog old=dialog;dialog=null;
        if(old!=null){old.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);old.dismiss();}
        if(view!=null){view.onPause();view.onStop();view.onDestroy();}
        view=null;map=null;routes.clear();renderedCount=0;pointsDirty=true;marker=null;points.clear();
    }
    @Override protected void handleOnPause(){if(view!=null)view.onPause();super.handleOnPause();}
    @Override protected void handleOnResume(){super.handleOnResume();if(view!=null)view.onResume();}
    @Override protected void handleOnDestroy(){closePanel();super.handleOnDestroy();}
}
