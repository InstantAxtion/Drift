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
public class EpisodeQueueTest {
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
    private final Source first=new Source(Uri.parse("https://cdn.test/North.Shore.S01E04.mkv"),
            "North.Shore.S01E04.mkv","video/*",0);
    private final List<String> opened=new CopyOnWriteArrayList<>();
    private final AtomicInteger attempts=new AtomicInteger();
    private ExoPlayer player;
    private EpisodeQueue queue;
    private final List<Integer> transitions=new ArrayList<>();

    @Before public void build(){
        DataSource.Factory factory=()->new ByteArrayDataSource(uri->{
            opened.add(uri.toString());return silence();
        });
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
    private static EpisodeQueue.Plan episode(int number){
        String name="North.Shore.S01E0"+number+".mkv";
        return new EpisodeQueue.Plan(new Source(Uri.parse("https://cdn.test/episode-"+number),name,"video/*",0),null);
    }
    private void start(EpisodeQueue.Lookup lookup){
        queue=new EpisodeQueue(app,player,history,new EpisodeFileHint(),(context,source,hint,caller)->{
            attempts.incrementAndGet();
            assertEquals("com.stremio.one",caller);
            return lookup.next(context,source,hint,caller);
        });
        player.setMediaItem(first.item("initial","com.stremio.one"));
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
        start((context,source,hint,caller)->hint.number()<6?episode(hint.number()+1):null);
        until(()->player.getMediaItemCount()==2);
        assertFalse(player.getPlayWhenReady());
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertFalse(power.isInteractive());
        assertEquals(3,attempts.get());
        assertEquals(2,Collections.frequency(transitions,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO));
        assertTrue(opened.contains("https://cdn.test/episode-5"));
        assertTrue(opened.contains("https://cdn.test/episode-6"));
        assertEquals(1,player.getMediaItemCount());
        assertEquals("North.Shore.S01E06.mkv",player.getCurrentMediaItem().mediaMetadata.title);
        assertEquals(0,history.restore(first).position);
        Intent result=queue.result(player.getCurrentMediaItem().mediaId,WatchHistory.key(first));
        assertEquals("playback_completion",result.getStringExtra("end_by"));
        assertEquals(2000,result.getLongExtra("extra_position",-1));
        assertNull(queue.result("different",WatchHistory.key(first)));
        assertNull(queue.result("initial",WatchHistory.key(episode(6).source())));
    }
    @Test public void disablingRemovesOnlyTheQueuedFile()throws Exception{
        start((context,source,hint,caller)->episode(5));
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
        Settings.preferences(app).edit().putBoolean(Settings.NEXT,false).apply();
        queue.settingsChanged();
        assertEquals(1,player.getMediaItemCount());
        assertFalse(player.getPlayWhenReady());
        assertEquals(2,attempts.get());
    }
    @Test public void foregroundCountdownHoldsUntilPlayNow()throws Exception{
        start((context,source,hint,caller)->hint.number()==4?episode(5):null);
        until(()->player.getMediaItemCount()==2);
        player.setPauseAtEndOfMediaItems(true);
        AtomicInteger reason=new AtomicInteger();
        player.addListener(new Player.Listener(){
            @Override public void onPlayWhenReadyChanged(boolean ready,int why){if(!ready)reason.set(why);}
        });
        player.play();
        until(()->reason.get()==Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM);
        assertEquals("initial",player.getCurrentMediaItem().mediaId);
        assertFalse(player.getPlayWhenReady());
        player.seekToNextMediaItem();
        player.setPauseAtEndOfMediaItems(false);
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertEquals("North.Shore.S01E05.mkv",player.getCurrentMediaItem().mediaMetadata.title);
        assertEquals("playback_completion",queue.result("initial",WatchHistory.key(first)).getStringExtra("end_by"));
    }
    @Test @Config(sdk=33) public void brokenConnectionResumesAtByteOffsetAndPlaysToTheEnd() throws Exception {
        player.release();
        ChapterIndex chapters=new ChapterIndex(()->{});
        var http=new DefaultHttpDataSource.Factory().setReadTimeoutMs(3000);
        var media=new DefaultMediaSourceFactory(()->new StreamReader(http.createDataSource(),chapters))
                .setLoadErrorHandlingPolicy(new StreamRecovery());
        player=new ExoPlayer.Builder(app,(a,b,c,d,e)->new Renderer[]{new SilentRenderer()})
                .setMediaSourceFactory(media).setLoadControl(StreamBuffer.create(app)).build();
        seconds=6;
        byte[] audio=silence();
        List<Integer> offsets=new CopyOnWriteArrayList<>();
        try(var server=new java.net.ServerSocket(0,2,java.net.InetAddress.getByName("127.0.0.1"))){
            Thread sender=new Thread(()->{
                while(!server.isClosed()){
                    try(var socket=server.accept()){
                        var input=new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream()));
                        int start=0;
                        String line;
                        while((line=input.readLine())!=null&&!line.isEmpty()){
                            if(line.toLowerCase(Locale.ROOT).startsWith("range: bytes="))
                                start=Integer.parseInt(line.substring(13,line.indexOf('-')));
                        }
                        offsets.add(start);
                        var out=socket.getOutputStream();
                        if(offsets.size()==2){
                            out.write("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
                            continue;
                        }
                        String status=start==0?"200 OK":"206 Partial Content\r\nContent-Range: bytes "+start+"-"+(audio.length-1)+"/"+audio.length;
                        out.write(("HTTP/1.1 "+status+"\r\nContent-Type: audio/wav\r\nContent-Length: "+(audio.length-start)
                                +"\r\nConnection: close\r\n\r\n").getBytes());
                        out.write(audio,start,offsets.size()==1?48044:audio.length-start);
                    }catch(IOException closed){return;}
                }
            });
            sender.setDaemon(true);
            sender.start();
            player.setMediaItem(MediaItem.fromUri("http://127.0.0.1:"+server.getLocalPort()+"/episode.wav"));
            player.prepare();
            player.play();
            until(()->player.getPlaybackState()==Player.STATE_ENDED);
            System.out.println("HTTP dropout, 503 and recovery. Byte offsets "+offsets+", end "+player.getCurrentPosition()+" ms");
            assertTrue(offsets.size()>=3);
            assertTrue(offsets.get(1)>0);
            assertEquals(offsets.get(1),offsets.get(2));
            assertEquals(6000,player.getCurrentPosition());
        }
    }
    @Test public void lookupFailureDoesNotInterruptPlaybackOrContinuouslyRetry()throws Exception{
        start((context,source,hint,caller)->{throw new IOException();});
        until(()->attempts.get()==1);
        player.play();
        until(()->player.getPlaybackState()==Player.STATE_ENDED);
        assertEquals(1,player.getMediaItemCount());
        assertEquals(1,attempts.get());
        assertNull(player.getPlayerError());
    }
    @Test public void newlyAddedPackCanAppearOnOneDelayedRetry()throws Exception {
        seconds=90;
        start((context,source,hint,caller)->{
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
        start((context,source,hint,caller)->{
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
        assertFalse(opened.contains("https://cdn.test/episode-5"));
    }
}
