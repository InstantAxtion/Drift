package app.drift.player;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.function.LongSupplier;

final class IntervalTimer {
    // Round up partial seconds on all surfaces. Only the display uses this offset.
    private static final long ROUND_UP_MS=999L;
    static final long PERIOD=12*60*1000L;
    static final String CHECK_IN="drift.CHECK_IN";
    static final String FIRE="drift.FIRE", STOP="drift.STOP", PAUSE="drift.PAUSE", RESUME="drift.CONTINUE";
    // Android keeps the original badge setting when a channel ID is reused.
    private static final String LEGACY_CHANNEL="interval_timer", CHANNEL="timer_countdown";
    static final int NOTIFICATION=1200;
    private final Context context;
    private final SharedPreferences prefs;
    private final AlarmManager alarms;
    private final NotificationManager notifications;
    private final LongSupplier wallTime;

    IntervalTimer(Context host) {
        this(host,System::currentTimeMillis);
    }
    IntervalTimer(Context host,LongSupplier wallTime) {
        this.wallTime=wallTime;
        context=host.getApplicationContext();
        alarms=context.getSystemService(AlarmManager.class);
        notifications=context.getSystemService(NotificationManager.class);
        prefs=context.getSharedPreferences("intervals",Context.MODE_PRIVATE);
        int boot=Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,0);
        if(boot!=prefs.getInt("boot",-1)) {
            prefs.edit().remove("until").remove("remaining").remove("noticeSince").remove("checkAt").putInt("boot",boot).apply();
        }
    }
    void observe(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }
    void unobserve(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }
    boolean running(){return deadline()>0;}
    boolean paused(){return prefs.contains("remaining");}
    boolean active(){return running()||paused();}
    boolean ring(){return prefs.getBoolean("ring",false);}
    void ring(boolean enabled) {
        prefs.edit().putBoolean("ring",enabled).apply();
        if(!enabled) TimerReceiver.mute();
        if(active()) post();
    }
    boolean checkIns(){return prefs.getBoolean("checkIns",true);}
    void checkIns(boolean enabled) {
        prefs.edit().putBoolean("checkIns",enabled).apply();
        if(running()) syncCheckIn();
    }
    long checkAt(){return prefs.getLong("checkAt",0);}
    static long nextCheckIn(long now,ZoneId zone){
        ZonedDateTime minute=Instant.ofEpochMilli(now).atZone(zone).truncatedTo(ChronoUnit.MINUTES);
        // Advance on the instant timeline so both occurrences of a repeated hour work.
        int minutesAhead=30-(minute.getMinute()+2)%30;
        return minute.plusMinutes(minutesAhead).toInstant().toEpochMilli();
    }
    private PendingIntent openTimer(){
        return PendingIntent.getActivity(context,12,new Intent(context,TimerActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
    }
    void syncCheckIn(){
        if(!running()||!checkIns()){
            cancelCheckIn();
            return;
        }
        long at=nextCheckIn(wallTime.getAsLong(),ZoneId.systemDefault());
        // Keep check-ins on local clock time even when a wakeup is delivered late.
        alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at,openTimer()),action(CHECK_IN));
        prefs.edit().putLong("checkAt",at).apply();
    }
    private void cancelCheckIn(){
        alarms.cancel(action(CHECK_IN));
        prefs.edit().remove("checkAt").apply();
    }
    boolean fireCheckIn(){
        long at=checkAt(),due=deadline(),wallNow=wallTime.getAsLong();
        if(due==0||!checkIns()||at==0||wallNow<at)return false;
        // The check-in covers the rest of its clock minute, even when Start
        // was pressed partway through a minute. Convert that window to elapsed
        // time and advance only covered or overdue alerts from the original due time.
        long through=SystemClock.elapsedRealtime()+Math.max(0,at+59_999L-wallNow);
        syncCheckIn();
        if(due<=through)schedule(next(due,through));
        else ensureNotice();
        return true;
    }
    void restoreAfterUpdate(){
        if(running()){
            schedule(deadline());
            syncCheckIn();
        } else if(paused())post();
    }
    long deadline(){return prefs.getLong("until",0);}
    long remaining(){
        return running()?Math.max(0,deadline()-SystemClock.elapsedRealtime()):prefs.getLong("remaining",PERIOD);
    }
    static String clock(long millis){
        long seconds=(Math.max(0,millis)+ROUND_UP_MS)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    static long next(long due,long now) {
        return due+PERIOD*(1+Math.max(0,now-due)/PERIOD);
    }
    boolean precise(){return Build.VERSION.SDK_INT<31||alarms.canScheduleExactAlarms();}
    boolean notificationsAllowed(){
        if(!notifications.areNotificationsEnabled())return false;
        NotificationChannel channel=notifications.getNotificationChannel(CHANNEL);
        // Keep a user-blocked timer blocked across the upgrade.
        if(channel==null)channel=notifications.getNotificationChannel(LEGACY_CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private PendingIntent action(String action){
        return PendingIntent.getBroadcast(context,0,new Intent(context,TimerReceiver.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    void start(){
        if(running()) return;
        schedule(SystemClock.elapsedRealtime()+Math.max(1,remaining()));
        syncCheckIn();
    }
    private void schedule(long due){
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,due,action(FIRE));
        SharedPreferences.Editor edit=prefs.edit().putLong("until",due).remove("remaining");
        if(!prefs.contains("noticeSince"))edit.putLong("noticeSince",wallTime.getAsLong());
        edit.apply();
        post();
    }
    void pause(){
        if(!running()) return;
        long saved=remaining();
        alarms.cancel(action(FIRE));
        cancelCheckIn();
        prefs.edit().remove("until").putLong("remaining",saved).apply();
        post();
    }
    void stop(){
        alarms.cancel(action(FIRE));
        cancelCheckIn();
        prefs.edit().remove("until").remove("remaining").remove("noticeSince").apply();
        CountdownService.release(true);
        notifications.cancel(NOTIFICATION);
    }
    boolean fire(){
        long now=SystemClock.elapsedRealtime(),due=deadline();
        if(due==0||now<due) return false;
        schedule(next(due,now));
        return true;
    }
    private RemoteViews countdownView(boolean expanded) {
        RemoteViews row=new RemoteViews(context.getPackageName(),R.layout.notification_timer);
        boolean live=running();
        // System UI ticks the primary clock against the same monotonic deadline as
        // AlarmManager, even when Drift is closed. Never repost once per second.
        row.setChronometerCountDown(R.id.countdown,true);
        // Android Chronometer truncates partial seconds. The alarm still fires at deadline().
        row.setChronometer(R.id.countdown,deadline()+ROUND_UP_MS,null,live);
        row.setViewVisibility(R.id.countdown,live?View.VISIBLE:View.GONE);
        row.setViewVisibility(R.id.paused_time,live?View.GONE:View.VISIBLE);
        if(!live)row.setTextViewText(R.id.paused_time,clock(remaining()));
        row.setTextViewText(R.id.timer_state,live?"Next alert":"Paused");
        row.setViewVisibility(R.id.alert_type,expanded?View.VISIBLE:View.GONE);
        if(expanded) {
            row.setTextViewText(R.id.alert_type,ring()?"Ring + vibrate":"Vibrate only");
            row.setTextViewTextSize(R.id.countdown,TypedValue.COMPLEX_UNIT_SP,38);
            row.setTextViewTextSize(R.id.paused_time,TypedValue.COMPLEX_UNIT_SP,38);
        }
        return row;
    }

    private void ensureCountdownChannel(){
        if(notifications.getNotificationChannel(CHANNEL)!=null)return;
        NotificationChannel old=notifications.getNotificationChannel(LEGACY_CHANNEL);
        int importance=old==null?NotificationManager.IMPORTANCE_LOW:old.getImportance();
        NotificationChannel channel=new NotificationChannel(CHANNEL,"12-minute timer",importance);
        channel.setShowBadge(false);
        channel.setSound(null,null);
        channel.enableVibration(false);
        notifications.createNotificationChannel(channel);
        if(old!=null){
            try { notifications.deleteNotificationChannel(LEGACY_CHANNEL); }
            catch(SecurityException inUse){
                // Android can retain a foreground notification during replacement.
                // Posting the same notification ID below moves it to the new channel.
            }
        }
    }

    Notification notification(){
        ensureCountdownChannel();
        Notification.Builder note=new Notification.Builder(context,CHANNEL)
                .setSmallIcon(R.drawable.ic_timer).setColor(Ui.ACCENT)
                .setBadgeIconType(Notification.BADGE_ICON_NONE)
                .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
                // Keep the start time across refreshes so this is not a new alert every interval.
                .setWhen(prefs.getLong("noticeSince",0L))
                .setContentIntent(openTimer()).setShowWhen(false)
                .setContentTitle(running()?"Next timer alert":"Paused  ·  "+clock(remaining()))
                .setContentText(ring()?"Ring + vibrate":"Vibrate only")
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(countdownView(false))
                .setCustomBigContentView(countdownView(true))
                .addAction(new Notification.Action.Builder(null,running()?"Pause":"Resume",action(running()?PAUSE:RESUME)).build())
                .addAction(new Notification.Action.Builder(null,"Stop",action(STOP)).build());
        if(Build.VERSION.SDK_INT>=31)note.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return note.build();
    }

    void post(){
        if(!active())return;
        if(!notificationsAllowed()){
            CountdownService.release(true);
            return;
        }
        // Detach before updating the paused notice so service shutdown cannot remove it.
        if(paused())CountdownService.release(false);
        notifications.notify(NOTIFICATION,notification());
        if(running())CountdownService.ensure(context);
    }

    void ensureNotice(){
        if(!active()||!notificationsAllowed())return;
        for(var notice:notifications.getActiveNotifications()){
            if(notice.getId()==NOTIFICATION&&notice.getTag()==null
                    &&CHANNEL.equals(notice.getNotification().getChannelId())){
                if(running())CountdownService.ensure(context);
                return;
            }
        }
        post();
    }
}
