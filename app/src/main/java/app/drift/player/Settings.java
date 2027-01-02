package app.drift.player;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    static final String SAVER="batterySaver", COUNTDOWN="nextCountdown", TOUCH="controlFeedback";
    static final String BACKGROUND="background", PIP="pip", MIX="mix", NEXT="nextEpisode", PACKS="samePack";
    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("playback", Context.MODE_PRIVATE);
    }
    static boolean enabled(Context context,String key) {
        return preferences(context).getBoolean(key,!PACKS.equals(key)&&!SAVER.equals(key));
    }

    // Run on replacement and on first use if Android skipped the replacement broadcast.
    static void removeLegacyConnection(Context context) {
        SharedPreferences playback=preferences(context);
        if(playback.contains("torboxAccess")){
            playback.edit().remove("torboxAccess").apply();
            new Thread(DeviceSecret::clearLegacyPlaybackKey,"Remove old playback key").start();
        }
        SharedPreferences watch=context.getSharedPreferences("watch",Context.MODE_PRIVATE);
        if(watch.getString("uri","").startsWith("drift-torbox:")){
            // Keep the last ID, generation and position so a fresh Stremio link
            // can recover the precise bookmark, including the last periodic write.
            watch.edit().remove("uri").remove("title").remove("type").remove("length").apply();
        }
    }
}
