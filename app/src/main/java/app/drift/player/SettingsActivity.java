package app.drift.player;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;

import static app.drift.player.Ui.*;

public final class SettingsActivity extends Activity {
    private Ui u;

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
        LinearLayout update=u.row();
        u.pad(update,14,12);
        update.addView(u.icon("M20 11A8 8 0 1 0 19 16M20 5V11H14",LILAC,20),u.lp(25,25));
        u.gap(update,10);
        update.addView(u.text("Check for updates",15,LILAC,true),u.grow());
        update.addView(u.text("v"+BuildConfig.VERSION_NAME,14,MUTED,false));
        u.gap(update,9);
        update.addView(u.icon(OUT,MUTED,17),u.lp(20,20));
        u.action(update,Color.TRANSPARENT,16,v->{
            try {startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/InstantAxtion/Drift/releases/latest")));}
            catch(ActivityNotFoundException e){u.toast("Open github.com/InstantAxtion/Drift/releases/latest in a browser.");}
        });
        page.addView(update,u.lp(MATCH,WRAP));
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
        Switch toggle=new Switch(this) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float center=getHeight()/2f;
                float mid=getWidth()/2f;
                float radius=u.d(13);
                paint.setColor(isChecked()?LILAC:0xff555466);
                canvas.drawRoundRect(mid-u.d(22),center-radius,mid+u.d(22),center+radius,radius,radius,paint);
                paint.setColor(isChecked()?INK:0xffe5e5ee);
                boolean right=isChecked()!=(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL);
                canvas.drawCircle(mid+(right?1:-1)*u.d(9),center,u.d(10),paint);
            }
        };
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
