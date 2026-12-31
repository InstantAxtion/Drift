package app.drift.player;

import android.app.AlertDialog;
import android.content.*;
import android.os.Build;
import android.widget.*;
import static app.drift.player.Ui.*;

final class DiscordSettings implements ScreenAddon {
    private final Ui u;
    private final TextView discordState;
    private final Runnable refreshDiscord=this::showDiscordState;

    DiscordSettings(Ui u,LinearLayout page){
        this.u=u;
        LinearLayout discord=u.row();
        u.pad(discord,17,15);
        discord.addView(u.icon(CALL,ACCENT,23),u.lp(26,30));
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
    }
    @Override public void show(){
        DiscordCalls.observe(refreshDiscord);
        showDiscordState();
    }
    @Override public void hide(){DiscordCalls.remove(refreshDiscord);}
    private void showDiscordState(){
        discordState.setText(switch(DiscordCalls.current()){
            case OPEN -> "Discord mic on";
            case MUTED -> "Discord mic muted";
            case UNKNOWN -> "In a call · Mute status unknown";
            case NO_CALL -> DiscordCalls.connected()?"Access on · No call controls detected":"Set up mute detection";
        });
    }
    private void discordInfo(){
        u.show(new AlertDialog.Builder(u.a).setTitle("Discord call alerts")
                .setMessage("With Ring + vibrate, both timer alerts use 50% when muted, vibration only when unmuted and 25% if a detected call’s mute status is unclear.\n\nAndroid notification access is optional and can expose other apps’ notifications. This app checks Discord’s ongoing call controls on this phone. It ignores message text and keeps call status only in memory.\n\nTo enable or revoke access, select "+u.a.getString(R.string.discord_listener)+" in Android settings.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Open settings",(d,w)->openDiscordAccess()));
    }
    private void openDiscordAccess(){
        if(Build.VERSION.SDK_INT>=30){
            try {
                u.a.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                new ComponentName(u.a,DiscordCalls.class).flattenToString()));
                return;
            } catch(ActivityNotFoundException|SecurityException unavailable){ /* Try the full list. */ }
        }
        try {u.a.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(ActivityNotFoundException|SecurityException unavailable){
            u.toast("Look for Notification access in Android settings.");
        }
    }
}
