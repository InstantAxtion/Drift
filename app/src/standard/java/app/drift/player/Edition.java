package app.drift.player;

import android.content.*;
import android.widget.*;
import static app.drift.player.Ui.*;

/** Timer and check-in controls are compiled into the standard edition only. */
final class Edition {
    static final int ACCENT=0xffc8b5ff;
    static final String HEADLINE="Player + timer";
    static final String HELP="Tap Timer off in the player to start a repeating 12-minute alert. You can also start it from Timer only and stop it in notifications.\n\n";

    static ScreenAddon home(Ui u,LinearLayout page){
        u.gap(page,16);
        IntervalTimer timer=new IntervalTimer(u.a);
        LinearLayout timerRow=u.row();
        u.pad(timerRow,20,22);
        ImageView timerIcon=u.icon(TimerControls.TIMER,ACCENT,27);
        timerIcon.setBackground(u.surface(0xff302943,24));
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
        u.action(timerButton,0xd52d293f,25,v->timerControls.showPlayerOptions());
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
