package app.drift.player;

import android.content.*;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.*;

public final class TimerReceiver extends BroadcastReceiver {
    static final int ALERT_MS=3000;
    private static Alert current;

    @Override public void onReceive(Context context,Intent intent) {
        IntervalTimer timer=new IntervalTimer(context);
        String action=intent.getAction();
        try {
            if(IntervalTimer.STOP.equals(action)) { timer.stop(); silence(); }
            else if(IntervalTimer.PAUSE.equals(action)) { timer.pause(); silence(); }
            else if(IntervalTimer.RESUME.equals(action)&&timer.paused()) timer.start();
            else if(IntervalTimer.FIRE.equals(action)&&timer.fire()) {
                silence();
                current=new Alert(context.getApplicationContext(),goAsync());
                current.play(timer.ring());
            }
        } catch(SecurityException denied) { timer.stop(); silence(); }
    }
    static void silence(){ if(current!=null)current.finish(); }

    // Retain the broadcast for just the three-second alert. Android owns the countdown
    // between intervals, so there is no polling service or all-day wake lock.
    private static final class Alert {
        final PendingResult broadcast;
        final PowerManager.WakeLock lock;
        final Vibrator vibrator;
        final Handler handler=new Handler(Looper.getMainLooper());
        final Runnable timeout=this::finish;
        AudioTrack tone;
        Runnable resume;
        boolean done;
        Alert(Context context,PendingResult broadcast){
            this.broadcast=broadcast;
            lock=context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Drift:Interval");
            vibrator=context.getSystemService(Vibrator.class);
        }
        void play(boolean ring) {
            handler.postDelayed(timeout,ALERT_MS);
            lock.acquire(ALERT_MS+2000L);
            resume=PlaybackService.holdForAlert();
            AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            try {
                if(vibrator!=null&&vibrator.hasVibrator()) {
                    long[] times={460,140,460,140,460,140,460,140,460};
                    int[] power={255,0,255,0,255,0,255,0,255};
                    vibrator.vibrate(VibrationEffect.createWaveform(times,power,-1),attributes);
                }
            } catch(RuntimeException ignored) { /* Hardware may not support vibration. */ }
            if(!ring)return;
            try {
                short[] samples=pulses();
                tone=new AudioTrack.Builder().setAudioAttributes(attributes)
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(24000)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.length*2).build();
                tone.setVolume(AudioTrack.getMaxVolume());
                if(tone.write(samples,0,samples.length)>0) tone.play();
            } catch(RuntimeException ignored) { /* The call or audio output can be unavailable. */ }
        }
        void finish(){
            if(done)return;
            done=true;
            current=null;
            handler.removeCallbacks(timeout);
            try {
                if(tone!=null) tone.release();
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
