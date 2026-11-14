package com.sibitv.admin;

import android.content.*;
import org.json.*;
import java.security.SecureRandom;

final class Pairing {
    private static Pairing instance;
    static synchronized Pairing get(Context c){if(instance==null)instance=new Pairing(c.getApplicationContext());return instance;}
    private final SharedPreferences prefs;
    private String code="";private long expires, attemptsAt;private int attempts;
    private final JSONArray pending=new JSONArray();
    private Pairing(Context context){prefs=context.getSharedPreferences("pairing",0);}
    private JSONArray devices(){try{return new JSONArray(prefs.getString("devices","[]"));}catch(JSONException e){return new JSONArray();}}
    synchronized JSONObject code() throws JSONException {
        if(System.currentTimeMillis()>=expires){code=String.format(java.util.Locale.ROOT,"%06d",new SecureRandom().nextInt(1000000));expires=System.currentTimeMillis()+300000;}
        return new JSONObject().put("code",code).put("expiresAt",expires);
    }
    synchronized JSONObject pair(JSONObject input,boolean approval) throws JSONException {
        long now=System.currentTimeMillis();if(now-attemptsAt>60000){attempts=0;attemptsAt=now;}if(++attempts>12)throw new IllegalArgumentException("Too many attempts. Try again in a minute.");
        if(now>=expires||!Credentials.equal(input.optString("code"),code))throw new IllegalArgumentException("Incorrect or expired connection code");
        String name=input.optString("name","TV").trim();if(name.isEmpty()||name.length()>80)throw new IllegalArgumentException("Invalid device name");
        // A verified code creates one request; regenerate it before another device can use it.
        expires=0;
        JSONObject request=new JSONObject().put("id",Credentials.random()).put("ticket",Credentials.random()).put("name",name).put("createdAt",now).put("status",approval?"pending":"approved");
        if(!approval)approveRequest(request);
        pending.put(request);prune();
        return publicRequest(request,true);
    }
    synchronized JSONObject connectWithPin(Context context,JSONObject input)throws Exception {
        long now=System.currentTimeMillis();if(now-attemptsAt>60000){attempts=0;attemptsAt=now;}if(++attempts>12)throw new IllegalArgumentException("Too many attempts. Try again in a minute.");
        String pin=input.optString("pin"),name=input.optString("name","SibiTV webOS").trim();
        if(!Credentials.isPin(pin)||!Credentials.equal(pin,Credentials.get(context,"tvPassword")))throw new IllegalArgumentException("Incorrect PIN. Try again.");
        if(name.isEmpty()||name.length()>80)throw new IllegalArgumentException("Invalid device name");
        JSONObject request=new JSONObject().put("name",name);approveRequest(request);JSONObject device=request.getJSONObject("device");
        return new JSONObject().put("token",device.getString("token")).put("deviceId",device.getString("id")).put("serverId",Credentials.get(context,"serverId")).put("media",MediaTickets.issue(context,device.getString("token")));
    }
    synchronized void revokeToken(String token)throws JSONException {JSONArray all=devices();for(int i=all.length()-1;i>=0;i--)if(Credentials.equal(token,all.getJSONObject(i).getString("token")))all.remove(i);prefs.edit().putString("devices",all.toString()).apply();}
    private void approveRequest(JSONObject request) throws JSONException {
        JSONObject device=new JSONObject().put("id",Credentials.random()).put("name",request.getString("name")).put("token",Credentials.random()).put("lastSeen",0).put("pairedAt",System.currentTimeMillis());
        JSONArray all=devices();all.put(device);prefs.edit().putString("devices",all.toString()).apply();
        request.put("status","approved").put("device",device);
    }
    private JSONObject publicRequest(JSONObject r,boolean ticket) throws JSONException {
        JSONObject o=new JSONObject().put("requestId",r.getString("id")).put("status",r.getString("status"));
        if(ticket)o.put("ticket",r.getString("ticket"));
        if(r.optString("status").equals("approved"))o.put("token",r.getJSONObject("device").getString("token")).put("deviceId",r.getJSONObject("device").getString("id"));return o;
    }
    synchronized JSONObject status(JSONObject input) throws JSONException {
        prune();for(int i=0;i<pending.length();i++){JSONObject r=pending.getJSONObject(i);if(Credentials.equal(input.optString("requestId"),r.getString("id"))&&Credentials.equal(input.optString("ticket"),r.getString("ticket")))return publicRequest(r,false);}
        throw new IllegalArgumentException("Connection request expired");
    }
    synchronized void decide(String id,boolean approve) throws JSONException {
        prune();for(int i=0;i<pending.length();i++){JSONObject r=pending.getJSONObject(i);if(r.getString("id").equals(id)&&r.getString("status").equals("pending")){if(approve)approveRequest(r);else r.put("status","denied");return;}}
        throw new IllegalArgumentException("Connection request expired");
    }
    private void prune() throws JSONException {for(int i=pending.length()-1;i>=0;i--)if(System.currentTimeMillis()-pending.getJSONObject(i).getLong("createdAt")>600000)pending.remove(i);while(pending.length()>20)pending.remove(0);}
    synchronized JSONArray publicDevices() throws JSONException {
        JSONArray out=new JSONArray(),all=devices();for(int i=0;i<all.length();i++){JSONObject o=new JSONObject(all.getJSONObject(i).toString());o.remove("token");out.put(o);}return out;
    }
    synchronized JSONArray requests() throws JSONException {
        prune();JSONArray out=new JSONArray();for(int i=0;i<pending.length();i++){JSONObject r=pending.getJSONObject(i);if(r.getString("status").equals("pending"))out.put(new JSONObject().put("id",r.getString("id")).put("name",r.getString("name")));}return out;
    }
    synchronized boolean authorize(String token) {
        if(token==null||token.isEmpty())return false;
        try{JSONArray all=devices();for(int i=0;i<all.length();i++){JSONObject d=all.getJSONObject(i);if(Credentials.equal(token,d.getString("token"))){if(System.currentTimeMillis()-d.optLong("lastSeen")>10000){d.put("lastSeen",System.currentTimeMillis());prefs.edit().putString("devices",all.toString()).apply();}return true;}}}catch(JSONException ignored){}return false;
    }
    synchronized void remove(String id) throws JSONException {JSONArray all=devices();for(int i=all.length()-1;i>=0;i--)if(all.getJSONObject(i).getString("id").equals(id))all.remove(i);prefs.edit().putString("devices",all.toString()).apply();}
}
