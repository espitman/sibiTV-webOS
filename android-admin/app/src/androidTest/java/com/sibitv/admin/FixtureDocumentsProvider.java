package com.sibitv.admin;

import android.database.*;
import android.os.*;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;

/** Test-APK-only SAF provider. It exposes generated fixtures, never device storage. */
public final class FixtureDocumentsProvider extends ContentProvider {
    private static final String[] COLUMNS={"document_id","_display_name","mime_type","_size","flags"};
    @Override public boolean onCreate(){return true;}
    private void add(MatrixCursor c,String id){
        boolean directory=id.equals("root")||id.equals("season")||id.equals("five")||id.equals("one");
        String name=id.startsWith("scan-")?id+".mp4":id.equals("large")?"large.mp4":id.equals("root")?"Fixture":id.equals("season")?"Season 1":id.equals("video")?"Show.S01E02 & seek.mp4":id.equals("subtitle")?"Show.S01E02.srt":"notes.txt";
        c.addRow(new Object[]{id,name,directory?"vnd.android.document/directory":(id.equals("video")||id.equals("large")||id.startsWith("scan-"))?"video/mp4":id.equals("subtitle")?"application/x-subrip":"text/plain",directory?0:id.equals("large")?5000000000L:36,0});
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        MatrixCursor c=new MatrixCursor(COLUMNS);String id=DocumentsContract.getDocumentId(uri);
        if(uri.getLastPathSegment().equals("children")){if(id.equals("root")){add(c,"season");add(c,"notes");}if(id.equals("season")){add(c,"video");add(c,"subtitle");}if(id.equals("five"))for(int i=0;i<5;i++)add(c,"scan-"+i);if(id.equals("one"))add(c,"scan-only");}
        else add(c,id);return c;
    }
    @Override public String getType(Uri uri){return (DocumentsContract.getDocumentId(uri).equals("video")||DocumentsContract.getDocumentId(uri).equals("large")||DocumentsContract.getDocumentId(uri).startsWith("scan-"))?"video/mp4":"application/x-subrip";}
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] args){if(DocumentsContract.getDocumentId(uri).equals("large")){new File(getContext().getCacheDir(),"large-fixture").delete();return 1;}throw new UnsupportedOperationException();}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        String id=DocumentsContract.getDocumentId(uri);
        if(id.equals("large")&&mode.equals("r")){File large=new File(getContext().getCacheDir(),"large-fixture");try(RandomAccessFile out=new RandomAccessFile(large,"rw")){out.setLength(5000000000L);out.seek(4999999995L);out.write("LARGE".getBytes(java.nio.charset.StandardCharsets.UTF_8));}catch(IOException e){throw new FileNotFoundException();}return ParcelFileDescriptor.open(large,ParcelFileDescriptor.MODE_READ_ONLY);}
        if(!mode.equals("r")||(!id.equals("video")&&!id.equals("subtitle")))throw new FileNotFoundException();
        File file=new File(getContext().getCacheDir(),"stream-fixture");
        try(FileOutputStream out=new FileOutputStream(file)){out.write("0123456789abcdefghijklmnopqrstuvwxyz".getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        catch(IOException e){throw new FileNotFoundException(e.getMessage());}
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
