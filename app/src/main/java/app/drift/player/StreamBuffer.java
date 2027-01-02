package app.drift.player;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** One instance per player, accessed on ExoPlayer's playback thread. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class StreamBuffer extends DefaultLoadControl {
    private static final long NORMAL_US=DEFAULT_MAX_BUFFER_MS*1000L;
    private static final int MIB=1024*1024;
    private final Timeline.Window window=new Timeline.Window();
    private final Timeline.Period periodInfo=new Timeline.Period();
    private final BooleanSupplier unmetered;
    private final LongSupplier clock;
    private final long extraLimit;
    private long nextNetworkCheck;
    private boolean allowExtra;
    private MediaPeriodId sampledPeriod;
    private long sampledAtMs,sampledPositionUs,sampledBufferUs;
    private volatile boolean saver;
    private MediaPeriodId measured,stalled;
    private long sampleTime,edge,lastStall;
    private int fastSamples,stalls;
    private boolean loading,refilling;
    void setSaver(boolean enabled){saver=enabled;}

    static StreamBuffer create(Context app) {
        ActivityManager device=app.getSystemService(ActivityManager.class);
        ConnectivityManager network=app.getSystemService(ConnectivityManager.class);
        long heap=device==null||device.isLowRamDevice()?0:Runtime.getRuntime().maxMemory();
        return new StreamBuffer(heap,()->{
            try {return network!=null&&!network.isActiveNetworkMetered();}
            catch(SecurityException unavailable){return false;}
        },SystemClock::elapsedRealtime);
    }

    StreamBuffer(long heapBytes,BooleanSupplier unmetered,LongSupplier clock){
        // Let Media3 enforce its track-specific byte limit even for large 4K files.
        super(new DefaultAllocator(true,C.DEFAULT_BUFFER_SEGMENT_SIZE),60_000,90_000,
                DEFAULT_BUFFER_FOR_PLAYBACK_MS,7000,DEFAULT_TARGET_BUFFER_BYTES,false,0,false);
        this.unmetered=unmetered;
        this.clock=clock;
        extraLimit=Math.min(80L*MIB,heapBytes/4);
    }

    private boolean onDemand(Parameters p){
        if(p.timeline.isEmpty()||p.mediaPeriodId.isAd()||p.targetLiveOffsetUs!=C.TIME_UNSET)return false;
        int index=0;
        if(p.timeline.getWindowCount()>1){
            int period=p.timeline.getIndexOfPeriod(p.mediaPeriodId.periodUid);
            if(period==C.INDEX_UNSET)return false;
            index=p.timeline.getPeriod(period,periodInfo).windowIndex;
        }
        p.timeline.getWindow(index,window);
        Uri uri=window.mediaItem.localConfiguration!=null?window.mediaItem.localConfiguration.uri:
                window.mediaItem.requestMetadata.mediaUri;
        if(uri==null||window.isDynamic||window.isLive()||window.durationUs<=0)return false;
        String scheme=uri.getScheme();
        return "https".equals(scheme)||"http".equals(scheme);
    }

    @Override public boolean shouldContinueLoading(Parameters p){
        if(!super.shouldContinueLoading(p)){loading=false;return false;}
        long now=clock.getAsLong();
        // Time the advancing edge of the buffer during active downloads. Idle
        // time between bursts and jumps to another item aren't throughput.
        long end=p.playbackPositionUs+p.bufferedDurationUs;
        if(!loading||!p.mediaPeriodId.equals(measured)||end<edge){
            if(!p.mediaPeriodId.equals(measured)||end<edge)fastSamples=0;
            measured=p.mediaPeriodId;
            sampleTime=now;
            edge=end;
            loading=true;
        }else if(now-sampleTime>=2_000){
            double speed=(end-edge)/((now-sampleTime)*1000d*p.playbackSpeed);
            fastSamples=speed>=3?Math.min(3,fastSamples+1):0;
            sampleTime=now;
            edge=end;
        }
        if(p.bufferedDurationUs>=NORMAL_US){
            // Only grow beyond the normal reserve if the connection and heap allow it.
            if(saver||!p.playWhenReady||getAllocator().getTotalBytesAllocated()>=extraLimit||!onDemand(p))return false;
            if(fastSamples>=3&&p.bufferedDurationUs>=65_000_000L
                    &&(!p.mediaPeriodId.equals(stalled)||now-lastStall>=60_000)){
                loading=false;
                return false;
            }
            if(now>=nextNetworkCheck){
                allowExtra=unmetered.getAsBoolean();
                nextNetworkCheck=now+5000;
            }
            if(!allowExtra)return false;
        }
        return true;
    }

    @Override public boolean shouldStartPlayback(Parameters p){
        if(!p.rebuffering)refilling=false;
        if(super.shouldStartPlayback(p)){
            refilling=false;
            sampledPeriod=null;
            return true;
        }
        long playoutUs=Util.getPlayoutDurationForMediaDuration(p.bufferedDurationUs,p.playbackSpeed);
        if(p.rebuffering){
            if(!onDemand(p))return playoutUs>=DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS*1000L;
            long now=clock.getAsLong();
            if(!refilling||!p.mediaPeriodId.equals(stalled)){
                stalls=p.mediaPeriodId.equals(stalled)&&now-lastStall<60_000?Math.min(3,stalls+1):1;
                stalled=p.mediaPeriodId;
                lastStall=now;
                fastSamples=0;
                refilling=true;
            }
            long target=stalls==1?3_500_000L:stalls==2?5_000_000L:7_000_000L;
            if(playoutUs<target)return false;
            refilling=false;
            return true;
        }
        if(!onDemand(p))return false;
        // Measure how quickly playable media arrives, not a nominal Wi-Fi speed.
        // A slow or unmeasured source keeps Media3's normal one-second threshold.
        long now=clock.getAsLong();
        if(!p.mediaPeriodId.equals(sampledPeriod)||sampledPositionUs!=p.playbackPositionUs
                ||playoutUs<sampledBufferUs){
            sampledPeriod=p.mediaPeriodId;
            sampledPositionUs=p.playbackPositionUs;
            sampledBufferUs=playoutUs;
            sampledAtMs=now;
            return false;
        }
        // Require at least 250 ms of new data arriving at 1.5x playback speed.
        long growth=playoutUs-sampledBufferUs;
        if(playoutUs<500_000||growth<250_000||growth<(now-sampledAtMs)*1500L)return false;
        sampledPeriod=null;
        return true;
    }
}
