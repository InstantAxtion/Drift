package app.drift.player;

import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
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

    private static class Playback {
        long startup=-1,stalls,waiting,maxBuffer;
        @Override public String toString(){
            return "start="+startup+"ms, stalls="+stalls+", stalled="+waiting+"ms, peak="+maxBuffer+"ms";
        }
    }
    // Drive Media3's actual loading and playback decisions in 20 ms steps. The
    // simulated 4 Mbps episode fits in the memory budget even at 90 s ahead.
    private Playback simulate(DefaultLoadControl load,int initialMbps,boolean slowdown){
        Playback run=new Playback();
        load.onPrepared(id);
        long buffered=0,position=0;
        boolean playing=false;
        for(now=0;now<210_000;now+=20){
            int mbps=slowdown&&now>=100_000&&now<180_000?1:initialMbps;
            var p=at(position,buffered,run.startup>=0&&!playing);
            boolean reading=load.shouldContinueLoading(p);
            if(!playing&&load.shouldStartPlayback(p)){
                playing=true;
                if(run.startup<0)run.startup=now;
            }
            if(playing&&buffered<20){playing=false;run.stalls++;}
            if(playing){buffered-=20;position+=20;}
            else if(run.startup>=0)run.waiting+=20;
            if(reading)buffered+=20*mbps/4;
            run.maxBuffer=Math.max(run.maxBuffer,buffered);
        }
        load.onReleased(id);
        return run;
    }
    @Test public void compareAgainst211UnderTheSameDeliveryRates(){
        Playback old=simulate(new DefaultLoadControl(),8,true);
        Playback next=simulate(drift(256*MIB),8,true);
        System.out.println("8 Mbps with an 80 s dip to 1 Mbps. 2.11 "+old+" | 2.12 "+next);
        assertTrue(next.startup<old.startup);
        assertTrue(old.stalls>0);
        assertEquals(0,next.stalls);
        assertTrue(next.maxBuffer<=90_040);
        for(int rate:new int[]{3,4,5,12}){
            Playback before=simulate(new DefaultLoadControl(),rate,false);
            Playback after=simulate(drift(256*MIB),rate,false);
            System.out.println("Constant "+rate+" Mbps. 2.11 "+before+" | 2.12 "+after);
            if(rate<6)assertEquals(before.startup,after.startup);
            assertTrue(after.stalls<=before.stalls);
            if(rate>=4)assertEquals(0,after.waiting);
        }
    }
}
