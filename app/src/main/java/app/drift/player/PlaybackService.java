package app.drift.player;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlaybackService extends MediaSessionService {
    // Receiver and service both run on the main thread in the app process.
    private static PlaybackService active;
    private static int visiblePlayers;
    private PlaybackPower power;
    private MediaSession session;
    private ExoPlayer player;
    private final EpisodeFileHint filenames=new EpisodeFileHint();
    private WatchHistory history;
    private EpisodeQueue queue;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Runnable chapterObserver;
    private final ChapterIndex chapters=new ChapterIndex(()->main.post(()->{
        if(chapterObserver!=null)chapterObserver.run();
    }));
    private StreamBuffer buffer;
    private boolean saver;
    private boolean foregroundCountdown;
    private MediaItem tracked;
    private Source trackedSource;
    private final Runnable tick=()->save(false,true);
    private final Player.Listener progress=new Player.Listener() {
        @Override public void onPositionDiscontinuity(Player.PositionInfo oldPosition,
                Player.PositionInfo newPosition,int reason){
            // A deliberate seek, including one to zero, replaces the previous bookmark.
            if(reason==Player.DISCONTINUITY_REASON_SEEK)save(true);
        }
        @Override public void onEvents(Player ignored,Player.Events events){
            if(events.containsAny(Player.EVENT_TIMELINE_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION))applyCountdown();
            if(events.containsAny(Player.EVENT_IS_PLAYING_CHANGED,Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION))save(false);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
        if(Settings.MIX.equals(key)) applyAudioPolicy();
        if(Settings.NEXT.equals(key)||Settings.PACKS.equals(key))queue.settingsChanged();
        if(Settings.SAVER.equals(key))applySaver();
        if(Settings.COUNTDOWN.equals(key)||Settings.NEXT.equals(key))applyCountdown();
    };

    @Override public void onCreate() {
        super.onCreate();
        history=new WatchHistory(this);
        buffer=StreamBuffer.create(this);
        var upstream=new androidx.media3.datasource.DefaultDataSource.Factory(this).setTransferListener(filenames);
        var media=new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                ()->new StreamReader(upstream.createDataSource(),chapters))
                .setLoadErrorHandlingPolicy(new StreamRecovery());
        player=new ExoPlayer.Builder(this,new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setMediaSourceFactory(media)
                // Switch down earlier on a slowdown, and require a stable reserve
                // before moving back up. These choices only affect adaptive media.
                .setTrackSelector(new DefaultTrackSelector(this,adaptiveTracks()))
                .setBandwidthMeter(new DefaultBandwidthMeter.Builder(this).setSlidingWindowMaxWeight(1300)
                        .setInitialBitrateEstimate(1_500_000L).setResetOnNetworkTypeChange(true).build())
                .setLoadControl(buffer)
                .setSeekParameters(SeekParameters.EXACT)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10000)
                .setSeekForwardIncrementMs(10000)
                .build();
        queue=new EpisodeQueue(this,player,history,filenames,EpisodeQueue::find);
        player.addListener(progress);
        power=new PlaybackPower(this,player,visiblePlayers>0);
        applySaver();
        applyAudioPolicy();
        Settings.preferences(this).registerOnSharedPreferenceChangeListener(listener);
        Intent show=new Intent(this,PlayerActivity.class).setAction(PlayerActivity.RESUME)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open=PendingIntent.getActivity(this,0,show,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        session=new MediaSession.Builder(this,player).setSessionActivity(open)
                .setCallback(new MediaSession.Callback() {
                    @Override public MediaSession.ConnectionResult onConnect(MediaSession session,MediaSession.ControllerInfo controller) {
                        MediaSession.ConnectionResult allowed=MediaSession.Callback.super.onConnect(session,controller);
                        if(getPackageName().equals(controller.getPackageName())) return allowed;
                        if(!controller.isTrusted()) return MediaSession.ConnectionResult.reject();
                        return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                                .setAvailablePlayerCommands(allowed.availablePlayerCommands.buildUpon()
                                    .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS).remove(Player.COMMAND_SET_MEDIA_ITEM).build())
                                .build();
                    }
                }).build();
        active=this;
    }
    static AdaptiveTrackSelection.Factory adaptiveTracks(){
        return new AdaptiveTrackSelection.Factory(15_000,40_000,30_000,0.65f);
    }
    static boolean hasVideo(){return active!=null&&active.player.getCurrentMediaItem()!=null;}
    static void countdownWindow(boolean visible){
        if(active==null)return;
        active.foregroundCountdown=visible;
        active.applyCountdown();
    }
    private void applyCountdown(){
        boolean hold=foregroundCountdown&&player.hasNextMediaItem()
                &&Settings.enabled(this,Settings.COUNTDOWN)&&Settings.enabled(this,Settings.NEXT);
        if(player.getPauseAtEndOfMediaItems()!=hold)player.setPauseAtEndOfMediaItems(hold);
    }
    private void applySaver(){
        saver=Settings.enabled(this,Settings.SAVER);
        buffer.setSaver(saver);
        player.setTrackSelectionParameters(PlaybackPower.saverParameters(player.getTrackSelectionParameters(),saver));
    }
    static java.util.List<ChapterIndex.Cue> chapters(Source source){
        return active==null||source==null?java.util.Collections.emptyList():active.chapters.get(source.uri);
    }
    static void observeChapters(Runnable callback,boolean start){
        if(active!=null&&(start||active.chapterObserver==callback))active.chapterObserver=start?callback:null;
    }
    static Intent originalResult(String id,String key){
        return active==null?null:active.queue.result(id,key);
    }
    static void watchNext(EpisodeQueue.Observer observer){
        if(active!=null)active.queue.observe(observer);
    }
    static void forgetNext(EpisodeQueue.Observer observer){
        if(active!=null)active.queue.forget(observer);
    }
    static String filename(Source source){
        return active==null?null:active.filenames.forUri(source.uri);
    }
    static void videoWindow(boolean shown){
        visiblePlayers=Math.max(0,visiblePlayers+(shown?1:-1));
        if(active!=null)active.power.setVisible(visiblePlayers>0);
    }
    // Read the player itself on its application thread. A controller in a stopped
    // activity can have an older timestamp than the background media session.
    static WatchHistory.Entry current(){
        if(!hasVideo())return null;
        Player player=active.player;
        if(player.getPlayerError()!=null||player.getPlaybackState()==Player.STATE_IDLE
                ||player.getPlaybackState()==Player.STATE_ENDED)return null;
        Source source=Source.from(player.getCurrentMediaItem());
        if(source==null)return null;
        return new WatchHistory.Entry(source.at(player.isCurrentMediaItemLive()?0:player.getContentPosition()),
                player.getContentDuration());
    }
    static void checkpoint(){
        if(active!=null)active.save(false);
    }
    private void save(boolean seek){save(seek,false);}
    private void save(boolean seek,boolean periodic){
        main.removeCallbacks(tick);
        MediaItem item=player.getCurrentMediaItem();
        if(item!=tracked){
            tracked=item;
            trackedSource=Source.from(item);
        }
        Source source=trackedSource;
        if(source==null||player.isCurrentMediaItemLive())return;
        if(player.getPlaybackState()==Player.STATE_ENDED){
            history.finish(source);
            return;
        }
        if(player.getPlayerError()!=null)return;
        if(seek||player.getPlaybackState()==Player.STATE_READY
                ||(player.getPlaybackState()==Player.STATE_BUFFERING&&player.getContentPosition()>0)){
            if(periodic)history.playing(source,player.getContentPosition(),player.getContentDuration());
            else history.save(source,player.getContentPosition(),player.getContentDuration());
        }
        if(player.isPlaying())main.postDelayed(tick,saver&&visiblePlayers==0?6000:2000);
    }
    static Player currentPlayer(){return active==null?null:active.player;}
    private void applyAudioPolicy() {
        // In mixing mode Drift never requests exclusive focus or reacts to transient focus loss.
        // Call routing, call muting and headphone disconnects remain under Android's control.
        AudioAttributes audio=new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build();
        player.setAudioAttributes(audio,!Settings.enabled(this,Settings.MIX));
    }
    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controller) { return session; }

    @Override public void onTaskRemoved(Intent rootIntent) {
        save(false);
        if(!Settings.enabled(this,Settings.BACKGROUND)||!player.getPlayWhenReady()||player.getPlaybackState()==Player.STATE_ENDED) {
            pauseAllPlayersAndStopSelf();
        }
    }
    @Override public void onDestroy() {
        save(false);
        main.removeCallbacks(tick);
        chapterObserver=null;
        player.removeListener(progress);
        queue.release();
        power.release(this);
        if(active==this)active=null;
        Settings.preferences(this).unregisterOnSharedPreferenceChangeListener(listener);
        if(session!=null) { player.release();session.release();session=null; }
        super.onDestroy();
    }
}
