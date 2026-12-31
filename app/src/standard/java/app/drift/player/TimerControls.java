package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import static app.drift.player.Ui.*;

final class TimerControls {
    static final int NOTIFICATIONS=120;
    static final String TIMER="M9 2H15M12 6A8 8 0 1 0 12 22A8 8 0 1 0 12 6M12 10V14L15 16M18 7L20 5";
    static final String PAUSE="M8 5V19M16 5V19";
    static final String STOP="M5 5H19V19H5Z";
    final IntervalTimer timer;
    private final Ui u;
    private final Activity host;
    private RadioGroup modes;
    private Switch checks;
    private TextView checkHint;

    TimerControls(Activity activity) {
        host=activity;
        u=new Ui(activity);
        timer=new IntervalTimer(activity);
    }
    void toggle(){
        if(timer.running()){
            timer.pause();
            TimerReceiver.silence();
            return;
        }
        if(!timer.precise()) {
            u.show(new AlertDialog.Builder(host).setTitle("Allow precise timing")
                .setMessage("Allow alarms and reminders for "+host.getString(R.string.app_name)+", then return and tap Start again.")
                .setPositiveButton("Open settings",(d,w)->openSettings("android.settings.REQUEST_SCHEDULE_EXACT_ALARM"))
                .setNegativeButton("Cancel",null));
            return;
        }
        if(Build.VERSION.SDK_INT>=33&&host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);
        } else start();
    }
    void start(){
        try {
            timer.start();
        } catch(SecurityException ex){u.toast("Allow alarms and reminders in Android settings.");return;}
        if(!timer.notificationsAllowed()) {
            u.show(new AlertDialog.Builder(host).setTitle("Timer is running")
                .setMessage("Turn on notifications for "+host.getString(R.string.app_name)+" to see the countdown and controls when you leave the app.")
                .setPositiveButton("Open settings",(d,w)->openSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
                .setNegativeButton("Later",null));
        }
    }
    private void openSettings(String action){
        Intent settings=new Intent(action);
        if(Settings.ACTION_APP_NOTIFICATION_SETTINGS.equals(action)) settings.putExtra(Settings.EXTRA_APP_PACKAGE,host.getPackageName());
        else settings.setData(Uri.parse("package:"+host.getPackageName()));
        try {host.startActivity(settings);}catch(ActivityNotFoundException e){u.toast("Open Android settings for "+host.getString(R.string.app_name)+".");}
    }
    void stop(){
        timer.stop();
        TimerReceiver.silence();
    }
    RadioGroup sounds(){
        RadioGroup choices=new RadioGroup(host);
        choices.setOrientation(LinearLayout.VERTICAL);
        for(int i=0;i<2;i++){
            RadioButton choice=new RadioButton(host);
            choice.setId(View.generateViewId());
            choice.setText(i==0?"Vibrate only":"Ring + vibrate");
            choice.setTextSize(16);
            choice.setTextColor(WHITE);
            choice.setMinimumHeight(u.d(50));
            choice.setPadding(u.d(8),0,0,0);
            choices.addView(choice,new RadioGroup.LayoutParams(MATCH,WRAP));
            if(timer.ring()==(i==1)) choices.check(choice.getId());
        }
        return choices;
    }
    void options(LinearLayout body){
        LinearLayout panel=u.column();
        panel.setBackground(u.surface(PANEL,20));
        u.pad(panel,15,6);
        modes=sounds();
        panel.addView(modes,u.lp(MATCH,WRAP));
        View divider=new View(host);
        divider.setBackgroundColor(LINE);
        panel.addView(divider,new LinearLayout.LayoutParams(MATCH,1));
        LinearLayout row=u.row();
        LinearLayout copy=u.column();
        u.pad(copy,4,13);
        String label="Check-ins at :28 and :58";
        copy.addView(u.text(label,16,WHITE,true));
        u.gap(copy,4);
        checkHint=u.text("",13,MUTED,false);
        copy.addView(checkHint);
        row.addView(copy,u.grow());
        u.gap(row,4);
        checks=u.toggle();
        checks.setContentDescription(label);
        row.addView(checks,u.lp(48,48));
        u.action(row,android.graphics.Color.TRANSPARENT,16,v->checks.toggle());
        panel.addView(row,u.lp(MATCH,WRAP));
        body.addView(panel,u.lp(MATCH,WRAP));
        refreshOptions();
        modes.setOnCheckedChangeListener((group,id)->{
            timer.ring(group.getChildAt(1).getId()==id);
            updateHint();
        });
        checks.setOnCheckedChangeListener((button,enabled)->{
            if(timer.checkIns()!=enabled) {
                try {timer.checkIns(enabled);}
                catch(SecurityException denied){stop();u.toast("Allow alarms and reminders in Android settings.");}
            }
            updateHint();
        });
        u.gap(body,12);
        body.addView(u.text("Sound uses Bluetooth first, then your phone. On calls, alerts use 50% if muted, vibration only if unmuted, or 25% if mute status is unknown. Set up Discord call alerts in Settings.",14,MUTED,false));
    }
    void refreshOptions(){
        modes.check(modes.getChildAt(timer.ring()?1:0).getId());
        checks.setChecked(timer.checkIns());
        updateHint();
    }
    private void updateHint(){
        String alert=timer.ring()?"Special ring, voice and vibration":"Long vibration pattern";
        checkHint.setText(timer.checkIns()?alert+"\nKeeps your 12-minute schedule":"Off");
    }
    void showPlayerOptions(){
        ScrollView scroll=new ScrollView(host);
        LinearLayout body=u.column();
        scroll.addView(body);
        u.pad(body,19,10);
        body.addView(u.text("Alerts pause your video briefly. The timer keeps running when you close it.",14,MUTED,false));
        u.gap(body,12);
        options(body);
        AlertDialog.Builder dialog=new AlertDialog.Builder(host)
                .setTitle("12-minute timer")
                .setView(scroll)
                .setPositiveButton(timer.running()?"Pause":timer.paused()?"Resume":"Turn on",(d,w)->toggle())
                .setNegativeButton(timer.active()?"Close":"Leave off",null);
        if(timer.active())dialog.setNeutralButton("Stop",(d,w)->stop());
        u.show(dialog);
    }
}
