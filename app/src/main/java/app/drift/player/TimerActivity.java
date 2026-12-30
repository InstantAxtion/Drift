package app.drift.player;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import static app.drift.player.Ui.*;

public final class TimerActivity extends Activity {
    private Ui u;
    private TimerControls controls;
    private TextView time,state;
    private View dial;
    private LinearLayout buttons;
    private String lastState="";
    private TimerDisplay timerDisplay;
    @Override public void onCreate(Bundle savedState){
        super.onCreate(savedState);
        u=new Ui(this);
        controls=new TimerControls(this);
        timerDisplay=new TimerDisplay(controls.timer,this::render);
        LinearLayout page=u.screen();
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,6);
        header.addView(u.text("Timer",25,WHITE,true),u.grow());
        TextView test=u.text("Test alert",15,LILAC,true);
        test.setGravity(Gravity.CENTER);
        u.pad(test,16,0);
        u.action(test,PANEL,24,v->sendBroadcast(new Intent(this,TimerReceiver.class)
                .setAction(TimerReceiver.PREVIEW)));
        header.addView(test,u.lp(WRAP,48));
        page.addView(header,u.lp(MATCH,58));
        u.gap(page,12);
        FrameLayout clock=new FrameLayout(this);
        clock.setBackground(u.surface(PANEL,24));
        dial=new View(this) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas){
                float x=getWidth()/2f,y=getHeight()/2f;
                float radius=Math.min(x,y)-u.d(23);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(u.d(7));
                paint.setColor(0xff38364e);
                canvas.drawCircle(x,y,radius,paint);
                paint.setColor(LILAC);
                float sweep=360f*controls.timer.remaining()/IntervalTimer.PERIOD;
                canvas.drawArc(x-radius,y-radius,x+radius,y+radius,-90,sweep,false,paint);
            }
        };
        clock.addView(dial,new FrameLayout.LayoutParams(MATCH,MATCH));
        LinearLayout face=u.column();
        face.setGravity(Gravity.CENTER);
        face.addView(u.icon(TimerControls.TIMER,LILAC,24),u.lp(28,28));
        u.gap(face,5);
        time=u.text("12:00",46,WHITE,true);
        time.setGravity(Gravity.CENTER);
        time.setFontFeatureSettings("tnum");
        face.addView(time);
        u.gap(face,5);
        state=u.text("Ready",14,LILAC,true);
        state.setGravity(Gravity.CENTER);
        face.addView(state);
        clock.addView(face,new FrameLayout.LayoutParams(MATCH,MATCH));
        page.addView(clock,u.lp(MATCH,264));
        u.gap(page,14);
        buttons=u.row();
        page.addView(buttons,u.lp(MATCH,WRAP));
        u.gap(page,21);
        page.addView(u.text("Alert every 12 minutes",19,WHITE,true));
        u.gap(page,14);
        controls.options(page);
        u.gap(page,10);
        TextView detail=u.text("Drift pauses your video during alerts, then resumes it. Closing the video keeps the timer running.",14,MUTED,false);
        detail.setLineSpacing(0,1.2f);
        page.addView(detail);
        render();
    }
    private void render() {
        IntervalTimer timer=controls.timer;
        time.setText(IntervalTimer.clock(timer.remaining()));
        dial.invalidate();
        String label=timer.running()?"Repeating":timer.paused()?"Paused":"Ready";
        if(label.equals(lastState))return;
        state.setText(label);
        lastState=label;
        buttons.removeAllViews();
        buttons.addView(u.button(timer.running()?"Pause":timer.paused()?"Resume":"Start timer",
                timer.running()?TimerControls.PAUSE:TimerControls.PLAY,true,v->controls.toggle()),u.grow());
        if(timer.active()){
            u.gap(buttons,12);
            buttons.addView(u.button("Stop",TimerControls.STOP,false,v->controls.stop()),u.grow());
        }
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==TimerControls.NOTIFICATIONS)controls.start();
    }
    @Override protected void onStart(){super.onStart();timerDisplay.start();}
    @Override protected void onResume(){super.onResume();controls.refreshOptions();controls.timer.post();}
    @Override protected void onStop(){
        timerDisplay.stop();
        controls.timer.ensureNotice();
        super.onStop();
    }
}
