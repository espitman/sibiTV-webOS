package com.sibitv.admin;
import org.junit.Test;
import static org.junit.Assert.*;
public class EpisodeMatcherTest {
    @Test public void recognizesConventionalEpisodeNamesAndSpecials() {
        assertArrayEquals(new int[]{1,2},EpisodeMatcher.match("Show.S01E02.1080p.mkv"));
        assertArrayEquals(new int[]{2,12},EpisodeMatcher.match("Show - 2x12.mp4"));
        assertArrayEquals(new int[]{0,1},EpisodeMatcher.match("Specials/Show.s00e01.srt"));
    }
    @Test public void doesNotGuessFromReleaseYearsOrResolution() {
        assertNull(EpisodeMatcher.match("Movie.2024.1080p.mkv"));
        assertNull(EpisodeMatcher.match("Show.02.mkv"));
        assertNull(EpisodeMatcher.match("Show.S01E01E02.mkv"));
        assertNull(EpisodeMatcher.match("Show.S01E01-E03.mkv"));
    }
}
