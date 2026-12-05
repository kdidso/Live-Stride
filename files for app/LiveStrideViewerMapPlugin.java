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
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import android.Manifest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.maps.*;
import com.google.android.gms.maps.model.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;

/** A display-only Google Hybrid panel, fed by the existing WebView viewer. */
@CapacitorPlugin(name="LiveStrideViewerMap",permissions={@Permission(alias="viewerLocation",strings={Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION})})
public class LiveStrideViewerMapPlugin extends Plugin {
    private Dialog dialog;
    private MapView view;
    private GoogleWebMapView webMap;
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
    private CancellationTokenSource locationRequest;
    private ViewerPlatformLocation platformLocation;
    private Marker userLocationMarker;
    private EditText runnerSearch;
    private LinearLayout searchPanel,viewerActions;
    private String actionsSignature="";
    private boolean actionBusy;
    private ImageButton profileButton;
    private Boolean profileSignedIn;
    private android.app.AlertDialog broadcastNameDialog;
    @PluginMethod public void resume(PluginCall call){getActivity().runOnUiThread(()->{actionBusy=false;if(dialog!=null)dialog.show();call.resolve();});}
    private void updateModeControls(PluginCall call)throws Exception{
        boolean signedIn=call.getBoolean("profileSignedIn",false);
        if(profileSignedIn==null||profileSignedIn!=signedIn){profileSignedIn=signedIn;profileButton.setImageBitmap(profileIcon(signedIn));}
        boolean viewer=call.getString("mode","viewer").equals("viewer");searchPanel.setVisibility(viewer?View.VISIBLE:View.GONE);
        FrameLayout.LayoutParams actionsPosition=(FrameLayout.LayoutParams)viewerActions.getLayoutParams();actionsPosition.topMargin=dp(viewer?64:8);viewerActions.setLayoutParams(actionsPosition);
        FrameLayout.LayoutParams splitPosition=(FrameLayout.LayoutParams)splits.getLayoutParams();splitPosition.topMargin=dp(viewer?64:154);splits.setLayoutParams(splitPosition);
        JSONArray actions=call.getArray("actions",new JSArray());String signature=actions.toString();if(signature.equals(actionsSignature))return;actionsSignature=signature;viewerActions.removeAllViews();
        java.util.LinkedHashMap<String,JSONObject> visible=new java.util.LinkedHashMap<>();
        for(int i=0;i<actions.length();i++){JSONObject action=actions.getJSONObject(i);if(action.optBoolean("visible"))visible.put(action.getString("id"),action);}
        if(viewer){
            for(JSONObject action:visible.values()){LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(140),dp(42));size.bottomMargin=dp(6);viewerActions.addView(actionButton(action),size);}
        }else{
            int width=Math.min(dp(240),getContext().getResources().getDisplayMetrics().widthPixels-dp(24));
            int column=(width-dp(8))/2;
            addActionRow(visible,column,"runnerModeBtn","viewerModeBtn");
            addActionRow(visible,column,"startBtn","stopBtn");
            addActionRow(visible,column,"broadcastBtn","toggleBroadcast");
            for(JSONObject action:visible.values()){
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width,dp(38));size.bottomMargin=dp(8);viewerActions.addView(actionButton(action),size);
            }
        }
    }
    private void dispatchMapAction(String id){
        if(actionBusy||dialog==null)return;
        if(id.equals("broadcastBtn")){showBroadcastNames();return;}
        actionBusy=true;
        if(id.equals("profileBtn")||id.equals("viewerGpxBtn")||id.equals("exportUploadBtn")||id.equals("exportGpxBtn")||id.equals("uploadStravaBtn"))dialog.hide();
        JSObject event=new JSObject();event.put("id",id);notifyListeners("viewerMapAction",event);
    }
    private void showBroadcastNames(){
        if(broadcastNameDialog!=null)return;
        LinearLayout fields=new LinearLayout(getActivity());fields.setOrientation(LinearLayout.VERTICAL);fields.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText first=new EditText(getActivity()),last=new EditText(getActivity());first.setHint("First name");last.setHint("Last name");
        for(EditText field:new EditText[]{first,last}){field.setSingleLine(true);field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME|android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);fields.addView(field);}
        final Dialog requested=dialog;
        android.app.AlertDialog names=new android.app.AlertDialog.Builder(getActivity()).setTitle("Broadcast run").setView(fields).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();broadcastNameDialog=names;
        names.setOnDismissListener(ignored->{if(broadcastNameDialog==names)broadcastNameDialog=null;});names.show();
        names.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
            String firstName=first.getText().toString().trim(),lastName=last.getText().toString().trim();
            if(firstName.length()<2){first.setError("First name is required");return;}if(lastName.length()<2){last.setError("Last name is required");return;}
            if(dialog!=requested||actionBusy){names.dismiss();return;}
            actionBusy=true;names.dismiss();JSObject event=new JSObject();event.put("id","broadcastBtn");event.put("firstName",firstName);event.put("lastName",lastName);notifyListeners("viewerMapAction",event);
        });
    }
    private android.graphics.Bitmap profileIcon(boolean signedIn){
        int size=dp(44);float center=size/2f;android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);canvas.drawCircle(center,center,center-dp(1),paint);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(signedIn?Color.rgb(23,132,75):Color.LTGRAY);canvas.drawCircle(center,center,center-dp(1),paint);
        paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(Color.rgb(36,65,95));canvas.drawCircle(center,center-dp(7),dp(6),paint);canvas.drawRoundRect(center-dp(11),center+dp(1),center+dp(11),center+dp(13),dp(5),dp(5),paint);return bitmap;
    }
    private View actionButton(JSONObject action)throws Exception{
        String id=action.getString("id");
        if(id.equals("toggleBroadcast")){
            CheckBox toggle=new CheckBox(getActivity());toggle.setContentDescription("Broadcast run publicly");toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(0,123,255)));toggle.setBackground(background(Color.WHITE,6));toggle.setChecked(action.optBoolean("checked"));toggle.setEnabled(!action.optBoolean("disabled"));toggle.setPadding(dp(8),0,0,0);
            toggle.setOnCheckedChangeListener((button,checked)->dispatchMapAction(id));return toggle;
        }
        Button button=new Button(getActivity());button.setText(action.getString("label"));button.setAllCaps(false);button.setTextSize(14);button.setTextColor(Color.WHITE);button.setEnabled(!action.optBoolean("disabled"));button.setPadding(0,0,0,0);button.setMinimumWidth(0);button.setMinWidth(0);button.setMinimumHeight(0);button.setMinHeight(0);button.setBackground(background(button.isEnabled()?Color.rgb(0,123,255):Color.rgb(136,136,136),6));button.setOnClickListener(v->dispatchMapAction(id));return button;
    }
    private void addActionRow(java.util.Map<String,JSONObject> actions,int column,String leftId,String rightId)throws Exception{
        JSONObject left=actions.remove(leftId),right=actions.remove(rightId);if(left==null&&right==null)return;
        LinearLayout row=new LinearLayout(getActivity());row.setOrientation(LinearLayout.HORIZONTAL);
        View first=left==null?new View(getActivity()):actionButton(left);
        LinearLayout.LayoutParams firstSize=new LinearLayout.LayoutParams(column,dp(38));firstSize.rightMargin=dp(8);row.addView(first,firstSize);
        if(right!=null)row.addView(actionButton(right),new LinearLayout.LayoutParams(rightId.equals("toggleBroadcast")?dp(44):column,dp(38)));
        LinearLayout.LayoutParams rowSize=new LinearLayout.LayoutParams(-2,-2);rowSize.bottomMargin=dp(8);viewerActions.addView(row,rowSize);
    }
    private ListView searchResults;
    private long searchRequestId;
    private boolean applyingSearchSelection;
    private final android.os.Handler searchHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingSearch;
    @PluginMethod public void setSearchResults(PluginCall call){
        getActivity().runOnUiThread(()->{try{
            if(dialog==null||ViewerMapBridgeNumbers.readLong(call.getData(),"requestId",-1L)!=searchRequestId){call.resolve();return;}
            JSONArray results=call.getArray("results",new JSArray());ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();
            for(int i=0;i<results.length();i++){JSONObject row=results.getJSONObject(i);labels.add(row.getString("label"));ids.add(row.getString("id"));}
            searchResults.setAdapter(new ArrayAdapter<>(getActivity(),android.R.layout.simple_list_item_1,labels));searchResults.setVisibility(labels.isEmpty()?View.GONE:View.VISIBLE);
            final long request=searchRequestId;
            searchResults.setOnItemClickListener((parent,item,index,id)->{
                if(request!=searchRequestId)return;
                applyingSearchSelection=true;runnerSearch.setText(labels.get(index));applyingSearchSelection=false;
                searchResults.setVisibility(View.GONE);runnerSearch.clearFocus();
                android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)getContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);keyboard.hideSoftInputFromWindow(runnerSearch.getWindowToken(),0);
                JSObject event=new JSObject();event.put("id",ids.get(index));event.put("requestId",request);notifyListeners("viewerMapSelectRunner",event);
            });
            String error=call.getString("error");if(error!=null)Toast.makeText(getContext(),error,Toast.LENGTH_LONG).show();call.resolve();
        }catch(Exception error){call.reject("Search display failed",error);}});
    }
    private BitmapDescriptor userLocationIcon(){
        int size=dp(22);android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);canvas.drawCircle(size/2f,size/2f,dp(9),paint);
        paint.setColor(Color.rgb(66,133,244));canvas.drawCircle(size/2f,size/2f,dp(7),paint);
        return BitmapDescriptorFactory.fromBitmap(bitmap);
    }
    private boolean hasViewerLocationPermission(){
        return androidx.core.content.ContextCompat.checkSelfPermission(getContext(),Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED
            ||androidx.core.content.ContextCompat.checkSelfPermission(getContext(),Manifest.permission.ACCESS_COARSE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @PluginMethod public void locate(PluginCall call) {
        if(!hasViewerLocationPermission()){requestPermissionForAlias("viewerLocation",call,"locationPermissionResult");return;}
        locateWithPermission(call);
    }
    @PermissionCallback private void locationPermissionResult(PluginCall call){
        if(hasViewerLocationPermission())locateWithPermission(call);
        else {Toast.makeText(getContext(),"Location permission is needed to center on you.",Toast.LENGTH_LONG).show();call.reject("Location permission denied");}
    }
    private void locateWithPermission(PluginCall call){
        getActivity().runOnUiThread(()->{
            if(dialog==null||(map==null&&webMap==null)){call.reject("Map is not ready");return;}
            final Dialog requested=dialog;
            if(com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(getContext())!=0){
                if(platformLocation==null)platformLocation=new ViewerPlatformLocation(getContext());
                platformLocation.request(new ViewerPlatformLocation.Callback(){
                    public void canceled(){call.resolve();}
                    public void success(android.location.Location location){
                        if(dialog!=requested||webMap==null){call.resolve();return;}
                        long revision=followState.gesture();requested.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapGesture",event);
                        webMap.viewer(new LatLng(location.getLatitude(),location.getLongitude()));call.resolve();
                    }
                    public void failure(String message){if(dialog==requested)Toast.makeText(getContext(),message,Toast.LENGTH_LONG).show();call.reject(message);}
                });return;
            }
            if(locationRequest!=null)locationRequest.cancel();
            locationRequest=new CancellationTokenSource();
            final CancellationTokenSource requestToken=locationRequest;
            try{
                CurrentLocationRequest request=new CurrentLocationRequest.Builder().setPriority(Priority.PRIORITY_HIGH_ACCURACY).setDurationMillis(15000).setMaxUpdateAgeMillis(10000).build();
                LocationServices.getFusedLocationProviderClient(getActivity()).getCurrentLocation(request,locationRequest.getToken())
                    .addOnSuccessListener(location->{
                        if(requestToken.getToken().isCancellationRequested()||dialog!=requested||(map==null&&webMap==null)){call.resolve();return;}
                        if(location==null){Toast.makeText(getContext(),"Could not find your location. Try again outdoors.",Toast.LENGTH_LONG).show();call.reject("Location unavailable");return;}
                        long revision=followState.gesture();requested.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapGesture",event);
                        LatLng viewerLocation=new LatLng(location.getLatitude(),location.getLongitude());
                        if(webMap!=null){webMap.viewer(viewerLocation);call.resolve();return;}
                        if(userLocationMarker==null)userLocationMarker=map.addMarker(new MarkerOptions().position(viewerLocation).title("Your location").anchor(.5f,.5f).zIndex(1000).icon(userLocationIcon()));
                        else userLocationMarker.setPosition(viewerLocation);
                        map.moveCamera(CameraUpdateFactory.newLatLngZoom(viewerLocation,17));call.resolve();
                    }).addOnFailureListener(error->{Toast.makeText(getContext(),"Could not find your location.",Toast.LENGTH_LONG).show();call.reject("Location unavailable",error);});
            }catch(SecurityException error){call.reject("Location permission denied",error);}
        });
    }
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
        boolean changedRun=!runId.equals(nextRun);
        if(changedRun)resetZoom=true;
        if(call.getBoolean("replace",false)||changedRun){
            points.clear();for(Polyline line:routes)line.remove();routes.clear();renderedCount=0;pointsDirty=true;
        }
        if(!batch.isEmpty())pointsDirty=true;
        points.addAll(batch);runId=nextRun;position=nextPosition;
        followState.apply(ViewerMapBridgeNumbers.readLong(call.getData(),"followRevision",0L),call.getBoolean("follow",true));
        long requestedRecenter=ViewerMapBridgeNumbers.readLong(call.getData(),"recenterRevision",0L);
        if(requestedRecenter!=recenterRevision){recenterRevision=requestedRecenter;resetZoom=true;}
        stats.setText(ViewerMapDisplayText.compactStats(call.getArray("statsRows"),call.getString("stats","")));
        status.setText(call.getString("status",""));
        updateSplitRows(call.getArray("splitRows"));
        updateModeControls(call);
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
        if(webMap!=null){if(pointsDirty){webMap.route(points);pointsDirty=false;}webMap.position(position,followState.following,resetZoom?18:0);if(position!=null)resetZoom=false;return;}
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
            map.moveCamera(resetZoom?CameraUpdateFactory.newLatLngZoom(position,18):CameraUpdateFactory.newLatLng(position));
            resetZoom=false;
        }
    }
    @PluginMethod public void open(PluginCall call) {
        getActivity().runOnUiThread(()->{
            try {
                closePanel();points.clear();runId="";followState.reset();recenterRevision=ViewerMapBridgeNumbers.readLong(call.getData(),"recenterRevision",0L);resetZoom=false;
                final Dialog panel=new Dialog(getActivity(),android.R.style.Theme_Material_Light_NoActionBar);
                dialog=panel;
                LinearLayout layout=new LinearLayout(getActivity());layout.setOrientation(LinearLayout.VERTICAL);
                WindowCompat.setDecorFitsSystemWindows(panel.getWindow(),false);
                ViewCompat.setOnApplyWindowInsetsListener(layout,(v,insets)->{
                    androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
                    v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
                });
                final String[] selectedStyle={null},selectedAction={null};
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
                header.addView(selector,new LinearLayout.LayoutParams(0,dp(40),1));
                FrameLayout mapArea=new FrameLayout(getActivity());layout.addView(mapArea,new LinearLayout.LayoutParams(-1,0,1));
                if(com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(getContext())!=0){
                    webMap=new GoogleWebMapView(getActivity(),true,new GoogleWebMapView.Listener(){
                        public void gesture(){long revision=followState.gesture();panel.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapGesture",event);}
                        public void loaded(){android.util.Log.i("LiveStrideGoogleWeb","Hybrid tiles loaded");}
                        public void error(String message){android.util.Log.w("LiveStrideGoogleWeb","Hybrid: "+message);Toast.makeText(getContext(),"Google map could not load: "+message,Toast.LENGTH_LONG).show();}
                    });mapArea.addView(webMap,new FrameLayout.LayoutParams(-1,-1));
                }else{
                    view=new MapView(getActivity());view.onCreate(null);view.onStart();view.onResume();mapArea.addView(view,new FrameLayout.LayoutParams(-1,-1));
                }
                searchPanel=new LinearLayout(getActivity());searchPanel.setOrientation(LinearLayout.VERTICAL);searchPanel.setElevation(dp(8));searchPanel.setBackground(background(Color.WHITE,6));
                runnerSearch=new EditText(getActivity());runnerSearch.setSingleLine(true);runnerSearch.setHint("Search runner...");runnerSearch.setTextColor(Color.BLACK);runnerSearch.setTextSize(16);runnerSearch.setPadding(dp(10),0,dp(10),0);searchPanel.addView(runnerSearch,new LinearLayout.LayoutParams(-1,dp(48)));
                searchResults=new ListView(getActivity());searchResults.setVisibility(View.GONE);searchPanel.addView(searchResults,new LinearLayout.LayoutParams(-1,dp(200)));
                FrameLayout.LayoutParams searchPosition=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);searchPosition.setMargins(dp(8),dp(8),dp(64),0);mapArea.addView(searchPanel,searchPosition);
                runnerSearch.addTextChangedListener(new android.text.TextWatcher(){
                    @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
                    @Override public void onTextChanged(CharSequence text,int start,int before,int count){
                        if(applyingSearchSelection)return;searchResults.setVisibility(View.GONE);long request=++searchRequestId;
                        if(pendingSearch!=null)searchHandler.removeCallbacks(pendingSearch);
                        String query=text.toString().trim();pendingSearch=()->{if(dialog==panel){JSObject event=new JSObject();event.put("query",query);event.put("requestId",request);notifyListeners("viewerMapSearch",event);}};searchHandler.postDelayed(pendingSearch,250);
                    }
                    @Override public void afterTextChanged(android.text.Editable text){}
                });
                header.setBackground(background(Color.argb(240,255,255,255),6));
                FrameLayout.LayoutParams selectorPosition=new FrameLayout.LayoutParams(Math.min(dp(280),getContext().getResources().getDisplayMetrics().widthPixels-dp(80)),-2,Gravity.BOTTOM|Gravity.START);
                selectorPosition.setMargins(dp(10),0,0,dp(30));mapArea.addView(header,selectorPosition);
                Button locate=new Button(getActivity());locate.setText("⌖");locate.setTextSize(24);locate.setTextColor(Color.DKGRAY);locate.setBackground(background(Color.WHITE,4));locate.setContentDescription("Center on my location");
                FrameLayout.LayoutParams locatePosition=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.BOTTOM|Gravity.END);locatePosition.setMargins(0,0,dp(10),dp(125));mapArea.addView(locate,locatePosition);
                locate.setOnClickListener(v->notifyListeners("viewerMapLocate",new JSObject()));
                splits=new LinearLayout(getActivity());splits.setOrientation(LinearLayout.VERTICAL);splits.setBackground(background(Color.WHITE,8));splits.setElevation(dp(4));
                TextView title=label(Color.BLACK,Color.TRANSPARENT);title.setText("Mile Splits");title.setTextSize(14);title.setTypeface(null,Typeface.BOLD);splits.addView(title);
                splitScroll=new ScrollView(getActivity());splitRows=new LinearLayout(getActivity());splitRows.setOrientation(LinearLayout.VERTICAL);splitScroll.addView(splitRows);splits.addView(splitScroll);splitSignature="";
                int cardWidth=Math.min(dp(190),getContext().getResources().getDisplayMetrics().widthPixels-dp(120));
                FrameLayout.LayoutParams card=new FrameLayout.LayoutParams(cardWidth,-2,Gravity.TOP|Gravity.END);card.setMargins(dp(8),dp(64),dp(8),0);mapArea.addView(splits,card);
                viewerActions=new LinearLayout(getActivity());viewerActions.setOrientation(LinearLayout.VERTICAL);actionsSignature="";actionBusy=false;
                FrameLayout.LayoutParams actionsPosition=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);actionsPosition.setMargins(dp(8),dp(64),0,0);mapArea.addView(viewerActions,actionsPosition);
                searchPanel.bringToFront();
                profileButton=new ImageButton(getActivity());profileButton.setContentDescription("Open profile");profileButton.setBackgroundColor(Color.TRANSPARENT);profileButton.setPadding(0,0,0,0);profileButton.setElevation(dp(8));profileSignedIn=null;
                FrameLayout.LayoutParams profilePosition=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.TOP|Gravity.END);profilePosition.setMargins(0,dp(8),dp(8),0);mapArea.addView(profileButton,profilePosition);
                profileButton.setOnClickListener(v->dispatchMapAction("profileBtn"));
                status=label(Color.WHITE,Color.rgb(90,90,90));layout.addView(status);
                LinearLayout footer=new LinearLayout(getActivity());footer.setGravity(Gravity.CENTER_VERTICAL);footer.setBackgroundColor(Color.rgb(55,55,55));
                stats=label(Color.WHITE,Color.TRANSPARENT);stats.setTextSize(13);footer.addView(stats,new LinearLayout.LayoutParams(0,-2,1));
                Button recenter=new Button(getActivity());recenter.setText("Recenter");recenter.setTextColor(Color.WHITE);recenter.setTextSize(13);recenter.setBackground(background(Color.rgb(37,160,79),6));
                LinearLayout.LayoutParams recenterSize=new LinearLayout.LayoutParams(dp(94),dp(44));recenterSize.setMargins(0,dp(6),dp(8),dp(6));footer.addView(recenter,recenterSize);
                recenter.setOnClickListener(v->{if(platformLocation!=null)platformLocation.cancel();if(locationRequest!=null)locationRequest.cancel();long revision=followState.recenter();resetZoom=true;panel.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);render();JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapRecenter",event);});layout.addView(footer);
                panel.setContentView(layout);panel.setOnDismissListener(d->{
                    if(dialog==panel){closePanel();JSObject event=new JSObject();if(selectedStyle[0]!=null)event.put("style",selectedStyle[0]);if(selectedAction[0]!=null)event.put("action",selectedAction[0]);notifyListeners("viewerMapClosed",event);}
                });
                panel.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                panel.show();panel.getWindow().setLayout(-1,-1);ViewCompat.requestApplyInsets(layout);
                accept(call);
                final MapView requested=view;
                if(view!=null)view.getMapAsync(google->{
                    if(dialog!=panel||view!=requested)return;
                    map=google;map.setMapType(GoogleMap.MAP_TYPE_HYBRID);
                    map.getUiSettings().setMapToolbarEnabled(false);map.getUiSettings().setZoomControlsEnabled(true);
                    JSObject camera=call.getObject("camera",new JSObject());
                    LatLng initial=position==null?new LatLng(camera.optDouble("lat",37),camera.optDouble("lon",-113)):position;
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(initial,position==null?(float)camera.optDouble("zoom",16):18));
                    map.setOnCameraMoveStartedListener(reason->{
                        if(reason==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE||reason==GoogleMap.OnCameraMoveStartedListener.REASON_API_ANIMATION){
                            if(platformLocation!=null)platformLocation.cancel();if(locationRequest!=null)locationRequest.cancel();long revision=followState.gesture();panel.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);JSObject event=new JSObject();event.put("revision",revision);notifyListeners("viewerMapGesture",event);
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
        if(broadcastNameDialog!=null){broadcastNameDialog.dismiss();broadcastNameDialog=null;}
        searchRequestId++;if(pendingSearch!=null){searchHandler.removeCallbacks(pendingSearch);pendingSearch=null;}
        if(platformLocation!=null){platformLocation.cancel();platformLocation=null;}
        if(locationRequest!=null){locationRequest.cancel();locationRequest=null;}
        Dialog old=dialog;dialog=null;
        if(old!=null){old.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);old.dismiss();}
        if(view!=null){view.onPause();view.onStop();view.onDestroy();}
        if(webMap!=null){webMap.dispose();webMap=null;}
        view=null;map=null;routes.clear();renderedCount=0;pointsDirty=true;marker=null;userLocationMarker=null;points.clear();
    }
    @Override protected void handleOnPause(){if(view!=null)view.onPause();super.handleOnPause();}
    @Override protected void handleOnResume(){super.handleOnResume();if(view!=null)view.onResume();}
    @Override protected void handleOnDestroy(){closePanel();super.handleOnDestroy();}
}
