package app.drift.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class VideoFilesTest {
    @Test public void namesKeepVideoExtensions() {
        assertEquals("Pilot.mkv",VideoFiles.filename("Pilot","file.MKV",""));
        assertEquals("Pilot.webm",VideoFiles.filename("Pilot","opaque","video/webm"));
        assertEquals("Pilot.mp4",VideoFiles.filename("Pilot.MP4","opaque",""));
    }
    @Test public void titlesCannotEscapeTheDownloadsFolder() {
        assertEquals("Part 1.mp4",VideoFiles.filename("../Part:1","opaque",""));
        assertEquals("Video.mp4",VideoFiles.filename("..","opaque",""));
        assertEquals("update.apk.mp4",VideoFiles.filename("update.apk","opaque",""));
        assertTrue(VideoFiles.filename("a".repeat(500),"track.mkv","").length()<=64);
    }
    @Test public void playlistsAreNotSingleVideoFiles() {
        assertTrue(VideoFiles.playlist("/Master.M3U8","video/*"));
        assertTrue(VideoFiles.playlist("/stream","application/dash+xml"));
        assertTrue(VideoFiles.playlist("/stream","application/vnd.apple.mpegurl"));
        assertFalse(VideoFiles.playlist("/tv/Pilot.mkv","video/x-matroska"));
    }
    @Test public void acceptsMillisecondOffsets() {
        assertEquals(20000,VideoFiles.position(20000));
        assertEquals(12345,VideoFiles.position("12345"));
        assertEquals(0,VideoFiles.position(null));
        assertEquals(0,VideoFiles.position(-9));
        assertEquals(0,VideoFiles.position("bad"));
    }
}
