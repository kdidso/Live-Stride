package com.kdidso.livestride;

import android.content.Context;
import android.location.*;
import android.os.*;

/** A foreground map-centering request, independent of recording and Google services. */
final class ViewerPlatformLocation {
    interface Callback { void success(Location location); void failure(String message); default void canceled(){} }
    private final LocationManager manager;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LocationListener listener;
    private Runnable timeout;
    private Callback pending;
    ViewerPlatformLocation(Context context){manager=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);}
    void cancel(){Callback callback=pending;clear();if(callback!=null)callback.canceled();}
    private void clear(){pending=null;if(listener!=null){manager.removeUpdates(listener);listener=null;}if(timeout!=null){handler.removeCallbacks(timeout);timeout=null;}}
    @SuppressWarnings("MissingPermission") void request(Callback callback){
        cancel();
        pending=callback;
        java.util.List<String> providers=manager.getProviders(true);
        if(!providers.contains(LocationManager.GPS_PROVIDER)&&!providers.contains(LocationManager.NETWORK_PROVIDER)){clear();callback.failure("Turn on Location in the phone settings, then try again.");return;}
        listener=new LocationListener(){
            @Override public void onLocationChanged(Location location){if(listener!=this||location==null)return;clear();callback.success(location);}
            @Override public void onProviderEnabled(String provider){}
            @Override public void onProviderDisabled(String provider){}
            @Override public void onStatusChanged(String provider,int status,Bundle extras){}
        };
        boolean registered=false;
        for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
            if(!providers.contains(provider))continue;
            try{
                Location cached=manager.getLastKnownLocation(provider);
                if(cached!=null&&SystemClock.elapsedRealtimeNanos()-cached.getElapsedRealtimeNanos()<=10_000_000_000L){clear();callback.success(cached);return;}
                manager.requestLocationUpdates(provider,0,0,listener,Looper.getMainLooper());registered=true;
            }catch(SecurityException|IllegalArgumentException error){/* A coarse-only permission may exclude the GPS provider. */}
        }
        if(!registered){clear();callback.failure("Location permission is needed to center on you.");return;}
        timeout=()->{clear();callback.failure("No location fix yet. Try again near a window or outdoors.");};handler.postDelayed(timeout,20000);
    }
}
