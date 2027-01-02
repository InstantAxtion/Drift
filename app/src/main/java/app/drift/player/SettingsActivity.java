package app.drift.player;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;

import static app.drift.player.Ui.*;

public final class SettingsActivity extends Activity {
    private Ui u;
    private ScreenAddon addon;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        u=new Ui(this);
        LinearLayout page=u.screen();
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,6);
        header.addView(u.text("Settings",25,WHITE,true),u.grow());
        page.addView(header,u.lp(MATCH,58));
        u.gap(page,18);
        LinearLayout heading=u.row();
        heading.addView(u.text("Playback",20,WHITE,true),u.grow());
        heading.addView(u.tool("Playback help",INFO,v->help()),u.lp(48,48));
        page.addView(heading,u.lp(MATCH,54));
        u.gap(page,5);
        LinearLayout options=u.column();
        options.setBackground(u.surface(PANEL,21));
        option(options,MOON,"Screen-off playback","Keep listening when locked",Settings.BACKGROUND,true);
        line(options);
        boolean pip=getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        option(options,PIP,"Picture-in-picture",pip?"Float video when you go Home":"Unavailable on this device",Settings.PIP,pip);
        line(options);
        option(options,CALL,"Play during calls","Android may mute the audio",Settings.MIX,true);
        line(options);
        option(options,"M5 5L16 12L5 19ZM19 5V19","Next episode",
                "Continue in Drift or Stremio",Settings.NEXT,true);
        line(options);
        option(options,"M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12M12 7V12L15 14","Up next countdown",
                "Wait 10 seconds when watching on screen",Settings.COUNTDOWN,true);
        line(options);
        option(options,"M3 6H17V16H3ZM7 20H21V10M8 9L12 11L8 13Z","Season pack autoplay",
                "Try the same pack with the screen off",Settings.PACKS,true);
        line(options);
        option(options,"M5 7H19V17H5ZM2 9V15M22 9V15M10 12H14","Control feedback",
                "Show actions and use light vibrations",Settings.TOUCH,true);
        line(options);
        option(options,"M2 7H19V17H2ZM22 10V14M11 9L8 12H13L10 15","Battery saver",
                "Prefer up to 720p on adaptive streams and buffer less ahead",Settings.SAVER,true);
        page.addView(options,u.lp(MATCH,WRAP));
        u.gap(page,15);
        addon=Edition.settings(u,page);
        link(page,"M20 11A8 8 0 1 0 19 16M20 5V11H14","App updates",
                "v"+BuildConfig.VERSION_NAME,UpdatesActivity.class);
        link(page,"M6 3H14L20 9V19Q20 21 18 21H6Q4 21 4 19V5Q4 3 6 3ZM14 3V9H20M8 12H16M8 16H14",
                getString(R.string.whats_changed),null,ChangesActivity.class);
    }
    @Override protected void onResume(){
        super.onResume();
        addon.show();
    }
    @Override protected void onPause(){
        addon.hide();
        super.onPause();
    }
    private void link(LinearLayout parent,String icon,String title,String detail,Class<? extends Activity> screen) {
        LinearLayout row=u.row();
        u.pad(row,14,12);
        row.addView(u.icon(icon,ACCENT,20),u.lp(25,25));
        u.gap(row,10);
        row.addView(u.text(title,15,ACCENT,true),u.grow());
        if(detail!=null)row.addView(u.text(detail,14,MUTED,false));
        u.gap(row,9);
        row.addView(u.icon(RIGHT,MUTED,17),u.lp(20,20));
        u.action(row,Color.TRANSPARENT,16,v->startActivity(new Intent(this,screen)));
        parent.addView(row,u.lp(MATCH,WRAP));
    }
    private void line(LinearLayout parent) {
        View line=new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH,1);
        p.setMarginStart(u.d(59)); p.setMarginEnd(u.d(18));
        parent.addView(line,p);
    }
    private void option(LinearLayout parent,String icon,String title,String label,String key,boolean available) {
        LinearLayout row=u.row();
        row.setMinimumHeight(u.d(80));
        u.pad(row,17,16);
        row.addView(u.icon(icon,ACCENT,23),u.lp(26,30));
        u.gap(row,15);
        LinearLayout copy=u.column();
        copy.addView(u.text(title,16,WHITE,true));
        u.gap(copy,5);
        copy.addView(u.text(label,13,MUTED,false));
        row.addView(copy,u.grow());
        u.gap(row,6);
        Switch toggle=u.toggle();
        toggle.setChecked(available&&Settings.enabled(this,key));
        toggle.setEnabled(available);
        toggle.setContentDescription(title);
        toggle.setOnCheckedChangeListener((button,checked)->{
            if(Settings.PACKS.equals(key)&&checked&&!Settings.enabled(this,key)){
                toggle.setChecked(false);
                u.show(new android.app.AlertDialog.Builder(this).setTitle("Play from the same pack?")
                        .setMessage("With Next episode on, Drift can check the next episode ID against Torrentio’s public list. For an exact match, it reuses the private playback link from Stremio for the same TorBox pack. No separate sign-in is needed.\n\nIf you reach your active transfer limit, Torrentio may stop or remove another TorBox transfer. Only enable this if that’s OK.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Enable",(dialog,which)->{
                            Settings.preferences(this).edit().putBoolean(key,true).apply();
                            toggle.setChecked(true);
                        }));
            }else if(Settings.enabled(this,key)!=checked){
                Settings.preferences(this).edit().putBoolean(key,checked).apply();
            }
        });
        row.addView(toggle,u.lp(48,48));
        if(available) u.action(row,Color.TRANSPARENT,20,v->toggle.toggle());
        parent.addView(row,u.lp(MATCH,WRAP));
    }
    private void help() {
        u.info("Playing with "+getString(R.string.app_name),"In Stremio, select an external player in the playback settings, or use the external player icon while watching. Choose "+getString(R.string.app_name)+" when Android asks.\n\n"+Edition.HELP+"Go Home for a floating player. Lock your phone to keep listening. Drag sideways on the timeline to seek. Back closes the video. Full screen fills the display by cropping the edges. Tap Fit video to see the whole picture.\n\nDrift retries interrupted streams. For a consistently slow connection, choose a smaller file in Stremio. Battery saver reduces read-ahead and prefers 720p or lower where available.\n\nPlay during calls lets audio mix with other apps. Your device or call app can still mute media.\n\nNext episode checks for a matching download first. With Season pack autoplay enabled, Drift can also try the same Torrentio pack. An Auto button means the next episode can start while locked. Tap it to skip credits. On screen, use Play now or Cancel before the next episode. Skip intro and Skip credits appear for recognized chapters.\n\nOtherwise, Next episode asks Stremio to continue. You may need to choose a stream. Drift reports a Stremio video as watched when it ends or you leave at 90% or later. Stremio can only receive a result for the episode it started. Drift uses the show name or IMDb ID to check Stremio’s Cinemeta catalog. Turn off Next episode to stop these lookups.\n\nTo watch offline, tap the download arrow during playback. Direct video files can be saved. Live streams and playlists need a connection.");
    }
}
