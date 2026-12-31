package app.drift.player;

import android.content.Context;
import android.widget.LinearLayout;

/** Playback only. All controls and saved state are provided by the shared player. */
final class Edition {
    static final String HEADLINE="Watch with Stremio";
    static final String HELP="";
    static final int ACCENT=0xff84e5d0;
    static ScreenAddon home(Ui u,LinearLayout page){return ScreenAddon.NONE;}
    static ScreenAddon player(Ui u,LinearLayout toolbar){return ScreenAddon.NONE;}
    static ScreenAddon settings(Ui u,LinearLayout page){return ScreenAddon.NONE;}
    static boolean canResume(){return true;}
    static int installDelayMs(){return 0;}
    static boolean flushState(Context app){return true;}
}
