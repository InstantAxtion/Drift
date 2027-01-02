package app.drift.player;

import android.net.Uri;
import androidx.media3.common.C;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class ChapterIndexTest {
    @Test public void namedChaptersInBothContainersSurvivePartialReads()throws Exception{
        for(String ext:List.of("mp4","mkv")){
            var uri=Uri.parse("content://video/clip."+ext);
            var index=new ChapterIndex(()->{});
            var probe=index.probe(uri);
            try(var in=getClass().getResourceAsStream("/chapters/clip."+ext)){
                byte[] bytes=new byte[17];
                int n;
                while((n=in.read(bytes))!=-1&&!probe.feed(bytes,0,n)){}
            }
            var cues=index.get(uri);
            assertEquals(ext,2,cues.size());
            assertEquals(new ChapterIndex.Cue(0,4000,false),cues.get(0));
            assertEquals(56000,cues.get(1).start());
            assertTrue(cues.get(1).credits());
            assertNull(index.probe(uri));
        }
    }
    @Test public void untrustedMetadataAndUnknownStreamsHaveNoSkipButtons(){
        var index=new ChapterIndex(()->fail("Malformed chapter"));
        Uri uri=Uri.parse("https://test.invalid/clip");
        var random=new Random(23);
        for(int i=0;i<300;i++){
            byte[] bytes=new byte[2000];
            random.nextBytes(bytes);
            java.nio.ByteBuffer.wrap(bytes).putInt(0x1a45dfa3);
            index.probe(uri).feed(bytes,0,bytes.length);
        }
        assertTrue(index.get(uri).isEmpty());
    }
    @Test public void retriesAreLimitedToRecoverableErrors(){
        assertTrue(StreamRecovery.temporary(new java.net.SocketTimeoutException()));
        assertTrue(StreamRecovery.temporary(new java.io.EOFException()));
        assertFalse(StreamRecovery.temporary(new java.io.FileNotFoundException()));
        assertFalse(StreamRecovery.temporary(new javax.net.ssl.SSLException("certificate")));
        assertEquals(0,StreamRecovery.delay(1));
        assertEquals(10000,StreamRecovery.delay(8));
        assertEquals(C.TIME_UNSET,StreamRecovery.delay(9));
    }
}
