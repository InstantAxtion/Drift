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
    static final String PLAY="M6 4L20 12L6 20Z";
    static final String STOP="M5 5H19V19H5Z";
    final IntervalTimer timer;
    private final Ui u;
    private final Activity host;
    private final Runnable refresh;

    TimerControls(Activity activity,Runnable refresh) {
        host=activity;
        u=new Ui(activity);
        this.refresh=refresh;
        timer=new IntervalTimer(activity);
    }
    void toggle(){
        if(timer.running()){
            timer.pause();
            TimerReceiver.silence();
            refresh.run();
            return;
        }
        if(!timer.precise()) {
            u.show(new AlertDialog.Builder(host).setTitle("Allow precise timing")
                .setMessage("Allow alarms and reminders for Drift, then return and tap Start again.")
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
            refresh.run();
        } catch(SecurityException ex){u.toast("Allow alarms and reminders in Android settings.");return;}
        if(!timer.notificationsAllowed()) {
            u.show(new AlertDialog.Builder(host).setTitle("Timer is running")
                .setMessage("Turn on Drift notifications to see the countdown and controls when you leave the app.")
                .setPositiveButton("Open settings",(d,w)->openSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
                .setNegativeButton("Later",null));
        }
    }
    private void openSettings(String action){
        Intent settings=new Intent(action);
        if(Settings.ACTION_APP_NOTIFICATION_SETTINGS.equals(action)) settings.putExtra(Settings.EXTRA_APP_PACKAGE,host.getPackageName());
        else settings.setData(Uri.parse("package:"+host.getPackageName()));
        try {host.startActivity(settings);}catch(ActivityNotFoundException e){u.toast("Open Drift’s app settings on your phone.");}
    }
    void stop(){
        timer.stop();
        TimerReceiver.silence();
        refresh.run();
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
        choices.setOnCheckedChangeListener((group,id)->timer.ring(group.getChildAt(1).getId()==id));
        return choices;
    }
    void showPlayerOptions(){
        LinearLayout body=u.column();
        u.pad(body,19,6);
        body.addView(sounds(),u.lp(MATCH,WRAP));
        u.gap(body,6);
        body.addView(u.text("Alerts last 3 seconds. Ring uses your alarm volume. The timer repeats until stopped.",14,MUTED,false));
        AlertDialog.Builder dialog=new AlertDialog.Builder(host)
                .setTitle("12-minute timer")
                .setMessage("Drift pauses the video for each alert, then resumes it.")
                .setView(body)
                .setPositiveButton(timer.running()?"Pause":timer.paused()?"Resume":"Turn on",(d,w)->toggle())
                .setNegativeButton(timer.active()?"Close":"Leave off",null);
        if(timer.active())dialog.setNeutralButton("Stop",(d,w)->stop());
        u.show(dialog);
    }
}
