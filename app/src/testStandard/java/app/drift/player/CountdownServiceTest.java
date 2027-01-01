package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.os.SystemClock;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
public class CountdownServiceTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final AlarmManager alarms=app.getSystemService(AlarmManager.class);
    private final NotificationManager notices=app.getSystemService(NotificationManager.class);
    private final IntervalTimer timer=new IntervalTimer(app);

    @Before public void setup(){
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        shadowOf(alarms).setCanScheduleExactAlarms(true);
    }
    @After public void cleanup(){timer.stop();}

    private Notification countdown(){return shadowOf(notices).getNotification(IntervalTimer.NOTIFICATION);}
    @Test public void taskRemovalAvoidsRepostingAndLeavesCallNoticeAlone(){
        timer.start();
        var service=Robolectric.buildService(CountdownService.class).create();
        service.get().onStartCommand(null,0,1);
        notices.createNotificationChannel(new NotificationChannel("call","Call",NotificationManager.IMPORTANCE_HIGH));
        notices.notify(42,new Notification.Builder(app,"call").setSmallIcon(R.drawable.ic_timer)
                .setCategory(Notification.CATEGORY_CALL).setOngoing(true).build());
        Notification clock=countdown();
        assertEquals(Notification.CATEGORY_SERVICE,clock.category);
        assertTrue(clock.when>0);
        assertTrue((clock.flags&Notification.FLAG_ONLY_ALERT_ONCE)!=0);
        SystemClock.sleep(5_000);
        service.get().onTaskRemoved(new Intent());
        assertSame(clock,countdown());
        timer.pause();
        timer.start();
        assertEquals(clock.when,countdown().when);
        SystemClock.sleep(IntervalTimer.PERIOD);
        assertTrue(timer.fire());
        assertEquals(clock.when,countdown().when);
        timer.stop();
        assertEquals(Notification.CATEGORY_CALL,shadowOf(notices).getNotification(42).category);
        service.destroy();
    }
    private void assertNoTimerBadge(){
        Notification notice=countdown();
        assertNotNull(notice);
        NotificationChannel channel=notices.getNotificationChannel(notice.getChannelId());
        assertNotNull(channel);
        assertFalse(channel.canShowBadge());
        assertEquals(Notification.BADGE_ICON_NONE,notice.getBadgeIconType());
    }
    private void assertClock(long due,String value){
        Notification notice=countdown();
        assertNoTimerBadge();
        assertEquals(due,timer.deadline());
        assertEquals(2,notice.actions.length);
        assertTrue((notice.flags&Notification.FLAG_ONGOING_EVENT)!=0);
        for(var row:new RemoteViews[]{notice.contentView,notice.bigContentView}){
            Chronometer clock=row.apply(app,new FrameLayout(app)).findViewById(R.id.countdown);
            assertEquals(due+999,clock.getBase());
            assertEquals(value,clock.getText().toString());
        }
    }

    @Test public void existingCountdownMovesOffTheBadgedChannelWithoutRestarting(){
        NotificationChannel old=new NotificationChannel("interval_timer","12-minute timer",NotificationManager.IMPORTANCE_LOW);
        old.setShowBadge(true);
        notices.createNotificationChannel(old);
        notices.notify(IntervalTimer.NOTIFICATION,new Notification.Builder(app,old.getId())
                .setOngoing(true).setSmallIcon(R.drawable.ic_timer).build());
        long due=SystemClock.elapsedRealtime()+245_000;
        app.getSharedPreferences("intervals",0).edit().putLong("until",due).apply();
        timer.ensureNotice();
        assertClock(due,"04:05");
        assertNotEquals(old.getId(),countdown().getChannelId());
        assertEquals(1,notices.getActiveNotifications().length);
        assertNull(notices.getNotificationChannel(old.getId()));
        assertNull(notices.getNotificationChannel(countdown().getChannelId()).getSound());
        timer.ring(true);
        assertClock(due,"04:05");
        timer.pause();
        assertNoTimerBadge();
        new TimerReceiver().onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertNoTimerBadge();
        assertEquals("Resume",countdown().actions[0].title);
    }

    @Test public void upgradeRespectsDisabledTimerChannel(){
        notices.createNotificationChannel(new NotificationChannel("interval_timer","12-minute timer",
                NotificationManager.IMPORTANCE_NONE));
        timer.start();
        timer.restoreAfterUpdate();
        assertTrue(timer.running());
        assertFalse(timer.notificationsAllowed());
        assertNull(countdown());
        assertNull(shadowOf(app).getNextStartedService());
        assertEquals(1,notices.getNotificationChannels().size());
        assertEquals(2,shadowOf(alarms).getScheduledAlarms().size());
    }

    @Test public void dismissingTaskAndRestartingServiceRestoreTheOriginalCountdown(){
        timer.start();
        long due=timer.deadline(),checkIn=timer.checkAt();
        Intent start=shadowOf(app).getNextStartedService();
        assertEquals(CountdownService.class.getName(),start.getComponent().getClassName());
        var service=Robolectric.buildService(CountdownService.class).create();
        assertEquals(Service.START_STICKY,service.get().onStartCommand(start,0,1));
        assertEquals(IntervalTimer.NOTIFICATION,shadowOf(service.get()).getLastForegroundNotificationId());
        assertTrue(shadowOf(service.get()).isLastForegroundNotificationAttached());
        SystemClock.sleep(155_000);
        notices.cancel(IntervalTimer.NOTIFICATION);
        service.get().onTaskRemoved(new Intent(app,MainActivity.class));
        assertClock(due,"09:25");
        assertFalse(shadowOf(service.get()).isStoppedBySelf());
        service.destroy();
        notices.cancel(IntervalTimer.NOTIFICATION);
        SystemClock.sleep(25_000);
        var restarted=Robolectric.buildService(CountdownService.class).create();
        assertEquals(Service.START_STICKY,restarted.get().onStartCommand(null,0,2));
        assertClock(due,"09:00");
        assertEquals(checkIn,timer.checkAt());
        assertEquals(2,shadowOf(alarms).getScheduledAlarms().size());
        timer.stop();
        assertTrue(shadowOf(restarted.get()).isStoppedBySelf());
        assertNull(countdown());
        assertTrue(shadowOf(alarms).getScheduledAlarms().isEmpty());
        restarted.destroy();
    }

    @Test public void pausedClockSurvivesServiceShutdownAndLateStartCannotRestartStoppedTimer(){
        timer.start();
        var service=Robolectric.buildService(CountdownService.class).create();
        service.get().onStartCommand(null,0,1);
        SystemClock.sleep(61_000);
        timer.pause();
        assertTrue(shadowOf(service.get()).isForegroundStopped());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());
        service.destroy();
        assertNoTimerBadge();
        assertEquals("Resume",countdown().actions[0].title);
        SystemClock.sleep(50_000);
        timer.start();
        assertClock(timer.deadline(),"10:59");
        timer.stop();
        var late=Robolectric.buildService(CountdownService.class).create();
        assertEquals(Service.START_NOT_STICKY,late.get().onStartCommand(null,0,2));
        assertTrue(shadowOf(late.get()).isStoppedBySelf());
        assertFalse(timer.active());
        assertNull(countdown());
        late.destroy();
    }

    @Test public void updateRestoresAlarmsAndClockEvenWhenUpdateNoticeIsRemoved(){
        timer.start();
        long due=timer.deadline();
        long nextCheck=timer.checkAt();
        SystemClock.sleep(30_000);
        for(var alarm:new java.util.ArrayList<>(shadowOf(alarms).getScheduledAlarms()))alarms.cancel(alarm.operation);
        notices.cancelAll();
        Intent upgraded=new Intent(Intent.ACTION_MY_PACKAGE_REPLACED);
        new TimerReceiver().onReceive(app,upgraded);
        new InstallResult().onReceive(app,upgraded);
        assertClock(due,"11:30");
        assertEquals(nextCheck,timer.checkAt());
        assertEquals(2,shadowOf(alarms).getScheduledAlarms().size());
        assertFalse(Updates.busy());
        assertNull(shadowOf(notices).getNotification(InstallResult.NOTICE));
    }

    @Test public void leavingAndReopeningHomeRepairsMissingNotificationWithoutToggling(){
        timer.start();
        long due=timer.deadline();
        try(var home=Robolectric.buildActivity(MainActivity.class).setup()){
            SystemClock.sleep(40_000);
            notices.cancel(IntervalTimer.NOTIFICATION);
            home.pause().stop();
            assertClock(due,"11:20");
            SystemClock.sleep(20_000);
            notices.cancel(IntervalTimer.NOTIFICATION);
            home.restart().start().resume();
            assertClock(due,"11:00");
        }
    }

    @Test public void blockedNotificationsDoNotStopTheAlarmsOrStartAHiddenService(){
        shadowOf(notices).setNotificationsEnabled(false);
        timer.start();
        long due=timer.deadline();
        assertNull(countdown());
        assertNull(shadowOf(app).getNextStartedService());
        assertEquals(2,shadowOf(alarms).getScheduledAlarms().size());
        SystemClock.sleep(75_000);
        shadowOf(notices).setNotificationsEnabled(true);
        timer.ensureNotice();
        assertClock(due,"10:45");
    }
}
