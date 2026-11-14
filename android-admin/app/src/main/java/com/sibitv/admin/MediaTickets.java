package com.sibitv.admin;

import android.content.Context;
import org.json.JSONObject;
import java.util.*;

/** Short-lived, read-only media credentials for image/video tags that cannot set auth headers. */
final class MediaTickets {
    static final long TTL=12L*60*60*1000;
    private static final Map<String,Entry> tickets=new LinkedHashMap<>();
    private static final class Entry { final String deviceToken;final long expires;Entry(String token,long until){deviceToken=token;expires=until;} }
    static JSONObject issue(Context context,String deviceToken)throws Exception {
        if(!Pairing.get(context).authorize(deviceToken))throw new IllegalArgumentException("Connect this TV again");
        synchronized(tickets){long now=System.currentTimeMillis();tickets.entrySet().removeIf(e->e.getValue().expires<=now);
        if(tickets.size()>=256)tickets.remove(tickets.keySet().iterator().next());
        String ticket=Credentials.random();long until=now+TTL;tickets.put(ticket,new Entry(deviceToken,until));
        return new JSONObject().put("ticket",ticket).put("expiresAt",until);}
    }
    static boolean mediaPath(String path){return path.matches("/artwork/(w185|w300|w780|w1280)/[A-Za-z0-9._-]+\\.(jpg|png|webp)")||path.startsWith("/dav/")||path.matches("/images/(movie|series)-[0-9]+-(poster|backdrop)\\.jpg")||path.matches("/api/v1/subtitles/[A-Za-z0-9-]+/image/[0-9]+/[0-9]+");}
    static boolean authorize(Context context,MediaServer.Request request){
        if(request.getMethod()!=MediaServer.Method.GET&&request.getMethod()!=MediaServer.Method.HEAD||!mediaPath(request.getUri()))return false;
        Entry entry;synchronized(tickets){entry=tickets.get(request.getHeaders().getOrDefault("x-sibi-media-ticket",""));}
        return entry!=null&&entry.expires>System.currentTimeMillis()&&Pairing.get(context).authorize(entry.deviceToken);
    }
}
