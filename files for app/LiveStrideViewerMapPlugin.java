package com.kdidso.livestride;

import android.app.Dialog;
import android.graphics.Color;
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
    private TextView stats,status,splits;
    private final ArrayList<LatLng> points=new ArrayList<>();
    private LatLng position;
    private String runId="";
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
        stats.setText(call.getString("stats",""));
        status.setText(call.getString("status",""));
        splits.setText(call.getString("splits",""));
        status.setVisibility(status.getText().length()>0?View.VISIBLE:View.GONE);
        splits.setVisibility(splits.getText().length()>0?View.VISIBLE:View.GONE);
        if(dialog!=null&&dialog.getWindow()!=null){
            if(followState.following)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        render();
    }
    private TextView label(int color,int background) {
        TextView t=new TextView(getActivity());t.setTextColor(color);t.setBackgroundColor(background);t.setTextSize(15);t.setPadding(16,8,16,8);return t;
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
        if(followState.following)map.moveCamera(CameraUpdateFactory.newLatLng(position));
    }
    @PluginMethod public void open(PluginCall call) {
        getActivity().runOnUiThread(()->{
            try {
                closePanel();points.clear();runId="";followState.reset();
                final Dialog panel=new Dialog(getActivity(),android.R.style.Theme_Material_Light_NoActionBar);
                dialog=panel;
                LinearLayout layout=new LinearLayout(getActivity());layout.setOrientation(LinearLayout.VERTICAL);
                Button close=new Button(getActivity());close.setText("Map options  ·  Google Hybrid");close.setOnClickListener(v->panel.dismiss());layout.addView(close);
                view=new MapView(getActivity());view.onCreate(null);view.onStart();view.onResume();
                layout.addView(view,new LinearLayout.LayoutParams(-1,0,1));
                status=label(Color.WHITE,Color.rgb(90,90,90));layout.addView(status);
                splits=label(Color.BLACK,Color.WHITE);splits.setMaxLines(4);layout.addView(splits);
                stats=label(Color.WHITE,Color.rgb(55,55,55));layout.addView(stats);
                Button recenter=new Button(getActivity());recenter.setText("Recenter");recenter.setOnClickListener(v->{long revision=followState.recenter();panel.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);render();JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapRecenter",event);});layout.addView(recenter);
                panel.setContentView(layout);panel.setOnDismissListener(d->{
                    if(dialog==panel){closePanel();notifyListeners("viewerMapClosed",new JSObject());}
                });
                panel.show();panel.getWindow().setLayout(-1,-1);
                accept(call);
                final MapView requested=view;
                view.getMapAsync(google->{
                    if(dialog!=panel||view!=requested)return;
                    map=google;map.setMapType(GoogleMap.MAP_TYPE_HYBRID);
                    map.getUiSettings().setMapToolbarEnabled(false);map.getUiSettings().setZoomControlsEnabled(true);
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(position==null?new LatLng(37,-113):position,16));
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
