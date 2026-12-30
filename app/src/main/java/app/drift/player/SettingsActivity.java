package app.drift.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import static app.drift.player.Ui.*;

public final class SettingsActivity extends Activity {
    private Ui u;
    private TextView discordState;
    private final Runnable refreshDiscord=this::showDiscordState;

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
        page.addView(options,u.lp(MATCH,WRAP));
        u.gap(page,15);
        LinearLayout discord=u.row();
        u.pad(discord,17,15);
        discord.addView(u.icon(CALL,LILAC,23),u.lp(26,30));
        u.gap(discord,15);
        LinearLayout label=u.column();
        label.addView(u.text("Discord call alerts",16,WHITE,true));
        u.gap(label,5);
        discordState=u.text("",14,MUTED,false);
        label.addView(discordState);
        discord.addView(label,u.grow());
        u.gap(discord,8);
        discord.addView(u.icon(RIGHT,MUTED,17),u.lp(20,20));
        u.action(discord,PANEL,20,v->discordInfo());
        page.addView(discord,u.lp(MATCH,WRAP));
        u.gap(page,15);
        LinearLayout update=u.row();
        u.pad(update,14,12);
        update.addView(u.icon("M20 11A8 8 0 1 0 19 16M20 5V11H14",LILAC,20),u.lp(25,25));
        u.gap(update,10);
        update.addView(u.text("App updates",15,LILAC,true),u.grow());
        update.addView(u.text("v"+BuildConfig.VERSION_NAME,14,MUTED,false));
        u.gap(update,9);
        update.addView(u.icon(RIGHT,MUTED,17),u.lp(20,20));
        u.action(update,Color.TRANSPARENT,16,v->startActivity(new Intent(this,UpdatesActivity.class)));
        page.addView(update,u.lp(MATCH,WRAP));
        LinearLayout clear=u.row();
        u.pad(clear,14,12);
        clear.addView(u.icon("M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17",LILAC,20),u.lp(25,25));
        u.gap(clear,10);
        clear.addView(u.text("Clear watch history",15,LILAC,true),u.grow());
        u.action(clear,Color.TRANSPARENT,16,v->u.show(new android.app.AlertDialog.Builder(this)
                .setTitle("Clear watch history?")
                .setMessage("Remove saved positions and the last video link from this phone. Active playback will keep saving progress.")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{
                    new WatchHistory(this).clear();
                    u.toast("Watch history cleared.");
                })));
        page.addView(clear,u.lp(MATCH,WRAP));
    }
    @Override protected void onResume(){
        super.onResume();
        DiscordCalls.observe(refreshDiscord);
        showDiscordState();
    }
    @Override protected void onPause(){
        DiscordCalls.remove(refreshDiscord);
        super.onPause();
    }
    private void showDiscordState(){
        discordState.setText(switch(DiscordCalls.current()){
            case OPEN -> "Discord mic on";
            case MUTED -> "Discord mic muted";
            case UNKNOWN -> "In a call · Mute status unknown";
            case NO_CALL -> DiscordCalls.connected()?"Access on · No call controls detected":"Set up mute detection";
        });
    }
    private void discordInfo(){
        u.show(new AlertDialog.Builder(this).setTitle("Discord call alerts")
                .setMessage("With Ring + vibrate, both timer alerts use 50% when muted, vibration only when unmuted and 25% if a detected call’s mute status is unclear.\n\nAndroid notification access is optional and can expose other apps’ notifications. Drift checks Discord’s ongoing call controls on this phone. It ignores message text and keeps call status only in memory.\n\nTo enable or revoke access, select Drift in Android settings.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Open settings",(d,w)->openDiscordAccess()));
    }
    private void openDiscordAccess(){
        if(Build.VERSION.SDK_INT>=30){
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                new ComponentName(this,DiscordCalls.class).flattenToString()));
                return;
            } catch(ActivityNotFoundException|SecurityException unavailable){ /* Try the full list. */ }
        }
        try {startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(ActivityNotFoundException|SecurityException unavailable){
            u.toast("Look for Notification access in Android settings.");
        }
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
        row.addView(u.icon(icon,LILAC,23),u.lp(26,30));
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
        toggle.setOnCheckedChangeListener((button,checked)->Settings.preferences(this).edit().putBoolean(key,checked).apply());
        row.addView(toggle,u.lp(48,48));
        if(available) u.action(row,Color.TRANSPARENT,20,v->toggle.toggle());
        parent.addView(row,u.lp(MATCH,WRAP));
    }
    private void help() {
        u.info("Playing with Drift","In Stremio, select an external player in the playback settings, or use the external player icon while watching. Choose Drift when Android asks.\n\nTap Timer off in the player to start a repeating 12-minute alert. You can also start it from Timer only and stop it in notifications.\n\nGo Home for a floating player. Lock your phone to keep listening. Drag sideways on the timeline to seek. Back closes the video.\n\nPlay during calls lets audio mix with other apps. Your device or call app can still mute media.\n\nTo watch offline, tap the download arrow during playback. Direct video files can be saved. Live streams and playlists need a connection.");
    }
}
