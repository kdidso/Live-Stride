package com.kdidso.livestride;
/** A queued display update must not undo a newer gesture or Recenter. */
final class ViewerMapFollowState {
    boolean following=true;
    private long revision=-1;
    void reset(){following=true;revision=-1;}
    void apply(long incoming,boolean enabled){if(incoming>=revision){revision=incoming;following=enabled;}}
    long gesture(){following=false;return ++revision;}
    long recenter(){following=true;return ++revision;}
}
