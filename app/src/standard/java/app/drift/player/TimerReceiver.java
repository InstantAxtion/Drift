package app.drift.player;

import android.content.*;
import android.media.AudioAttributes;
import android.os.*;
import java.io.IOException;
import androidx.media3.common.Player;

public final class TimerReceiver extends BroadcastReceiver {
    static final int ALERT_MS=3000;
    static final int CHECK_MS=3500;
    static final String PREVIEW="drift.PREVIEW";
    private static Alert current;

    @Override public void onReceive(Context context,Intent intent) {
        handle(context,intent.getAction(),new IntervalTimer(context));
    }
    void handle(Context context,String action,IntervalTimer timer) {
        try {
            if(IntervalTimer.STOP.equals(action)) { timer.stop(); silence(); }
            else if(IntervalTimer.PAUSE.equals(action)) { timer.pause(); silence(); }
            else if(IntervalTimer.RESUME.equals(action)&&timer.paused()) timer.start();
            else if(Intent.ACTION_MY_PACKAGE_REPLACED.equals(action))timer.restoreAfterUpdate();
            else if(Intent.ACTION_TIME_CHANGED.equals(action)||Intent.ACTION_TIMEZONE_CHANGED.equals(action)){
                if(timer.running())timer.syncCheckIn();
            } else if(PREVIEW.equals(action)){
                if(current==null)play(context,timer.ring(),timer.checkIns());
            } else if(IntervalTimer.FIRE.equals(action)||IntervalTimer.CHECK_IN.equals(action)){
                // Both broadcasts may arrive together. Sound only the check-in on overlap.
                boolean checkIn=timer.fireCheckIn();
                if(!checkIn&&(!timer.fire()||current!=null))return;
                play(context,timer.ring(),checkIn);
            }
        } catch(SecurityException denied) { timer.stop(); silence(); }
    }
    private void play(Context context,boolean ring,boolean checkIn){
        Runnable held=null;
        if(current!=null){
            held=current.resume;
            current.resume=null;
            current.finish();
        }
        Context app=context.getApplicationContext();
        current=new Alert(app,goAsync());
        current.play(app,ring,checkIn,held);
    }
    static boolean alerting(){return current!=null;}
    static void silence(){ if(current!=null)current.finish(); }
    static void mute(){ if(current!=null)current.mute(); }

    static Runnable holdForAlert() {
        Player player=PlaybackService.currentPlayer();
        if(player==null) return ()->{};
        if(!player.getPlayWhenReady()||player.getPlaybackState()==Player.STATE_ENDED
                ||player.getPlaybackState()==Player.STATE_IDLE) return ()->{};
        var item=player.getCurrentMediaItem();
        player.pause();
        // Never restart a different episode or override manual playback changes.
        class Hold implements Player.Listener,Runnable {
            boolean changed;
            @Override public void onPlayWhenReadyChanged(boolean ready,int reason) { if(ready)changed=true; }
            @Override public void run() {
                if(PlaybackService.currentPlayer()!=player) return;
                player.removeListener(this);
                if(!changed&&item!=null&&item.equals(player.getCurrentMediaItem())
                        &&player.getPlaybackState()!=Player.STATE_IDLE&&player.getPlaybackState()!=Player.STATE_ENDED)
                    player.play();
            }
        }
        Hold hold=new Hold();
        player.addListener(hold);
        return hold;
    }

    // Retain the broadcast for just the short alert. Android owns the countdown
    // between intervals, so there is no polling service or all-day wake lock.
    private static final class Alert {
        final PendingResult broadcast;
        final PowerManager.WakeLock lock;
        final Vibrator vibrator;
        final Handler handler=new Handler(Looper.getMainLooper());
        final Runnable timeout=this::finish;
        AlertAudio tone;
        Runnable resume;
        boolean done;
        Alert(Context context,PendingResult broadcast){
            this.broadcast=broadcast;
            lock=context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Drift:Interval");
            vibrator=context.getSystemService(Vibrator.class);
        }
        void play(Context context,boolean ring,boolean checkIn,Runnable held) {
            int duration=checkIn?CHECK_MS:ALERT_MS;
            lock.acquire(duration+2000L);
            resume=held==null?holdForAlert():held;
            if(ring&&AlertAudio.canSound(context)) {
                try {
                    tone=new AlertAudio(context,AlertAudio.clip(context,checkIn));
                } catch(IOException|RuntimeException ignored) { /* Keep vibration if audio is unavailable. */ }
            }
            handler.postDelayed(timeout,duration);
            AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            try {
                if(vibrator!=null&&vibrator.hasVibrator()) {
                    long[] times=checkIn?new long[]{880,150,880,150,880,150,410}
                            :new long[]{460,140,460,140,460,140,460,140,460};
                    int[] power=new int[times.length];
                    for(int i=0;i<power.length;i+=2)power[i]=255;
                    vibrator.vibrate(VibrationEffect.createWaveform(times,power,-1),attributes);
                }
            } catch(RuntimeException ignored) { /* Hardware may not support vibration. */ }
        }
        void mute(){
            if(tone!=null){tone.close();tone=null;}
        }
        void finish(){
            if(done)return;
            done=true;
            current=null;
            handler.removeCallbacks(timeout);
            try {
                mute();
                if(vibrator!=null)vibrator.cancel();
            } finally {
                try {if(resume!=null) resume.run();}
                finally {
                    if(lock.isHeld())lock.release();
                    if(broadcast!=null)broadcast.finish();
                }
            }
        }
    }
    static short[] pulses(){
        // Five equal, abrupt buzzer pulses with a short edge ramp to avoid speaker clicks.
        short[] pcm=new short[24*ALERT_MS];
        for(int i=0;i<pcm.length;i++) {
            int pos=i%(24*600);
            int edge=Math.min(pos,24*460-pos);
            if(edge<=0)continue;
            double phase=2*Math.PI*1180*i/24000;
            double wave=.75*Math.sin(phase)+.25*Math.sin(2.03*phase);
            pcm[i]=(short)(32767*Math.min(1,edge/72.0)*wave);
        }
        return pcm;
    }
}
