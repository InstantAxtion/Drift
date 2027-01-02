package app.drift.player;

import android.content.*;
import android.widget.*;
import static app.drift.player.Ui.*;

/** Timer and check-in controls are compiled into the standard edition only. */
final class Edition {
    static final String HEADLINE="Player + timer";
    static ReleaseNote[] changes(){
        return new ReleaseNote[]{
            ReleaseNote.V2_26,
            ReleaseNote.V2_25,
            ReleaseNote.V2_24,
            ReleaseNote.V2_23,
            new ReleaseNote("2.22","Call notifications and autoplay",
                    "The countdown keeps its original time in notifications. "+ReleaseNote.V2_22.description()),
            ReleaseNote.V2_21,
            ReleaseNote.V2_20,
            ReleaseNote.V2_19,
            ReleaseNote.V2_18,
            new ReleaseNote("2.17","A new name",
                    "Drift is now Drift Player Timer. Look for this name when choosing a player in Stremio."),
            new ReleaseNote("2.16","Countdown without a badge",
                    "The countdown stays in your notifications without adding a red dot to the app icon."),
            ReleaseNote.V2_15,
            ReleaseNote.V2_12,
            ReleaseNote.V2_11,
            new ReleaseNote("2.10","Two player editions",
                    "You can install Drift Player alongside this app. Each keeps separate settings and watch history."),
            new ReleaseNote("2.9","Discord call alerts",
                    "Optional Discord notification access lets alerts adjust to your microphone’s mute status."),
            new ReleaseNote("2.8","Check-ins keep your schedule",
                    "Regular alerts stay 12 minutes apart. If both alerts fall in the same minute, only the check-in plays."),
            new ReleaseNote("2.7","Persistent countdown",
                    "The countdown stays visible when you close a video. You can also check for updates during playback."),
            new ReleaseNote("2.6","Check-in timing",
                    "This version restarted the countdown at each check-in. Version 2.8 changed that behavior."),
            new ReleaseNote("2.5","Lower battery use",
                    "Supported videos pause picture decoding while the screen is off. Timer alerts also adjust during calls."),
            new ReleaseNote("2.4","Resume from home",
                    "Resume your last video from the home screen. Update checks run only when you request one."),
            new ReleaseNote("2.3","In-app updates",
                    "The app can download and verify an update before handing it to Android for installation."),
            new ReleaseNote("2.2","Spoken check-ins",
                    "The timer keeps running between episodes. Optional check-ins play two minutes before each hour and half hour."),
            new ReleaseNote("2.1","Easier controls",
                    "The countdown is larger in notifications. Drag sideways on the timeline to seek."),
            new ReleaseNote("2.0","Repeating timer",
                    "A 12-minute timer works on its own or alongside a video."),
            new ReleaseNote("1.0","First release",
                    "Open videos from Stremio, listen with the screen off, use picture-in-picture and save files for offline playback.")
        };
    }
    static final String HELP="Tap Timer off in the player to start a repeating 12-minute alert. You can also start it from Timer only and stop it in notifications.\n\n";

    static ScreenAddon home(Ui u,LinearLayout page){
        u.gap(page,16);
        IntervalTimer timer=new IntervalTimer(u.a);
        LinearLayout timerRow=u.row();
        u.pad(timerRow,20,22);
        ImageView timerIcon=u.icon(TimerControls.TIMER,ACCENT,27);
        timerIcon.setBackground(u.surface(WAVE,24));
        timerRow.addView(timerIcon,u.lp(48,48));
        u.gap(timerRow,15);
        LinearLayout timerTitle=u.column();
        timerTitle.addView(u.text("Timer only",21,WHITE,true));
        u.gap(timerTitle,4);
        TextView timerStatus=u.text("",14,MUTED,false);
        timerTitle.addView(timerStatus);
        timerRow.addView(timerTitle,u.grow());
        timerRow.addView(u.icon(RIGHT,ACCENT,20),u.lp(24,24));
        u.action(timerRow,PANEL,22,v->u.a.startActivity(new Intent(u.a,TimerActivity.class)));
        page.addView(timerRow,u.lp(MATCH,WRAP));
        TimerDisplay display=new TimerDisplay(timer,()->{
            String clock=IntervalTimer.clock(timer.remaining());
            timerStatus.setText(timer.running()?u.a.getString(R.string.next_alert_in,clock)
                    :timer.paused()?"Paused  ·  "+clock:"Every 12 minutes");
        });
        return new ScreenAddon(){
            @Override public void show(){timer.ensureNotice();display.start();}
            @Override public void hide(){display.stop();timer.ensureNotice();}
        };
    }

    static ScreenAddon player(Ui u,LinearLayout toolbar){
        TimerControls timerControls=new TimerControls(u.a);
        LinearLayout timerButton=u.row();
        u.pad(timerButton,9,7);
        timerButton.addView(u.icon(TimerControls.TIMER,ACCENT,18),u.lp(19,22));
        u.gap(timerButton,6);
        TextView timerLabel=u.text("Timer off",13,WHITE,true);
        timerButton.addView(timerLabel);
        u.action(timerButton,0xe6102d50,25,v->timerControls.showPlayerOptions());
        toolbar.addView(timerButton,u.lp(WRAP,44));
        IntervalTimer timer=timerControls.timer;
        TimerDisplay display=new TimerDisplay(timer,()->timerLabel.setText(
                timer.running()?IntervalTimer.clock(timer.remaining()):timer.paused()?"Paused":"Timer off"));
        return new ScreenAddon(){
            @Override public void show(){timer.ensureNotice();}
            @Override public void hide(){display.stop();timer.ensureNotice();}
            @Override public void controlsVisible(boolean visible){
                if(visible)display.start();
                else display.stop();
            }
            @Override public boolean handlePermission(int request){
                if(request!=TimerControls.NOTIFICATIONS)return false;
                timerControls.start();
                return true;
            }
        };
    }

    static ScreenAddon settings(Ui u,LinearLayout page){return new DiscordSettings(u,page);}
    static boolean canResume(){return !TimerReceiver.alerting();}
    static int installDelayMs(){return TimerReceiver.alerting()?TimerReceiver.CHECK_MS:0;}
    static boolean flushState(Context app){
        return app.getSharedPreferences("intervals",Context.MODE_PRIVATE).edit().commit();
    }
}
