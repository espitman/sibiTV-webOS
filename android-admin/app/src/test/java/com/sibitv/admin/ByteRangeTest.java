package com.sibitv.admin;
import org.junit.Test;
import static org.junit.Assert.*;
public class ByteRangeTest {
    private void range(String input, long size, long start, long end) {
        ByteRange r=ByteRange.parse(input,size); assertEquals(start,r.start); assertEquals(end,r.end); assertEquals(end-start+1,r.length());
    }
    @Test public void supportsFullOpenEndedSuffixAndClampedRanges() {
        range(null,100,0,99); range("bytes=10-20",100,10,20); range("bytes=10-",100,10,99);
        range("bytes=-10",100,90,99); range("bytes=-500",100,0,99); range("bytes=20-900",100,20,99);
        range("bytes=4000000000-",5000000000L,4000000000L,4999999999L);
    }
    @Test public void rejectsMalformedUnsatisfiableAndMultipleRanges() {
        for(String s:new String[]{"bytes=100-","bytes=20-10","bytes=-0","bytes=0-1,4-5","items=0-1","bytes=abc-","bytes=1-2-3","bytes=-","bytes=999999999999999999999-"}) {
            try { ByteRange.parse(s,100); fail(s); } catch(IllegalArgumentException expected) {}
        }
        try { ByteRange.parse("bytes=0-",0); fail(); } catch(IllegalArgumentException expected) {}
        assertEquals(0,ByteRange.parse(null,0).length());
    }
}
