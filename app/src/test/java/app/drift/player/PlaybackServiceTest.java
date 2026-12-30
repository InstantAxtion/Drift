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
