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
    private WatchHistory history;
    private final Handler main=new Handler(Looper.getMainLooper());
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
            if(events.containsAny(Player.EVENT_IS_PLAYING_CHANGED,Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION))save(false);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
        if(Settings.MIX.equals(key)) applyAudioPolicy();
    };

    @Override public void onCreate() {
        super.onCreate();
        history=new WatchHistory(this);
        player=new ExoPlayer.Builder(this,new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setSeekParameters(SeekParameters.EXACT)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10000)
                .setSeekForwardIncrementMs(10000)
                .build();
        player.addListener(progress);
        power=new PlaybackPower(this,player,visiblePlayers>0);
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
    static boolean hasVideo(){return active!=null&&active.player.getCurrentMediaItem()!=null;}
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
        if(player.isPlaying())main.postDelayed(tick,2000);
    }
    static Runnable holdForAlert() {
        PlaybackService service=active;
        if(service==null) return ()->{};
        Player player=service.player;
        if(!player.getPlayWhenReady()||player.getPlaybackState()==Player.STATE_ENDED
                ||player.getPlaybackState()==Player.STATE_IDLE) return ()->{};
        var item=player.getCurrentMediaItem();
        player.pause();
        // Never restart a different episode or override manual playback changes.
        class Hold implements Player.Listener,Runnable {
            boolean changed;
            @Override public void onPlayWhenReadyChanged(boolean ready,int reason) { if(ready)changed=true; }
            @Override public void run() {
                if(active!=service) return;
                player.removeListener(this);
                if(!changed&&item!=null&&item.equals(player.getCurrentMediaItem())
                        &&player.getPlaybackState()!=Player.STATE_IDLE&&player.getPlaybackState()!=Player.STATE_ENDED)
                    player.play();
            }
        }
        Hold hold=new Hold();
        player.addListener(hold);
        return hold;
    }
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
        player.removeListener(progress);
        power.release(this);
        if(active==this)active=null;
        Settings.preferences(this).unregisterOnSharedPreferenceChangeListener(listener);
        if(session!=null) { player.release();session.release();session=null; }
        super.onDestroy();
    }
}
