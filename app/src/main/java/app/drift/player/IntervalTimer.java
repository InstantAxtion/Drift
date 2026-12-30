package app.drift.player;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.Locale;

final class IntervalTimer {
    static final long PERIOD=12*60*1000L;
    static final String FIRE="drift.FIRE", STOP="drift.STOP", PAUSE="drift.PAUSE", RESUME="drift.CONTINUE";
    private static final String CHANNEL="interval_timer";
    private static final int NOTIFICATION=1200;
    private final Context context;
    private final SharedPreferences prefs;
    private final AlarmManager alarms;
    private final NotificationManager notifications;

    IntervalTimer(Context host) {
        context=host.getApplicationContext();
        alarms=context.getSystemService(AlarmManager.class);
        notifications=context.getSystemService(NotificationManager.class);
        prefs=context.getSharedPreferences("intervals",Context.MODE_PRIVATE);
        int boot=Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,0);
        if(boot!=prefs.getInt("boot",-1)) {
            prefs.edit().remove("until").remove("remaining").putInt("boot",boot).apply();
        }
    }
    boolean running(){return deadline()>0;}
    boolean paused(){return prefs.contains("remaining");}
    boolean active(){return running()||paused();}
    boolean ring(){return prefs.getBoolean("ring",false);}
    void ring(boolean enabled) {
        prefs.edit().putBoolean("ring",enabled).apply();
        if(active()) post();
    }
    long deadline(){return prefs.getLong("until",0);}
    long remaining(){
        return running()?Math.max(0,deadline()-SystemClock.elapsedRealtime()):prefs.getLong("remaining",PERIOD);
    }
    static String clock(long millis){
        long seconds=(Math.max(0,millis)+999)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    static long next(long due,long now) {
        return due+PERIOD*(1+Math.max(0,now-due)/PERIOD);
    }
    boolean precise(){return Build.VERSION.SDK_INT<31||alarms.canScheduleExactAlarms();}
    boolean notificationsAllowed(){
        if(!notifications.areNotificationsEnabled())return false;
        NotificationChannel channel=notifications.getNotificationChannel(CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private PendingIntent action(String action){
        return PendingIntent.getBroadcast(context,0,new Intent(context,TimerReceiver.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    void start(){
        if(!running()) schedule(SystemClock.elapsedRealtime()+Math.max(1,remaining()));
    }
    private void schedule(long due){
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,due,action(FIRE));
        prefs.edit().putLong("until",due).remove("remaining").apply();
        post();
    }
    void pause(){
        if(!running()) return;
        long saved=remaining();
        alarms.cancel(action(FIRE));
        prefs.edit().remove("until").putLong("remaining",saved).apply();
        post();
    }
    void stop(){
        alarms.cancel(action(FIRE));
        prefs.edit().remove("until").remove("remaining").apply();
        notifications.cancel(NOTIFICATION);
    }
    boolean fire(){
        long now=SystemClock.elapsedRealtime(),due=deadline();
        if(due==0||now<due) return false;
        schedule(next(due,now));
        return true;
    }
    void post(){
        if(!active()) return;
        NotificationChannel channel=new NotificationChannel(CHANNEL,"12-minute timer",NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null,null);
        channel.enableVibration(false);
        notifications.createNotificationChannel(channel);
        if(!notificationsAllowed()) return;
        PendingIntent open=PendingIntent.getActivity(context,12,new Intent(context,TimerActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder note=new Notification.Builder(context,CHANNEL)
                .setSmallIcon(R.drawable.ic_timer).setColor(Ui.LILAC)
                .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_ALARM)
                .setContentTitle(running()?"Drift timer":"Paused  ·  "+clock(remaining()))
                .setContentText("Every 12 minutes  ·  "+(ring()?"Ring + vibrate":"Vibrate only"))
                .setContentIntent(open).setShowWhen(running()).setUsesChronometer(running())
                .setChronometerCountDown(true).setWhen(System.currentTimeMillis()+remaining())
                .addAction(new Notification.Action.Builder(null,running()?"Pause":"Resume",action(running()?PAUSE:RESUME)).build())
                .addAction(new Notification.Action.Builder(null,"Stop",action(STOP)).build());
        notifications.notify(NOTIFICATION,note.build());
    }
}
