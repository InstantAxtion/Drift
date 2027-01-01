package app.drift.player;

import android.app.*;
import android.content.*;
import android.os.IBinder;

/** Own the running clock separately from Media3. Android ticks the Chronometer
 * and delivers the alarms. This service never polls or holds a wake lock. */
public final class CountdownService extends Service {
    // The timer receiver, activities and service run on the same main thread.
    private static CountdownService owner;

    static void ensure(Context context){
        if(owner!=null)return;
        try {
            context.startForegroundService(new Intent(context,CountdownService.class));
        } catch(IllegalStateException|SecurityException restricted){
            // An ordinary ongoing notification and both alarms remain available.
        }
    }

    static void release(boolean remove){
        CountdownService service=owner;
        if(service==null)return;
        owner=null;
        service.stopForeground(remove?STOP_FOREGROUND_REMOVE:STOP_FOREGROUND_DETACH);
        service.stopSelf();
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        // Also handles a sticky restart with no intent. Never start a new interval.
        IntervalTimer timer=new IntervalTimer(this);
        if(timer.running()&&timer.notificationsAllowed()){
            try {
                startForeground(IntervalTimer.NOTIFICATION,timer.notification());
                owner=this;
                return START_STICKY;
            } catch(IllegalStateException|SecurityException restricted){
                // The OS may restrict promotion after a background start.
            }
        }
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent){
        // Swiping away Drift or Stremio must leave the same clock and controls.
        new IntervalTimer(this).ensureNotice();
    }

    @Override public void onDestroy(){
        if(owner==this)owner=null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent){return null;}
}
