package com.sibitv.admin;

import android.app.Instrumentation;
import android.app.Activity;
import android.os.Bundle;
import android.net.Uri;
import org.json.JSONObject;
import java.io.*;

/** Seeds a test-only playable title for device UI validation; cleanup removes it. */
public final class WatchPlaybackInstrumentation extends Instrumentation {
    static Bundle artworkData(Instrumentation runner){Bundle result=new Bundle();try{org.json.JSONObject json=new org.json.JSONObject();for(String item:new String[]{"438631","1396"}){File file=new File(runner.getTargetContext().getExternalFilesDir("validation-art"),item+"-backdrop.jpg");if(file.isFile()&&file.length()<300000)json.put(item,android.util.Base64.encodeToString(java.nio.file.Files.readAllBytes(file.toPath()),android.util.Base64.NO_WRAP));}result.putString("stream",json.toString());}catch(Exception e){result.putString("stream","FAIL: "+e);}return result;}
    static Bundle artwork(Instrumentation runner){Bundle result=new Bundle();int count=0;File dir=runner.getTargetContext().getExternalFilesDir("validation-art");dir.mkdirs();
        for(String[] item:new String[][]{{"438631","/jYEW5xZkZk2WTrdbMGAPFuBqbDc.jpg"},{"329865","/8MUZz7oPXQftFTslZpRP3CVMOoq.jpg"},{"414906","/rvtdN5XkWAfGX6xDuPL6yYS2seK.jpg"},{"157336","/8sNiAPPYU14PUepFNeSNGUTiHW.jpg"},{"335984","/gNdLJU9TxrpGx4dkZidjys3fyy0.jpg"},{"286217","/lzMS0CI3FLQYC5EgJoWeIaEt0lm.jpg"},{"1396","/tsRy63Mu5cu8etL1X7ZLyf7UP1M.jpg"},{"100088","/lY2DhbA7Hy44fAKddr06UrXWWaQ.jpg"},{"1399","/zZqpAXxVSBtxV9qPBcscfXBcL2w.jpg"},{"66732","/9P4IIMYY3HifqeruZq0ZZ9g7YUi.jpg"}}){File cached=new File(new File(runner.getTargetContext().getFilesDir(),"images"),(Long.parseLong(item[0])>100000?"movie-":"series-")+item[0]+"-backdrop.jpg");if(cached.isFile())try{java.nio.file.Files.copy(cached.toPath(),new File(dir,item[0]+"-backdrop.jpg").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);count++;continue;}catch(Exception ignored){}for(String base:new String[]{Tmdb.PROXY,"https://image.tmdb.org"}){java.net.HttpURLConnection c=null;try{c=(java.net.HttpURLConnection)new java.net.URL(base+"/t/p/w1280"+item[1]).openConnection();c.setConnectTimeout(3500);c.setReadTimeout(5000);if(c.getResponseCode()!=200)continue;try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(new File(dir,item[0]+"-backdrop.jpg"))){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}count++;break;}catch(Exception ignored){}finally{if(c!=null)c.disconnect();}}}
        result.putString("stream","Artwork exported: "+count);return result;
    }
    static Bundle seed(Instrumentation runner,boolean cleanup){Bundle result=new Bundle();
        try(Library library=new Library(runner.getTargetContext())){
            String title="movie-999999997";File file=new File(runner.getTargetContext().getFilesDir(),"watch-ui-fixture.mp4");
            if(cleanup){JSONObject saved=library.title(title,false);String progress=saved==null?"none":saved.getJSONArray("files").toString();library.removeTitle(title);file.delete();result.putString("stream","Playback fixture removed; recorded state: "+progress);}
            else {
                try(InputStream in=runner.getContext().getAssets().open("watch-fixture.mp4");OutputStream out=new FileOutputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
                library.saveTitle(999999997,"MOVIE",new JSONObject().put("title","Playback test").put("releaseDate","2026").put("overview","Test-only H.264 / AAC clip, 20 seconds."),null);
                String id=library.add(Uri.fromFile(file));library.attach(id,title,1,1,true,"MOVIE","Playback test");result.putString("stream","Playback fixture ready");
            }

        }catch(Exception e){result.putString("stream","FAIL: "+e);}
        return result;
    }
}
