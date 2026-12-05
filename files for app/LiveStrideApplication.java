package com.kdidso.livestride;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.provider.Settings;

/** Restores Light Phone monochrome when the last LiveStride screen leaves view. */
public class LiveStrideApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private static final String ENABLED="accessibility_display_daltonizer_enabled",MODE="accessibility_display_daltonizer";
    private int visibleActivities;
    private boolean overriding;
    private SharedPreferences recovery;
    private android.database.ContentObserver observer;
    private boolean supported(){return "LightPhoneIII".equalsIgnoreCase(Build.DEVICE)||"TLP301".equalsIgnoreCase(Build.MODEL);}
    private boolean permitted(){return checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")==PackageManager.PERMISSION_GRANTED;}
    @Override public void onCreate(){
        super.onCreate();
        if(!supported())return;
        recovery=getSharedPreferences("lightphone_color",MODE_PRIVATE);
        // Recover a saved original setting after an abnormal process termination.
        if(permitted()&&recovery.getBoolean("restore_pending",false))restore();
        registerActivityLifecycleCallbacks(this);
    }
    private void enableColor(){
        if(!permitted()||overriding)return;
        ContentResolver resolver=getContentResolver();
        // Do not alter other accessibility color-correction modes or an already-color screen.
        if(Settings.Secure.getInt(resolver,ENABLED,0)!=1||Settings.Secure.getInt(resolver,MODE,-1)!=0)return;
        if(!recovery.edit().putBoolean("restore_pending",true).putInt("original_enabled",1).commit())return;
        try{
            overriding=true;
            observer=new android.database.ContentObserver(new Handler(Looper.getMainLooper())){
                @Override public void onChange(boolean selfChange){
                    if(overriding&&visibleActivities>0&&Settings.Secure.getInt(getContentResolver(),MODE,-1)==0&&Settings.Secure.getInt(getContentResolver(),ENABLED,0)!=0){
                        try{Settings.Secure.putInt(getContentResolver(),ENABLED,0);}catch(SecurityException ignored){}
                    }
                }
            };
            resolver.registerContentObserver(Settings.Secure.getUriFor(ENABLED),false,observer);
            Settings.Secure.putInt(resolver,ENABLED,0);
        }catch(SecurityException error){restore();}
    }
    private void restore(){
        overriding=false;
        if(observer!=null){getContentResolver().unregisterContentObserver(observer);observer=null;}
        if(!permitted()||!recovery.getBoolean("restore_pending",false))return;
        try{
            if(Settings.Secure.putInt(getContentResolver(),ENABLED,recovery.getInt("original_enabled",1)))recovery.edit().remove("restore_pending").remove("original_enabled").commit();
        }catch(SecurityException ignored){}
    }
    @Override public void onActivityStarted(Activity activity){visibleActivities++;enableColor();}
    @Override public void onActivityStopped(Activity activity){visibleActivities=Math.max(0,visibleActivities-1);if(visibleActivities==0)restore();}
    @Override public void onActivityCreated(Activity activity,Bundle state){}
    @Override public void onActivityResumed(Activity activity){}
    @Override public void onActivityPaused(Activity activity){}
    @Override public void onActivitySaveInstanceState(Activity activity,Bundle state){}
    @Override public void onActivityDestroyed(Activity activity){}
}
