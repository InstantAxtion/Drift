package app.drift.player;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.*;
import java.util.*;
import java.util.concurrent.*;

/** A one-item lookahead owned by the media service. No Activity, alarm or screen wakeup required. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class EpisodeQueue implements Player.Listener {
    interface Observer {void ready(String id,NextEpisode next);}
    record Plan(Source source,NextEpisode fallback){}
    interface Lookup {Plan next(Context app,Source source,Episode current,String caller) throws Exception;}
    private Observer observer;
    private NextEpisode fallback;

    static Plan find(Context app,Source source,Episode current,String caller){
        NextEpisode download=NextEpisode.downloadedAfter(app,source.uri,current,caller);
        if(download!=null)return new Plan(Source.read(app,download.intent()),null);
        if(!Source.web(source.uri)||!NextEpisode.stremio(caller))return null;
        NextEpisode next=NextEpisode.find(app,source,current,caller,Cinemeta::fetch);
        if(next==null)return null;
        Source match=Settings.enabled(app,Settings.PACKS)
                ?SeasonPack.match(source,current,next.episode(),SeasonPack::fetch):null;
        return new Plan(match,next);
    }
    void observe(Observer observer){
        this.observer=observer;
        if(fallback!=null)observer.ready(selected,fallback);
    }
    void forget(Observer observer){
        if(this.observer==observer)this.observer=null;
    }

    private final Context app;
    private final Player player;
    private final WatchHistory history;
    private final EpisodeFileHint hints;
    private final Lookup lookup;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> task;
    private String selected,originalId,originalKey;
    private Intent firstResult;
    private int generation;
    private boolean released;
    private boolean retried;
    private final Runnable retry=this::retry;
    private void retry(){
        if(!enabled()||!player.isPlaying())return;
        task=null;
        refresh();
    }

    EpisodeQueue(Context app,Player player,WatchHistory history,EpisodeFileHint hints,
                Lookup lookup){
        this.app=app;
        this.player=player;
        this.history=history;
        this.hints=hints;
        this.lookup=lookup;
        player.addListener(this);
    }

    static String root(String id){
        int delimiter=id.indexOf('|');
        return delimiter<0?id:id.substring(0,delimiter);
    }
    static boolean follows(String previous,MediaItem item){
        return previous!=null&&item!=null&&!item.mediaId.equals(previous)
                &&item.mediaId.startsWith(root(previous)+"|")&&Source.from(item)!=null;
    }
    Intent result(String id,String key){
        return id!=null&&root(id).equals(originalId)&&key!=null&&key.equals(originalKey)?firstResult:null;
    }
    @Override public void onPositionDiscontinuity(Player.PositionInfo before, Player.PositionInfo after,int reason){
        if(before.mediaItem==null||!follows(before.mediaItem.mediaId,after.mediaItem))return;
        Source previous=Source.from(before.mediaItem);
        if(previous==null)return;
        Timeline timeline=player.getCurrentTimeline();
        long duration=before.mediaItemIndex>=0&&before.mediaItemIndex<timeline.getWindowCount()
                ?timeline.getWindow(before.mediaItemIndex,new Timeline.Window()).getDurationMs():0;
        boolean ended=reason==Player.DISCONTINUITY_REASON_AUTO_TRANSITION;
        Intent result=PlaybackResult.create(before.contentPositionMs,duration,
                ended?Player.STATE_ENDED:Player.STATE_READY,true,true);
        if("playback_completion".equals(result.getStringExtra("end_by")))history.finish(previous);
        else history.save(previous,before.contentPositionMs,duration);
        if(before.mediaItem.mediaId.equals(root(before.mediaItem.mediaId))){
            originalId=before.mediaItem.mediaId;
            originalKey=WatchHistory.key(previous);
            firstResult=result;
        }
    }
    @Override public void onEvents(Player ignored,Player.Events events){
        if(events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION,Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_TIMELINE_CHANGED,Player.EVENT_PLAYER_ERROR))refresh();
    }
    private boolean enabled(){
        return !released&&Settings.enabled(app,Settings.NEXT);
    }
    void refresh(){
        if(released)return;
        MediaItem item=player.getCurrentMediaItem();
        String id=item==null?null:item.mediaId;
        if(!Objects.equals(selected,id)){
            cancel();
            selected=id;
            retried=false;
            if(id==null||!root(id).equals(originalId))firstResult=null;
            int index=player.getCurrentMediaItemIndex();
            if(index>0&&item!=null&&follows(player.getMediaItemAt(index-1).mediaId,item))
                player.removeMediaItems(0,index);
        }
        if(task!=null||item==null||!enabled()||player.getPlaybackState()!=Player.STATE_READY
                ||player.getPlayerError()!=null||player.isCurrentMediaItemLive()
                ||player.isCurrentMediaItemDynamic()||player.getMediaItemCount()!=1)return;
        Source source=Source.from(item);
        String caller=item.requestMetadata.extras==null?null:item.requestMetadata.extras.getString("drift.caller");
        if(source==null||!(NextEpisode.download(source.uri)||NextEpisode.stremio(caller)&&Source.web(source.uri)))return;
        Episode current=Episode.identify(source,hints.forUri(source.uri));
        if(current==null)return;
        int expected=++generation;
        task=worker.submit(()->{
            try {
                Plan next=lookup.next(app,source,current,caller);
                if(next==null||Thread.currentThread().isInterrupted())return;
                main.post(()->enqueue(id,expected,next,caller));
            } catch(Exception unavailable){
                // Allow a single retry for a transient failure
                // while it plays, without waking a sleeping phone or polling.
                main.post(()->{
                    if(expected!=generation||retried||!enabled())return;
                    retried=true;
                    main.postDelayed(retry,30_000);
                });
            }
        });
    }
    private void enqueue(String id,int expected,Plan next,String caller){
        if(expected!=generation||!enabled()||player.getPlayerError()!=null
                ||player.getCurrentMediaItem()==null||!id.equals(player.getCurrentMediaItem().mediaId)
                ||player.getMediaItemCount()!=1||player.getPlaybackState()==Player.STATE_ENDED
                ||player.getPlaybackState()==Player.STATE_IDLE||player.isCurrentMediaItemLive()
                ||player.isCurrentMediaItemDynamic())return;
        if(next.source()!=null){
            player.addMediaItem(next.source().item(root(id)+"|"+UUID.randomUUID(),caller));
        }else{
            fallback=next.fallback();
            if(observer!=null&&fallback!=null)observer.ready(id,fallback);
        }
    }
    void settingsChanged(){
        cancel();
        retried=false;
        int index=player.getCurrentMediaItemIndex()+1;
        if(index<player.getMediaItemCount()&&follows(selected,player.getMediaItemAt(index))){
            player.removeMediaItem(index);
        }
        refresh();
    }
    private void cancel(){
        fallback=null;
        generation++;
        main.removeCallbacks(retry);
        if(task!=null)task.cancel(true);
        task=null;
    }
    void release(){
        released=true;
        cancel();
        worker.shutdownNow();
        player.removeListener(this);
        observer=null;
    }
}
