package app.drift.player;

import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import androidx.media3.exoplayer.source.chunk.MediaChunkIterator;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.upstream.BandwidthMeter;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class StreamBufferTest {
    private static final long MIB=1024*1024;
    private static final String WEB="https://example.org/video.mp4";
    private final PlayerId id=new PlayerId("test");
    private final MediaPeriodId period=new MediaPeriodId("episode");
    private Timeline video=timeline(WEB,false);
    private long now;
    private boolean unmetered=true;
    private final AtomicInteger checks=new AtomicInteger();

    private Timeline timeline(String uri,boolean dynamic){
        return new SinglePeriodTimeline(2_400_000_000L,true,dynamic,false,null,MediaItem.fromUri(uri));
    }
    private LoadControl.Parameters at(long positionMs,long bufferedMs,boolean rebuffering){
        return new LoadControl.Parameters(id,video,period,positionMs*1000,bufferedMs*1000,
                1f,true,rebuffering,C.TIME_UNSET,C.TIME_UNSET);
    }
    private StreamBuffer drift(long heap){
        return new StreamBuffer(heap,()->{checks.incrementAndGet();return unmetered;},()->now);
    }
    @Test public void fasterStartNeedsAHealthyMeasuredRateAndResetsOnSeek(){
        var load=drift(256*MIB);
        load.onPrepared(id);
        assertFalse(load.shouldStartPlayback(at(0,100,false)));
        now=200;
        assertTrue(load.shouldStartPlayback(at(0,500,false)));
        assertFalse(load.shouldStartPlayback(at(23_000,500,false)));
        now=800;
        assertFalse(load.shouldStartPlayback(at(23_000,999,false)));
        assertTrue(load.shouldStartPlayback(at(23_000,1000,false)));
        assertFalse(load.shouldStartPlayback(at(23_000,2000,true)));
        assertTrue(load.shouldStartPlayback(at(23_000,3500,true)));
        load.onReleased(id);
    }

    @Test public void newReserveUsesBurstsAndBacksOffAtMemoryAndNetworkLimits(){
        var load=drift(256*MIB);
        load.onPrepared(id);
        assertTrue(load.shouldContinueLoading(at(0,0,false)));
        assertTrue(load.shouldContinueLoading(at(0,50_000,false)));
        assertTrue(load.shouldContinueLoading(at(0,89_999,false)));
        assertFalse(load.shouldContinueLoading(at(0,90_000,false)));
        assertFalse(load.shouldContinueLoading(at(0,70_000,false)));
        assertTrue(load.shouldContinueLoading(at(0,59_000,false)));
        assertEquals(1,checks.get());
        now=5001;
        unmetered=false;
        assertFalse(load.shouldContinueLoading(at(0,51_000,false)));
        assertTrue(load.shouldContinueLoading(at(0,49_000,false)));
        assertEquals(2,checks.get());
        load.onReleased(id);
        unmetered=true;
        for(long heap:new long[]{0,4*MIB}){
            var limited=drift(heap);
            limited.onPrepared(id);
            while(limited.getAllocator().getTotalBytesAllocated()<heap/4)limited.getAllocator().allocate();
            assertTrue(limited.shouldContinueLoading(at(0,49_000,false)));
            assertFalse(limited.shouldContinueLoading(at(0,50_000,false)));
            limited.onReleased(id);
        }
    }

    @Test public void localFilesAndLiveStreamsKeepTheOriginalBufferRules(){
        for(Timeline t:new Timeline[]{timeline("content://example.org/file",false),timeline(WEB,true),Timeline.EMPTY}){
            video=t;
            var load=drift(512*MIB);
            load.onPrepared(id);
            assertTrue(load.shouldContinueLoading(at(0,0,false)));
            assertFalse(load.shouldContinueLoading(at(0,50_000,false)));
            assertFalse(load.shouldStartPlayback(at(0,100,false)));
            now+=100;
            assertFalse(load.shouldStartPlayback(at(0,500,false)));
            assertTrue(load.shouldStartPlayback(at(0,1000,false)));
            assertTrue(load.shouldStartPlayback(at(0,2000,true)));
            load.onReleased(id);
        }
        assertEquals(0,checks.get());
    }
    @Test public void repeatedUnderrunsIncreaseReserveUntilTheConnectionStabilizes(){
        var load=drift(256*MIB);
        load.onPrepared(id);
        for(int goal:new int[]{3500,5000,7000,7000,3500}){
            assertFalse(load.shouldStartPlayback(at(1000,goal-1,true)));
            assertTrue(load.shouldStartPlayback(at(1000,goal,true)));
            now+=now==30_000?60_001:10_000;
        }
        assertTrue(load.shouldContinueLoading(at(0,55_000,false)));
        load.setSaver(true);
        assertFalse(load.shouldContinueLoading(at(0,55_000,false)));
        assertTrue(load.shouldContinueLoading(at(0,40_000,false)));
        load.onReleased(id);
    }
    @Test public void sustainedFastDeliveryNeedsLessSpeculativeData(){
        var load=drift(256*MIB);
        load.onPrepared(id);
        for(int i=0;i<4;i++){
            now=2000L*i;
            assertTrue(load.shouldContinueLoading(at(now,10_000L*i,false)));
        }
        assertFalse(load.shouldContinueLoading(at(7000,65_000,false)));
        load.onReleased(id);
    }

    private static class Playback {
        long startup=-1,stalls,waiting,maxBuffer;
        @Override public String toString(){
            return "start="+startup+"ms, stalls="+stalls+", stalled="+waiting+"ms, peak="+maxBuffer+"ms";
        }
    }
    // Drive Media3's actual loading and playback decisions in 20 ms steps. The
    // simulated 4 Mbps episode fits in the memory budget even at 90 s ahead.
    private Playback simulate(DefaultLoadControl load,int initialMbps,boolean slowdown){
        return simulate(load,initialMbps,slowdown,Long.MAX_VALUE);
    }
    private Playback simulate(DefaultLoadControl load,int initialMbps,boolean slowdown,long duration){
        Playback run=new Playback();
        load.onPrepared(id);
        long buffered=0,position=0;
        boolean playing=false;
        for(now=0;now<(duration==Long.MAX_VALUE?210_000:600_000)&&position<duration;now+=20){
            int mbps=slowdown&&now>=100_000&&now<180_000?1:initialMbps;
            var p=at(position,buffered,run.startup>=0&&!playing);
            boolean reading=load.shouldContinueLoading(p);
            if(!playing&&(buffered>=duration-position||load.shouldStartPlayback(p))){
                playing=true;
                if(run.startup<0)run.startup=now;
            }
            if(playing&&buffered<20){playing=false;run.stalls++;}
            if(playing){buffered-=20;position+=20;}
            else if(run.startup>=0)run.waiting+=20;
            if(reading)buffered=Math.min(duration-position,buffered+20*mbps/4);
            run.maxBuffer=Math.max(run.maxBuffer,buffered);
        }
        load.onReleased(id);
        if(duration!=Long.MAX_VALUE)assertEquals(duration,position);
        return run;
    }
    @Test public void compareAgainst211UnderTheSameDeliveryRates(){
        Playback old=simulate(new DefaultLoadControl(),8,true);
        Playback next=simulate(drift(256*MIB),8,true);
        System.out.println("8 Mbps with an 80 s dip to 1 Mbps. 2.11 "+old+" | 2.25 "+next);
        assertTrue(next.startup<old.startup);
        assertTrue(old.stalls>0);
        assertEquals(0,next.stalls);
        assertTrue(next.maxBuffer<=90_040);
        for(int rate:new int[]{3,4,5,12}){
            Playback before=simulate(new DefaultLoadControl(),rate,false);
            Playback after=simulate(drift(256*MIB),rate,false);
            System.out.println("Constant "+rate+" Mbps. 2.11 "+before+" | 2.25 "+after);
            if(rate<6)assertEquals(before.startup,after.startup);
            assertTrue(after.stalls<=before.stalls);
            if(rate>=4)assertEquals(0,after.waiting);
        }
    }
    @Test public void fewerInterruptionsWhenTheFixedQualityFileIsTooLarge(){
        // At 0.75x delivery neither fast startup nor extra headroom can kick in.
        // The earlier player used a fixed 3.5 s refill after every interruption.
        var previous=new DefaultLoadControl.Builder().setBufferDurationsMs(
                60_000,90_000,DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,3500).build();
        Playback before=simulate(previous,3,false);
        Playback after=simulate(drift(256*MIB),3,false);
        System.out.println("3 Mbps for 210 s, 4 Mbps file. 2.24 "+before+" | 2.25 "+after);
        assertEquals(before.startup,after.startup);
        assertTrue(after.stalls<before.stalls);
        // Same data deficit, up to one extra reserve buffered at the cutoff.
        assertTrue(after.waiting<=before.waiting+7000);
        before=simulate(previous,3,false,180_000);
        after=simulate(drift(256*MIB),3,false,180_000);
        System.out.println("180 s full video on 3 Mbps, 4 Mbps file. 2.24 "+before+" | 2.25 "+after);
        assertTrue(after.stalls<before.stalls);
        assertEquals(before.startup,after.startup);
        assertTrue(Math.abs(after.waiting-before.waiting)<=7000);
    }
    private Format track(int bps){
        return new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setAverageBitrate(bps).build();
    }
    @Test public void adaptiveSelectionDropsEarlyAndWaitsForRecoveryBeforeUpgrading(){
        var meter=new BandwidthMeter(){
            long rate=8_000_000;
            @Override public long getBitrateEstimate(){return rate;}
            @Override public androidx.media3.datasource.TransferListener getTransferListener(){return null;}
            @Override public void addEventListener(android.os.Handler h,EventListener listener){}
            @Override public void removeEventListener(EventListener listener){}
        };
        var group=new TrackGroup(track(500_000),track(1_800_000),track(4_000_000));
        var selection=PlaybackService.adaptiveTracks().createTrackSelections(
                new ExoTrackSelection.Definition[]{new ExoTrackSelection.Definition(group,0,1,2)},meter,period,video)[0];
        for(long[] step:new long[][]{
                {8_000_000,0,4_000_000},
                {1_000_000,31,500_000},
                {8_000_000,12,500_000},
                {8_000_000,16,4_000_000}}){
            meter.rate=step[0];
            selection.updateSelectedTrack(0,step[1]*1_000_000,C.TIME_UNSET,java.util.Collections.emptyList(),
                    new MediaChunkIterator[]{MediaChunkIterator.EMPTY,MediaChunkIterator.EMPTY,MediaChunkIterator.EMPTY});
            assertEquals(step[2],selection.getSelectedFormat().bitrate);
        }
    }
}
