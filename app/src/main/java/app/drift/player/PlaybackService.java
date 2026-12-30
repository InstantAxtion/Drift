package app.drift.player;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlaybackService extends MediaSessionService {
    // Receiver and service both run on the main thread in the app process.
    private static PlaybackService active;
    private MediaSession session;
    private ExoPlayer player;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
        if(Settings.MIX.equals(key)) applyAudioPolicy();
    };

    @Override public void onCreate() {
        super.onCreate();
        player=new ExoPlayer.Builder(this,new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10000)
                .setSeekForwardIncrementMs(10000)
                .build();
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
        if(!Settings.enabled(this,Settings.BACKGROUND)||!player.getPlayWhenReady()||player.getPlaybackState()==Player.STATE_ENDED) {
            pauseAllPlayersAndStopSelf();
        }
    }
    @Override public void onDestroy() {
        if(active==this)active=null;
        Settings.preferences(this).unregisterOnSharedPreferenceChangeListener(listener);
        if(session!=null) { player.release();session.release();session=null; }
        super.onDestroy();
    }
}
