package app.drift.player;

import android.app.Application;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.Player;
import androidx.media3.session.MediaSessionService;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class ResumePlaybackTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final WatchHistory history=new WatchHistory(app);
    private ServiceController<PlaybackService> service;
    private Player player;
    private Intent episode(String file,int position){
        return new Intent(Intent.ACTION_VIEW).setDataAndType(
                Uri.parse("content://example.test/episodes/"+file),"video/*")
                .putExtra("title","North Shore S01E04")
                .putExtra("position",position);
    }
    private void idle(){shadowOf(Looper.getMainLooper()).idle();}
    @Before public void bind(){
        service=Robolectric.buildService(PlaybackService.class).create();
        var instance=service.get();
        ComponentName component=new ComponentName(app,PlaybackService.class);
        Intent bind=new Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component);
        shadowOf(app).setComponentNameAndServiceForBindService(component,instance.onBind(bind));
        player=instance.onGetSession(null).getPlayer();
    }
    @After public void destroy(){service.destroy();}

    @Test public void backSavesExactPositionAndNewSessionIgnoresStaleHandoff(){
        try(var first=Robolectric.buildActivity(PlayerActivity.class,episode("four",180_000)).setup()){
            idle();
            player.seekTo(1_234_567);
            player.pause();
            idle();
            assertEquals(1_234_567,player.getCurrentPosition());
            first.get().onBackPressed();
            idle();
            assertEquals(0,player.getMediaItemCount());
            assertNotNull(history.last());
            assertEquals(1_234_567,history.last().source.position);
            assertEquals(1_234_567,shadowOf(first.get()).getResultIntent().getIntExtra("position",-1));
        }
        service.destroy();
        bind();
        try(var second=Robolectric.buildActivity(PlayerActivity.class,episode("four",1_170_000)).setup()){
            idle();
            assertEquals(1_234_567,player.getCurrentPosition());
            assertTrue(player.getPlayWhenReady());
        }
    }
    @Test public void reenteringLivePlaybackKeepsSameMediaAndTime(){
        try(var first=Robolectric.buildActivity(PlayerActivity.class,episode("four",832_721)).setup()){
            idle();
            String id=player.getCurrentMediaItem().mediaId;
            first.pause().stop();
            idle();
            player.seekTo(987_654);
            player.pause();
            idle();
            assertEquals(987_654,history.last().source.position);
            try(var reopened=Robolectric.buildActivity(PlayerActivity.class,history.last().open(app)).setup()){
                idle();
                assertEquals(id,player.getCurrentMediaItem().mediaId);
                assertEquals(987_654,player.getCurrentPosition());
                assertTrue(player.getPlayWhenReady());
                reopened.newIntent(episode("four",50_000));
                idle();
                assertEquals(id,player.getCurrentMediaItem().mediaId);
                assertEquals(987_654,player.getCurrentPosition());
            }
        }
    }
    @Test public void selectingRefreshedStremioUriKeepsLocalOffset(){
        Source old=new Source(Uri.parse("https://example.org/show/4?token=old"),
                "North Shore S01E04","video/*",0);
        history.save(old,960_123,2_500_000);
        Uri current=Uri.parse("https://example.org/show/4?token=new");
        Intent open=Source.open(app,current,old.title).putExtra("position",944_000);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            assertEquals(current,player.getCurrentMediaItem().requestMetadata.mediaUri);
            assertEquals(960_123,player.getCurrentPosition());
        }
    }
}
