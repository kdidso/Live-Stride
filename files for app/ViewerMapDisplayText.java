package com.kdidso.livestride;
import org.json.JSONArray;
final class ViewerMapDisplayText {
    static String compactStats(JSONArray rows,String fallback) {
        StringBuilder result=new StringBuilder();
        if(rows!=null)for(int i=0;i<rows.length();i++){
            String row=rows.optString(i,"").replaceAll("\\s+"," ").trim();
            if(!row.isEmpty()){if(result.length()>0)result.append('\n');result.append(row);}
        }
        if(result.length()==0)result.append(fallback==null?"":fallback.replaceAll("\\s+"," ").replaceAll("\\s*\\|\\s*"," | ").trim());
        return result.toString();
    }
}
