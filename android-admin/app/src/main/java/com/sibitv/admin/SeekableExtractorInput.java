package com.sibitv.admin;

import androidx.media3.extractor.ExtractorInput;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/** SAF-backed extractor input: discarding video/audio seeks past bytes instead of reading them. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class SeekableExtractorInput implements ExtractorInput {
    private final FileChannel channel;private final long base,length;private long position,peek;
    SeekableExtractorInput(FileChannel channel,long base,long length){this.channel=channel;this.base=base;this.length=length;}
    void position(long value)throws IOException{if(value<0||length>=0&&value>length)throw new EOFException();position=peek=value;}
    private int at(long offset,byte[] data,int start,int size)throws IOException{if(size==0)return 0;if(length>=0){if(offset>=length)return -1;size=(int)Math.min(size,length-offset);}return channel.read(ByteBuffer.wrap(data,start,size),base+offset);}
    @Override public int read(byte[] b,int o,int n)throws IOException{int count=at(position,b,o,n);if(count>0){position+=count;peek=position;}return count;}
    @Override public boolean readFully(byte[] b,int o,int n,boolean allowEnd)throws IOException{int total=0;while(total<n){int c=read(b,o+total,n-total);if(c<0){if(total==0&&allowEnd)return false;throw new EOFException();}total+=c;}return true;}
    @Override public void readFully(byte[] b,int o,int n)throws IOException{readFully(b,o,n,false);}
    @Override public int skip(int n)throws IOException{int count=length<0?n:(int)Math.min(n,Math.max(0,length-position));position+=count;peek=position;return count;}
    @Override public boolean skipFully(int n,boolean allowEnd)throws IOException{if(length>=0&&position+n>length){if(position==length&&allowEnd)return false;throw new EOFException();}position+=n;peek=position;return true;}
    @Override public void skipFully(int n)throws IOException{skipFully(n,false);}
    @Override public int peek(byte[] b,int o,int n)throws IOException{int count=at(peek,b,o,n);if(count>0)peek+=count;return count;}
    @Override public boolean peekFully(byte[] b,int o,int n,boolean allowEnd)throws IOException{int total=0;while(total<n){int c=peek(b,o+total,n-total);if(c<0){if(total==0&&allowEnd)return false;throw new EOFException();}total+=c;}return true;}
    @Override public void peekFully(byte[] b,int o,int n)throws IOException{peekFully(b,o,n,false);}
    @Override public boolean advancePeekPosition(int n,boolean allowEnd)throws IOException{if(length>=0&&peek+n>length){if(peek==length&&allowEnd)return false;throw new EOFException();}peek+=n;return true;}
    @Override public void advancePeekPosition(int n)throws IOException{advancePeekPosition(n,false);}
    @Override public void resetPeekPosition(){peek=position;}
    @Override public long getPeekPosition(){return peek;}
    @Override public long getPosition(){return position;}
    @Override public long getLength(){return length;}
    @Override public <E extends Throwable>void setRetryPosition(long value,E error)throws E{position=peek=value;throw error;}
}
