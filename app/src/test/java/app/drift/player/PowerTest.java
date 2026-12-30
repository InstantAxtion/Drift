package app.drift.player;

import android.app.Application;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.*;
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class PowerTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final Source source=new Source(Uri.parse("https://example.org/show/S1E4?token=one"),
            "North Shore S01E04","video/*",0);

    @Test public void twelveMinutesOfProgressRemainRecoverableWithoutRewritingHistory(){
        SharedPreferences prefs=app.getSharedPreferences("watch",0);
        AtomicInteger writes=new AtomicInteger();
        SharedPreferences.OnSharedPreferenceChangeListener observer=(p,k)->{
            if(k!=null&&k.startsWith("at."))writes.incrementAndGet();
        };
        prefs.registerOnSharedPreferenceChangeListener(observer);
        WatchHistory history=new WatchHistory(app);
        long duration=2_007_000;
        history.save(source,0,duration);
        writes.set(0);
        for(int i=1;i<=360;i++)history.save(source,i*2000L,duration);
        int full=writes.get();
        assertEquals(360,full);
        history.save(source,0,duration);
        writes.set(0);
        for(int i=1;i<=360;i++)history.playing(source,i*2000L,duration);
        System.out.println("Full bookmark changes during 360 ticks: "+full+" vs "+writes.get());
        assertEquals(0,writes.get());
        WatchHistory cold=new WatchHistory(app);
        assertEquals(720_000,cold.last().source.position);
        assertEquals(720_000,cold.restore(source).position);
        history.save(source,720_397,duration);
        assertEquals(1,writes.get());
        assertEquals(720_397,cold.restore(source).position);
        history.playing(source,722_397,duration);
        history.save(source,150_000,duration);
        assertEquals(150_000,cold.restore(source).position);
        prefs.unregisterOnSharedPreferenceChangeListener(observer);
    }

    @Test public void switchingFilesAndClearingNeverTransferTheRollingPosition(){
        WatchHistory history=new WatchHistory(app);
        Source other=new Source(Uri.parse("content://downloads/3"),"Training","video/mp4",0);
        history.save(source,1_000,8_000);
        history.playing(source,3_000,8_000);
        new WatchHistory(app).save(other,80,2_000);
        assertEquals(80,history.last().source.position);
        assertEquals(3000,history.restore(source).position);
        history.playing(other,555,2_000);
        history.finish(other);
        assertNull(history.last());
        history.save(source,4444,8_000);
        history.playing(source,6444,8_000);
        history.clear();
        assertNull(history.last());
        history.save(other,1,2_000);
        assertEquals(1,history.last().source.position);
    }

    @Test public void skipVideoOnlyWhenHiddenWithPlayableAudioAndSeekableMedia(){
        assertTrue(PlaybackPower.canSkipPicture(true,false,true,true,false));
        assertTrue(PlaybackPower.canSkipPicture(false,true,true,true,false));
        assertFalse(PlaybackPower.canSkipPicture(true,true,true,true,false));
        assertFalse(PlaybackPower.canSkipPicture(false,false,false,true,false));
        assertFalse(PlaybackPower.canSkipPicture(false,false,true,false,false));
        assertFalse(PlaybackPower.canSkipPicture(false,false,true,true,true));
        TrackSelectionParameters normal=new TrackSelectionParameters.Builder(app)
                .setPreferredAudioLanguage("es").setPreferredTextLanguage("fr").build();
        var hidden=PlaybackPower.parameters(normal,true);
        assertTrue(hidden.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        assertFalse(hidden.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO));
        assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED,hidden.audioOffloadPreferences.audioOffloadMode);
        assertEquals(normal,PlaybackPower.parameters(hidden,false));
        assertEquals(C.WAKE_MODE_NETWORK,PlaybackPower.wakeFor(source));
        assertEquals(C.WAKE_MODE_LOCAL,PlaybackPower.wakeFor(new Source(
                Uri.parse("content://downloads/42"),"Saved","video/mp4",0)));
    }

    @Test public void hiddenClockStopsRenderingAndPicksUpElapsedTimeWhenShown(){
        shadowOf(app.getSystemService(android.app.AlarmManager.class)).setCanScheduleExactAlarms(true);
        IntervalTimer timer=new IntervalTimer(app);
        timer.start();
        AtomicInteger draws=new AtomicInteger();
        TimerDisplay clock=new TimerDisplay(timer,draws::incrementAndGet);
        clock.start();
        clock.start();
        assertEquals(1,draws.get());
        clock.stop();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(8));
        assertEquals(1,draws.get());
        clock.start();
        assertEquals(2,draws.get());
        assertEquals("04:00",IntervalTimer.clock(timer.remaining()));
        clock.stop();
        timer.stop();
    }
}
