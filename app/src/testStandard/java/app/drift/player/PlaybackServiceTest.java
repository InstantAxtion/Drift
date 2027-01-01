package app.drift.player;

import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.Player;
import androidx.media3.session.MediaSessionService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class PlaybackServiceTest {
    @Test public void updateCanProceedWithOpenVideoWithoutDisturbingTimerOrPlayback() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        shadowOf(app.getSystemService(android.app.AlarmManager.class)).setCanScheduleExactAlarms(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        IntervalTimer timer=new IntervalTimer(app);
        var service=Robolectric.buildService(PlaybackService.class).create();
        try {
            timer.start();
            long due=timer.deadline(),checkIn=timer.checkAt();
            Player player=service.get().onGetSession(null).getPlayer();
            Source source=new Source(Uri.parse("content://example.test/video/4"),"Episode 4","video/mp4",0);
            player.setMediaItem(source.item("episode-four"));
            player.seekTo(126_537);
            for(boolean playing:new boolean[]{true,false}){
                player.setPlayWhenReady(playing);
                assertTrue(PlaybackService.hasVideo());
                FutureTask<Boolean> prepare=new FutureTask<>(()->Updates.prepareInstall(app));
                new Thread(prepare).start();
                long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while(!prepare.isDone()&&System.nanoTime()<limit){
                    shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(2);
                }
                assertTrue(prepare.get(1,TimeUnit.SECONDS));
                assertEquals("episode-four",player.getCurrentMediaItem().mediaId);
                assertEquals(playing,player.getPlayWhenReady());
                assertEquals(126_537,new WatchHistory(app).restore(source).position);
                assertEquals(due,timer.deadline());
                assertEquals(checkIn,timer.checkAt());
            }
        } finally {
            timer.stop();
            service.destroy();
        }
    }

    @Test public void reopeningFromStremioKeepsTheOriginalIntervalAcrossCheckIns() {
        var app=RuntimeEnvironment.getApplication();
        var manager=app.getSystemService(android.app.AlarmManager.class);
        shadowOf(manager).setCanScheduleExactAlarms(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        var timer=new IntervalTimer(app,android.os.SystemClock::elapsedRealtime);
        long first=IntervalTimer.nextCheckIn(android.os.SystemClock.elapsedRealtime(),java.time.ZoneId.systemDefault());
        android.os.SystemClock.setCurrentTimeMillis(first+30*60_000-4*60_000);
        var service=Robolectric.buildService(PlaybackService.class).create();
        try {
            var instance=service.get();
            ComponentName component=new ComponentName(app,PlaybackService.class);
            Intent bind=new Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component);
            shadowOf(app).setComponentNameAndServiceForBindService(component,instance.onBind(bind));
            Player player=instance.onGetSession(null).getPlayer();
            Intent open=new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://example.test/video/1"),"video/*").putExtra("title","Episode 1");
            long due;
            try(var video=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
                shadowOf(Looper.getMainLooper()).idle();
                assertTrue(player.getPlayWhenReady());
                timer.start();
                due=timer.deadline();
                android.os.SystemClock.sleep(60_000);
                var notices=app.getSystemService(android.app.NotificationManager.class);
                notices.cancel(IntervalTimer.NOTIFICATION);
                video.get().onBackPressed();
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0,player.getMediaItemCount());
                video.pause().stop();
                assertNotNull(shadowOf(notices).getNotification(IntervalTimer.NOTIFICATION));
            }
            assertTrue(timer.running());
            assertEquals(due,timer.deadline());
            android.os.SystemClock.sleep(3*60_000);
            new TimerReceiver().handle(app,IntervalTimer.CHECK_IN,timer);
            assertEquals(due,timer.deadline());
            assertTrue(shadowOf(app.getSystemService(android.os.Vibrator.class)).isVibrating());
            TimerReceiver.silence();
            long following=timer.checkAt();
            android.os.SystemClock.sleep(2*60_000);
            Intent next=new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://example.test/video/2"),"video/*").putExtra("title","Episode 2");
            try(var video=Robolectric.buildActivity(PlayerActivity.class,next).setup()){
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals("Episode 2",player.getCurrentMediaItem().mediaMetadata.title);
                IntervalTimer reopened=new IntervalTimer(app);
                assertEquals(due,reopened.deadline());
                assertEquals(following,reopened.checkAt());
                assertEquals("06:00",IntervalTimer.clock(reopened.remaining()));
                assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
                android.os.SystemClock.sleep(6*60_000);
                new TimerReceiver().handle(app,IntervalTimer.FIRE,timer);
                assertFalse(player.getPlayWhenReady());
                TimerReceiver.silence();
                assertTrue(player.getPlayWhenReady());
                assertEquals(due+720_000,timer.deadline());
            }
        } finally {
            TimerReceiver.silence();
            timer.stop();
            service.destroy();
        }
    }

    @Test public void bindsSessionAndKeepsPlayRequestWhenScreenLeaves() {
        var service=Robolectric.buildService(PlaybackService.class).create();
        PlaybackService instance=service.get();
        try {
            var app=RuntimeEnvironment.getApplication();
            ComponentName component=new ComponentName(app,PlaybackService.class);
            Intent bind=new Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component);
            shadowOf(app).setComponentNameAndServiceForBindService(component,instance.onBind(bind));
            Player player=instance.onGetSession(null).getPlayer();
            Intent open=Source.open(app,Uri.parse("content://example.test/files/sample.mp4"),"Test video");
            try(var activity=Robolectric.buildActivity(PlayerActivity.class,open).setup()) {
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1,player.getMediaItemCount());
                assertEquals("Test video",player.getCurrentMediaItem().mediaMetadata.title);
                assertTrue(player.getPlayWhenReady());
                Runnable resume=TimerReceiver.holdForAlert();
                assertFalse(player.getPlayWhenReady());
                resume.run();
                assertTrue(player.getPlayWhenReady());
                player.pause();
                TimerReceiver.holdForAlert().run();
                assertFalse(player.getPlayWhenReady());
                player.play();
                activity.pause().stop();
                assertTrue(player.getPlayWhenReady());
            }
        } finally { service.destroy(); }
    }

    @Test public void advancingToTheQueuedEpisodeKeepsBothAlarmDeadlines(){
        var app=RuntimeEnvironment.getApplication();
        shadowOf(app.getSystemService(android.app.AlarmManager.class)).setCanScheduleExactAlarms(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        var timer=new IntervalTimer(app);
        var service=Robolectric.buildService(PlaybackService.class).create();
        try {
            timer.start();
            long due=timer.deadline(),checkIn=timer.checkAt();
            Player player=service.get().onGetSession(null).getPlayer();
            var source=new Source(Uri.parse("content://example.test/video/4"),"North Shore S01E04","video/mp4",0);
            player.setMediaItem(source.item("root"));
            String name="North.Shore.S01E05.mkv";
            player.addMediaItem(new Source(Uri.parse("content://downloads/my_downloads/5"),name,"video/*",0).item("root|episode5"));
            player.setPlayWhenReady(true);
            player.seekToNextMediaItem();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(name,player.getCurrentMediaItem().mediaMetadata.title);
            assertEquals(due,timer.deadline());
            assertEquals(checkIn,timer.checkAt());
            assertTrue(player.getPlayWhenReady());
            assertTrue(timer.running());
        } finally {
            timer.stop();
            service.destroy();
        }
    }
}
