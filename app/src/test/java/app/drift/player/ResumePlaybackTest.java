package app.drift.player;

import android.app.Application;
import android.content.*;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.Player;
import androidx.media3.common.ForwardingSimpleBasePlayer;
import androidx.media3.session.MediaSessionService;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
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
    private void waitSeconds(int n){shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(n));}
    private android.view.View find(PlayerActivity activity,String label){
        var found=new java.util.ArrayList<android.view.View>();
        activity.getWindow().getDecorView().findViewsWithText(found,label,
                android.view.View.FIND_VIEWS_WITH_TEXT|android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertFalse(label,found.isEmpty());
        return found.get(0);
    }
    @Before public void bind(){
        service=Robolectric.buildService(PlaybackService.class).create();
        var instance=service.get();
        ComponentName component=new ComponentName(app,PlaybackService.class);
        Intent bind=new Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component);
        shadowOf(app).setComponentNameAndServiceForBindService(component,instance.onBind(bind));
        player=instance.onGetSession(null).getPlayer();
    }
    @After public void destroy(){service.destroy();}

    private static final String STREMIO="com.stremio.one";
    private NextEpisode streamLink(){
        return new NextEpisode(new Episode("north shore","tt1234567",0,1,5),
                new Intent(Intent.ACTION_VIEW,Uri.parse("stremio:///detail/series/tt1234567/tt1234567:1:5?autoPlay=true"))
                        .setPackage(STREMIO),false);
    }
    private void pressNext(PlayerActivity activity){
        var found=new java.util.ArrayList<android.view.View>();
        activity.getWindow().getDecorView().findViewsWithText(found,
                "Next episode",android.view.View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1,found.size());
        assertEquals(android.view.View.VISIBLE,found.get(0).getVisibility());
        assertTrue(found.get(0).performClick());
        idle();
    }
    @Test public void nextTapFromNotificationUsesPlayingItemsStremioDestination(){
        Source source=new Source(Uri.parse("https://cdn.test/North.Shore.S01E04.mp4"),
                "North Shore S01E04","video/mp4",0);
        player.setMediaItem(source.item("handoff",STREMIO));
        player.setPlayWhenReady(true);
        Intent resume=new Intent(app,PlayerActivity.class).setAction(PlayerActivity.RESUME);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,resume).setup()){
            idle();
            assertNull(screen.get().getCallingPackage());
            screen.get().nextReady("handoff",streamLink());
            pressNext(screen.get());
            assertTrue("Next must leave the old episode. Live="+player.isCurrentMediaItemLive()
                    +" dynamic="+player.isCurrentMediaItemDynamic()+" caller="+Source.caller(player.getCurrentMediaItem())
                    +" interactive="+app.getSystemService(android.os.PowerManager.class).isInteractive()
                    +" locked="+app.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked(),
                    screen.get().isFinishing());
            assertEquals(0,player.getMediaItemCount());
            Intent opened=shadowOf(screen.get()).getNextStartedActivity();
            assertNotNull(opened);
            assertEquals(STREMIO,opened.getPackage());
            assertEquals(streamLink().intent().getData(),opened.getData());
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
        }
    }
    @Test public void nextTapPlaysTheQueuedEpisode(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            String root=player.getCurrentMediaItem().mediaId;
            Source file=new Source(Uri.parse("content://downloads/my_downloads/5"),"North Shore S01E05","video/mp4",0);
            player.addMediaItem(file.item(root+"|5"));
            idle();
            pressNext(screen.get());
            assertEquals(root+"|5",player.getCurrentMediaItem().mediaId);
            assertTrue(player.getPlayWhenReady());
            assertFalse(screen.get().isFinishing());
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
        }
    }
    @Test public void queuedVideoHasNoCountdownHoldWhileBackgrounded(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            String root=player.getCurrentMediaItem().mediaId;
            Source file=new Source(Uri.parse("content://downloads/my_downloads/5"),"North Shore S01E05","video/mp4",0);
            player.addMediaItem(file.item(root+"|5"));
            idle();
            var exo=(androidx.media3.exoplayer.ExoPlayer)player;
            assertTrue(exo.getPauseAtEndOfMediaItems());
            screen.pause().stop();
            idle();
            assertFalse(exo.getPauseAtEndOfMediaItems());
            screen.restart().start().resume().visible();
            idle();
            assertTrue(exo.getPauseAtEndOfMediaItems());
            screen.get().onPictureInPictureModeChanged(true,app.getResources().getConfiguration());
            assertFalse(exo.getPauseAtEndOfMediaItems());
        }
    }
    @Test public void nextTapOnOriginalVideoOpensExactEpisodeAndReturnsPosition(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true))){
            shadowOf(screen.get()).setCallingPackage(STREMIO);
            screen.setup();
            idle();
            player.seekTo(125_000);
            idle();
            screen.get().nextReady(player.getCurrentMediaItem().mediaId,streamLink());
            pressNext(screen.get());
            assertTrue(screen.get().isFinishing());
            var result=shadowOf(screen.get());
            assertEquals("user",result.getResultIntent().getStringExtra("end_by"));
            assertEquals(125_000,result.getResultIntent().getLongExtra("extra_position",-1));
            assertEquals(streamLink().intent().getData(),result.getNextStartedActivity().getData());
            assertNull(result.getNextStartedActivity());
        }
    }
    @Test public void resumeFromNotificationReturnsPositionThroughOriginalStremioWindow(){
        try(var original=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true))){
            shadowOf(original.get()).setCallingPackage(STREMIO);
            original.setup();
            idle();
            original.pause().stop();
            try(var reopened=Robolectric.buildActivity(PlayerActivity.class,
                    new Intent(app,PlayerActivity.class).setAction(PlayerActivity.RESUME)).setup()){
                idle();
                player.seekTo(567_000);
                idle();
                reopened.get().nextReady(player.getCurrentMediaItem().mediaId,streamLink());
                pressNext(reopened.get());
                assertTrue(reopened.get().isFinishing());
                assertTrue(original.get().isFinishing());
                Intent result=shadowOf(original.get()).getResultIntent();
                assertNotNull(result);
                assertEquals(567_000,result.getLongExtra("extra_position",-1));
                assertNull(shadowOf(reopened.get()).getResultIntent());
                assertEquals(streamLink().intent().getData(),shadowOf(reopened.get()).getNextStartedActivity().getData());
            }
        }
    }
    @Test public void nativeCompletionCannotRaceAnotherEpisodeLink(){
        var pkg=new android.content.pm.PackageInfo();
        pkg.packageName=STREMIO;
        pkg.versionName="2.3.2";
        shadowOf(app.getPackageManager()).installPackage(pkg);
        TestPlayback playback=withEndSignal();
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true))){
            shadowOf(screen.get()).setCallingPackage(STREMIO);
            screen.setup();
            idle();
            screen.get().nextReady(player.getCurrentMediaItem().mediaId,streamLink());
            playback.endEpisode();
            idle();
            assertFalse(screen.get().isFinishing());
            waitSeconds(10);
            assertTrue(screen.get().isFinishing());
            assertEquals("Watched result sent to Stremio",org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            var result=shadowOf(screen.get());
            assertEquals("playback_completion",result.getResultIntent().getStringExtra("end_by"));
            assertEquals(2_000_000,result.getResultIntent().getLongExtra("extra_position",-1));
            assertEquals(2_000_000,result.getResultIntent().getLongExtra("extra_duration",-1));
            assertNull(result.getNextStartedActivity());
        }
    }

    @Test public void playerLeavesAndroidStatusBarVisibleAfterReturning(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            for(int i=0;i<2;i++){
                idle();
                var decor=screen.get().getWindow().getDecorView();
                assertTrue(decor.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.statusBars()));
                assertEquals(0,decor.getSystemUiVisibility()&android.view.View.SYSTEM_UI_FLAG_FULLSCREEN);
                if(i==0)screen.pause().stop().restart().start().resume().visible();
            }
        }
    }
    @Test public void fullScreenUsesTheFullDisplayAndPipPreservesTheWholeFrame(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            PlayerActivity activity=screen.get();
            var full=activity.findViewById(androidx.media3.ui.R.id.exo_fullscreen);
            androidx.media3.ui.AspectRatioFrameLayout content=activity.findViewById(androidx.media3.ui.R.id.exo_content_frame);
            int original=activity.getRequestedOrientation();
            assertTrue(full.performClick());
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,activity.getRequestedOrientation());
            content.setAspectRatio(16f/9);
            measureVideo(content);
            assertEquals(2400,content.getMeasuredWidth());
            assertEquals(1350,content.getMeasuredHeight());
            assertTrue(find(activity,"Fit video").performClick());
            measureVideo(content);
            assertEquals(1920,content.getMeasuredWidth());
            assertEquals(1080,content.getMeasuredHeight());
            assertTrue(find(activity,"Fill screen").performClick());
            activity.onPictureInPictureModeChanged(true,app.getResources().getConfiguration());
            measureVideo(content);
            assertEquals(1920,content.getMeasuredWidth());
            activity.onPictureInPictureModeChanged(false,app.getResources().getConfiguration());
            measureVideo(content);
            assertEquals(2400,content.getMeasuredWidth());
            assertTrue(full.performClick());
            measureVideo(content);
            assertEquals(1920,content.getMeasuredWidth());
            assertEquals(original,activity.getRequestedOrientation());
        }
    }
    private void measureVideo(android.view.View content){
        content.measure(android.view.View.MeasureSpec.makeMeasureSpec(2400,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(1080,android.view.View.MeasureSpec.EXACTLY));
    }
    private void tilt(ShadowSensorManager sensors,float x,float y,float z){
        var event=ShadowSensorManager.createSensorEvent(3,Sensor.TYPE_ACCELEROMETER);
        event.values[0]=x;
        event.values[1]=y;
        event.values[2]=z;
        sensors.sendSensorEventToListeners(event);
    }
    private void elapse(long ms){
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }
    @Test public void turningUprightFromEitherSideExitsFullScreenWithoutReloading(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            var activity=screen.get();
            var sensors=shadowOf(activity.getSystemService(SensorManager.class));
            sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
            var full=activity.findViewById(androidx.media3.ui.R.id.exo_fullscreen);
            androidx.media3.ui.AspectRatioFrameLayout content=activity.findViewById(androidx.media3.ui.R.id.exo_content_frame);
            int original=activity.getRequestedOrientation();
            int landscape=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            int baseline=sensors.getListeners().size();
            player.seekTo(123456);
            idle();
            String mediaId=player.getCurrentMediaItem().mediaId;
            for(float side:new float[]{9.8f,-9.8f}){
                assertTrue(full.performClick());
                assertEquals(baseline+1,sensors.getListeners().size());
                tilt(sensors,0,9.8f,0);
                elapse(600);
                assertEquals(landscape,activity.getRequestedOrientation());
                tilt(sensors,side,0,0);
                tilt(sensors,0,9.8f,0);
                elapse(150);
                tilt(sensors,7,7,0);
                elapse(400);
                assertEquals(landscape,activity.getRequestedOrientation());
                tilt(sensors,0,0,9.8f);
                elapse(400);
                assertEquals(landscape,activity.getRequestedOrientation());
                tilt(sensors,0,9.8f,0);
                elapse(350);
                assertEquals(original,activity.getRequestedOrientation());
                assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,content.getResizeMode());
                assertEquals(baseline,sensors.getListeners().size());
                assertEquals(mediaId,player.getCurrentMediaItem().mediaId);
                assertEquals(123456,player.getCurrentPosition());
                assertTrue(player.getPlayWhenReady());
                assertFalse(activity.isFinishing());
            }
        }
    }
    @Test public void portraitExitIsCancelledInPipAndWhilePaused(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            var activity=screen.get();
            var sensors=shadowOf(activity.getSystemService(SensorManager.class));
            sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
            int baseline=sensors.getListeners().size();
            var full=activity.findViewById(androidx.media3.ui.R.id.exo_fullscreen);
            assertTrue(full.performClick());
            tilt(sensors,9.8f,0,0);
            tilt(sensors,0,9.8f,0);
            activity.onPictureInPictureModeChanged(true,app.getResources().getConfiguration());
            assertEquals(baseline,sensors.getListeners().size());
            elapse(400);
            activity.onPictureInPictureModeChanged(false,app.getResources().getConfiguration());
            assertEquals(baseline+1,sensors.getListeners().size());
            tilt(sensors,0,9.8f,0);
            screen.pause();
            elapse(400);
            assertEquals(baseline,sensors.getListeners().size());
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,activity.getRequestedOrientation());
            screen.resume();
            assertTrue(full.performClick());
            assertEquals(baseline,sensors.getListeners().size());
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,activity.getRequestedOrientation());
        }
    }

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

    // Only the decoder end signal is simulated. Exercise the actual MediaSession,
    // controller callbacks, Android activity result, and background lifecycle.
    private static final class TestPlayback extends ForwardingSimpleBasePlayer {
        private boolean ended;
        TestPlayback(Player player){super(player);}
        void endEpisode(){ended=true;invalidateState();}
        @Override protected State getState(){
            State state=super.getState();
            if(!ended||state.timeline.isEmpty())return state;
            return state.buildUpon().setPlayerError(null).setIsLoading(false)
                    .setPlaybackState(STATE_ENDED).setContentPositionMs(2_000_000).build();
        }
    }
    private TestPlayback withEndSignal(){
        TestPlayback playback=new TestPlayback(player);
        service.get().onGetSession(null).setPlayer(playback);
        return playback;
    }
    private void completesEpisode(boolean background){
        TestPlayback playback=withEndSignal();
        Intent open=episode("four",0).putExtra("return_result",true).putExtra("startfrom",0);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            if(background)screen.pause().stop();
            assertFalse(screen.get().isFinishing());
            assertNull(shadowOf(screen.get()).getResultIntent());
            playback.endEpisode();
            idle();
            assertTrue(screen.get().isFinishing());
            var result=shadowOf(screen.get());
            assertEquals(android.app.Activity.RESULT_OK,result.getResultCode());
            Intent reply=result.getResultIntent();
            assertEquals("com.mxtech.intent.result.VIEW",reply.getAction());
            assertEquals("playback_completion",reply.getStringExtra("end_by"));
            assertEquals(2_000_000,reply.getIntExtra("position",-1));
            assertEquals(2_000_000L,reply.getLongExtra("extra_position",-1));
            assertEquals(0,player.getMediaItemCount());
        }
    }
    @Test public void stremioAutomaticallyReceivesCompletionInForeground(){completesEpisode(false);}
    @Test public void stremioAutomaticallyReceivesCompletionWithScreenOff(){completesEpisode(true);}
    private void nextEpisode(String mode){
        TestPlayback playback=withEndSignal();
        Intent open=episode("four",0).putExtra("return_result",true);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            PlayerActivity activity=screen.get();
            shadowOf(activity).setCallingPackage("com.stremio.one");
            Intent link=new Intent(Intent.ACTION_VIEW,Uri.parse("stremio:///detail/series/tt1234567/tt1234567%3A1%3A5"))
                    .setPackage("com.stremio.one");
            var target=new NextEpisode(new Episode("north shore","tt1234567",0,1,5),link,false);
            activity.nextReady(mode.equals("stale")?"stale":player.getCurrentMediaItem().mediaId,target);
            switch(mode){
                case "instant" -> Settings.preferences(app).edit().putBoolean(Settings.COUNTDOWN,false).apply();
                case "disabled" -> Settings.preferences(app).edit().putBoolean(Settings.NEXT,false).apply();
                case "hidden" -> screen.pause().stop();
                case "locked" -> shadowOf(app.getSystemService(android.app.KeyguardManager.class)).setKeyguardLocked(true);
                case "pip" -> activity.enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder().build());
            }
            if(mode.equals("manual"))activity.onBackPressed();
            else playback.endEpisode();
            idle();
            if(mode.equals("normal")){
                assertFalse(activity.isFinishing());
                find(activity,"Playing in 10s");
                waitSeconds(9);
                find(activity,"Playing in 1s");
                assertFalse(activity.isFinishing());
                waitSeconds(1);
            }else if(mode.equals("cancel")){
                assertTrue(find(activity,"Cancel").performClick());
                waitSeconds(11);
                assertFalse(activity.isFinishing());
                assertNull(shadowOf(activity).getNextStartedActivity());
                activity.onBackPressed();
            }else if(mode.equals("now")){
                var play=find(activity,"Play now");
                while(!play.isClickable())play=(android.view.View)play.getParent();
                assertTrue(play.performClick());
            }
            assertTrue(activity.isFinishing());
            var result=shadowOf(activity);
            assertEquals(mode.equals("manual")?"user":"playback_completion",result.getResultIntent().getStringExtra("end_by"));
            Intent started=result.getNextStartedActivity();
            if(mode.equals("normal")||mode.equals("instant")||mode.equals("now")){
                assertNotNull(started);
                assertEquals(link.getData(),started.getData());
                assertEquals("com.stremio.one",started.getPackage());
                assertNull(result.getNextStartedActivity());
            } else assertNull(started);
        }
    }
    @Test public void nextEpisodeAtEndPreservesResult(){nextEpisode("normal");}
    @Test public void countdownCanBeCancelled(){nextEpisode("cancel");}
    @Test public void countdownCanBeBypassed(){nextEpisode("now");}
    @Test public void countdownCanBeDisabled(){nextEpisode("instant");}
    @Test public void closingDoesNotOpenAnotherEpisode(){nextEpisode("manual");}
    @Test public void staleLookupIgnored(){nextEpisode("stale");}
    @Test public void disabledDoesNotAdvance(){nextEpisode("disabled");}
    @Test public void noLaunchWhenBackgrounded(){nextEpisode("hidden");}
    @Test public void noLaunchWhenLocked(){nextEpisode("locked");}
    @Test public void noLaunchInPip(){nextEpisode("pip");}
    @Test public void offlineEndStartsTheNextFileWithoutLeavingThePlayer(){
        TestPlayback playback=withEndSignal();
        Intent open=Source.open(app,Uri.parse("content://downloads/all_downloads/41"),"North Shore S01E04");
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            Uri next=Uri.parse("content://downloads/all_downloads/42");
            Intent play=Source.open(app,next,"North Shore S01E05");
            screen.get().nextReady(player.getCurrentMediaItem().mediaId,
                    new NextEpisode(Episode.parse("North Shore S01E05"),play,true));
            playback.endEpisode();
            idle();
            waitSeconds(10);
            assertFalse(screen.get().isFinishing());
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
            assertEquals(next,player.getCurrentMediaItem().requestMetadata.mediaUri);
            assertTrue(player.getPlayWhenReady());
        }
    }
    @Test public void standalonePlaybackKeepsReplayControlsAfterEnding(){
        TestPlayback playback=withEndSignal();
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0)).setup()){
            idle();
            playback.endEpisode();
            idle();
            assertFalse(screen.get().isFinishing());
            assertEquals(1,player.getMediaItemCount());
        }
    }
    @Test public void earlierExitReportsPositionWithoutCompletion(){
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true)).setup()){
            idle();
            player.seekTo(123_456);
            idle();
            screen.get().onBackPressed();
            idle();
            Intent result=shadowOf(screen.get()).getResultIntent();
            assertEquals("user",result.getStringExtra("end_by"));
            assertEquals(123_456,result.getIntExtra("position",-1));
            assertEquals(123_456L,result.getLongExtra("extra_position",-1));
            assertEquals(123_456L,history.last().source.position);
        }
    }
    @Test public void replacedItemCannotCompleteOrStopAnotherEpisode(){
        TestPlayback playback=withEndSignal();
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true)).setup()){
            idle();
            screen.pause().stop();
            player.setMediaItem(Source.read(app,episode("five",0)).item("five"));
            idle();
            playback.endEpisode();
            idle();
            screen.get().onBackPressed();
            idle();
            assertNull(shadowOf(screen.get()).getResultIntent());
            assertEquals("five",player.getCurrentMediaItem().mediaId);
        }
    }

    @Test public void returnChannelSurvivesPictureInPictureAndSameEpisodeResume(){
        TestPlayback playback=withEndSignal();
        Intent open=episode("four",0).putExtra("return_result",true);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            screen.newIntent(episode("four",0));
            idle();
            screen.get().onPictureInPictureModeChanged(true,app.getResources().getConfiguration());
            screen.pause();
            assertFalse(screen.get().isFinishing());
            playback.endEpisode();
            idle();
            assertEquals("playback_completion",shadowOf(screen.get()).getResultIntent().getStringExtra("end_by"));
        }
    }
    @Test public void reusingActivityForOtherEpisodeCannotReturnItToOriginalCaller(){
        TestPlayback playback=withEndSignal();
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,episode("four",0).putExtra("return_result",true)).setup()){
            idle();
            screen.newIntent(episode("five",0));
            idle();
            playback.endEpisode();
            idle();
            assertFalse(screen.get().isFinishing());
            screen.get().onBackPressed();
            idle();
            assertNull(shadowOf(screen.get()).getResultIntent());
        }
    }

    @Test public void followingQueueWhileStoppedKeepsFirstResultAndLatestResume(){
        Intent open=episode("four",0).putExtra("return_result",true);
        try(var screen=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
            idle();
            String root=player.getCurrentMediaItem().mediaId;
            screen.pause().stop();
            player.stop();
            player.seekTo(40_000);
            for(int n=5;n<=6;n++){
                String name="North.Shore.S01E0"+n+".mkv";
                Source file=new Source(android.net.Uri.parse("https://cdn.test/"+name),name,"video/*",0);
                player.addMediaItem(file.item(root+"|"+n));
                player.seekToNextMediaItem();
                idle();
                assertEquals(1,player.getMediaItemCount());
                assertEquals(name,player.getCurrentMediaItem().mediaMetadata.title);
                assertFalse(screen.get().isFinishing());
                assertNull(shadowOf(screen.get()).getNextStartedActivity());
                player.seekTo(n*10_000);
                idle();
            }
            screen.restart().start().resume().visible();
            idle();
            assertEquals(root+"|6",player.getCurrentMediaItem().mediaId);
            screen.get().onBackPressed();
            idle();
            Intent result=shadowOf(screen.get()).getResultIntent();
            assertNotNull(result);
            assertEquals("user",result.getStringExtra("end_by"));
            assertEquals(40_000,result.getLongExtra("extra_position",-1));
            assertEquals(60_000,history.last().source.position);
            assertEquals(6,Episode.parse(history.last().source.title).number());
            assertEquals(0,player.getMediaItemCount());
        }
    }
}
