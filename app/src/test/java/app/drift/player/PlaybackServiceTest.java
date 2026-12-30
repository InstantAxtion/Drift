package app.drift.player;

import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.Player;
import androidx.media3.session.MediaSessionService;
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
    @Test public void reopeningFromStremioKeepsTheIntervalRestartedByTheCheckIn() {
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
                video.get().onBackPressed();
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0,player.getMediaItemCount());
            }
            assertTrue(timer.running());
            assertEquals(due,timer.deadline());
            android.os.SystemClock.sleep(3*60_000);
            new TimerReceiver().handle(app,IntervalTimer.CHECK_IN,timer);
            assertTrue(shadowOf(app.getSystemService(android.os.Vibrator.class)).isVibrating());
            TimerReceiver.silence();
            long restarted=android.os.SystemClock.elapsedRealtime()+720_000;
            assertEquals(restarted,timer.deadline());
            long following=timer.checkAt();
            android.os.SystemClock.sleep(2*60_000);
            Intent next=new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://example.test/video/2"),"video/*").putExtra("title","Episode 2");
            try(var video=Robolectric.buildActivity(PlayerActivity.class,next).setup()){
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals("Episode 2",player.getCurrentMediaItem().mediaMetadata.title);
                IntervalTimer reopened=new IntervalTimer(app);
                assertEquals(restarted,reopened.deadline());
                assertEquals(following,reopened.checkAt());
                assertEquals("10:00",IntervalTimer.clock(reopened.remaining()));
                assertEquals(2,shadowOf(manager).getScheduledAlarms().size());
                android.os.SystemClock.sleep(10*60_000);
                new TimerReceiver().handle(app,IntervalTimer.FIRE,timer);
                assertFalse(player.getPlayWhenReady());
                TimerReceiver.silence();
                assertTrue(player.getPlayWhenReady());
                assertEquals(restarted+720_000,timer.deadline());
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
                Runnable resume=PlaybackService.holdForAlert();
                assertFalse(player.getPlayWhenReady());
                resume.run();
                assertTrue(player.getPlayWhenReady());
                player.pause();
                PlaybackService.holdForAlert().run();
                assertFalse(player.getPlayWhenReady());
                player.play();
                activity.pause().stop();
                assertTrue(player.getPlayWhenReady());
            }
        } finally { service.destroy(); }
    }
}
