package app.drift.player;

import android.content.Intent;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class PlaybackResultTest {
    @Test public void handoffAcceptsStremioStartFromAndRecognizesExplicitRequests() {
        Intent input=new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.org/episode.mp4"),"video/*")
                .putExtra("startfrom",41_232);
        assertFalse(PlaybackResult.requested(input,null));
        assertTrue(PlaybackResult.requested(input,"com.stremio.one"));
        assertTrue(PlaybackResult.requested(input.putExtra("return_result",true),null));
        assertEquals(41_232,Source.read(RuntimeEnvironment.getApplication(),input).position);
        assertEquals(0,Source.read(RuntimeEnvironment.getApplication(),input.putExtra("position",0)).position);
    }
    @Test public void marksCompletionWhenLeavingCreditsButKeepsExactPosition() {
        Intent exit=PlaybackResult.create(900_000,1_000_000,Player.STATE_READY,true,true);
        assertEquals("playback_completion",exit.getStringExtra("end_by"));
        assertEquals(900_000L,exit.getLongExtra("extra_position",-1));
        assertEquals(1_000_000L,exit.getLongExtra("extra_duration",-1));
        assertEquals(900_000,exit.getIntExtra("position",-1));
        assertEquals(1_000_000,exit.getIntExtra("duration",-1));
        assertNull(exit.getData());
        assertEquals("user",PlaybackResult.create(899_999,1_000_000,Player.STATE_READY,true,true).getStringExtra("end_by"));
    }
    @Test public void stremioCreditsStartAtExactlyNinetyPercentOnlyOnExit(){
        for(String caller:new String[]{"com.stremio.one","com.stremio.stremio"}){
            for(long position:new long[]{1,500_000,700_000,700_001,830_000,899_999,900_000,900_001,999_999}){
                Intent result=PlaybackResult.create(position,1_000_000,Player.STATE_READY,true,true,caller);
                assertEquals(position>=900_000?"playback_completion":"user",result.getStringExtra("end_by"));
                assertEquals(position,result.getLongExtra("extra_position",-1));
            }
            assertEquals("user",PlaybackResult.create(900,1001,Player.STATE_READY,true,true,caller).getStringExtra("end_by"));
            assertEquals("playback_completion",PlaybackResult.create(901,1001,Player.STATE_READY,true,true,caller).getStringExtra("end_by"));
            assertEquals("user",PlaybackResult.create(950,1000,Player.STATE_READY,true,false,caller).getStringExtra("end_by"));
            assertEquals("user",PlaybackResult.create(950,1000,Player.STATE_READY,false,true,caller).getStringExtra("end_by"));
            assertEquals("user",PlaybackResult.create(950,1000,Player.STATE_IDLE,true,true,caller).getStringExtra("end_by"));
        }
    }
    @Test public void unfinishedLiveAndFailedPlaybackNeverClaimCompletion() {
        for(Intent result:new Intent[]{
                PlaybackResult.create(900,1000,Player.STATE_READY,true,false),
                PlaybackResult.create(900,1000,Player.STATE_READY,false,true),
                PlaybackResult.create(900,1000,Player.STATE_IDLE,true,true),
                PlaybackResult.create(900,1000,Player.STATE_BUFFERING,true,true),
                PlaybackResult.create(900,1000,Player.STATE_ENDED,false,true),
                PlaybackResult.create(900,C.TIME_UNSET,Player.STATE_READY,true,true)})
            assertEquals("user",result.getStringExtra("end_by"));
    }
    @Test public void endOfStreamNormalizesClocksAndSupportsUnknownDuration(){
        Intent known=PlaybackResult.create(999,1000,Player.STATE_ENDED,true,true);
        assertEquals(1000L,known.getLongExtra("extra_position",-1));
        Intent unknown=PlaybackResult.create(123,C.TIME_UNSET,Player.STATE_ENDED,true,true);
        assertEquals("playback_completion",unknown.getStringExtra("end_by"));
        assertEquals(0L,unknown.getLongExtra("extra_duration",-1));
        assertEquals(123,unknown.getIntExtra("position",-1));
        Intent stremio=PlaybackResult.create(123,C.TIME_UNSET,Player.STATE_ENDED,true,true,"com.stremio.one");
        assertEquals(123,stremio.getLongExtra("extra_duration",-1));
        assertEquals(123,stremio.getLongExtra("extra_position",-1));
        Intent early=PlaybackResult.create(123,C.TIME_UNSET,Player.STATE_READY,true,true,"com.stremio.one");
        assertEquals(0,early.getLongExtra("extra_duration",-1));
        assertEquals("user",early.getStringExtra("end_by"));
    }

    @Test public void onlyKnownBrokenStremioVersionSkipsPartialResult(){
        var app=RuntimeEnvironment.getApplication();
        var pkg=new android.content.pm.PackageInfo();
        pkg.packageName="com.stremio.one";
        pkg.versionName="2.3.2";
        shadowOf(app.getPackageManager()).installPackage(pkg);
        assertFalse(PlaybackResult.canDeliver(app,pkg.packageName,
                PlaybackResult.create(89_999,100_000,Player.STATE_READY,true,true,pkg.packageName)));
        assertTrue(PlaybackResult.canDeliver(app,pkg.packageName,
                PlaybackResult.create(90_000,100_000,Player.STATE_READY,true,true,pkg.packageName)));
        Intent partial=PlaybackResult.create(45_000,100_000,Player.STATE_READY,true,true);
        assertFalse(PlaybackResult.canDeliver(app,pkg.packageName,partial));
        assertTrue(PlaybackResult.canDeliver(app,null,partial));
        assertTrue(PlaybackResult.canDeliver(app,"another.caller",partial));
        for(int state:new int[]{Player.STATE_READY,Player.STATE_ENDED}){
            Intent complete=PlaybackResult.create(95_000,100_000,state,true,true);
            assertTrue(PlaybackResult.canDeliver(app,pkg.packageName,complete));
        }
        pkg.versionName="3.0.0";
        shadowOf(app.getPackageManager()).installPackage(pkg);
        assertTrue(PlaybackResult.canDeliver(app,pkg.packageName,partial));
    }
}
