package com.sibitv.admin;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import org.json.*;
import java.util.*;

final class Library extends SQLiteOpenHelper {
    private static final kotlinx.coroutines.flow.MutableStateFlow<Long> revision =
            kotlinx.coroutines.flow.StateFlowKt.MutableStateFlow(0L);
    static kotlinx.coroutines.flow.StateFlow<Long> revision() { return revision; }
    private static synchronized void changed() { revision.setValue(revision.getValue() + 1); }
    private final Context context;
    Library(Context context) { super(context, "library.db", null, 2); this.context = context.getApplicationContext(); setWriteAheadLoggingEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE media (id TEXT PRIMARY KEY, uri TEXT NOT NULL UNIQUE, filename TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, title TEXT NOT NULL, type TEXT NOT NULL DEFAULT 'MOVIE', series TEXT NOT NULL DEFAULT '', season INTEGER NOT NULL DEFAULT 1, episode INTEGER NOT NULL DEFAULT 1, year TEXT NOT NULL DEFAULT '', overview TEXT NOT NULL DEFAULT '', position INTEGER NOT NULL DEFAULT 0, duration INTEGER NOT NULL DEFAULT 0, watched INTEGER NOT NULL DEFAULT 0, added INTEGER NOT NULL)");
        db.execSQL("ALTER TABLE media ADD COLUMN parent TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE media ADD COLUMN matched INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE TABLE titles (id TEXT PRIMARY KEY, tmdb INTEGER NOT NULL, type TEXT NOT NULL, metadata TEXT NOT NULL, folder TEXT NOT NULL, UNIQUE(tmdb,type))");
        migrateV2(db);
    }
    private void migrateV2(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE media ADD COLUMN info TEXT NOT NULL DEFAULT '{}'");
        db.execSQL("ALTER TABLE media ADD COLUMN subtitleFor TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE media ADD COLUMN lastWatched INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE INDEX IF NOT EXISTS media_parent ON media(parent)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { if (oldVersion < 2) migrateV2(db); }
    synchronized String add(Uri uri) throws Exception {
        String filename = uri.getLastPathSegment() == null ? "Video" : uri.getLastPathSegment(); long size = -1;
        if ("file".equals(uri.getScheme())) { java.io.File local = new java.io.File(uri.getPath()); filename = local.getName(); size = local.length(); }
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), sizeCol = c.getColumnIndex(OpenableColumns.SIZE);
                if (nameCol >= 0) filename = c.getString(nameCol);
                if (sizeCol >= 0 && !c.isNull(sizeCol)) size = c.getLong(sizeCol);
            }
        }
        try (Cursor c = getReadableDatabase().query("media", new String[]{"id"}, "uri=?", new String[]{uri.toString()}, null, null, null)) {
            if (c.moveToFirst()) return c.getString(0);
        }
        ContentValues v = new ContentValues();
        String id = UUID.randomUUID().toString();
        String mime = context.getContentResolver().getType(uri);
        if (mime == null || mime.equals("application/octet-stream")) {
            String lower = filename.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(".mkv")) mime = "video/x-matroska";
            else if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) mime = "video/mp4";
            else if (lower.endsWith(".srt")) mime = "application/x-subrip";
            else if (lower.endsWith(".vtt")) mime = "text/vtt";
            else { String guessed = java.net.URLConnection.guessContentTypeFromName(filename); if (guessed != null) mime = guessed; }
        }
        v.put("id", id); v.put("uri", uri.toString()); v.put("filename", filename);
        v.put("mime", mime == null ? "application/octet-stream" : mime); v.put("size", size);
        v.put("title", filename.replaceFirst("\\.[^.]+$", "").replace('_', ' ')); v.put("added", System.currentTimeMillis());
        getWritableDatabase().insertOrThrow("media", null, v);
        changed();
        return id;
    }
    synchronized JSONArray list() throws JSONException {
        JSONArray result = new JSONArray();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM media ORDER BY added DESC", null)) {
            while (c.moveToNext()) result.put(row(c, false));
        }
        return result;
    }
    synchronized JSONObject get(String id, boolean internal) throws JSONException {
        try (Cursor c = getReadableDatabase().query("media", null, "id=?", new String[]{id}, null, null, null)) {
            return c.moveToFirst() ? row(c, internal) : null;
        }
    }
    private JSONObject row(Cursor c, boolean internal) throws JSONException {
        JSONObject o = new JSONObject();
        for (String key : new String[]{"id", "filename", "mime", "title", "type", "series", "year", "overview", "parent", "subtitleFor"})
            o.put(key, c.getString(c.getColumnIndexOrThrow(key)));
        for (String key : new String[]{"size", "season", "episode", "position", "duration", "added", "lastWatched"})
            o.put(key, c.getLong(c.getColumnIndexOrThrow(key)));
        o.put("watched", c.getInt(c.getColumnIndexOrThrow("watched")) == 1);
        o.put("info", new JSONObject(c.getString(c.getColumnIndexOrThrow("info"))));
        o.put("matched", c.getInt(c.getColumnIndexOrThrow("matched")) == 1);
        o.put("streamPath", "/dav/" + o.getString("id") + "/" + Uri.encode(o.getString("filename")));
        if (internal) o.put("uri", c.getString(c.getColumnIndexOrThrow("uri")));
        return o;
    }
    synchronized void update(String id, JSONObject o, boolean playbackOnly) throws JSONException {
        ContentValues v = new ContentValues();
        if (!playbackOnly) {
            for (String key : new String[]{"title", "type", "series", "year", "overview"}) {
                if (!o.has(key)) continue;
                String value = o.getString(key).trim();
                if (value.length() > (key.equals("overview") ? 8000 : 500)) throw new IllegalArgumentException("Text is too long");
                if (key.equals("title") && value.isEmpty()) throw new IllegalArgumentException("Title is required");
                if (key.equals("type") && !value.equals("MOVIE") && !value.equals("EPISODE")) throw new IllegalArgumentException("Invalid media type");
                v.put(key, value);
            }
            for (String key : new String[]{"season", "episode"}) if (o.has(key)) {
                int n = o.getInt(key); if (n < (key.equals("season") ? 0 : 1) || n > 9999) throw new IllegalArgumentException("Invalid episode number"); v.put(key, n);
            }
        }
        for (String key : new String[]{"position", "duration"}) if (o.has(key)) {
            long n = o.getLong(key); if (n < 0) throw new IllegalArgumentException("Invalid playback position"); v.put(key, n);
        }
        if (playbackOnly) v.put("lastWatched", System.currentTimeMillis());
        if (!playbackOnly && o.has("info")) v.put("info", o.getJSONObject("info").toString());
        if (!playbackOnly && o.has("subtitleFor")) {
            String target=o.getString("subtitleFor");
            if(!target.isEmpty()) {
                JSONObject current=get(id,false), video=get(target,false);
                if(video==null || current==null || !video.getString("parent").equals(current.getString("parent")) || !video.getString("mime").startsWith("video/")) throw new IllegalArgumentException("Choose a video in the same title");
            }
            v.put("subtitleFor", target);
        }
        if (o.has("watched")) v.put("watched", o.getBoolean("watched") ? 1 : 0);
        if (!playbackOnly && o.has("matched")) v.put("matched", o.getBoolean("matched") ? 1 : 0);
        if (v.size() > 0 && getWritableDatabase().update("media", v, "id=?", new String[]{id}) > 0) changed();
    }
    synchronized void remove(String id) { if (getWritableDatabase().delete("media", "id=?", new String[]{id}) > 0) changed(); }
    synchronized String saveTitle(int tmdb, String type, JSONObject metadata, Uri folder) throws JSONException {
        String id = type.toLowerCase(java.util.Locale.ROOT) + "-" + tmdb;
        ContentValues v = new ContentValues(); v.put("id", id); v.put("tmdb", tmdb); v.put("type", type);
        JSONObject publicMetadata=new JSONObject(metadata.toString()); publicMetadata.remove("folderUri"); publicMetadata.remove("files");
        if ("SERIES".equals(type) && !publicMetadata.optBoolean("episodeCatalogComplete")) {
            JSONObject existing = title(id, false);
            if (existing != null && existing.optBoolean("episodeCatalogComplete")) {
                publicMetadata.put("seasons", existing.getJSONArray("seasons"));
                publicMetadata.put("seasonDetails", existing.getJSONArray("seasonDetails"));
                publicMetadata.put("episodeCatalogComplete", true);
            }
        }
        v.put("metadata", publicMetadata.toString()); v.put("folder", folder==null?"":folder.toString());
        getWritableDatabase().insertWithOnConflict("titles", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        changed();
        return id;
    }
    synchronized void saveSeriesCredits(String id, JSONObject credits) throws JSONException {
        JSONObject current = title(id, true);
        if (current == null || current.optBoolean("seriesCreditsComplete")) return;
        current.put("cast", credits.getJSONArray("cast"));
        current.put("crew", credits.getJSONArray("crew"));
        current.put("seriesCreditsComplete", true);
        current.remove("files");
        current.remove("folderUri");
        current.remove("libraryPosition");
        ContentValues values = new ContentValues();
        values.put("metadata", current.toString());
        if (getWritableDatabase().update("titles", values, "id=?", new String[]{id}) > 0) changed();
    }

    synchronized void saveEpisodeCatalog(String id, JSONObject catalog) throws JSONException {
        JSONObject current = title(id, true);
        if (current == null || current.optBoolean("episodeCatalogComplete")) return;
        current.put("seasons", catalog.getJSONArray("seasons"));
        current.put("seasonDetails", catalog.getJSONArray("seasonDetails"));
        current.put("episodeCatalogComplete", true);
        saveTitle(current.getInt("tmdbId"), "SERIES", current, Uri.parse(current.optString("folderUri")));
    }
    synchronized void attach(String fileId, String parent, int season, int episode, boolean matched, String type, String title) {
        ContentValues v = new ContentValues(); v.put("parent", parent); v.put("season", season); v.put("episode", episode);
        v.put("matched", matched ? 1 : 0); v.put("type", type); v.put("series", title);
        getWritableDatabase().update("media", v, "id=?", new String[]{fileId});
        changed();
    }
    synchronized void setTitleWatched(String id, boolean watched) throws JSONException {
        JSONObject title = title(id, false);
        if (title == null) throw new IllegalArgumentException("Title not found");
        JSONArray files = title.getJSONArray("files");
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("watched", watched ? 1 : 0);
        if (!watched) values.put("position", 0);
        db.beginTransaction();
        try {
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.getJSONObject(i);
                String filename = file.optString("filename").toLowerCase(Locale.ROOT);
                if (!file.optString("mime").startsWith("video/") &&
                    !filename.matches(".*\\.(mkv|mp4|m4v|avi|mov|ts|m2ts|webm)$")) continue;
                if ("SERIES".equals(title.getString("type")) && !file.optBoolean("matched")) continue;
                db.update("media", values, "id=?", new String[]{file.getString("id")});
            }
            if (watched) title.put("manuallyWatched", true);
            else title.remove("manuallyWatched");
            title.remove("files");
            title.remove("libraryPosition");
            ContentValues metadata = new ContentValues();
            metadata.put("metadata", title.toString());
            db.update("titles", metadata, "id=?", new String[]{id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        changed();
    }

    private SharedPreferences titleOrder() {
        return context.getSharedPreferences("title-order", Context.MODE_PRIVATE);
    }

    synchronized void saveTitleOrder(String type, JSONArray ids) throws JSONException {
        if (!"MOVIE".equals(type) && !"SERIES".equals(type)) throw new IllegalArgumentException("Invalid type");
        Set<String> available = new HashSet<>();
        try (Cursor cursor = getReadableDatabase().query("titles", new String[]{"id"}, "type=?", new String[]{type}, null, null, null)) {
            while (cursor.moveToNext()) available.add(cursor.getString(0));
        }
        if (ids.length() == 0 || ids.length() > available.size()) throw new IllegalArgumentException("Invalid order");
        for (int i = 0; i < ids.length(); i++) {
            if (!available.remove(ids.getString(i))) throw new IllegalArgumentException("Invalid title in order");
        }
        if (!titleOrder().edit().putString(type, ids.toString()).commit()) throw new IllegalStateException("Could not save order");
        changed();
    }

    synchronized JSONArray titles() throws JSONException {
        JSONArray allFiles = list(), result = new JSONArray();
        Map<String,Integer> positions = new HashMap<>();
        for (String type : Arrays.asList("MOVIE", "SERIES")) {
            JSONArray ids = new JSONArray(titleOrder().getString(type, "[]"));
            for (int i = 0; i < ids.length(); i++) positions.put(ids.getString(i), i);
        }
        List<JSONObject> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM titles ORDER BY rowid DESC", null)) {
            while (c.moveToNext()) {
                JSONObject metadata = new JSONObject(c.getString(c.getColumnIndexOrThrow("metadata")));
                String id = c.getString(c.getColumnIndexOrThrow("id"));
                metadata.put("id", id); metadata.put("tmdbId", c.getInt(c.getColumnIndexOrThrow("tmdb")));
                metadata.put("type", c.getString(c.getColumnIndexOrThrow("type")));
                JSONArray files = new JSONArray();
                for (int i = 0; i < allFiles.length(); i++) if (allFiles.getJSONObject(i).optString("parent").equals(id)) files.put(allFiles.getJSONObject(i));
                metadata.put("files", files);
                metadata.put("hasFolder", !c.getString(c.getColumnIndexOrThrow("folder")).isEmpty());
                if(!metadata.has("addedAt")) metadata.put("addedAt", files.length()==0?0:files.getJSONObject(0).optLong("added"));
                Integer position = positions.get(id);
                metadata.remove("libraryPosition");
                if (position != null) metadata.put("libraryPosition", position);
                rows.add(metadata);
            }
        }
        rows.sort(Comparator.comparingInt(row -> row.optInt("libraryPosition", Integer.MAX_VALUE)));
        for (JSONObject row : rows) result.put(row);
        return result;
    }
    synchronized JSONObject title(String id, boolean internal) throws JSONException {
        JSONArray all=titles();JSONObject result=null;
        for(int i=0;i<all.length();i++)if(all.getJSONObject(i).getString("id").equals(id)){result=all.getJSONObject(i);break;}
        if(result!=null&&internal)try(Cursor c=getReadableDatabase().query("titles",new String[]{"folder"},"id=?",new String[]{id},null,null,null)){if(c.moveToFirst())result.put("folderUri",c.getString(0));}
        return result;
    }
    synchronized void editTitle(String id, JSONObject changes) throws JSONException {
        JSONObject current=title(id,true);if(current==null)throw new IllegalArgumentException("Title not found");
        for(String key:new String[]{"title","overview","releaseDate"})if(changes.has(key)){
            String value=changes.getString(key).trim();if(value.length()>(key.equals("overview")?8000:500)||key.equals("title")&&value.isEmpty())throw new IllegalArgumentException("Invalid "+key);
            if(key.equals("releaseDate")&&!value.isEmpty()&&!value.matches("[0-9]{4}(?:-[0-9]{2}-[0-9]{2})?"))throw new IllegalArgumentException("Use YYYY or YYYY-MM-DD");
            current.put(key,value);
        }
        if(changes.has("runtime")){int runtime=changes.getInt("runtime");if(runtime<0||runtime>10000)throw new IllegalArgumentException("Invalid runtime");current.put("runtime",runtime);}
        Uri folder=Uri.parse(current.getString("folderUri"));current.remove("folderUri");current.remove("files");
        saveTitle(current.getInt("tmdbId"),current.getString("type"),current,folder);
    }
    synchronized void removeTitle(String id) {
        SQLiteDatabase db = getWritableDatabase(); db.beginTransaction();
        try { db.delete("media", "parent=?", new String[]{id}); db.delete("titles", "id=?", new String[]{id}); db.setTransactionSuccessful(); }
        finally { db.endTransaction(); }
        changed();
    }
}
