package app.drift.player;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    static final String BACKGROUND="background", PIP="pip", MIX="mix", NEXT="nextEpisode";
    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("playback", Context.MODE_PRIVATE);
    }
    static boolean enabled(Context context,String key) {
        return preferences(context).getBoolean(key,true);
    }
}
