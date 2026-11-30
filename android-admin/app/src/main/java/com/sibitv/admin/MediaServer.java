package com.sibitv.admin;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class MediaServer  {
    private final Context context;
    private final Library library;
    static final String CSP="default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https://image.tmdb.org https://sibitv-tmdb-gateway.sibitv-tmdb-gateway.workers.dev data:; connect-src 'self'; media-src 'self' blob:; object-src 'none'; frame-src 'none'; base-uri 'none'";
    MediaServer(Context context) {
        this.context = context.getApplicationContext();
        Credentials.get(context,"adminPassword");Credentials.get(context,"tvPassword");
        library = new Library(context);

    }
    private KtorHost host;
    synchronized void start() { if(host!=null)throw new IllegalStateException("Already started");host=new KtorHost(this);try{host.start();}catch(RuntimeException e){host.stop();host=null;library.close();throw e;} }
    public synchronized void stop() { if(host!=null){host.stop();host=null;} library.close(); }
    // Transport-neutral request/response values. Ktor owns sockets, framing and backpressure.
    enum Method { GET, HEAD, POST, DELETE, OPTIONS, PROPFIND, PUT, PATCH, OTHER }
    static final class Request {
        final String uri, body; final Method method; final Map<String,String> headers;
        Request(String uri,String method,Map<String,String> headers,String body) {
            this.uri=uri;this.headers=headers;this.body=body;
            Method parsed;try{parsed=Method.valueOf(method);}catch(IllegalArgumentException e){parsed=Method.OTHER;}this.method=parsed;
        }
        String getUri(){return uri;} Method getMethod(){return method;} Map<String,String> getHeaders(){return headers;}
    }
    static final class Response {
        enum Status {
            OK(200), ACCEPTED(202), PARTIAL_CONTENT(206), MULTI_STATUS(207), BAD_REQUEST(400), UNAUTHORIZED(401), FORBIDDEN(403), NOT_FOUND(404), METHOD_NOT_ALLOWED(405), GONE(410), RANGE_NOT_SATISFIABLE(416), INTERNAL_ERROR(500);
            final int code; Status(int code){this.code=code;}
        }
        final Status status;final String mime;final InputStream input;final long length;
        final Map<String,String> headers=new LinkedHashMap<>();
        Response(Status status,String mime,InputStream input,long length){this.status=status;this.mime=mime;this.input=input;this.length=length;}
        void addHeader(String name,String value){headers.put(name,value);}
    }
    private Response newFixedLengthResponse(Response.Status status,String mime,String body){byte[] data=body.getBytes(StandardCharsets.UTF_8);return newFixedLengthResponse(status,mime,new ByteArrayInputStream(data),data.length);}
    private Response newFixedLengthResponse(Response.Status status,String mime,InputStream input,long length){return new Response(status,mime,input,length);}
    private Response newChunkedResponse(Response.Status status,String mime,InputStream input){return new Response(status,mime,input,-1);}
    private Response text(Response.Status status, String mime, String body) { return newFixedLengthResponse(status, mime, body); }
    private Response json(Response.Status status, Object body) { return text(status, "application/json; charset=utf-8", String.valueOf(body)); }
    private Response error(Response.Status status, String message) {
        JSONObject o = new JSONObject(); try { o.put("error", message); } catch (JSONException ignored) {} return json(status, o);
    }
    private boolean admin(Request s) {
        String cookie = s.getHeaders().getOrDefault("cookie", "");
        for (String part : cookie.split(";")) if (Credentials.equal(part.trim(), "sibi_session=" + Credentials.get(context,"session"))) return true;
        return false;
    }
    private boolean tv(Request s) {
        for(String part:s.getHeaders().getOrDefault("cookie", "").split(";")) if(Credentials.equal(part.trim(),"sibi_watch="+Credentials.get(context,"watchSession")))return true;
        String auth = s.getHeaders().getOrDefault("authorization", "");
        if (Credentials.equal(auth, "Bearer " + Credentials.get(context,"tvPassword"))) return true;
        if (auth.startsWith("Bearer ") && Pairing.get(context).authorize(auth.substring(7))) return true;
        if (auth.startsWith("Basic ")) {
            try { String decoded=new String(Base64.getDecoder().decode(auth.substring(6)),StandardCharsets.UTF_8);return Credentials.equal(decoded,"tv:"+Credentials.get(context,"tvPassword")) || decoded.startsWith("tv:")&&Pairing.get(context).authorize(decoded.substring(3)); }
            catch (IllegalArgumentException ignored) {}
        }
        return false;
    }
    private JSONObject body(Request s) throws Exception {
        long size;
        try { size = Long.parseLong(s.getHeaders().getOrDefault("content-length", "0")); } catch (NumberFormatException ex) { throw new IllegalArgumentException("Invalid body length"); }
        if (size < 0 || size > 65536 || s.getHeaders().containsKey("transfer-encoding")) throw new IllegalArgumentException("Request body must be at most 64 KB");
        return new JSONObject(s.body.isEmpty() ? "{}" : s.body);
    }
    public Response serve(Request s) {
        Response response;
        try { response = route(s); }
        catch (IllegalArgumentException | JSONException ex) { response = error(Response.Status.BAD_REQUEST, "Invalid request: " + ex.getMessage()); }
        catch (SecurityException | FileNotFoundException ex) { response = error(Response.Status.GONE, "File unavailable. Re-select its folder on the phone."); }
        catch (Exception ex) { response = error(Response.Status.INTERNAL_ERROR, "The request could not be completed."); }
        response.addHeader("Content-Security-Policy",CSP);
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Cache-Control", "no-store");
        if (s.getUri().equals("/health") || s.getUri().startsWith("/api/v1/") || s.getUri().startsWith("/dav") || s.getUri().startsWith("/images/") || s.getUri().startsWith("/artwork/")) {
            response.addHeader("Access-Control-Allow-Origin", "*");
            response.addHeader("Access-Control-Allow-Private-Network", "true");
            response.addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS, PROPFIND, POST");
            response.addHeader("Access-Control-Allow-Headers", "Authorization, Range, Content-Type, Depth");
            response.addHeader("Access-Control-Expose-Headers", "Content-Range, Accept-Ranges, Content-Length, DAV");
        }
        return response;
    }
    private Response route(Request s) throws Exception {
        String path = s.getUri(); Method method = s.getMethod();
        if (path.equals("/health")) return json(Response.Status.OK, "{\"service\":\"SibiTV Admin\",\"apiVersion\":1}");
        if (method == Method.OPTIONS) {
            Response r = text(Response.Status.OK, "text/plain", ""); r.addHeader("DAV", "1"); r.addHeader("Allow", "OPTIONS, GET, HEAD, PROPFIND"); return r;
        }
        if(path.equals("/api/v1/connect")&&method==Method.POST)return json(Response.Status.OK,Pairing.get(context).connectWithPin(context,body(s)));
        if(path.equals("/api/v1/pair")&&method==Method.POST)return json(Response.Status.OK,Pairing.get(context).pair(body(s),context.getSharedPreferences("server",0).getBoolean("approval",true)));
        if(path.equals("/api/v1/pair/status")&&method==Method.POST)return json(Response.Status.OK,Pairing.get(context).status(body(s)));
        if(path.equals("/app.js")||path.equals("/app.css")||path.equals("/lucide.js")||path.equals("/ui.js")||path.equals("/subtitles.js")||path.equals("/playback.js")) return newChunkedResponse(Response.Status.OK,path.endsWith("css")?"text/css":"application/javascript",context.getAssets().open(path.substring(1)));
        if(path.matches("/watch-art/(movie|tv)-[0-9]+\\.jpg")&&(method==Method.GET||method==Method.HEAD))return newChunkedResponse(Response.Status.OK,"image/jpeg",context.getAssets().open(path.substring(1)));
        if(path.equals("/watch") || path.equals("/watch/"))return newChunkedResponse(Response.Status.OK,"text/html; charset=utf-8",context.getAssets().open("watch.html"));
        if(path.equals("/fonts/Vazirmatn.ttf"))return newChunkedResponse(Response.Status.OK,"font/ttf",context.getAssets().open("fonts/Vazirmatn.ttf"));
        if(path.equals("/watch.js") || path.equals("/watch.css"))return newChunkedResponse(Response.Status.OK,path.endsWith("css")?"text/css":"application/javascript",context.getAssets().open(path.substring(1)));
        if(path.equals("/watch/auth") && method==Method.POST){
            if(!Credentials.equal(body(s).optString("password"),Credentials.get(context,"tvPassword")))return error(Response.Status.UNAUTHORIZED,"Incorrect PIN. Try again.");
            Response r=json(Response.Status.OK,"{\"ok\":true}");r.addHeader("Set-Cookie","sibi_watch="+Credentials.get(context,"watchSession")+"; Path=/; HttpOnly; SameSite=Strict");return r;
        }
        if(path.equals("/watch/logout") && method==Method.POST){Response r=json(Response.Status.OK,"{\"ok\":true}");r.addHeader("Set-Cookie","sibi_watch=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");return r;}
        if (path.equals("/auth/login") && method == Method.POST) {
            if (!Credentials.equal(body(s).optString("password"), Credentials.get(context,"adminPassword"))) return error(Response.Status.UNAUTHORIZED, "Incorrect PIN. Try again.");
            Response r = json(Response.Status.OK, "{\"ok\":true}");
            r.addHeader("Set-Cookie", "sibi_session=" + Credentials.get(context,"session") + "; Path=/; HttpOnly; SameSite=Strict"); return r;
        }
        if (path.equals("/") || path.equals("/index.html")) {
            return newChunkedResponse(Response.Status.OK, "text/html; charset=utf-8", context.getAssets().open("index.html"));
        }
        boolean isAdmin = admin(s), isTv = tv(s)||MediaTickets.authorize(context,s);
        if (!isAdmin && !isTv) {
            Response r = error(Response.Status.UNAUTHORIZED, "Authentication required");
            return r;
        }
        if (path.equals("/api/v1/library-events") && method == Method.GET) {
            if (!isAdmin && !tv(s)) return error(Response.Status.UNAUTHORIZED, "Authentication required");
            return text(Response.Status.OK, "text/event-stream", "");
        }
        if(path.equals("/api/v1/media-ticket")&&method==Method.POST){String auth=s.getHeaders().getOrDefault("authorization","");return json(Response.Status.OK,MediaTickets.issue(context,auth.startsWith("Bearer ")?auth.substring(7):""));}
        if(path.equals("/api/v1/disconnect")&&method==Method.POST){String auth=s.getHeaders().getOrDefault("authorization","");Pairing.get(context).revokeToken(auth.startsWith("Bearer ")?auth.substring(7):"");return json(Response.Status.OK,"{\"ok\":true}");}
        if(path.matches("/artwork/(w185|w300|w780|w1280)/[A-Za-z0-9._-]+\\.(jpg|png|webp)")&&(method==Method.GET||method==Method.HEAD)){String[] parts=path.split("/");File artwork=new Tmdb(context).cachedArtwork(parts[2],"/"+parts[3]);String mime=path.endsWith("png")?"image/png":path.endsWith("webp")?"image/webp":"image/jpeg";return newFixedLengthResponse(Response.Status.OK,mime,method==Method.HEAD?new ByteArrayInputStream(new byte[0]):new FileInputStream(artwork),artwork.length());}
        if(path.startsWith("/api/admin/")) {
            if(!isAdmin)return error(Response.Status.FORBIDDEN,"Admin access required");
            if(path.equals("/api/admin/server")&&method==Method.POST){context.stopService(new android.content.Intent(context,MediaService.class));return json(Response.Status.OK,"{\"ok\":true}");}
            return json(Response.Status.OK,AdminController.get(context).handle(method.name(),path,method==Method.POST?body(s):new JSONObject()));
        }
        if(path.startsWith("/api/v1/subtitles/")&&(method==Method.GET||method==Method.POST))return subtitles(s);
        if (path.equals("/api/v1/server") && method == Method.GET)
            return json(Response.Status.OK, "{\"id\":\"" + Credentials.get(context, "serverId") + "\",\"apiVersion\":1,\"webdavPath\":\"/dav/\",\"readOnlyWebdav\":true}");
        if (path.matches("/images/(movie|series)-[0-9]+-(poster|backdrop)\\.jpg") && (method == Method.GET || method == Method.HEAD)) {
            File file = new File(new File(context.getFilesDir(), "images"), path.substring(8));
            if (!file.isFile()) return error(Response.Status.NOT_FOUND, "Artwork unavailable");
            return newFixedLengthResponse(Response.Status.OK, "image/jpeg", method == Method.HEAD ? new ByteArrayInputStream(new byte[0]) : new FileInputStream(file), file.length());
        }
        if ((path.equals("/api/media") || path.equals("/api/v1/library")) && method == Method.GET) {
            AdminController.get(context).syncEpisodeCatalogs();
            String payload = library.titles().toString();
            Response response;
            String encodings = s.headers.getOrDefault("accept-encoding", "");
            if (java.util.Arrays.stream(encodings.split(",")).anyMatch(encoding -> encoding.trim().equalsIgnoreCase("gzip"))) {
                ByteArrayOutputStream compressed = new ByteArrayOutputStream();
                try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(compressed)) {
                    gzip.write(payload.getBytes(StandardCharsets.UTF_8));
                }
                byte[] bytes = compressed.toByteArray();
                response = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8",
                        new ByteArrayInputStream(bytes), bytes.length);
                response.addHeader("Content-Encoding", "gzip");
            } else {
                response = json(Response.Status.OK, payload);
            }
            response.addHeader("Vary", "Accept-Encoding");
            return response;
        }
        if (path.equals("/api/files") && method == Method.GET && isAdmin) return json(Response.Status.OK, library.list());
        if (path.startsWith("/api/titles/") && method == Method.DELETE) {
            if (!isAdmin) return error(Response.Status.FORBIDDEN, "Admin access required");
            library.removeTitle(path.substring("/api/titles/".length())); return json(Response.Status.OK, "{\"ok\":true}");
        }
        if (path.startsWith("/api/v1/playback/") && method == Method.POST) {
            String id = path.substring("/api/v1/playback/".length());
            if (library.get(id, false) == null) return error(Response.Status.NOT_FOUND, "Unknown file");
            library.update(id, body(s), true); return json(Response.Status.OK, "{\"ok\":true}");
        }
        if (path.startsWith("/api/files/") && method == Method.POST) {
            if (!isAdmin) return error(Response.Status.FORBIDDEN, "Admin access required");
            String id = path.substring("/api/files/".length());
            if (library.get(id, false) == null) return error(Response.Status.NOT_FOUND, "Unknown file");
            library.update(id, body(s), false); return json(Response.Status.OK, library.get(id, false));
        }
        if (path.equals("/dav") || path.startsWith("/dav/")) return dav(s);
        return error(Response.Status.NOT_FOUND, "Unknown endpoint");
    }
    private Response subtitles(Request request)throws Exception{
        String[] parts=request.getUri().split("/");if(parts.length<6||parts.length>8)return error(Response.Status.NOT_FOUND,"Unknown subtitle endpoint");
        JSONObject file=library.get(parts[4],true);if(file==null)return error(Response.Status.NOT_FOUND,"Unknown video file");EmbeddedSubtitles service=EmbeddedSubtitles.get(context);
        if(parts.length==6&&parts[5].equals("tracks")&&request.getMethod()==Method.GET)return json(Response.Status.OK,service.tracks(file));
        if(parts.length==7){int track=Integer.parseInt(parts[6]);if(track<0)throw new IllegalArgumentException("Invalid subtitle track");
            if(parts[5].equals("extract")&&request.getMethod()==Method.POST)return json(Response.Status.OK,service.start(file,track));
            if(parts[5].equals("track")&&request.getMethod()==Method.GET){File data=service.data(file,track);if(data!=null)return newFixedLengthResponse(Response.Status.OK,"application/json; charset=utf-8",new FileInputStream(data),data.length());return json(Response.Status.ACCEPTED,service.status(file,track));}
        }
        if(parts.length==8&&parts[5].equals("image")&&request.getMethod()==Method.GET){File image=service.image(file,Integer.parseInt(parts[6]),Integer.parseInt(parts[7]));if(image==null)return error(Response.Status.NOT_FOUND,"Subtitle image unavailable");return newFixedLengthResponse(Response.Status.OK,"image/png",new FileInputStream(image),image.length());}
        return error(Response.Status.NOT_FOUND,"Unknown subtitle endpoint");
    }
    private Response dav(Request s) throws Exception {
        String path = s.getUri();
        String[] segments = path.split("/");
        if (path.contains("..") || path.contains("\\") || segments.length > 4) return error(Response.Status.NOT_FOUND, "Unknown path");
        boolean root = path.equals("/dav") || path.equals("/dav/");
        JSONObject file = root || segments.length < 3 ? null : library.get(segments[2], true);
        boolean collection = root || (file != null && segments.length == 3);
        if (!root && file == null) return error(Response.Status.NOT_FOUND, "Unknown file");
        if (!collection && (segments.length != 4 || !segments[3].equals(file.getString("filename")))) return error(Response.Status.NOT_FOUND, "Unknown file");
        if (s.getMethod() == Method.PROPFIND) {
            String depth = s.getHeaders().getOrDefault("depth", "infinity");
            if (!depth.equals("0") && !depth.equals("1")) return error(Response.Status.FORBIDDEN, "Use Depth: 0 or Depth: 1");
            StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><d:multistatus xmlns:d=\"DAV:\">");
            if (collection) {
                xml.append(prop(root ? "/dav/" : "/dav/" + file.getString("id") + "/", root ? "SibiTV" : file.getString("filename"), true, 0, "httpd/unix-directory"));
                if (depth.equals("1")) {
                    if (root) { JSONArray files = library.list(); for (int i = 0; i < files.length(); i++) { JSONObject f = files.getJSONObject(i); xml.append(prop("/dav/" + f.getString("id") + "/", f.getString("filename"), true, 0, "httpd/unix-directory")); } }
                    else xml.append(fileProp(file));
                }
            } else xml.append(fileProp(file));
            Response r = text(Response.Status.MULTI_STATUS, "application/xml; charset=utf-8", xml.append("</d:multistatus>").toString()); r.addHeader("DAV", "1"); return r;
        }
        if (s.getMethod() != Method.GET && s.getMethod() != Method.HEAD) {
            Response r = error(Response.Status.METHOD_NOT_ALLOWED, "WebDAV is read-only"); r.addHeader("Allow", "OPTIONS, GET, HEAD, PROPFIND"); return r;
        }
        if (collection) return error(Response.Status.METHOD_NOT_ALLOWED, "Use PROPFIND to list a collection");
        return stream(s, file);
    }
    private String fileProp(JSONObject f) throws JSONException { return prop(f.getString("streamPath"), f.getString("filename"), false, f.getLong("size"), f.getString("mime")); }
    private static String xml(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;"); }
    private String prop(String href, String name, boolean dir, long length, String mime) {
        return "<d:response><d:href>" + xml(href) + "</d:href><d:propstat><d:prop><d:displayname>" + xml(name) + "</d:displayname><d:resourcetype>" + (dir ? "<d:collection/>" : "") + "</d:resourcetype>" + (!dir && length >= 0 ? "<d:getcontentlength>" + length + "</d:getcontentlength>" : "") + "<d:getcontenttype>" + xml(mime) + "</d:getcontenttype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>";
    }
    private Response stream(Request s, JSONObject file) throws Exception {
        AssetFileDescriptor afd = context.getContentResolver().openAssetFileDescriptor(Uri.parse(file.getString("uri")), "r");
        if (afd == null) throw new FileNotFoundException();
        long length = afd.getLength(); if (length < 0) length = file.getLong("size");
        String rangeHeader = s.getHeaders().get("range");
        ByteRange range;
        try {
            if (length < 0 && rangeHeader != null) throw new IllegalArgumentException();
            range = ByteRange.parse(rangeHeader, length);
        } catch (IllegalArgumentException ex) {
            afd.close(); Response r = error(Response.Status.RANGE_NOT_SATISFIABLE, "Range not satisfiable");
            if (length >= 0) r.addHeader("Content-Range", "bytes */" + length); return r;
        }
        InputStream input;
        try {
            if (s.getMethod() == Method.HEAD) { afd.close(); input = new ByteArrayInputStream(new byte[0]); }
            else { input = afd.createInputStream(); try { skipFully(input, range.start); } catch (Exception ex) { input.close(); throw ex; } }
        } catch (Exception ex) { afd.close(); throw ex; }
        Response.Status status = rangeHeader == null ? Response.Status.OK : Response.Status.PARTIAL_CONTENT;
        Response r = length >= 0 ? newFixedLengthResponse(status, file.getString("mime"), input, range.length()) : newChunkedResponse(status, file.getString("mime"), input);
        r.addHeader("Accept-Ranges", length >= 0 ? "bytes" : "none");
        if (rangeHeader != null) r.addHeader("Content-Range", "bytes " + range.start + "-" + range.end + "/" + length);
        return r;
    }
    static void skipFully(InputStream in, long count) throws IOException {
        while (count > 0) { long skipped = in.skip(count); if (skipped > 0) count -= skipped; else if (in.read() < 0) throw new EOFException(); else count--; }
    }
}
