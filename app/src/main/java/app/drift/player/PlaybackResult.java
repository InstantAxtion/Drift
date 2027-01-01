package app.drift.player;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import androidx.media3.common.Player;

/** Android external-player result accepted by Stremio. All times are milliseconds. */
final class PlaybackResult {
    private PlaybackResult() {}

    static boolean requested(Intent intent,String caller) {
        return Intent.ACTION_VIEW.equals(intent.getAction()) &&
                (intent.getBooleanExtra("return_result",false)||NextEpisode.stremio(caller));
    }

    // Stremio Android 2.3.2 divides duration by position. Any positive partial
    // result with a known length can therefore mark an unfinished video watched.
    // Keep the local checkpoint and return no data in this one affected case.
    static boolean canDeliver(Context app,String caller,Intent result) {
        if(!"user".equals(result.getStringExtra("end_by"))
                ||result.getLongExtra("extra_position",0)<=0||result.getLongExtra("extra_duration",0)<=0)return true;
        return !handlesNextOnCompletion(app,caller);
    }
    // This version handles a completed external result by marking the current
    // video watched and advancing its own player. A competing link can replace it.
    static boolean handlesNextOnCompletion(Context app,String caller){
        if(!"com.stremio.one".equals(caller))return false;
        try {
            return "2.3.2".equals(app.getPackageManager().getPackageInfo(caller,0).versionName);
        } catch(PackageManager.NameNotFoundException|SecurityException unavailable) {
            return false;
        }
    }

    static Intent create(long position,long duration,int state,boolean finite,boolean closingForCaller) {
        return create(position,duration,state,finite,closingForCaller,null);
    }
    static Intent create(long position,long duration,int state,boolean finite,boolean closingForCaller,String caller) {
        duration=Math.max(0,duration);
        position=Math.max(0,position);
        boolean ended=state==Player.STATE_ENDED;
        // Stremio checks >70% when a player returns. Apply the ratio in the
        // correct direction, only on exit. Other players retain the 90% rule.
        boolean credits=closingForCaller&&state==Player.STATE_READY&&duration>0
                &&(NextEpisode.stremio(caller)?position/(double)duration>0.70:position>=duration-duration/10);
        boolean completed=finite&&(ended||credits);
        // Some containers never expose a duration. At a natural end only,
        // the final content timestamp is the best available length for Stremio.
        if(completed&&ended&&duration==0&&NextEpisode.stremio(caller))duration=position;
        if(completed&&ended&&duration>0) position=duration;
        return new Intent("com.mxtech.intent.result.VIEW")
                .putExtra("end_by",completed?"playback_completion":"user")
                .putExtra("position",(int)Math.min(position,Integer.MAX_VALUE))
                .putExtra("duration",(int)Math.min(duration,Integer.MAX_VALUE))
                .putExtra("extra_position",position)
                .putExtra("extra_duration",duration);
    }
}
