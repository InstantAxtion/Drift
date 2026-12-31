package app.drift.player;

import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.io.IOException;
import java.nio.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
public class TorBoxPlaybackTest {
    private static final class SilentRenderer extends BaseRenderer {
        private final DecoderInputBuffer buffer=new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL);
        SilentRenderer(){super(C.TRACK_TYPE_AUDIO);}
        @Override public String getName(){return "Test audio";}
        @Override public boolean isReady(){return hasReadStreamToEnd()||isSourceReady();}
        @Override public boolean isEnded(){return hasReadStreamToEnd()&&isCurrentStreamFinal();}
        @Override public int supportsFormat(Format format){
            return RendererCapabilities.create(MimeTypes.isAudio(format.sampleMimeType)
                    ?C.FORMAT_HANDLED:C.FORMAT_UNSUPPORTED_TYPE);
        }
        @Override public void render(long position,long time){
            if(hasReadStreamToEnd())return;
            buffer.clear();
            readSource(getFormatHolder(),buffer,0);
        }
    }
    private int seconds=2;
    private byte[] silence(){
        // Silent PCM. Let ExoPlayer demux it and decide when to
        // buffer, play and naturally transition between items without any UI.
        int size=16000*seconds;
        return ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes()).putInt(36+size).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short)1).putShort((short)1).putInt(8000).putInt(16000)
                .putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(size).array();
    }
    private final Context app=RuntimeEnvironment.getApplication();
    private final WatchHistory history=new WatchHistory(app);
    private final Source first=new Source(Uri.parse("https://cdn.torbox.app/North.Shore.S01E04.mkv"),
            "North.Shore.S01E04.mkv","video/*",0);
    private final List<String> opened=new CopyOnWriteArrayList<>();
    private final AtomicInteger attempts=new AtomicInteger();
    private ExoPlayer player;
    private TorBoxQueue queue;
    private final TorBoxLinks links=new TorBoxLinks(file->Uri.parse("https://cdn.torbox.app/episode-"+file.episode().number()));
    private final List<Integer> transitions=new ArrayList<>();

    @Before public void build(){
        Settings.preferences(app).edit().putString(TorBoxApi.ACCESS,"test-only").apply();
        var factory=new ResolvingDataSource.Factory(()->new ByteArrayDataSource(uri->{
            opened.add(uri.toString());return silence();
        }),links);
        player=new ExoPlayer.Builder(app,(a,b,c,d,e)->new Renderer[]{new SilentRenderer()})
                .setMediaSourceFactory(new DefaultMediaSourceFactory(factory))
                .setLoadControl(StreamBuffer.create(app)).build();
        player.addListener(new Player.Listener(){
            @Override public void onMediaItemTransition(MediaItem item,int reason){transitions.add(reason);}
        });
    }
    @After public void close(){
        if(queue!=null)queue.release();
        player.release();
    }
    private static TorBoxFile episode(int number){
        String name="North.Shore.S01E0"+number+".mkv";
        return new TorBoxFile(1,number,name,Episode.parse(name));
    }
    private void start(TorBoxQueue.Lookup lookup){
        queue=new TorBoxQueue(app,player,history,new EpisodeFileHint(),links,hint->{
            attempts.incrementAndGet();
            return lookup.next(hint);
        });
        player.setMediaItem(first.item("initial"));
        player.prepare();
    }
    private void until(BooleanSupplier condition) throws Exception {
        long timeout=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(!condition.getAsBoolean()&&System.nanoTime()<timeout){
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
            if(player.getPlayerError()!=null)throw new AssertionError(player.getPlayerError());
            Thread.sleep(2);
        }
        assertTrue("player="+player.getPlaybackState()+" items="+player.getMediaItemCount()
                +" attempts="+attempts+" opened="+opened+" transitions="+transitions,condition.getAsBoolean());
    }
    @Test public void lockedPlayerAdvancesTwiceWithoutActivityAndKeepsFirstResult() throws Exception {
        PowerManager power=app.getSystemService(PowerManager.class);
        shadowOf(power).setIsInteractive(false);
        history.save(first,1200,2000);
        start(hint->hint.episode().number()<6?episode(hint.episode().number()+1):null);
        until(()->player.getMediaItemCount()==2);
        assertFalse(player.getPlayWhenReady());
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertFalse(power.isInteractive());
        assertEquals(3,attempts.get());
        assertEquals(2,Collections.frequency(transitions,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO));
        assertTrue(opened.contains("https://cdn.torbox.app/episode-5"));
        assertTrue(opened.contains("https://cdn.torbox.app/episode-6"));
        assertEquals(1,player.getMediaItemCount());
        assertEquals("North.Shore.S01E06.mkv",player.getCurrentMediaItem().mediaMetadata.title);
        assertEquals(0,history.restore(first).position);
        Intent result=queue.result(player.getCurrentMediaItem().mediaId,WatchHistory.key(first));
        assertEquals("playback_completion",result.getStringExtra("end_by"));
        assertEquals(2000,result.getLongExtra("extra_position",-1));
        assertNull(queue.result("different",WatchHistory.key(first)));
        assertNull(queue.result("initial",WatchHistory.key(episode(6).source())));
    }
    @Test public void disablingOrDisconnectingRemovesOnlyTheQueuedFile()throws Exception{
        start(hint->episode(5));
        until(()->player.getMediaItemCount()==2);
        player.seekTo(550);
        Settings.preferences(app).edit().putBoolean(Settings.NEXT,false).apply();
        queue.settingsChanged();
        assertEquals(1,player.getMediaItemCount());
        assertEquals("initial",player.getCurrentMediaItem().mediaId);
        assertEquals(550,player.getCurrentPosition());
        Settings.preferences(app).edit().putBoolean(Settings.NEXT,true).apply();
        queue.settingsChanged();
        until(()->player.getMediaItemCount()==2);
        Settings.preferences(app).edit().remove(TorBoxApi.ACCESS).apply();
        queue.settingsChanged();
        assertEquals(1,player.getMediaItemCount());
        assertFalse(player.getPlayWhenReady());
        assertEquals(2,attempts.get());
    }
    @Test public void lookupFailureDoesNotInterruptPlaybackOrContinuouslyRetry()throws Exception{
        start(hint->{throw new IOException();});
        until(()->attempts.get()==1);
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertEquals(1,player.getMediaItemCount());
        assertEquals(1,attempts.get());
        assertNull(player.getPlayerError());
    }
    @Test public void newlyAddedPackCanAppearOnOneDelayedRetry()throws Exception {
        seconds=90;
        start(hint->{
            if(attempts.get()==1)throw new IOException("Still adding pack");
            return episode(5);
        });
        player.play();
        until(()->player.isPlaying()&&attempts.get()==1);
        shadowOf(Looper.getMainLooper()).idle();
        // Exercise the single scheduled retry while the current stream is still active.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
        until(()->player.getMediaItemCount()==2);
        assertEquals(2,attempts.get());
        assertEquals("initial",player.getCurrentMediaItem().mediaId);
    }
    @Test public void cancelledResultCannotAttachToReplacementMovie()throws Exception{
        CountDownLatch entered=new CountDownLatch(1),finish=new CountDownLatch(1);
        start(hint->{
            entered.countDown();
            try {finish.await(3,TimeUnit.SECONDS);}catch(InterruptedException ignored){}
            return episode(5);
        });
        until(()->entered.getCount()==0);
        player.setMediaItem(MediaItem.fromUri("https://remote.test/an-unrelated-film.mp4"));
        finish.countDown();
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertEquals(1,attempts.get());
        assertEquals(1,player.getMediaItemCount());
        assertTrue(opened.contains("https://remote.test/an-unrelated-film.mp4"));
        assertFalse(opened.contains("https://cdn.torbox.app/episode-5"));
    }
}
