package com.sibitv.admin;

import android.app.Instrumentation;
import android.os.Bundle;
import android.net.Uri;
import android.graphics.BitmapFactory;
import org.json.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class SubtitleInstrumentation {
    static Bundle run(Instrumentation runner,boolean cleanup){Bundle out=new Bundle();File dir=new File(runner.getTargetContext().getFilesDir(),"subtitle-validation");dir.mkdirs();
        try(Library library=new Library(runner.getTargetContext())){
            String titleId="movie-999999996";
            if(cleanup){library.removeTitle(titleId);File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();out.putString("stream","Subtitle fixture removed");return out;}
            library.removeTitle(titleId);
            File sparse=new File(dir,"seek-test.bin");try(RandomAccessFile seek=new RandomAccessFile(sparse,"rw")){long offset=5L*1024*1024*1024;seek.setLength(offset+32);seek.seek(7+offset);seek.write(new byte[]{41,42,43});SeekableExtractorInput input=new SeekableExtractorInput(seek.getChannel(),7,offset+3);input.skipFully(Integer.MAX_VALUE);input.skipFully(Integer.MAX_VALUE);input.skipFully((int)(offset-2L*Integer.MAX_VALUE));byte[] b=new byte[2];input.peekFully(b,0,2);require(b[0]==41&&b[1]==42&&input.getPosition()==offset,"5 GB skip, SAF base offset and independent peek");input.resetPeekPosition();input.readFully(b,0,2);require(b[0]==41&&b[1]==42,"Read after peek");input.skipFully(1);require(!input.readFully(b,0,1,true),"Clean EOF");}finally{sparse.delete();}
            for(String name:new String[]{"embedded-fixture.mkv","persian.srt","english.ass"})try(InputStream in=runner.getContext().getAssets().open("subtitles/"+name);OutputStream target=new FileOutputStream(new File(dir,name))){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)target.write(b,0,n);}
            library.saveTitle(999999996,"MOVIE",new JSONObject().put("title","Subtitle validation").put("releaseDate","2026").put("overview","Test-only MKV with Persian SRT, English ASS and PGS bitmap subtitles."),null);
            String id=library.add(Uri.fromFile(new File(dir,"embedded-fixture.mkv")));library.attach(id,titleId,1,1,true,"MOVIE","Subtitle validation");
            for(String name:new String[]{"persian.srt","english.ass"}){String sub=library.add(Uri.fromFile(new File(dir,name)));library.attach(sub,titleId,1,1,true,"MOVIE","Subtitle validation");library.update(sub,new JSONObject().put("subtitleFor",id),false);}
            JSONObject file=library.get(id,true);EmbeddedSubtitles service=EmbeddedSubtitles.get(runner.getTargetContext());JSONObject manifest=service.tracks(file);JSONArray tracks=manifest.getJSONArray("tracks");require(tracks.length()==3,"Three MKV subtitle tracks discovered");JSONObject datasets=new JSONObject(),images=new JSONObject();int text=0,bitmap=0;
            for(int i=0;i<tracks.length();i++){JSONObject track=tracks.getJSONObject(i);require(track.getBoolean("supported"),"Track supported: "+track);int number=track.getInt("id");service.start(file,number);long deadline=System.currentTimeMillis()+30000;
                while(service.data(file,number)==null&&System.currentTimeMillis()<deadline){JSONObject status=service.status(file,number);require(!status.optString("status").equals("error"),"Extraction failed: "+status);Thread.sleep(50);}
                File data=service.data(file,number);require(data!=null,"Extraction completes");String json=new String(java.nio.file.Files.readAllBytes(data.toPath()),StandardCharsets.UTF_8);JSONObject result=new JSONObject(json);datasets.put(String.valueOf(number),result);JSONArray events=result.getJSONArray("events");require(events.length()>0,"Subtitle cues exist");
                if(track.optString("label").contains("Persian")){require(json.contains("سلام"),"Persian UTF8 retained");require(Math.abs(events.getJSONObject(0).getDouble("start")-1)<.1,"SRT timestamp retained");text++;}
                if(track.optString("label").contains("ASS")){require(json.contains("Inside MKV, ASS sample")&&json.contains("Second line"),"ASS text, comma and newline retained");text++;}
                for(int j=0;j<events.length();j++){JSONArray cues=events.getJSONObject(j).getJSONArray("cues");for(int k=0;k<cues.length();k++){JSONObject cue=cues.getJSONObject(k);if(cue.has("image")){String path=cue.getString("image");int frame=Integer.parseInt(path.substring(path.lastIndexOf('/')+1));File png=service.image(file,number,frame);require(png!=null&&BitmapFactory.decodeFile(png.getPath())!=null,"PGS converted to a valid bitmap");images.put(path,android.util.Base64.encodeToString(java.nio.file.Files.readAllBytes(png.toPath()),android.util.Base64.NO_WRAP));bitmap++;}}}
            }
            require(text==2&&bitmap>0,"Text and PGS bitmap subtitles extracted");
            MediaServer server=new MediaServer(runner.getTargetContext());try{server.start();HttpURLConnection font=(HttpURLConnection)new URL("http://127.0.0.1:8191/fonts/Vazirmatn.ttf").openConnection();require(font.getResponseCode()==200&&font.getContentType().startsWith("font/ttf"),"Bundled Vazirmatn font served offline");font.disconnect();HttpURLConnection unauth=(HttpURLConnection)new URL("http://127.0.0.1:8191/api/v1/subtitles/"+id+"/tracks").openConnection();require(unauth.getResponseCode()==401,"Subtitle API is authenticated");unauth.disconnect();
                HttpURLConnection request=(HttpURLConnection)new URL("http://127.0.0.1:8191/api/v1/subtitles/"+id+"/track/"+tracks.getJSONObject(0).getInt("id")).openConnection();request.setRequestProperty("Authorization","Bearer "+Credentials.get(runner.getTargetContext(),"tvPassword"));require(request.getResponseCode()==200,"TV can read extracted cues");try(InputStream in=request.getInputStream()){String data=new String(in.readAllBytes(),StandardCharsets.UTF_8);require(!data.contains("file:/")&&!data.contains("content://"),"No private SAF URI exposed");}request.disconnect();
            }finally{server.stop();}
            JSONObject export=new JSONObject().put("manifest",manifest).put("datasets",datasets).put("images",images);out.putString("stream","PASS: MKV embedded SRT/ASS/PGS, Unicode/timing/bitmap, subtitle API auth and URI privacy\nSUBTITLE_EXPORT:"+export);
        }catch(Throwable e){out.putString("stream","FAIL: "+e);android.util.Log.e("SibiTVSubtitleTest","Subtitle validation failed",e);}
        return out;
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
