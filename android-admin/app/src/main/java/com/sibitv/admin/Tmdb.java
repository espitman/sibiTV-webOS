package com.sibitv.admin;

import android.content.Context;
import org.json.*;
import java.net.*;
import java.io.*;

final class Tmdb {
    static final String PROXY = "https://sibitv-tmdb-gateway.sibitv-tmdb-gateway.workers.dev";
    private final Context context;
    Tmdb(Context context) { this.context = context.getApplicationContext(); }
    JSONObject get(String path) throws Exception {
        if (!path.matches("/(movie|tv)/[0-9]+(?:/season/[0-9]+)?")) throw new IllegalArgumentException("Invalid TMDB path");
        return request(path, "");
    }
    private JSONObject request(String path,String extra) throws Exception {
        String key = context.getSharedPreferences("server",0).getString("tmdbKey", "").trim();
        if (key.isEmpty()) key = BuildConfig.TMDB_API_KEY;
        if (key.isEmpty()) throw new IOException("Set your TMDB API key in Settings.");
        String mode=context.getSharedPreferences("server",0).getString("tmdbMode","auto");
        String[] bases=mode.equals("direct")?new String[]{"https://api.themoviedb.org"}:mode.equals("proxy")?new String[]{PROXY}:new String[]{PROXY,"https://api.themoviedb.org"};
        IOException last=null;
        for(String base:bases) {
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
            String query=(extra.equals("&append_to_response=credits,images")?"?api_key=":"?language=en-US&api_key=")+URLEncoder.encode(key,"UTF-8")+(path.matches("/(movie|tv)/[0-9]+")&&!extra.contains("append_to_response=")?"&append_to_response=credits":"")+extra;
            HttpURLConnection c=(HttpURLConnection)new URL(base+"/3"+path+query).openConnection();
            c.setConnectTimeout(bases.length>1?4000:12000);c.setReadTimeout(bases.length>1?6000:16000);
            try {
                int code=c.getResponseCode();
                if(code!=200)throw new IOException(code==404?"TMDB title not found. Check the ID and content type.":"TMDB returned HTTP "+code+". Check your key and connection.");
                try(InputStream in=c.getInputStream()){return new JSONObject(read(in,8*1024*1024));}
            } catch(IOException ex){last=ex;} finally{c.disconnect();}
        }
        throw new IOException(last==null?"TMDB is unavailable.":last.getMessage());
    }
    JSONObject preview(int id, String type) throws Exception {
        if (id < 1 || !("MOVIE".equals(type) || "SERIES".equals(type)))
            throw new IllegalArgumentException("Invalid TMDB title");
        boolean series = "SERIES".equals(type);
        JSONObject details = request((series ? "/tv/" : "/movie/") + id,
                series ? "&append_to_response=aggregate_credits,images" : "&append_to_response=credits,images");
        if (series) details.put("credits", normalizeSeriesCredits(details.getJSONObject("aggregate_credits")));
        return details;
    }

    JSONObject search(String query,String type,int page) throws Exception {
        query=query.trim();if(query.isEmpty()||query.length()>200)throw new IllegalArgumentException("Enter a title (up to 200 characters)");
        if(page<1||page>500)throw new IllegalArgumentException("Invalid result page");
        String path;
        switch(type){case "ALL":path="/search/multi";break;case "MOVIE":path="/search/movie";break;case "SERIES":path="/search/tv";break;default:throw new IllegalArgumentException("Choose movies, series, or all titles");}
        JSONObject raw=request(path,"&query="+URLEncoder.encode(query,"UTF-8")+"&include_adult=false&page="+page);
        return searchResults(raw,type,query,page);
    }
    static JSONObject searchResults(JSONObject raw,String type,String query,int page) throws JSONException {
        JSONArray result=new JSONArray(),items=raw.optJSONArray("results");
        if(items!=null)for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);if(item==null||item.optInt("id")<1)continue;
            String kind=type.equals("MOVIE")?"movie":type.equals("SERIES")?"tv":item.optString("media_type");if(!kind.equals("movie")&&!kind.equals("tv"))continue;
            String title=item.optString(kind.equals("movie")?"title":"name");if(title.trim().isEmpty())continue;
            result.put(new JSONObject().put("tmdbId",item.getInt("id")).put("type",kind.equals("movie")?"MOVIE":"SERIES").put("title",title)
                .put("releaseDate",item.optString(kind.equals("movie")?"release_date":"first_air_date"))
                .put("posterPath",item.optString("poster_path","")).put("rating",item.optDouble("vote_average",0)).put("overview",item.optString("overview")));
        }
        return new JSONObject().put("results",result).put("query",query).put("type",type).put("page",page).put("totalPages",Math.min(500,raw.optInt("total_pages",1)));
    }
    private static String read(InputStream in,int max) throws IOException {
        try(ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){total+=n;if(total>max)throw new IOException("Response too large");out.write(b,0,n);}return out.toString("UTF-8");}
    }
    JSONObject title(int id,String type) throws Exception {
        JSONObject raw=get((type.equals("MOVIE")?"/movie/":"/tv/")+id),o=new JSONObject();
        o.put("title",raw.optString(type.equals("MOVIE")?"title":"name"));o.put("overview",raw.optString("overview"));
        o.put("releaseDate",raw.optString(type.equals("MOVIE")?"release_date":"first_air_date"));
        o.put("rating",raw.optDouble("vote_average",0));o.put("runtime",raw.optInt("runtime",0));o.put("originalLanguage",raw.optString("original_language"));
        o.put("posterPath",raw.optString("poster_path", ""));o.put("backdropPath",raw.optString("backdrop_path", ""));
        for(String key:new String[]{"genres","seasons"})o.put(key,raw.optJSONArray(key)==null?new JSONArray():raw.getJSONArray(key));
        JSONObject credits=raw.optJSONObject("credits");o.put("cast",credits==null?new JSONArray():limit(credits.optJSONArray("cast"),40));o.put("crew",credits==null?new JSONArray():limit(credits.optJSONArray("crew"),40));
        o.put("tmdbId",id);o.put("type",type);
        if (type.equals("SERIES")) {
            loadSeriesCredits(id, o);
            loadEpisodes(id, o);
        }
        return o;
    }
    void loadSeriesCredits(int id, JSONObject metadata) throws Exception {
        JSONObject credits = normalizeSeriesCredits(request("/tv/" + id + "/aggregate_credits", ""));
        metadata.put("cast", credits.getJSONArray("cast"));
        metadata.put("crew", credits.getJSONArray("crew"));
        metadata.put("seriesCreditsComplete", true);
    }

    private static JSONObject normalizeSeriesCredits(JSONObject source) throws JSONException {
        JSONObject credits = new JSONObject();
        for (String group : new String[]{"cast", "crew"}) {
            boolean cast = group.equals("cast");
            JSONArray result = new JSONArray();
            JSONArray people = source.getJSONArray(group);
            for (int i = 0; i < people.length(); i++) {
                JSONObject person = people.getJSONObject(i);
                JSONObject entry = new JSONObject().put("id", person.getInt("id"))
                    .put("name", person.optString("name"))
                    .put("profile_path", person.optString("profile_path", ""));
                JSONArray roles = person.optJSONArray(cast ? "roles" : "jobs");
                String field = cast ? "character" : "job";
                java.util.Set<String> labels = new java.util.LinkedHashSet<>();
                if (roles != null) for (int j = 0; j < roles.length(); j++) {
                    String label = roles.getJSONObject(j).optString(field);
                    if (!label.isEmpty()) labels.add(label);
                }
                result.put(entry.put(field, android.text.TextUtils.join(" · ", labels)));
            }
            credits.put(group, result);
        }
        return credits;
    }

    void loadEpisodes(int id, JSONObject metadata) throws Exception {
        JSONArray seasons = metadata.getJSONArray("seasons");
        JSONArray details = new JSONArray();
        for (int i = 0; i < seasons.length(); i++) {
            int number = seasons.getJSONObject(i).getInt("season_number");
            JSONObject season = get("/tv/" + id + "/season/" + number);
            if (season.optInt("season_number", -1) != number || season.optJSONArray("episodes") == null)
                throw new IOException("TMDB returned incomplete episode data for season " + number + ".");
            JSONArray episodes = season.getJSONArray("episodes");
            JSONArray catalog = new JSONArray();
            for (int j = 0; j < episodes.length(); j++) {
                JSONObject episode = episodes.getJSONObject(j);
                JSONObject entry = new JSONObject();
                for (String field : new String[]{"id", "season_number", "episode_number", "name", "overview",
                        "air_date", "runtime", "still_path", "vote_average", "vote_count"})
                    if (episode.has(field)) entry.put(field, episode.get(field));
                catalog.put(entry);
            }
            JSONObject entry = new JSONObject();
            for (String field : new String[]{"id", "season_number", "name", "overview", "air_date", "poster_path"})
                if (season.has(field)) entry.put(field, season.get(field));
            details.put(entry.put("episodes", catalog));
        }
        metadata.put("seasonDetails", details).put("episodeCatalogComplete", true);
    }
    private JSONArray limit(JSONArray array,int max) throws JSONException {JSONArray a=new JSONArray();if(array!=null)for(int i=0;i<Math.min(array.length(),max);i++)a.put(array.get(i));return a;}
    File cachedArtwork(String width,String imagePath)throws Exception {
        if(!width.matches("w185|w300|w780|w1280")||!imagePath.matches("/[A-Za-z0-9._-]+\\.(jpg|png|webp)"))throw new IllegalArgumentException("Invalid artwork path");
        File dir=new File(context.getFilesDir(),"remote-art");dir.mkdirs();File target=new File(dir,width+"-"+imagePath.substring(1));if(target.isFile()){target.setLastModified(System.currentTimeMillis());return target;}
        String mode=context.getSharedPreferences("server",0).getString("tmdbMode","auto");String[] bases=mode.equals("proxy")?new String[]{PROXY}:mode.equals("direct")?new String[]{"https://image.tmdb.org"}:new String[]{PROXY,"https://image.tmdb.org"};
        for(String base:bases){File temp=new File(dir,java.util.UUID.randomUUID()+".part");HttpURLConnection connection=null;try{connection=(HttpURLConnection)new URL(base+"/t/p/"+width+imagePath).openConnection();connection.setConnectTimeout(4000);connection.setReadTimeout(6000);if(connection.getResponseCode()!=200)continue;try(InputStream in=connection.getInputStream();OutputStream out=new FileOutputStream(temp)){byte[] bytes=new byte[8192];int n,total=0;while((n=in.read(bytes))!=-1){total+=n;if(total>10*1024*1024)throw new IOException("Artwork too large");out.write(bytes,0,n);}if(total==0)throw new IOException("Empty artwork");}if(!temp.renameTo(target))throw new IOException("Could not cache artwork");File[] files=dir.listFiles();if(files!=null){java.util.Arrays.sort(files,java.util.Comparator.comparingLong(File::lastModified));long total=0;for(File file:files)total+=file.length();for(File file:files)if(total>64L*1024*1024&&!file.equals(target)){long length=file.length();if(file.delete())total-=length;}}return target;}catch(IOException ignored){}finally{temp.delete();if(connection!=null)connection.disconnect();}}
        throw new IOException("Artwork unavailable");
    }
    void cacheImages(JSONObject metadata,String id) {
        for(String kind:new String[]{"poster","backdrop"}) {
            String path=metadata.optString(kind+"Path");if(!path.matches("/[A-Za-z0-9._-]+"))continue;
            File dir=new File(context.getFilesDir(),"images");dir.mkdirs();File target=new File(dir,id+"-"+kind+".jpg");
            String mode=context.getSharedPreferences("server",0).getString("tmdbMode","auto");
            String[] bases=mode.equals("proxy")?new String[]{PROXY}:mode.equals("direct")?new String[]{"https://image.tmdb.org"}:new String[]{PROXY,"https://image.tmdb.org"};
            for(String base:bases){File temp=new File(dir,target.getName()+"."+java.util.UUID.randomUUID()+".part");HttpURLConnection c=null;
                try {
                    if(Thread.currentThread().isInterrupted())return;
                    c=(HttpURLConnection)new URL(base+"/t/p/"+(kind.equals("backdrop")?"w1280":"w780")+path).openConnection();c.setConnectTimeout(4000);c.setReadTimeout(6000);
                    if(c.getResponseCode()!=200)continue;
                    try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(temp)){byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){total+=n;if(total>20*1024*1024)throw new IOException();out.write(b,0,n);}}
                    if(!temp.renameTo(target))throw new IOException();metadata.put(kind+"Url","/images/"+target.getName());break;
                }catch(Exception ignored){}finally{temp.delete();if(c!=null)c.disconnect();}
            }
        }
    }
}
