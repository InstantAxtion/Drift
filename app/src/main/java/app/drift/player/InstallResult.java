package app.drift.player;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.*;

public final class InstallResult extends BroadcastReceiver {
    private static final String RESULT=BuildConfig.APPLICATION_ID+".INSTALL_RESULT";
    static final int NOTICE=2306;
    private static PendingIntent confirm;

    static PackageInstaller.SessionParams params(long bytes){
        PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(BuildConfig.APPLICATION_ID);
        params.setSize(bytes);
        if(Build.VERSION.SDK_INT>=31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        return params;
    }

    // Android verifies the package again and decides whether a confirmation is mandatory.
    static void submit(Context app,File file) throws IOException {
        PackageInstaller installer=app.getPackageManager().getPackageInstaller();
        int id=installer.createSession(params(file.length()));
        boolean sent=false;
        try(PackageInstaller.Session session=installer.openSession(id)){
            try(InputStream in=new FileInputStream(file);OutputStream out=session.openWrite("base.apk",0,file.length())){
                byte[] bytes=new byte[32768];
                for(int n;(n=in.read(bytes))!=-1;)out.write(bytes,0,n);
                session.fsync(out);
            }
            Intent callback=new Intent(app,InstallResult.class).setAction(RESULT);
            // PackageInstaller needs to attach its status to the explicit, app-private receiver.
            int flags=PendingIntent.FLAG_UPDATE_CURRENT;
            if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
            PendingIntent result=PendingIntent.getBroadcast(app,id,callback,flags);
            // Persist the session before Android can replace the running app process.
            if(!Updates.prefs(app).edit().putInt("session",id).putString("status","Installing update…").commit())
                throw new IOException();
            session.commit(result.getIntentSender());
            sent=true;
        } finally {
            if(!sent){
                Updates.prefs(app).edit().remove("session").apply();
                try {installer.abandonSession(id);}catch(RuntimeException ignored){}
            }
        }
    }

    @Override public void onReceive(Context context,Intent intent){
        Context app=context.getApplicationContext();
        if(Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())){
            Settings.removeLegacyConnection(app);
            installed(app);
            Updates.cancelLegacyChecks(app);
            return;
        }
        if(!RESULT.equals(intent.getAction()))return;
        int id=intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1);
        if(id<0||id!=Updates.prefs(app).getInt("session",-1))return;
        int status=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        if(status==PackageInstaller.STATUS_SUCCESS){
            installed(app);
        } else if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
            Intent action=intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if(action==null){failed(app);return;}
            // The system provided this confirmation intent via our private callback.
            confirm=PendingIntent.getActivity(app,id,action,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Updates.status(app,"Android needs your approval to finish the update.");
            if(!UpdatesActivity.requestApproval())notifyUser(app,"Tap to approve the "+app.getString(R.string.app_name)+" update",confirm);
        } else failed(app);
    }
    static boolean needsConfirmation(){return confirm!=null;}
    static boolean approve(){
        if(confirm==null)return false;
        try {
            PlaybackService.checkpoint();
            confirm.send();
            return true;
        }
        catch(PendingIntent.CanceledException e){confirm=null;return false;}
    }
    static void abandon(Context app){
        int id=Updates.prefs(app).getInt("session",-1);
        if(id>=0){
            try {app.getPackageManager().getPackageInstaller().abandonSession(id);}
            catch(RuntimeException ignored){}
        }
        reset(app);
    }
    private static void reset(Context app){
        confirm=null;
        Updates.prefs(app).edit().remove("session").apply();
        app.getSystemService(NotificationManager.class).cancel(NOTICE);
    }
    private static void installed(Context app){
        reset(app);
        Updates.discard(app);
        Updates.status(app,app.getString(R.string.app_name)+" "+BuildConfig.VERSION_NAME+" is installed.");
    }
    private static void failed(Context app){
        reset(app);
        Updates.status(app,"Update was not installed. You can retry here.");
    }
    static void notifyUser(Context app,String message,PendingIntent action){
        NotificationManager manager=app.getSystemService(NotificationManager.class);
        if(!manager.areNotificationsEnabled())return;
        String channel="updates";
        manager.createNotificationChannel(new NotificationChannel(channel,"App updates",NotificationManager.IMPORTANCE_LOW));
        if(action==null)action=PendingIntent.getActivity(app,NOTICE,new Intent(app,UpdatesActivity.class),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification=new Notification.Builder(app,channel)
                .setSmallIcon(R.drawable.ic_update).setContentTitle(app.getString(R.string.app_name)+" updates").setContentText(message)
                .setContentIntent(action).setOnlyAlertOnce(true).setAutoCancel(true).build();
        manager.notify(NOTICE,notification);
    }
}
