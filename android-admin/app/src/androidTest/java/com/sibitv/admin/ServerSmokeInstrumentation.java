package com.sibitv.admin;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Exercises the actual Android ContentResolver, SQLite store and HTTP server. */
public final class ServerSmokeInstrumentation extends Instrumentation {
    private String watchFixture;
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments);watchFixture=arguments==null?null:arguments.getString("watchFixture"); start(); }
    private String checkpoint="startup";
    private void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); checkpoint=message; }
    private HttpURLConnection request(String method, String path, String auth, String range, String depth) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:8191"+path).openConnection();
        // HttpURLConnection disallows PROPFIND. DAV is exercised using the raw socket helper below.
        c.setRequestMethod(method); c.setConnectTimeout(3000); c.setReadTimeout(3000);
        if(auth!=null)c.setRequestProperty("Authorization",auth);
        if(range!=null)c.setRequestProperty("Range",range);
        if(depth!=null)c.setRequestProperty("Depth",depth);
        return c;
    }
    private JSONObject post(String path,JSONObject body) throws Exception {
        HttpURLConnection c=request("POST",path,null,null,null);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
        try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
        int status=c.getResponseCode();String result=read(status>=400?c.getErrorStream():c.getInputStream());c.disconnect();if(status>=400)throw new IOException("HTTP "+status);return new JSONObject(result);
    }
    private void awaitWorkflow(AdminController admin,String stage) throws Exception {
        long until=System.currentTimeMillis()+20000;JSONObject flow;
        do{flow=admin.workflow();if(!flow.optBoolean("busy"))break;Thread.sleep(50);}while(System.currentTimeMillis()<until);
        require(flow.optString("stage").equals(stage),"Expected workflow "+stage+": "+flow.optString("error"));
    }
    private String read(InputStream in) throws Exception {
        try(in; ByteArrayOutputStream out=new ByteArrayOutputStream()) { byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8"); }
    }
    private String raw(String request) throws Exception {
        try(Socket socket=new Socket("127.0.0.1",8191)) {
            socket.setSoTimeout(3000);socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[4096];try{int n;while((n=socket.getInputStream().read(buffer))!=-1){out.write(buffer,0,n);String text=out.toString("UTF-8");int headerEnd=text.indexOf("\r\n\r\n");if(headerEnd>=0){java.util.regex.Matcher length=java.util.regex.Pattern.compile("(?i)Content-Length: ([0-9]+)").matcher(text.substring(0,headerEnd));if(length.find()&&out.size()>=text.substring(0,headerEnd+4).getBytes(StandardCharsets.UTF_8).length+Long.parseLong(length.group(1)))break;}}}catch(java.net.SocketTimeoutException e){throw new IOException("Raw socket timeout; received: "+out.toString("UTF-8"),e);}return out.toString("UTF-8");
        }
    }
    @Override public void onStart() {
        if(watchFixture!=null){Bundle result=watchFixture.equals("webos")?WebOsInstrumentation.run(this):watchFixture.startsWith("subtitle")?SubtitleInstrumentation.run(this,watchFixture.equals("subtitle-cleanup")):watchFixture.equals("art-data")?WatchPlaybackInstrumentation.artworkData(this):watchFixture.equals("art")?WatchPlaybackInstrumentation.artwork(this):WatchPlaybackInstrumentation.seed(this,watchFixture.equals("cleanup"));finish(result.getString("stream", "").startsWith("FAIL")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);return;}
        Bundle result=new Bundle(); MediaServer server=null; Library library=null; File fixture=null; String titleId=null; int outcome=Activity.RESULT_CANCELED; File draft=null; byte[] draftBackup=null; AdminController controller=null; String pairedId=null;
        try {
            Context context=getTargetContext(); library=new Library(context);
            android.content.Context pinContext=new android.content.ContextWrapper(context){@Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return context.getSharedPreferences("pin-migration-test",mode);}};
            android.content.SharedPreferences pinPrefs=pinContext.getSharedPreferences("server",0);
            try {
                pinPrefs.edit().clear().putString("adminPassword","legacy-admin-password").putString("tvPassword","legacy-tv-password").putString("session","old-admin-session").putString("watchSession","old-watch-session").commit();
                String adminPin=Credentials.get(pinContext,"adminPassword"),tvPin=Credentials.get(pinContext,"tvPassword");
                require(Credentials.isPin(adminPin)&&adminPin.equals(tvPin),"Legacy passwords migrate to one shared four-digit PIN");
                require(adminPin.equals(Credentials.get(pinContext,"adminPassword"))&&tvPin.equals(Credentials.get(pinContext,"tvPassword")),"PINs stay stable across reads");
                require(!"old-admin-session".equals(pinPrefs.getString("session",""))&&!"old-watch-session".equals(pinPrefs.getString("watchSession","")),"PIN migration invalidates old browser sessions");
                Credentials.setPin(pinContext,"0007");require(Credentials.get(pinContext,"adminPassword").equals("0007"),"Leading zeros survive storage");
                require(Credentials.get(pinContext,"tvPassword").equals("0007"),"Changing PIN updates Watch and admin together");
                pinPrefs.edit().clear().putString("adminPassword","4321").putString("tvPassword","9876").commit();require(Credentials.get(pinContext,"tvPassword").equals("4321"),"Migration preserves existing admin PIN for both roles");
            } finally {pinPrefs.edit().clear().commit();}
            JSONObject searchRaw=new JSONObject("{\"total_pages\":2,\"results\":[{\"id\":1,\"media_type\":\"person\",\"name\":\"Actor\"},{\"id\":438631,\"media_type\":\"movie\",\"title\":\"Dune\",\"release_date\":\"2021-09-15\"},{\"id\":1396,\"media_type\":\"tv\",\"name\":\"Breaking Bad\",\"first_air_date\":\"2008-01-20\"}]}");
            JSONObject searchResult=Tmdb.searchResults(searchRaw,"ALL","Dune",1);require(searchResult.getJSONArray("results").length()==2,"TMDB search excludes people");require(searchResult.getJSONArray("results").getJSONObject(0).getString("type").equals("MOVIE"),"Movie search result type");require(searchResult.getJSONArray("results").getJSONObject(1).getString("type").equals("SERIES"),"TV search result type");
            JSONObject singleTv=Tmdb.searchResults(new JSONObject("{\"results\":[{\"id\":1396,\"name\":\"Breaking Bad\"}]}"),"SERIES","Breaking Bad",1);require(singleTv.getJSONArray("results").getJSONObject(0).getInt("tmdbId")==1396,"Single-type search does not need media_type");
            boolean invalidSearch=false;try{new Tmdb(context).search(" ","ALL",1);}catch(IllegalArgumentException expected){invalidSearch=true;}require(invalidSearch,"Blank TMDB search rejected before network access");

            draft=new File(context.getFilesDir(),"draft.json");
            if(draft.exists())try(InputStream in=new FileInputStream(draft);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);draftBackup=out.toByteArray();}
            try(android.database.sqlite.SQLiteDatabase oldDb=android.database.sqlite.SQLiteDatabase.create(null)){
                oldDb.execSQL("CREATE TABLE media (id TEXT PRIMARY KEY, parent TEXT, title TEXT)");oldDb.execSQL("INSERT INTO media VALUES ('kept','parent','Existing title')");
                library.onUpgrade(oldDb,1,2);
                try(android.database.Cursor row=oldDb.rawQuery("SELECT title,info,subtitleFor,lastWatched FROM media WHERE id='kept'",null)){require(row.moveToFirst()&&row.getString(0).equals("Existing title")&&row.getString(1).equals("{}"),"Version 1 migration preserves existing rows");}
            }
            Uri tree=DocumentsContract.buildTreeDocumentUri("com.sibitv.admin.test.documents","root");
            java.util.List<FolderScanner.Entry> scanned=FolderScanner.scan(context,tree);
            require(scanned.size()==2,"Recursive SAF scan excludes non-media");
            FolderScanner.Entry video=scanned.stream().filter(e->!e.subtitle).findFirst().get();
            require(video.episode[0]==1&&video.episode[1]==2,"SAF filename episode matching");
            titleId=library.saveTitle(999999999,"MOVIE",new JSONObject("{\"title\":\"Smoke fixture\"}"),tree);
            String id=library.add(video.uri);library.attach(id,titleId,1,2,true,"MOVIE","Smoke fixture");
            require(id.equals(library.add(video.uri)),"Import deduplicates existing URI");
            String path=library.get(id,false).getString("streamPath"), auth="Bearer "+Credentials.get(context,"tvPassword");
            server=new MediaServer(context);server.start();
            HttpURLConnection c=request("GET","/api/v1/library",null,null,null);require(c.getResponseCode()==401,"Unauthenticated library rejected");require(c.getHeaderField("WWW-Authenticate")==null,"Unauthenticated API never opens browser login dialog");c.disconnect();
            c=request("GET","/api/v1/library",auth,null,null);require(c.getResponseCode()==200,"Authenticated library");require(read(c.getInputStream()).contains("Smoke fixture"),"Title persisted and served");c.disconnect();
            c=request("GET",path,auth,"bytes=5-9",null);require(c.getResponseCode()==206,"Range status: "+c.getResponseCode());require("bytes 5-9/36".equals(c.getHeaderField("Content-Range")),"Content-Range");require(read(c.getInputStream()).equals("56789"),"Exact partial bytes");c.disconnect();
            c=request("GET",path,auth,"bytes=-3",null);require(c.getResponseCode()==206,"Suffix status");require(read(c.getInputStream()).equals("xyz"),"Suffix content");c.disconnect();
            c=request("HEAD",path,auth,null,null);require(c.getResponseCode()==200,"HEAD status");require("36".equals(c.getHeaderField("Content-Length")),"HEAD length");require(read(c.getInputStream()).isEmpty(),"HEAD has no body");c.disconnect();
            c=request("GET",path,auth,"bytes=99-",null);require(c.getResponseCode()==416,"Unsatisfiable range");c.disconnect();
            c=request("DELETE","/api/titles/"+titleId,auth,null,null);require(c.getResponseCode()==403,"TV cannot delete library");c.disconnect();
            String dav=raw("PROPFIND /dav/ HTTP/1.1\r\nHost: localhost\r\nAuthorization: "+auth+"\r\nDepth: 1\r\nConnection: close\r\n\r\n");
            require(dav.contains("207 Multi-Status"),"DAV multistatus");require(dav.contains("Show.S01E02 &amp; seek.mp4"),"DAV XML escaping");
            String denied=raw("PUT "+path+" HTTP/1.1\r\nHost: localhost\r\nAuthorization: "+auth+"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");require(denied.contains("405"),"Read-only DAV");
            c=request("GET",path,auth,null,null);require(read(c.getInputStream()).equals("0123456789abcdefghijklmnopqrstuvwxyz"),"Full stream");c.disconnect();
            c=request("GET","/watch",null,null,null);require(c.getResponseCode()==200&&read(c.getInputStream()).contains("SibiTV Watch"),"Watch shell is public");c.disconnect();
            c=request("POST","/watch/auth",null,null,null);c.setDoOutput(true);try(OutputStream out=c.getOutputStream()){out.write(new JSONObject().put("password",Credentials.get(context,"tvPassword")).toString().getBytes(StandardCharsets.UTF_8));}
            require(c.getResponseCode()==200,"Watch password login");String watchCookie=c.getHeaderField("Set-Cookie").split(";")[0];c.disconnect();
            c=request("GET","/api/v1/library",null,null,null);c.setRequestProperty("Cookie",watchCookie);require(c.getResponseCode()==200&&read(c.getInputStream()).contains("Smoke fixture"),"Watch session reads library");c.disconnect();
            c=request("GET","/api/admin/security",null,null,null);c.setRequestProperty("Cookie",watchCookie);require(c.getResponseCode()==403,"Watch session cannot access admin credentials");c.disconnect();
            c=request("GET",path,null,"bytes=5-9",null);c.setRequestProperty("Cookie",watchCookie);require(c.getResponseCode()==206&&read(c.getInputStream()).equals("56789"),"Watch cookie streams ranged media");c.disconnect();
            c=request("POST","/api/v1/playback/"+id,null,null,null);c.setRequestProperty("Cookie",watchCookie);c.setDoOutput(true);try(OutputStream out=c.getOutputStream()){out.write("{\"position\":5000,\"duration\":20000}".getBytes(StandardCharsets.UTF_8));}require(c.getResponseCode()==200,"Watch playback progress saved");c.disconnect();require(library.get(id,false).getLong("position")==5000,"Playback progress persisted in milliseconds");
            Uri large=DocumentsContract.buildDocumentUriUsingTree(tree,"large");String largeId=library.add(large);library.attach(largeId,titleId,1,1,true,"MOVIE","Large fixture");
            String largePath=library.get(largeId,false).getString("streamPath");
            c=request("GET",largePath,auth,"bytes=4999999995-",null);require(c.getResponseCode()==206,"5 GB sparse file range status");require("bytes 4999999995-4999999999/5000000000".equals(c.getHeaderField("Content-Range")),"64-bit Content-Range");require(read(c.getInputStream()).equals("LARGE"),"Seek into 5 GB file returns exact final bytes");c.disconnect();context.getContentResolver().delete(large,null,null);
            JSONObject pin=Pairing.get(context).code();
            JSONObject pair=post("/api/v1/pair",new JSONObject().put("code",pin.getString("code")).put("name","Smoke Test TV"));
            require(pair.getString("status").equals("pending")&&!pair.has("token"),"Pairing awaits approval");
            JSONObject pending=post("/api/v1/pair/status",new JSONObject().put("requestId",pair.getString("requestId")).put("ticket",pair.getString("ticket")));
            require(pending.getString("status").equals("pending"),"Unapproved TV receives no token");
            Pairing.get(context).decide(pair.getString("requestId"),true);
            JSONObject approved=post("/api/v1/pair/status",new JSONObject().put("requestId",pair.getString("requestId")).put("ticket",pair.getString("ticket")));
            pairedId=approved.getString("deviceId");String pairedToken=approved.getString("token");
            c=request("GET","/api/v1/library","Bearer "+pairedToken,null,null);require(c.getResponseCode()==200,"Approved device token works");c.disconnect();
            Pairing.get(context).remove(pairedId);
            c=request("GET","/api/v1/library","Bearer "+pairedToken,null,null);require(c.getResponseCode()==401,"Revoked device token rejected");c.disconnect();
            c=request("GET","/api/admin/state",auth,null,null);require(c.getResponseCode()==403,"TV cannot access admin state");c.disconnect();
            library.removeTitle(titleId);titleId=null;
            JSONObject importMeta=new JSONObject().put("title","Workflow fixture").put("type","MOVIE").put("tmdbId",999999998).put("overview","Fixture metadata");
            JSONObject initialFlow=new JSONObject().put("stage","folder").put("busy",false).put("metadata",importMeta).put("tmdbId",999999998).put("type","MOVIE").put("folderUri",tree.toString()).put("folderName","Fixture");
            try(OutputStream out=new FileOutputStream(draft)){out.write(initialFlow.toString().getBytes(StandardCharsets.UTF_8));}
            controller=AdminController.get(context);controller.saveMetadataOnly();
            titleId="movie-999999998";require(!library.title(titleId,false).getBoolean("hasFolder"),"Metadata-only title needs no folder");require(library.title(titleId,false).getJSONArray("files").length()==0,"Metadata-only save does not fabricate files");
            controller.prepareFolder(titleId);controller.selectFolder(tree);controller.saveFolder();require(library.title(titleId,false).getBoolean("hasFolder"),"Folder can be linked after adding metadata");controller.scan();awaitWorkflow(controller,"review");
            require(controller.workflow().getJSONArray("files").length()==2,"Review contains video and subtitle");
            controller.importSelected(new JSONObject().put("selected",new JSONArray("[0,1]")).put("scanId",controller.workflow().getString("scanId")));awaitWorkflow(controller,"success");
            titleId="movie-999999998";JSONObject imported=library.title(titleId,true);require(imported.getJSONArray("files").length()==2,"Native workflow committed files");
            require(!library.title(titleId,false).has("folderUri"),"TV library does not disclose folder URI");
            JSONObject changes=new JSONObject().put("title","Edited fixture").put("runtime",99).put("releaseDate","2021");library.editTitle(titleId,changes);require(library.title(titleId,false).getString("title").equals("Edited fixture"),"Metadata edit persisted");
            JSONObject settingsBefore=controller.settings();controller.handle("POST","/api/admin/settings",new JSONObject().put("scanSubfolders",false));require(!controller.settings().getBoolean("scanSubfolders"),"Settings persist");controller.handle("POST","/api/admin/settings",settingsBefore);
            Uri five=DocumentsContract.buildTreeDocumentUri("com.sibitv.admin.test.documents","five"),one=DocumentsContract.buildTreeDocumentUri("com.sibitv.admin.test.documents","one");
            controller.selectFolder(five);require(!controller.workflow().has("files"),"Changing folder clears previous scan files");controller.scan();awaitWorkflow(controller,"review");
            require(controller.workflow().getJSONArray("files").length()==5,"First folder has five files");String oldScan=controller.workflow().getString("scanId");
            controller.selectFolder(one);require(!controller.workflow().has("files")&&!controller.workflow().has("videoCount"),"Changing folder clears files and counts");controller.scan();awaitWorkflow(controller,"review");
            require(controller.workflow().getJSONArray("files").length()==1,"Second folder has exactly one file");require(!controller.workflow().getString("scanId").equals(oldScan),"Every scan has a new identity");
            boolean rejected=false;try{controller.importSelected(new JSONObject().put("selected",new JSONArray("[0]")).put("scanId",oldScan));}catch(IllegalArgumentException expected){rejected=true;}require(rejected,"Old scan cannot authorize a new import");
            result.putString("stream","PASS: v1 database migration, recursive SAF scan, episode matching, deduplication, SQLite, auth, range/HEAD/416/5 GB seek, WebDAV, read-only TV access, pairing approval, token revocation, native scan/review/import workflow, metadata editing, settings persistence, private URI redaction, optional folder and later folder editing, five-to-one folder regression, stale import rejection, TMDB search normalization and validation, Watch login/cookie isolation/media/progress, four-digit PIN migration and leading zeros");
            outcome=Activity.RESULT_OK;
        } catch(Throwable ex){result.putString("stream","FAIL after "+checkpoint+": "+ex);}
        finally{if(controller!=null)try{controller.cancel();}catch(Exception ignored){}if(server!=null)server.stop();if(library!=null){if(titleId!=null)library.removeTitle(titleId);library.close();}if(fixture!=null)fixture.delete();if(pairedId!=null)try{Pairing.get(getTargetContext()).remove(pairedId);}catch(Exception ignored){}if(draft!=null)try{if(draftBackup==null)draft.delete();else try(OutputStream out=new FileOutputStream(draft)){out.write(draftBackup);}}catch(Exception ignored){}}
        finish(outcome,result);
    }
}
