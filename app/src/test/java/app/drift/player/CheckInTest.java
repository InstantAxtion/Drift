package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.media.*;
import android.os.*;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class CheckInTest {
    private Application app;
    private IntervalTimer timer;
    private AlarmManager manager;
    private TimeZone original;

    @Before public void before(){
        app=RuntimeEnvironment.getApplication();
        original=TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        manager=app.getSystemService(AlarmManager.class);
        shadowOf(manager).setCanScheduleExactAlarms(true);
        timer=new IntervalTimer(app,SystemClock::elapsedRealtime);
    }
    @After public void after(){
        TimerReceiver.silence();
        timer.stop();
        TimeZone.setDefault(original);
    }
    private static long utc(String value){return Instant.parse("2026-01-14T"+value+"Z").toEpochMilli();}
    private void send(String action){new TimerReceiver().handle(app,action,timer);}

    @Test public void checkInsLandOnBothClockMinutesAcrossMidnightAndDaylightChanges(){
        assertEquals(utc("08:58:00"),IntervalTimer.nextCheckIn(utc("08:57:59.999"),ZoneOffset.UTC));
        assertEquals(utc("09:28:00"),IntervalTimer.nextCheckIn(utc("08:58:00"),ZoneOffset.UTC));
        assertEquals(utc("00:28:00")+86_400_000L,IntervalTimer.nextCheckIn(utc("23:58:00"),ZoneOffset.UTC));
        ZoneId zone=ZoneId.of("America/New_York");
        for(String day:new String[]{"2026-03-08","2026-11-01"}){
            long now=LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli();
            for(int n=0;n<52;n++){
                long next=IntervalTimer.nextCheckIn(now,zone);
                assertEquals(n==0?28*60_000:30*60_000,next-now);
                assertEquals(n%2==0?28:58,Instant.ofEpochMilli(next).atZone(zone).getMinute());
                now=next;
            }
        }
    }

    @Test public void standaloneCheckInAndPauseKeepTheRemainingInterval(){
        SystemClock.setCurrentTimeMillis(utc("08:57:00"));
        timer.start();
        assertTrue(timer.checkIns());
        assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
        assertEquals(utc("08:58:00"),manager.getNextAlarmClock().getTriggerTime());
        SystemClock.sleep(59_999);
        assertFalse(timer.fireCheckIn());
        SystemClock.sleep(1);
        send(IntervalTimer.CHECK_IN);
        assertEquals(utc("09:28:00"),manager.getNextAlarmClock().getTriggerTime());
        assertEquals("11:00",IntervalTimer.clock(timer.remaining()));
        assertEquals(utc("09:09:00"),timer.deadline());
        assertFalse(timer.fireCheckIn());
        var pulse=shadowOf(app.getSystemService(Vibrator.class));
        assertTrue(pulse.isVibrating());
        assertEquals(TimerReceiver.CHECK_MS,Arrays.stream(pulse.getPattern()).sum());
        send(IntervalTimer.PAUSE);
        assertFalse(pulse.isVibrating());
        assertTrue(shadowOf(manager).getScheduledAlarms().isEmpty());
        SystemClock.sleep(40*60_000);
        send(IntervalTimer.CHECK_IN);
        assertFalse(pulse.isVibrating());
        send(IntervalTimer.RESUME);
        assertEquals("11:00",IntervalTimer.clock(timer.remaining()));
        assertEquals(utc("09:58:00"),timer.checkAt());
        send(IntervalTimer.STOP);
        assertTrue(shadowOf(manager).getScheduledAlarms().isEmpty());
        assertEquals(0,timer.checkAt());
    }

    private void assertCountdown(String expected){
        var notification=shadowOf(app.getSystemService(NotificationManager.class)).getNotification(IntervalTimer.NOTIFICATION);
        assertEquals(expected,IntervalTimer.clock(timer.remaining()));
        for(var row:List.of(notification.contentView,notification.bigContentView)){
            var view=row.apply(app,new android.widget.FrameLayout(app));
            android.widget.Chronometer clock=view.findViewById(R.id.countdown);
            assertEquals(expected,clock.getText().toString());
            assertEquals(timer.deadline()+999,clock.getBase());
        }
    }
    private void alertAt(String time,String action,String nextRegular){
        long delay=utc(time)-SystemClock.elapsedRealtime();
        assertTrue(delay>0);
        SystemClock.sleep(delay);
        send(action);
        assertTrue(TimerReceiver.alerting());
        var pulse=shadowOf(app.getSystemService(Vibrator.class));
        assertTrue(pulse.isVibrating());
        assertEquals(action.equals(IntervalTimer.CHECK_IN)?880:460,pulse.getPattern()[0]);
        assertEquals(utc(nextRegular),timer.deadline());
        assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
        assertTrue(shadowOf(manager).getScheduledAlarms().stream().anyMatch(a->
                a.getType()==AlarmManager.ELAPSED_REALTIME_WAKEUP&&a.getTriggerAtMs()==timer.deadline()));
        TimerReceiver.silence();
    }

    @Test @Config(sdk={33,35}) public void everyTwelveMinutesFromStartWithOneCheckInAtTheOverlap(){
        SystemClock.setCurrentTimeMillis(utc("08:58:00"));
        timer.start();
        alertAt("09:10:00",IntervalTimer.FIRE,"09:22:00");
        alertAt("09:22:00",IntervalTimer.FIRE,"09:34:00");
        alertAt("09:28:00",IntervalTimer.CHECK_IN,"09:34:00");
        assertCountdown("06:00");
        SystemClock.sleep(2*60_000);
        assertCountdown("04:00");
        assertEquals(utc("09:34:00"),new IntervalTimer(app).deadline());
        SystemClock.sleep(4*60_000-1);
        send(IntervalTimer.FIRE);
        assertFalse(TimerReceiver.alerting());
        alertAt("09:34:00",IntervalTimer.FIRE,"09:46:00");
        alertAt("09:46:00",IntervalTimer.FIRE,"09:58:00");
        alertAt("09:58:00",IntervalTimer.CHECK_IN,"10:10:00");
        send(IntervalTimer.FIRE);
        assertFalse(TimerReceiver.alerting());
        assertCountdown("12:00");
        assertEquals(utc("10:28:00"),timer.checkAt());
        alertAt("10:10:00",IntervalTimer.FIRE,"10:22:00");
    }

    @Test public void startAtAnArbitrarySecondKeepsTheOriginalDeadline(){
        SystemClock.setCurrentTimeMillis(utc("11:12:17.125"));
        timer.start();
        alertAt("11:24:17.125",IntervalTimer.FIRE,"11:36:17.125");
        alertAt("11:28:00",IntervalTimer.CHECK_IN,"11:36:17.125");
        assertEquals(497_125,timer.remaining());
        alertAt("11:36:17.125",IntervalTimer.FIRE,"11:48:17.125");
        alertAt("11:48:17.125",IntervalTimer.FIRE,"12:00:17.125");
        alertAt("11:58:00",IntervalTimer.CHECK_IN,"12:00:17.125");
        alertAt("12:00:17.125",IntervalTimer.FIRE,"12:12:17.125");
    }

    @Test public void checkInCoversItsClockMinuteAndKeepsTheOriginalSeconds(){
        SystemClock.setCurrentTimeMillis(utc("09:46:37.500"));
        timer.start();
        alertAt("09:58:00",IntervalTimer.CHECK_IN,"10:10:37.500");
        SystemClock.sleep(37_500);
        send(IntervalTimer.FIRE);
        assertFalse(TimerReceiver.alerting());
        alertAt("10:10:37.500",IntervalTimer.FIRE,"10:22:37.500");
    }

    @Test public void regularAlarmInTheNextMinuteStillFires(){
        SystemClock.setCurrentTimeMillis(utc("08:47:00"));
        timer.start();
        alertAt("08:58:00",IntervalTimer.CHECK_IN,"08:59:00");
        assertCountdown("01:00");
        alertAt("08:59:00",IntervalTimer.FIRE,"09:11:00");
    }

    @Test public void lateCheckInSkipsOverdueAlertsWithoutMovingFutureOnes(){
        SystemClock.setCurrentTimeMillis(utc("08:47:00"));
        timer.start();
        SystemClock.sleep(12*60_000+15_321);
        // Both broadcasts are late. The regular broadcast arrives first.
        send(IntervalTimer.FIRE);
        assertTrue(TimerReceiver.alerting());
        assertEquals(720_000-15_321,timer.remaining());
        assertEquals(utc("09:11:00"),timer.deadline());
        assertEquals(utc("09:28:00"),timer.checkAt());
        TimerReceiver.silence();
        SystemClock.sleep(4_000);
        send(IntervalTimer.CHECK_IN);
        assertFalse(TimerReceiver.alerting());
        assertEquals(utc("09:11:00"),timer.deadline());
    }

    @Test public void previewAndDisabledCheckInsLeaveTheRegularAlarmAlone(){
        SystemClock.setCurrentTimeMillis(utc("08:47:00"));
        timer.start();
        SystemClock.sleep(5*60_000);
        send(TimerReceiver.PREVIEW);
        assertTrue(TimerReceiver.alerting());
        TimerReceiver.silence();
        assertEquals(utc("08:59:00"),timer.deadline());
        timer.checkIns(false);
        SystemClock.sleep(6*60_000);
        send(IntervalTimer.CHECK_IN);
        assertFalse(TimerReceiver.alerting());
        assertEquals(utc("08:59:00"),timer.deadline());
        SystemClock.sleep(60_000);
        send(IntervalTimer.FIRE);
        assertTrue(TimerReceiver.alerting());
        assertEquals(utc("09:11:00"),timer.deadline());
    }

    @Test public void checkInWinsWhenBothAlarmsAreDueInEitherOrder(){
        SystemClock.setCurrentTimeMillis(utc("08:46:00"));
        for(String first:new String[]{IntervalTimer.CHECK_IN,IntervalTimer.FIRE}){
            timer.start();
            long deadline=timer.deadline();
            assertEquals(SystemClock.elapsedRealtime()+720_000,timer.checkAt());
            SystemClock.sleep(720_000);
            send(first);
            send(first.equals(IntervalTimer.FIRE)?IntervalTimer.CHECK_IN:IntervalTimer.FIRE);
            assertEquals(deadline+720_000,timer.deadline());
            assertEquals(SystemClock.elapsedRealtime()+1_800_000,timer.checkAt());
            assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
            var pulse=shadowOf(app.getSystemService(Vibrator.class));
            assertEquals(TimerReceiver.CHECK_MS,Arrays.stream(pulse.getPattern()).sum());
            send(IntervalTimer.STOP);
            SystemClock.sleep(48*60_000);
        }
    }

    @Test public void changingTimezoneUpdatesOnlyCheckInsAndUpdateRestoresBoth(){
        SystemClock.setCurrentTimeMillis(utc("08:55:13"));
        timer.start();
        long due=timer.deadline();
        assertEquals(utc("08:58:00"),timer.checkAt());
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kathmandu"));
        send(Intent.ACTION_TIMEZONE_CHANGED);
        assertEquals(utc("09:13:00"),timer.checkAt());
        assertEquals(due,timer.deadline());
        SystemClock.sleep(21_000);
        send(Intent.ACTION_MY_PACKAGE_REPLACED);
        assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
        assertEquals(due,timer.deadline());
        assertEquals(utc("09:13:00"),timer.checkAt());
        timer.checkIns(false);
        assertEquals(1,shadowOf(manager).getScheduledAlarms().size());
        assertEquals(0,timer.checkAt());
        assertFalse(new IntervalTimer(app).checkIns());
        timer.checkIns(true);
        assertEquals(utc("09:13:00"),timer.checkAt());
        assertEquals(due,timer.deadline());
    }

    @Test public void packagedCheckInContainsRingThenSpeech() throws Exception {
        byte[] audio=AlertAudio.clip(app,true);
        short[] clip=new short[audio.length/2];
        java.nio.ByteBuffer.wrap(audio).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(clip);
        assertEquals(84_000,clip.length);
        for(int pos:new int[]{2400,34_000,54_000,69_000}){
            int peak=0;
            for(int i=pos;i<pos+12_000;i++)peak=Math.max(peak,Math.abs(clip[i]));
            assertTrue("at sample "+pos,peak>3000);
        }
    }
}
