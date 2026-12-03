package com.kdidso.livestride;

import org.json.JSONObject;

/** JSON bridge numbers may be Integer, Long or Double depending on their size. */
final class ViewerMapBridgeNumbers {
    static long readLong(JSONObject data,String name,long fallback){
        Object value=data.opt(name);
        if(!(value instanceof Number))return fallback;
        double number=((Number)value).doubleValue();
        if(!Double.isFinite(number)||number!=Math.rint(number)||Math.abs(number)>9007199254740991d)return fallback;
        return ((Number)value).longValue();
    }
}
