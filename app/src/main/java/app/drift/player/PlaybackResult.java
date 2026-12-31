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
                (intent.getBooleanExtra("return_result",false)
                        ||"com.stremio.one".equals(caller)||"com.stremio.stremio".equals(caller));
    }

    // Stremio Android 2.3.2 divides duration by position. Any positive partial
    // result with a known length can therefore mark an unfinished video watched.
    // Keep the local checkpoint and return no data in this one affected case.
    static boolean canDeliver(Context app,String caller,Intent result) {
        if(!"com.stremio.one".equals(caller)||!"user".equals(result.getStringExtra("end_by"))
                ||result.getLongExtra("extra_position",0)<=0||result.getLongExtra("extra_duration",0)<=0)return true;
        try {
            return !"2.3.2".equals(app.getPackageManager().getPackageInfo(caller,0).versionName);
        } catch(PackageManager.NameNotFoundException|SecurityException unavailable) {
            return true;
        }
    }

    static Intent create(long position,long duration,int state,boolean finite,boolean closingForCaller) {
        duration=Math.max(0,duration);
        position=Math.max(0,position);
        boolean ended=state==Player.STATE_ENDED;
        // Only an explicit exit can count as skipping credits. Never interrupt playback at 90%.
        boolean credits=closingForCaller&&state==Player.STATE_READY&&duration>0
                &&position>=duration-duration/10;
        boolean completed=finite&&(ended||credits);
        if(completed&&ended&&duration>0) position=duration;
        return new Intent("com.mxtech.intent.result.VIEW")
                .putExtra("end_by",completed?"playback_completion":"user")
                .putExtra("position",(int)Math.min(position,Integer.MAX_VALUE))
                .putExtra("duration",(int)Math.min(duration,Integer.MAX_VALUE))
                .putExtra("extra_position",position)
                .putExtra("extra_duration",duration);
    }
}
