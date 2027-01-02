package app.drift.player;

import android.content.*;
import android.os.PowerManager;
import androidx.core.content.ContextCompat;
import androidx.media3.common.*;
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences;
import androidx.media3.exoplayer.ExoPlayer;

/** Coordinate the decoder with actual video visibility. All callbacks run on the player thread. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlaybackPower extends BroadcastReceiver implements Player.Listener {
    private static final AudioOffloadPreferences OFFLOAD=new AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
            .setIsSpeedChangeSupportRequired(true).build();
    private final ExoPlayer player;
    private boolean interactive;
    private boolean visible;
    private int wakeMode=C.WAKE_MODE_LOCAL;
    private boolean audioOnly;

    PlaybackPower(Context context,ExoPlayer player,boolean visible){
        this.player=player;
        this.visible=visible;
        interactive=context.getSystemService(PowerManager.class).isInteractive();
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        ContextCompat.registerReceiver(context,this,filter,ContextCompat.RECEIVER_NOT_EXPORTED);
        player.addListener(this);
    }
    void release(Context context){
        player.removeListener(this);
        context.unregisterReceiver(this);
    }
    void setVisible(boolean visible){
        this.visible=visible;
        refresh();
    }
    @Override public void onReceive(Context context,Intent intent){
        interactive=Intent.ACTION_SCREEN_ON.equals(intent.getAction());
        refresh();
    }
    @Override public void onEvents(Player ignored,Player.Events events){
        if(events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)){
            int next=wakeFor(Source.from(player.getCurrentMediaItem()));
            if(next!=wakeMode){
                wakeMode=next;
                player.setWakeMode(next);
            }
        }
        if(events.containsAny(Player.EVENT_TRACKS_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED))refresh();
    }
    static int wakeFor(Source source){
        return source!=null&&Source.web(source.uri)?C.WAKE_MODE_NETWORK:C.WAKE_MODE_LOCAL;
    }
    static boolean canSkipPicture(boolean visible,boolean interactive,boolean audio,
                                  boolean seekable,boolean live){
        // Re-enabling the picture can require seeking. Leave live and unseekable
        // streams, and files with no playable audio, on their existing tracks.
        return (!visible||!interactive)&&audio&&seekable&&!live;
    }
    private void refresh(){
        boolean skip=canSkipPicture(visible,interactive,player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO),
                player.isCurrentMediaItemSeekable(),player.isCurrentMediaItemLive());
        if(skip==audioOnly)return;
        audioOnly=skip;
        player.setTrackSelectionParameters(parameters(player.getTrackSelectionParameters(),skip));
    }
    static TrackSelectionParameters saverParameters(TrackSelectionParameters current,boolean saver){
        var builder=current.buildUpon();
        if(saver)builder.setMaxVideoSize(1280,720);
        else builder.clearVideoSizeConstraints();
        return builder.build();
    }
    static TrackSelectionParameters parameters(TrackSelectionParameters current,boolean skip){
        return current.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,skip)
                .setAudioOffloadPreferences(skip?OFFLOAD:AudioOffloadPreferences.DEFAULT).build();
    }
}
