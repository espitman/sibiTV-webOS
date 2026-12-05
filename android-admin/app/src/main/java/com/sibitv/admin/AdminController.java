package com.sibitv.admin;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.media.MediaMetadataRetriever;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Shared application state for the phone and authenticated web admin. */
final class AdminController {
    private static AdminController instance;
    static synchronized AdminController get(Context c){if(instance==null)instance=new AdminController(c.getApplicationContext());return instance;}
    final Context context;final Library library;final SharedPreferences prefs;
    private final ExecutorService jobs=Executors.newSingleThreadExecutor();
    private JSONObject flow=new JSONObject();private long generation;private Future<?> job;
    private AdminController(Context c){context=c;library=new Library(c);prefs=c.getSharedPreferences("server",0);try{File file=new File(c.getFilesDir(),"draft.json");if(file.exists()){try(InputStream in=new FileInputStream(file)){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);flow=new JSONObject(out.toString("UTF-8"));}if(flow.optString("stage").equals("review")&&flow.optString("scanId").isEmpty()){clearScanResults();flow.put("stage","folder");}flow.put("busy",false);if(Arrays.asList("scanning","importing","loading").contains(flow.optString("stage")))flow.put("stage",flow.has("folderUri")?"folder":"add");}}catch(Exception ignored){flow=new JSONObject();}}
    private final ExecutorService catalogJobs = Executors.newSingleThreadExecutor();
    private long nextCatalogSync;
    synchronized void syncEpisodeCatalogs() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < nextCatalogSync) return;
        nextCatalogSync = Long.MAX_VALUE;
        catalogJobs.submit(() -> {
            try {
                JSONArray titles = library.titles();
                Tmdb tmdb = new Tmdb(context);
                for (int i = 0; i < titles.length(); i++) {
                    JSONObject title = titles.getJSONObject(i);
                    if (!"SERIES".equals(title.optString("type"))) continue;
                    if (!title.optBoolean("seriesCreditsComplete")) {
                        try {
                            tmdb.loadSeriesCredits(title.getInt("tmdbId"), title);
                            library.saveSeriesCredits(title.getString("id"), title);
                        } catch (Exception ex) {
                            android.util.Log.w("SibiTV", "Series credits sync failed for " + title.optString("id"));
                        }
                    }
                    if (title.optBoolean("episodeCatalogComplete")) continue;
                    try {
                        int id = title.getInt("tmdbId");
                        JSONObject catalog = title.optJSONArray("seasons") == null ? tmdb.title(id, "SERIES") : title;
                        if (!catalog.optBoolean("episodeCatalogComplete")) tmdb.loadEpisodes(id, catalog);
                        library.saveEpisodeCatalog(title.getString("id"), catalog);
                    } catch (Exception ex) {
                        android.util.Log.w("SibiTV", "Episode catalog sync failed for " + title.optString("id"));
                    }
                }
            } catch (Exception ex) {
                android.util.Log.w("SibiTV", "Could not read titles for episode catalog sync");
            } finally {
                synchronized (this) { nextCatalogSync = android.os.SystemClock.elapsedRealtime() + 300_000; }
            }
        });
    }
    private void saveDraft(){try{File temp=new File(context.getFilesDir(),"draft.json.part");try(FileOutputStream out=new FileOutputStream(temp)){out.write(flow.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}if(!temp.renameTo(new File(context.getFilesDir(),"draft.json")))temp.delete();}catch(IOException ignored){}}
    synchronized JSONObject workflow() throws JSONException {return new JSONObject(flow.toString());}
    private synchronized long begin(String stage) throws JSONException {if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");flow.put("stage",stage).put("busy",true).put("error","");saveDraft();return ++generation;}
    private synchronized boolean current(long g){return g==generation&&!Thread.currentThread().isInterrupted();}
    private synchronized void publish(long g,JSONObject next) {if(!current(g))return;flow=next;saveDraft();}
    private synchronized void fail(long g,Exception ex){if(!current(g))return;try{flow.put("busy",false).put("error",ex instanceof SecurityException?"Folder access was lost. Choose the folder again.":ex.getMessage()==null?"Operation failed. Please try again.":ex.getMessage()).put("stage","error");saveDraft();}catch(JSONException ignored){}}
    synchronized void cancel() throws JSONException {generation++;if(job!=null)job.cancel(true);clearScanResults();flow.put("busy",false).put("error","").put("stage",flow.has("folderUri")?"folder":flow.has("metadata")?"preview":"add");saveDraft();}
    synchronized JSONObject startTitle(JSONObject input) throws Exception {
        int id=input.getInt("tmdbId");String type=input.getString("type");if(id<1||!Arrays.asList("MOVIE","SERIES").contains(type))throw new IllegalArgumentException("Enter a valid TMDB ID and content type");
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        flow=new JSONObject().put("tmdbId",id).put("type",type);long g=begin("loading");
        boolean addDirectly = input.optBoolean("addDirectly");
        job = jobs.submit(() -> {
            try {
                Tmdb tmdb = new Tmdb(context);
                JSONObject metadata = tmdb.title(id, type);
                tmdb.cacheImages(metadata, type.toLowerCase(Locale.ROOT) + "-" + id);
                JSONObject next = new JSONObject().put("metadata", metadata).put("tmdbId", id)
                        .put("type", type).put("stage", "preview").put("busy", false);
                synchronized (this) {
                    if (!current(g)) return;
                    if (addDirectly) {
                        persistTitleMetadata(metadata, id, type);
                        next.put("stage", "folder").put("titleSaved", true);
                    }
                    publish(g, next);
                }
            } catch (Exception ex) { fail(g, ex); }
        });
        return workflow();
    }
    private void clearScanResults() {
        for(String key:new String[]{"files","scanId","totalBytes","videoCount","subtitleCount","processed","total","importedId","importedCount","metadataOnly"})flow.remove(key);
    }
    synchronized void selectFolder(Uri folder) throws Exception {
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        if(!flow.has("metadata"))throw new IllegalArgumentException("Choose a TMDB title first");
        flow.put("folderUri",folder.toString()).put("folderName",folderName(folder)).put("stage","folder").put("error","");clearScanResults();saveDraft();
    }
    static String folderName(Uri folder){try{String id=DocumentsContract.getTreeDocumentId(folder);int colon=id.indexOf(':');return (colon>=0?id.substring(colon+1):id).replace('/', '／');}catch(Exception e){return "Selected folder";}}
    synchronized JSONObject scan() throws Exception {
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        if(flow.optString("folderUri").isEmpty())throw new IllegalArgumentException("Choose a folder first");
        clearScanResults();flow.put("scanId",Credentials.random());JSONObject snapshot=workflow();long g=begin("scanning");
        job=jobs.submit(()->{try{
            Uri folder=Uri.parse(snapshot.getString("folderUri"));List<FolderScanner.Entry> entries=FolderScanner.scan(context,folder,prefs.getBoolean("scanSubfolders",true),prefs.getBoolean("findSubtitles",true));
            JSONArray files=new JSONArray();long size=0;int videos=0,subs=0;
            for(FolderScanner.Entry e:entries){if(!current(g))return;JSONObject f=describe(e);files.put(f);size+=Math.max(0,f.optLong("size"));if(e.subtitle)subs++;else videos++;}
            if(videos==0)throw new IOException("No supported video files found. Choose the movie or series folder.");
            snapshot.put("files",files).put("totalBytes",size).put("videoCount",videos).put("subtitleCount",subs);
            Set<Integer> selected = new LinkedHashSet<>();
            for (int i = 0; i < files.length(); i++) selected.add(i);
            synchronized (this) {
                if (!current(g)) return;
                publish(g, new JSONObject(snapshot.toString()).put("stage", "importing").put("busy", true));
            }
            importFiles(g, snapshot, files, selected);
        }catch(Exception ex){fail(g,ex);}});return workflow();
    }
    private JSONObject describe(FolderScanner.Entry e) throws Exception {
        long size=-1;String mime=context.getContentResolver().getType(e.uri);try(Cursor c=context.getContentResolver().query(e.uri,new String[]{"_size"},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0))size=c.getLong(0);}
        JSONObject f=new JSONObject().put("uri",e.uri.toString()).put("name",e.name).put("subtitle",e.subtitle).put("size",size).put("mime",mime==null?"application/octet-stream":mime);
        if(e.episode!=null)f.put("season",e.episode[0]).put("episode",e.episode[1]);return f;
    }
    synchronized JSONObject importSelected(JSONObject input) throws Exception {
        if(!flow.optString("stage").equals("review")||flow.optBoolean("busy"))throw new IllegalArgumentException("Wait for the folder scan to finish");
        if(!Credentials.equal(input.optString("scanId"),flow.optString("scanId"))||flow.optString("scanId").isEmpty())throw new IllegalArgumentException("The scan has changed. Review the current files before importing.");
        JSONObject snapshot=workflow();JSONArray all=snapshot.getJSONArray("files"),indices=input.getJSONArray("selected");Set<Integer> selected=new LinkedHashSet<>();
        for(int i=0;i<indices.length();i++){int index=indices.getInt(i);if(index<0||index>=all.length())throw new IllegalArgumentException("Invalid file selection");selected.add(index);}
        if(selected.isEmpty())throw new IllegalArgumentException("Select at least one video file");boolean video=false;for(int index:selected)if(!all.getJSONObject(index).optBoolean("subtitle"))video=true;if(!video)throw new IllegalArgumentException("Select at least one video file");
        long g = begin("importing");
        job = jobs.submit(() -> importFiles(g, snapshot, all, selected));
        return workflow();
    }
    private void importFiles(long g, JSONObject snapshot, JSONArray all, Set<Integer> selected) {
        try {
            JSONObject metadata=snapshot.getJSONObject("metadata");int tmdb=snapshot.getInt("tmdbId");String type=snapshot.getString("type"),parent=type.toLowerCase(Locale.ROOT)+"-"+tmdb;
            Map<Integer,JSONArray> seasons=new LinkedHashMap<>();JSONArray details=metadata.optJSONArray("seasonDetails");if(details!=null)for(int i=0;i<details.length();i++){JSONObject s=details.getJSONObject(i);seasons.put(s.optInt("season_number"),s.optJSONArray("episodes"));}

            metadata.put("folderName",snapshot.getString("folderName"));if(!metadata.has("addedAt"))metadata.put("addedAt",System.currentTimeMillis());
            Map<Integer,JSONObject> information=new HashMap<>();int examined=0;
            for(int index:selected){if(!current(g))return;JSONObject f=all.getJSONObject(index);if(!f.optBoolean("subtitle"))information.put(index,mediaInfo(Uri.parse(f.getString("uri"))));
                synchronized(this){if(current(g))flow.put("processed",++examined).put("total",selected.size());}}
            Library db=new Library(context);Map<String,String> imported=new LinkedHashMap<>();
            try{db.getWritableDatabase().beginTransaction();try{
                if(!current(g))return;
                db.saveTitle(tmdb,type,metadata,Uri.parse(snapshot.getString("folderUri")));
                for(int index:selected){if(!current(g))throw new InterruptedIOException("Cancelled");JSONObject f=all.getJSONObject(index);Uri uri=Uri.parse(f.getString("uri"));String id=db.add(uri);JSONObject existing=db.get(id,false);if(!existing.optString("parent").isEmpty()&&!existing.optString("parent").equals(parent))throw new IllegalArgumentException("A selected file is already linked to another title. Remove its old library link first.");boolean already=existing.optBoolean("matched")&&existing.optString("parent").equals(parent);
                    int season=f.optInt("season",1),episode=f.optInt("episode",1);JSONObject episodeData=null;JSONArray episodes=seasons.get(season);if(episodes!=null&&f.has("episode"))for(int i=0;i<episodes.length();i++)if(episodes.getJSONObject(i).optInt("episode_number")==episode){episodeData=episodes.getJSONObject(i);break;}
                    if(!already){db.attach(id,parent,season,episode,type.equals("MOVIE")||episodeData!=null,type.equals("MOVIE")?"MOVIE":"EPISODE",metadata.getString("title"));JSONObject edit=new JSONObject().put("title",episodeData==null?metadata.getString("title"):episodeData.optString("name",metadata.getString("title"))).put("overview",episodeData==null?metadata.optString("overview"):episodeData.optString("overview"));db.update(id,edit,false);}
                    if(!f.optBoolean("subtitle")){JSONObject info=information.get(index);db.update(id,new JSONObject().put("info",info),false);}imported.put(f.getString("name"),id);
                    synchronized(this){if(current(g))flow.put("processed",imported.size()).put("total",selected.size());}
                }
                for(int index:selected){JSONObject f=all.getJSONObject(index);if(!f.optBoolean("subtitle"))continue;String name=f.getString("name"),stem=name.replaceFirst("\\.[^.]+$","");String target="";
                    for(int other:selected){JSONObject v=all.getJSONObject(other);if(v.optBoolean("subtitle"))continue;String videoStem=v.getString("name").replaceFirst("\\.[^.]+$","");boolean sameEpisode=type.equals("SERIES")&&f.has("season")&&v.has("season")&&f.optInt("season")==v.optInt("season")&&f.optInt("episode")==v.optInt("episode");
                        if(stem.equalsIgnoreCase(videoStem)||stem.toLowerCase(Locale.ROOT).startsWith(videoStem.toLowerCase(Locale.ROOT)+".")||sameEpisode){if(!target.isEmpty()){target="";break;}target=imported.get(v.getString("name"));}}
                    if(!target.isEmpty())db.update(imported.get(name),new JSONObject().put("subtitleFor",target),false);
                }
                if(!current(g))throw new InterruptedIOException("Cancelled");
                db.getWritableDatabase().setTransactionSuccessful();
            }finally{db.getWritableDatabase().endTransaction();}}finally{db.close();}
            Library.changed();
            snapshot.remove("metadataOnly");snapshot.put("stage","success").put("busy",false).put("importedId",parent).put("importedCount",selected.size());publish(g,snapshot);
        } catch (Exception ex) { fail(g, ex); }
    }
    private JSONObject mediaInfo(Uri uri){JSONObject info=new JSONObject();MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(context,uri);for(String[] field:new String[][]{{"width",String.valueOf(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)},{"height",String.valueOf(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)},{"duration",String.valueOf(MediaMetadataRetriever.METADATA_KEY_DURATION)},{"bitrate",String.valueOf(MediaMetadataRetriever.METADATA_KEY_BITRATE)}}){String value=r.extractMetadata(Integer.parseInt(field[1]));if(value!=null)info.put(field[0],Long.parseLong(value));}}catch(Exception ignored){}finally{try{r.release();}catch(Exception ignored){}}return info;}
    synchronized JSONObject prepareFolder(String id) throws Exception {
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        JSONObject title=library.title(id,true);if(title==null)throw new IllegalArgumentException("Title not found");
        String folder=title.optString("folderUri");title.remove("folderUri");
        flow=new JSONObject().put("metadata",title).put("type",title.getString("type")).put("tmdbId",title.getInt("tmdbId")).put("editingId",id).put("stage","folder").put("busy",false);
        if(!folder.isEmpty())flow.put("folderUri",folder).put("folderName",title.optString("folderName",folderName(Uri.parse(folder))));
        saveDraft();return workflow();
    }
    synchronized JSONObject saveMetadataOnly() throws Exception {
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        JSONObject metadata = new JSONObject(flow.getJSONObject("metadata").toString());
        String id = persistTitleMetadata(metadata, flow.getInt("tmdbId"), flow.getString("type"));
        flow.put("stage","success").put("busy",false).put("metadataOnly",true).put("importedId",id).put("importedCount",0);saveDraft();return workflow();
    }
    private String persistTitleMetadata(JSONObject metadata, int tmdb, String type) throws Exception {
        String id = type.toLowerCase(Locale.ROOT) + "-" + tmdb;
        JSONObject old = library.title(id, true);
        Uri folder = null;
        if (old != null) {
            String previous = old.optString("folderUri");
            if (!previous.isEmpty()) folder = Uri.parse(previous);
            for (String key : new String[]{"folderName", "addedAt"}) if (old.has(key)) metadata.put(key, old.get(key));
        }
        if (!metadata.has("addedAt")) metadata.put("addedAt", System.currentTimeMillis());
        return library.saveTitle(tmdb, type, metadata, folder);
    }
    synchronized JSONObject saveFolder() throws Exception {
        if(flow.optBoolean("busy"))throw new IllegalArgumentException("An operation is already running");
        if(flow.optString("folderUri").isEmpty())throw new IllegalArgumentException("Choose a folder first");
        String id=flow.getString("editingId");JSONObject title=library.title(id,true);if(title==null)throw new IllegalArgumentException("Title not found");
        title.put("folderName",flow.getString("folderName"));
        library.saveTitle(title.getInt("tmdbId"),title.getString("type"),title,Uri.parse(flow.getString("folderUri")));
        return library.title(id,false);
    }
    JSONObject rescan(String id) throws Exception {JSONObject prepared=prepareFolder(id);return prepared.has("folderUri")?scan():prepared;}
    static String address(){try{List<NetworkInterface> interfaces=Collections.list(NetworkInterface.getNetworkInterfaces());interfaces.sort(Comparator.comparingInt(n->{String name=n.getName();return name.startsWith("wlan")||name.startsWith("swlan")||name.startsWith("ap")?0:name.startsWith("eth")?1:2;}));for(NetworkInterface n:interfaces){String name=n.getName();if(!n.isUp()||n.isLoopback()||name.startsWith("tun")||name.startsWith("ppp")||name.startsWith("rmnet")||name.startsWith("pdp"))continue;for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address&&a.isSiteLocalAddress())return a.getHostAddress();}}catch(Exception ignored){}return "";}
    JSONObject settings() throws JSONException {return new JSONObject().put("scanSubfolders",prefs.getBoolean("scanSubfolders",true)).put("findSubtitles",prefs.getBoolean("findSubtitles",true)).put("background",prefs.getBoolean("background",true)).put("approval",prefs.getBoolean("approval",true)).put("tmdbMode",prefs.getString("tmdbMode","auto")).put("tmdbConfigured",!prefs.getString("tmdbKey",BuildConfig.TMDB_API_KEY).isEmpty()).put("version",BuildConfig.VERSION_NAME);}
    JSONObject status() throws Exception {return new JSONObject().put("settings",settings()).put("server",new JSONObject().put("running",MediaService.running).put("failure",MediaService.failure).put("address",address()).put("port",Credentials.PORT).put("devices",Pairing.get(context).publicDevices()).put("requests",Pairing.get(context).requests()));}
    JSONObject state() throws Exception {syncEpisodeCatalogs();return status().put("titles",library.titles()).put("workflow",workflow());}
    JSONObject handle(String method,String path,JSONObject input) throws Exception {
        if(path.equals("/api/admin/status"))return status();
        if(path.equals("/api/admin/state"))return state();
        if (path.equals("/api/admin/title-watched") && method.equals("POST")) {
            library.setTitleWatched(input.getString("id"), input.getBoolean("watched"));
            return new JSONObject().put("titles", library.titles());
        }
        if (path.equals("/api/admin/title-order") && method.equals("POST")) {
            library.saveTitleOrder(input.getString("type"), input.getJSONArray("ids"));
            return new JSONObject().put("titles", library.titles());
        }
        if(path.equals("/api/admin/workflow"))return workflow();
        if (path.equals("/api/admin/tmdb/preview") && method.equals("POST"))
            return new Tmdb(context).preview(input.getInt("tmdbId"), input.getString("type"));
        if(path.equals("/api/admin/tmdb/search")&&method.equals("POST"))return new Tmdb(context).search(input.getString("query"),input.optString("type","ALL"),input.optInt("page",1));
        if(path.equals("/api/admin/tmdb")&&method.equals("POST"))return startTitle(input);
        if(path.equals("/api/admin/scan")&&method.equals("POST"))return scan();
        if(path.equals("/api/admin/save-title")&&method.equals("POST"))return saveMetadataOnly();
        if(path.equals("/api/admin/link-folder")&&method.equals("POST"))return prepareFolder(input.getString("id"));
        if(path.equals("/api/admin/save-folder")&&method.equals("POST"))return saveFolder();
        if(path.equals("/api/admin/import")&&method.equals("POST"))return importSelected(input);
        if(path.equals("/api/admin/cancel")&&method.equals("POST")){cancel();return workflow();}
        if(path.equals("/api/admin/rescan")&&method.equals("POST"))return rescan(input.getString("id"));
        if(path.equals("/api/admin/title")&&method.equals("POST")){library.editTitle(input.getString("id"),input);return library.title(input.getString("id"),false);}
        if(path.equals("/api/admin/remove")&&method.equals("POST")){library.removeTitle(input.getString("id"));return new JSONObject().put("ok",true);}
        if(path.equals("/api/admin/refresh")&&method.equals("POST")){
            JSONObject old=library.title(input.getString("id"),true);if(old==null)throw new IllegalArgumentException("Title not found");JSONObject meta=new Tmdb(context).title(old.getInt("tmdbId"),old.getString("type"));new Tmdb(context).cacheImages(meta,old.getString("id"));
            for(String key:new String[]{"folderName","addedAt"})if(old.has(key))meta.put(key,old.get(key));library.saveTitle(old.getInt("tmdbId"),old.getString("type"),meta,Uri.parse(old.getString("folderUri")));return library.title(old.getString("id"),false);
        }
        if(path.equals("/api/admin/season")){
            JSONObject title=library.title(input.getString("id"),true);if(title==null)throw new IllegalArgumentException("Series not found");int season=input.getInt("season");if(season<0||season>9999)throw new IllegalArgumentException("Invalid season");JSONArray all=title.optJSONArray("seasonDetails");if(all!=null)for(int i=0;i<all.length();i++)if(all.getJSONObject(i).optInt("season_number")==season)return all.getJSONObject(i);
            JSONObject details=new Tmdb(context).get("/tv/"+title.getInt("tmdbId")+"/season/"+season);if(all==null)all=new JSONArray();all.put(details);title.put("seasonDetails",all);library.saveTitle(title.getInt("tmdbId"),title.getString("type"),title,Uri.parse(title.getString("folderUri")));return details;
        }
        if(path.equals("/api/admin/match")&&method.equals("POST")){
            JSONObject file=library.get(input.getString("id"),false);if(file==null)throw new IllegalArgumentException("File not found");JSONObject title=library.title(file.getString("parent"),false);JSONObject edit=new JSONObject(input.toString());
            if(title.getString("type").equals("SERIES")&&edit.optBoolean("matched")){JSONObject season=handle("GET","/api/admin/season",new JSONObject().put("id",title.getString("id")).put("season",edit.getInt("season")));JSONArray episodes=season.getJSONArray("episodes");JSONObject match=null;for(int i=0;i<episodes.length();i++)if(episodes.getJSONObject(i).optInt("episode_number")==edit.getInt("episode"))match=episodes.getJSONObject(i);if(match==null)throw new IllegalArgumentException("Choose an episode listed by TMDB");edit.put("title",match.optString("name")).put("overview",match.optString("overview"));}
            library.update(file.getString("id"),edit,false);return library.get(file.getString("id"),false);
        }
        if(path.equals("/api/admin/settings")&&method.equals("POST")){SharedPreferences.Editor e=prefs.edit();for(String key:new String[]{"scanSubfolders","findSubtitles","background","approval"})if(input.has(key))e.putBoolean(key,input.getBoolean(key));if(input.has("tmdbMode")){String mode=input.getString("tmdbMode");if(!Arrays.asList("auto","proxy","direct").contains(mode))throw new IllegalArgumentException("Invalid connection mode");e.putString("tmdbMode",mode);}if(input.has("tmdbKey")){String key=input.getString("tmdbKey").trim();if(key.length()>500)throw new IllegalArgumentException("Invalid key");e.putString("tmdbKey",key);}e.apply();return settings();}
        if(path.equals("/api/admin/code"))return Pairing.get(context).code();
        if(path.equals("/api/admin/device")&&method.equals("POST")){Pairing.get(context).remove(input.getString("id"));return new JSONObject().put("ok",true);}
        if(path.equals("/api/admin/approve")&&method.equals("POST")){Pairing.get(context).decide(input.getString("id"),input.getBoolean("approve"));return new JSONObject().put("ok",true);}
        if(path.equals("/api/admin/tv-password")&&method.equals("POST")){Credentials.setPin(context,Credentials.password());return new JSONObject().put("ok",true);}
        if(path.equals("/api/admin/watch")&&method.equals("GET")){syncEpisodeCatalogs();return new JSONObject().put("titles",library.titles());}
        if(path.equals("/api/admin/security"))return new JSONObject().put("adminPassword",Credentials.get(context,"adminPassword")).put("tvPassword",Credentials.get(context,"tvPassword"));
        if(path.equals("/api/admin/password")&&method.equals("POST")){String password=input.getString("password").trim();if(!Credentials.isPin(password))throw new IllegalArgumentException("Use exactly 4 digits");Credentials.setPin(context,password);return new JSONObject().put("ok",true);}
        if(path.equals("/api/admin/folder/check")){JSONObject title=library.title(input.getString("id"),true);if(title==null)throw new IllegalArgumentException("Title not found");Uri uri=Uri.parse(title.getString("folderUri"));try(Cursor c=context.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri)),new String[]{"document_id"},null,null,null)){return new JSONObject().put("available",c!=null&&c.moveToFirst());}catch(Exception ex){return new JSONObject().put("available",false);}}
        if(path.equals("/api/admin/folders")){JSONArray a=new JSONArray();for(UriPermission p:context.getContentResolver().getPersistedUriPermissions())if(p.isReadPermission())a.put(new JSONObject().put("uri",p.getUri().toString()).put("name",folderName(p.getUri())));return new JSONObject().put("folders",a);}
        if(path.equals("/api/admin/folder")&&method.equals("POST")){Uri uri=Uri.parse(input.getString("uri"));boolean allowed=false;for(UriPermission p:context.getContentResolver().getPersistedUriPermissions())if(p.isReadPermission()&&p.getUri().equals(uri))allowed=true;if(!allowed)throw new SecurityException("Select the folder on the phone first");selectFolder(uri);return workflow();}
        throw new IllegalArgumentException("Unknown admin action");
    }
}
