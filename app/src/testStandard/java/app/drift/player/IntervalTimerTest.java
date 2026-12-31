package app.drift.player;

import android.Manifest;
import android.view.View;
import android.widget.*;
import org.robolectric.annotation.GraphicsMode;
import android.app.*;
import android.content.*;
import java.time.Duration;
import android.os.SystemClock;
import android.os.Looper;
import java.util.concurrent.atomic.AtomicInteger;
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
        assertNotNull(note.contentView);
        assertNotNull(note.bigContentView);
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
    private Notification current() {
        return shadowOf(app.getSystemService(NotificationManager.class)).getAllNotifications().get(0);
    }

    @Test @Config(sdk={33,35}) public void notificationClocksStayInSyncWhenPausedResumedAndRepeated() {
        timer.start();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2));
        for(boolean expanded:new boolean[]{false,true}){
            RemoteViews row=expanded?current().bigContentView:current().contentView;
            View root=row.apply(app,new FrameLayout(app));
            Chronometer clock=root.findViewById(R.id.countdown);
            TextView label=root.findViewById(R.id.timer_state);
            TextView paused=root.findViewById(R.id.paused_time);
            assertEquals(View.VISIBLE,clock.getVisibility());
            assertEquals(View.GONE,paused.getVisibility());
            assertEquals(timer.deadline()+999,clock.getBase());
            assertTrue(clock.isCountDown());
            assertTrue(clock.getTextSize()>label.getTextSize());
            assertEquals("10:00",clock.getText().toString());

            timer.pause();
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
            (expanded?current().bigContentView:current().contentView).reapply(app,root);
            assertEquals(View.GONE,clock.getVisibility());
            assertEquals(View.VISIBLE,paused.getVisibility());
            assertEquals("10:00",paused.getText().toString());
            assertEquals("Paused",label.getText().toString());
            timer.start();
            (expanded?current().bigContentView:current().contentView).reapply(app,root);
            assertEquals(View.VISIBLE,clock.getVisibility());
            assertEquals(timer.deadline()+999,clock.getBase());
            assertEquals("10:00",clock.getText().toString());
        }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10));
        assertTrue(timer.fire());
        View after=current().contentView.apply(app,new FrameLayout(app));
        assertEquals("12:00",((Chronometer)after.findViewById(R.id.countdown)).getText().toString());
        timer.stop();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers="xhdpi")
    public void renderNotification() throws Exception {
        timer.start();
        ShadowSystemClock.advanceBy(Duration.ofSeconds(142));
        for(boolean expanded:new boolean[]{false,true}){
            RemoteViews row=expanded?current().bigContentView:current().contentView;
            View view=row.apply(app,new FrameLayout(app));
            view.measure(View.MeasureSpec.makeMeasureSpec(544,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(expanded?200:96,View.MeasureSpec.AT_MOST));
            view.layout(0,0,544,view.getMeasuredHeight());
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(592,view.getHeight()+40,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(image);
            canvas.drawColor(0xfff6f6fa);
            canvas.translate(24,20);
            view.draw(canvas);
            try(var file=new java.io.FileOutputStream("build/reports/drift-notification"+(expanded?"-big":"")+".png")) {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file);
            }
        }
        timer.stop();
    }

    @Test @Config(sdk={33,35}) public void fractionalSecondsDoNotShowZeroEarly() {
        timer.start();
        long origin=SystemClock.elapsedRealtime();
        for(long elapsed:new long[]{0,1,510,999,1000,1001,59999,60000,60001,718999,719000,719001,719999,720000}){
            ShadowSystemClock.advanceBy(Duration.ofMillis(origin+elapsed-SystemClock.elapsedRealtime()));
            View view=current().contentView.apply(app,new FrameLayout(app));
            String text=((Chronometer)view.findViewById(R.id.countdown)).getText().toString();
            assertEquals("elapsed ms "+elapsed,IntervalTimer.clock(720000-elapsed),text);
        }
        timer.stop();
    }

    @Test public void exactWakeupScheduleStaysAnchoredForTwentyFourHours() {
        timer.checkIns(false);
        var manager=shadowOf(app.getSystemService(AlarmManager.class));
        long origin=SystemClock.elapsedRealtime();
        timer.start();
        for(int interval=1;interval<=120;interval++) {
            long expected=origin+interval*720_000L;
            assertEquals(1,manager.getScheduledAlarms().size());
            var alarm=manager.peekNextScheduledAlarm();
            assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP,alarm.getType());
            assertEquals(0,alarm.getWindowLengthMs());
            assertTrue(alarm.isAllowWhileIdle());
            assertEquals(expected,alarm.getTriggerAtMs());
            ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(expected-SystemClock.elapsedRealtime()-1));
            assertEquals(1,timer.remaining());
            assertFalse(timer.fire());
            // Include late delivery on alternate cycles, plus a delayed alarm after idle.
            long delay=interval==42?83_456L:interval%2*173L;
            // On Robolectric 4.14 advanceBy resets time asleep to zero. Android's
            // shadowed sleep advances both clocks while retaining their difference.
            SystemClock.sleep(1+delay);
            assertTrue(timer.fire());
            assertFalse(timer.fire());
            assertEquals(expected+720_000L,timer.deadline());
        }
        timer.stop();
        assertTrue(manager.getScheduledAlarms().isEmpty());
    }

    @Test public void receiverRearmsFromElapsedTimeAfterSleepAndClockChange() {
        var manager=shadowOf(app.getSystemService(AlarmManager.class));
        long origin=SystemClock.elapsedRealtime();
        timer.start();
        ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(412_345));
        timer.pause();
        assertEquals(307_655L,timer.remaining());
        assertTrue(manager.getScheduledAlarms().isEmpty());
        SystemClock.sleep(21_432);
        timer.start();
        long expected=origin+720_000+21_432;
        java.util.TimeZone before=java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT+09:00"));
            app.sendBroadcast(new Intent(Intent.ACTION_TIME_CHANGED));
            shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(expected,manager.peekNextScheduledAlarm().getTriggerAtMs());
            assertEquals(307_655,timer.remaining());
            SystemClock.sleep(307_655);
            manager.fireAlarm(manager.peekNextScheduledAlarm());
            shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(expected+720_000,timer.deadline());
            assertEquals(expected+720_000,manager.peekNextScheduledAlarm().getTriggerAtMs());
        } finally {
            java.util.TimeZone.setDefault(before);
            TimerReceiver.silence();
            timer.stop();
        }
    }

    @Test public void displayUpdatesAtTheNextWholeSecondAfterPausingMidSecond() {
        var values=new java.util.ArrayList<String>();
        TimerDisplay display=new TimerDisplay(timer,()->values.add(IntervalTimer.clock(timer.remaining())));
        display.start();
        timer.start();
        var looper=shadowOf(android.os.Looper.getMainLooper());
        looper.idleFor(Duration.ofMillis(1500));
        timer.pause();
        assertEquals("11:59",values.get(values.size()-1));
        looper.idleFor(Duration.ofSeconds(20));
        timer.start();
        looper.idleFor(Duration.ofMillis(499));
        assertEquals("11:59",values.get(values.size()-1));
        looper.idleFor(Duration.ofMillis(1));
        assertEquals("11:58",values.get(values.size()-1));
        display.stop();
        timer.stop();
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

    @Test @Config(sdk={33,35}) public void hiddenClockStopsRenderingAndPicksUpElapsedTimeWhenShown(){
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
