package com.sibitv.admin;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.DocumentsContract;
import androidx.media3.common.*;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.extractor.*;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.extractor.text.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Extracts subtitle cues on the phone. No video transcoding or copying of the MKV is needed. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class EmbeddedSubtitles {
    private static EmbeddedSubtitles instance;
    static synchronized EmbeddedSubtitles get(Context c){if(instance==null)instance=new EmbeddedSubtitles(c.getApplicationContext());return instance;}
    private final Context context;private final File cache;
    private final ExecutorService workers=new ThreadPoolExecutor(1,2,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8));
    private final Map<String,Job> jobs=new ConcurrentHashMap<>();
    private static final long MAX_CACHE=256L*1024*1024;
    private static final class Job{volatile String state="processing",error="";volatile int progress;}
    private EmbeddedSubtitles(Context c){context=c;cache=new File(c.getCacheDir(),"embedded-subtitles-v1");cache.mkdirs();}
    private File folder(JSONObject file)throws Exception{
        long modified=0;Uri uri=Uri.parse(file.getString("uri"));
        try(Cursor row=context.getContentResolver().query(uri,new String[]{DocumentsContract.Document.COLUMN_LAST_MODIFIED},null,null,null)){if(row!=null&&row.moveToFirst())modified=row.getLong(0);}catch(Exception ignored){}
        String key=file.getString("id")+":"+file.optLong("size")+":"+modified;
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format(Locale.ROOT,"%02x",b));File dir=new File(cache,hex.toString());dir.mkdirs();dir.setLastModified(System.currentTimeMillis());return dir;
    }
    JSONObject tracks(JSONObject file)throws Exception{
        if(!file.optString("filename").toLowerCase(Locale.ROOT).endsWith(".mkv")&&!file.optString("filename").toLowerCase(Locale.ROOT).endsWith(".webm"))return new JSONObject().put("tracks",new JSONArray());
        File dir=folder(file),manifest=new File(dir,"tracks.json");if(manifest.isFile())return new JSONObject(read(manifest));
        Scan scan=new Scan(file,dir,-1,true,null);scan.run();JSONObject result=new JSONObject().put("tracks",scan.tracks);write(manifest,result.toString());return result;
    }
    synchronized JSONObject start(JSONObject file,int track)throws Exception{
        boolean supported=false;JSONArray tracks=tracks(file).getJSONArray("tracks");for(int i=0;i<tracks.length();i++)if(tracks.getJSONObject(i).getInt("id")==track&&tracks.getJSONObject(i).optBoolean("supported"))supported=true;
        if(!supported)throw new IllegalArgumentException("This subtitle track is not supported");
        File dir=folder(file),target=new File(dir,track+".json");if(target.isFile())return new JSONObject().put("status","ready");String key=dir.getName()+":"+track;Job old=jobs.get(key);if(old!=null&&old.state.equals("processing"))return status(file,track);
        Job job=new Job();jobs.put(key,job);
        try{workers.execute(()->{try{new Scan(file,dir,track,false,job).run();job.progress=100;job.state="ready";prune(dir);}catch(Exception e){android.util.Log.e("SibiTVSubtitles","Extraction failed",e);job.error="Could not extract this subtitle track. Check folder access or try another track.";job.state="error";}});}catch(RejectedExecutionException e){jobs.remove(key);throw new IllegalArgumentException("Subtitle extraction is busy. Try again shortly.");}
        return new JSONObject().put("status","processing").put("progress",0);
    }
    JSONObject status(JSONObject file,int track)throws Exception{File dir=folder(file);if(new File(dir,track+".json").isFile())return new JSONObject().put("status","ready");Job job=jobs.get(dir.getName()+":"+track);return new JSONObject().put("status",job==null?"idle":job.state).put("progress",job==null?0:job.progress).put("error",job==null?"":job.error);}
    File data(JSONObject file,int track)throws Exception{File data=new File(folder(file),track+".json");return data.isFile()?data:null;}
    File image(JSONObject file,int track,int frame)throws Exception{if(track<0||frame<0)return null;File image=new File(folder(file),track+"-"+frame+".png");return image.isFile()?image:null;}
    private static String read(File f)throws IOException{return new String(java.nio.file.Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    private static void write(File target,String text)throws IOException{File tmp=new File(target.getParentFile(),target.getName()+".part");try(OutputStream out=new FileOutputStream(tmp)){out.write(text.getBytes(StandardCharsets.UTF_8));}if(!tmp.renameTo(target)){tmp.delete();throw new IOException("Could not cache subtitles");}}
    private void prune(File active){File[] dirs=cache.listFiles();if(dirs==null)return;Arrays.sort(dirs,Comparator.comparingLong(File::lastModified));long total=0;for(File d:dirs)total+=bytes(d);for(File d:dirs)if(total>MAX_CACHE&&!d.equals(active)){long size=bytes(d);delete(d);total-=size;}}
    private static long bytes(File file){if(file.isFile())return file.length();long sum=0;File[] children=file.listFiles();if(children!=null)for(File f:children)sum+=bytes(f);return sum;}
    private static void delete(File f){File[] children=f.listFiles();if(children!=null)for(File child:children)delete(child);f.delete();}
    private final class Scan implements ExtractorOutput{
        final JSONObject file;final File dir;final int selected;final boolean metadataOnly;final Job job;final JSONArray tracks=new JSONArray(),events=new JSONArray();final DefaultSubtitleParserFactory parsers=new DefaultSubtitleParserFactory();boolean ended,seenSelected;int images;long pngBytes;Format selectedFormat;
        Scan(JSONObject file,File dir,int selected,boolean metadataOnly,Job job){this.file=file;this.dir=dir;this.selected=selected;this.metadataOnly=metadataOnly;this.job=job;}
        void run()throws Exception{
            int flags=MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES|(metadataOnly?MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA:0);
            MatroskaExtractor extractor=new MatroskaExtractor(metadataOnly?SubtitleParser.Factory.UNSUPPORTED:new SubtitleParser.Factory(){public boolean supportsFormat(Format f){return String.valueOf(selected).equals(f.id)&&parsers.supportsFormat(f);}public int getCueReplacementBehavior(Format f){return parsers.getCueReplacementBehavior(f);}public SubtitleParser create(Format f){return parsers.create(f);}},flags);extractor.init(this);
            try(AssetFileDescriptor afd=context.getContentResolver().openAssetFileDescriptor(Uri.parse(file.getString("uri")),"r")){
                if(afd==null)throw new FileNotFoundException();try(FileInputStream stream=afd.createInputStream()){
                    long length=afd.getLength();if(length<0)length=file.optLong("size",-1);
                    ExtractorInput input;SeekableExtractorInput seekable=null;
                    try{FileChannel channel=stream.getChannel();channel.position();if(length<0)length=channel.size()-afd.getStartOffset();seekable=new SeekableExtractorInput(channel,afd.getStartOffset(),length);input=seekable;}
                    catch(IOException e){input=new DefaultExtractorInput(stream::read,0,length);}
                    PositionHolder seek=new PositionHolder();long started=System.currentTimeMillis();
                    while(true){if(Thread.currentThread().isInterrupted()||System.currentTimeMillis()-started>180000)throw new InterruptedIOException("Subtitle extraction timed out");int result=extractor.read(input,seek);if(metadataOnly&&ended)break;if(result==Extractor.RESULT_END_OF_INPUT)break;if(result==Extractor.RESULT_SEEK){if(seekable==null)throw new IOException("This provider does not support seeking");seekable.position(seek.position);}
                        if(job!=null&&length>0)job.progress=(int)Math.min(99,100*input.getPosition()/length);if(metadataOnly&&input.getPosition()>32*1024*1024)throw new IOException("Subtitle headers not found");
                    }
                }
            }finally{extractor.release();}
            if(!metadataOnly){if(!seenSelected)throw new IOException("Subtitle track unavailable");
                for(int i=0;i<events.length();i++){JSONObject event=events.getJSONObject(i);if(event.optDouble("end",-1)<event.getDouble("start")){double next=i+1<events.length()?events.getJSONObject(i+1).getDouble("start"):event.getDouble("start")+8;event.put("end",Math.max(event.getDouble("start"),next));}}
                JSONObject result=new JSONObject().put("status","ready").put("events",events);String text=result.toString();if(text.length()>16*1024*1024)throw new IOException("Subtitle track is too large");write(new File(dir,selected+".json"),text);
            }
        }
        @Override public TrackOutput track(int id,int type){return new Output(id,type);}
        @Override public void endTracks(){ended=true;}
        @Override public void seekMap(SeekMap map){}
        final class Output implements TrackOutput{
            final int id,type;Format format;final ByteArrayOutputStream pending=new ByteArrayOutputStream();final byte[] scratch=new byte[8192];
            Output(int id,int type){this.id=id;this.type=type;}
            boolean capture(){return !metadataOnly&&id==selected&&type==C.TRACK_TYPE_TEXT;}
            @Override public void format(Format f){format=f;if(metadataOnly&&type==C.TRACK_TYPE_TEXT)try{tracks.put(new JSONObject().put("id",id).put("label",f.label==null?"":f.label).put("language",f.language==null?"und":f.language).put("mime",f.sampleMimeType==null?"":f.sampleMimeType).put("default",(f.selectionFlags&C.SELECTION_FLAG_DEFAULT)!=0).put("forced",(f.selectionFlags&C.SELECTION_FLAG_FORCED)!=0).put("supported",parsers.supportsFormat(f)));}catch(JSONException e){throw new IllegalStateException(e);}if(capture()){seenSelected=true;selectedFormat=f;}}
            @Override public int sampleData(DataReader input,int length,boolean allowEnd,int part)throws IOException{
                if(!capture()&&input instanceof ExtractorInput){return ((ExtractorInput)input).skipFully(length,allowEnd)?length:-1;}
                int total=0;while(total<length){int n=input.read(scratch,0,Math.min(scratch.length,length-total));if(n<0){if(total==0&&allowEnd)return -1;throw new EOFException();}if(capture()){pending.write(scratch,0,n);if(pending.size()>16*1024*1024)throw new IOException("Subtitle sample too large");}total+=n;}return total;
            }
            @Override public void sampleData(ParsableByteArray data,int length,int part){if(capture()){if(pending.size()+length>16*1024*1024)throw new IllegalArgumentException("Subtitle sample too large");pending.write(data.getData(),data.getPosition(),length);}data.skipBytes(length);}
            @Override public void sampleMetadata(long timeUs,int flags,int size,int offset,CryptoData crypto){if(!capture())return;if(crypto!=null)throw new IllegalArgumentException("Encrypted subtitle track");try{byte[] data=pending.toByteArray();if(size<0||offset<0||size+offset>data.length)throw new IOException("Invalid subtitle sample");CuesWithTiming decoded=new CueDecoder().decode(timeUs,data,data.length-offset-size,size);JSONObject event=new JSONObject().put("start",Math.max(0,decoded.startTimeUs/1000000d)).put("end",decoded.durationUs==C.TIME_UNSET?-1:Math.max(0,decoded.endTimeUs/1000000d));JSONArray cues=new JSONArray();for(Cue cue:decoded.cues){JSONObject item=new JSONObject();if(cue.text!=null)item.put("text",cue.text.toString());else if(cue.bitmap!=null){if(images>=10000)throw new IOException("Too many subtitle images");File png=new File(dir,selected+"-"+images+".png");try(OutputStream out=new FileOutputStream(png)){cue.bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}pngBytes+=png.length();if(pngBytes>128L*1024*1024)throw new IOException("Subtitle images too large");item.put("image","/api/v1/subtitles/"+file.getString("id")+"/image/"+selected+"/"+images++).put("position",finite(cue.position,.5)).put("line",finite(cue.line,.8)).put("width",finite(cue.size,.8)).put("height",finite(cue.bitmapHeight,.15)).put("positionAnchor",cue.positionAnchor).put("lineAnchor",cue.lineAnchor);}else continue;cues.put(item);}event.put("cues",cues);events.put(event);if(events.length()>100000)throw new IOException("Too many subtitle cues");pending.reset();if(offset>0)pending.write(data,data.length-offset,offset);}catch(Exception e){throw new IllegalStateException("Could not decode subtitle cues",e);}}
        }
    }
    private static double finite(float value,double fallback){return value>=0&&value<=1?value:fallback;}
}
