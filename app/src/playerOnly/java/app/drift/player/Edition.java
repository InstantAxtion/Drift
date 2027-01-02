package app.drift.player;

import android.content.Context;
import android.widget.LinearLayout;

/** Playback only. All controls and saved state are provided by the shared player. */
final class Edition {
    static final String HEADLINE="Watch with Stremio";
    static final String HELP="";
    static ReleaseNote[] changes(){
        return new ReleaseNote[]{
            ReleaseNote.V2_26,
            ReleaseNote.V2_25,
            ReleaseNote.V2_24,
            ReleaseNote.V2_23,
            ReleaseNote.V2_22,
            ReleaseNote.V2_21,
            ReleaseNote.V2_20,
            ReleaseNote.V2_19,
            ReleaseNote.V2_18,
            new ReleaseNote("2.17","A clearer Updates screen",
                    "Your app name and version appear together below the Updates heading."),
            ReleaseNote.V2_15,
            new ReleaseNote("2.14","Consistent app icon",
                    "The blue wave now appears on the home screen and in the external player list."),
            new ReleaseNote("2.13","Blue wave logo",
                    "Drift Player gained a new icon with support for Android’s themed icons."),
            ReleaseNote.V2_12,
            ReleaseNote.V2_11,
            new ReleaseNote("2.10","Drift Player launched",
                    "The standalone player introduced screen-off audio, picture-in-picture, downloads and saved progress.")
        };
    }
    static ScreenAddon home(Ui u,LinearLayout page){return ScreenAddon.NONE;}
    static ScreenAddon player(Ui u,LinearLayout toolbar){return ScreenAddon.NONE;}
    static ScreenAddon settings(Ui u,LinearLayout page){return ScreenAddon.NONE;}
    static boolean canResume(){return true;}
    static int installDelayMs(){return 0;}
    static boolean flushState(Context app){return true;}
}
