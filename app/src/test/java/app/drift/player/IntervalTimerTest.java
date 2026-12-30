package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.*;
import java.time.Duration;
import android.os.SystemClock;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class IntervalTimerTest {
    private Application app;
    private IntervalTimer timer;

    @Before public void setUp(){
        app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        shadowOf(app.getSystemService(AlarmManager.class)).setCanScheduleExactAlarms(true);
        timer=new IntervalTimer(app);
    }
    @Test public void startsOffAndRepeatsEveryTwelveMinutesWithoutDrift(){
        assertFalse(timer.active());
        assertEquals("12:00",IntervalTimer.clock(timer.remaining()));
        long base=SystemClock.elapsedRealtime();
        timer.start();
        long due=timer.deadline();
        assertEquals(base+720000L,due);
        assertFalse(timer.fire());
        ShadowSystemClock.advanceBy(Duration.ofMinutes(12).plusMillis(800));
        assertTrue(timer.fire());
        assertEquals(due+720000L,timer.deadline());
        assertFalse(timer.fire());
        assertEquals(due+4*720000L,IntervalTimer.next(due,due+3*720000L+40));
        timer.stop();
        assertFalse(timer.fire());
    }
    @Test public void alertSelectionAndTimerSurviveReopeningAndNotificationActions(){
        timer.ring(true);
        timer.start();
        var notifications=shadowOf(app.getSystemService(NotificationManager.class));
        assertEquals(1,notifications.size());
        Notification note=notifications.getAllNotifications().get(0);
        assertTrue((note.flags&Notification.FLAG_ONGOING_EVENT)!=0);
        assertTrue(note.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER));
        assertEquals(2,note.actions.length);
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2));
        TimerReceiver receiver=new TimerReceiver();
        receiver.onReceive(app,new Intent(IntervalTimer.PAUSE));
        assertTrue(timer.paused());
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2));
        assertEquals("10:00",IntervalTimer.clock(timer.remaining()));
        IntervalTimer restored=new IntervalTimer(app);
        assertTrue(restored.ring());
        receiver.onReceive(app,new Intent(IntervalTimer.RESUME));
        assertTrue(restored.running());
        assertEquals("10:00",IntervalTimer.clock(restored.remaining()));
        receiver.onReceive(app,new Intent(IntervalTimer.STOP));
        assertFalse(restored.active());
        assertEquals(0,notifications.size());
    }
    @Test public void buzzerHasFiveSeparateShortPulses(){
        short[] audio=TimerReceiver.pulses();
        assertEquals(3*24000,audio.length);
        for(int i=0;i<5;i++){
            int peak=0;
            for(int j=0;j<14400;j++) {
                int sample=Math.abs(audio[i*14400+j]);
                if(j>=11040)assertEquals(0,sample);
                peak=Math.max(peak,sample);
            }
            assertTrue(peak>32000);
        }
    }
}
