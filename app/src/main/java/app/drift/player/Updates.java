package app.drift.player;

import android.content.*;
import android.os.*;
import java.io.*;
import java.security.GeneralSecurityException;
import java.util.concurrent.*;

final class Updates {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static Future<?> task;
    private static final Handler main=new Handler(Looper.getMainLooper());

    static SharedPreferences prefs(Context app){
        return app.getSharedPreferences("drift_updates",Context.MODE_PRIVATE);
    }
    static boolean connected(Context app){return prefs(app).contains("access");}
    static boolean automatic(Context app){return connected(app)&&prefs(app).getBoolean("auto",true);}
    static void onOpen(Context app){
        if(!automatic(app))return;
        UpdateJob.schedule(app);
        long elapsed=System.currentTimeMillis()-prefs(app).getLong("attempt",0);
        if(elapsed<0||elapsed>=60*60*1000L)check(app,null,true,null);
    }
    static void automatic(Context app,boolean on){
        prefs(app).edit().putBoolean("auto",on).apply();
        UpdateJob.schedule(app);
    }
    static void status(Context app,String text){prefs(app).edit().putString("status",text).apply();}
    static File file(Context app){return new File(app.getNoBackupFilesDir(),"drift-update.apk");}
    static boolean ready(Context app){return prefs(app).contains("ready")&&file(app).isFile();}
    static void discard(Context app){
        prefs(app).edit().remove("ready").remove("sha").apply();
        file(app).delete();
    }
    static void disconnect(Context app){
        InstallResult.abandon(app);
        discard(app);
        prefs(app).edit().clear().apply();
        UpdateJob.schedule(app);
        worker.execute(UpdateAccess::clear);
    }

    static synchronized boolean busy(){return task!=null&&!task.isDone();}
    static Future<?> check(Context context,String setupToken,boolean background,Runnable done){
        Context app=context.getApplicationContext();
        return run(app,()->{
            if(background&&!automatic(app))return;
            if(background&&prefs(app).contains("session")){
                // Recover a session lost to reboot or an expired installer prompt.
                int id=prefs(app).getInt("session",-1);
                if(app.getPackageManager().getPackageInstaller().getSessionInfo(id)!=null)return;
                InstallResult.abandon(app);
            }
            prefs(app).edit().putLong("attempt",System.currentTimeMillis()).apply();
            status(app,"Checking for updates…");
            String access=setupToken!=null?setupToken:UpdateAccess.read(prefs(app).getString("access",""));
            UpdateFeed feed=new UpdateFeed(access);
            UpdateFeed.Release release=feed.latest();
            if(Thread.currentThread().isInterrupted())return;
            if(setupToken!=null){
                prefs(app).edit().putString("access",UpdateAccess.protect(access)).putBoolean("auto",true).apply();
                UpdateJob.schedule(app);
            }
            prefs(app).edit().putLong("checked",System.currentTimeMillis()).apply();
            if(release==null){
                discard(app);
                status(app,"You’re up to date.");
                return;
            }
            if(!ready(app)||!release.name.equals(prefs(app).getString("ready",""))){
                status(app,"Downloading Drift "+release.name+"…");
                File part=new File(app.getNoBackupFilesDir(),"drift-update.part");
                try {
                    String hash=feed.download(release,part);
                    status(app,"Verifying Drift "+release.name+"…");
                    UpdateFeed.verify(app,part,hash,release.name);
                    if(Thread.currentThread().isInterrupted())return;
                    if(!part.renameTo(file(app)))throw new IOException();
                    prefs(app).edit().putString("ready",release.name).putString("sha",hash).apply();
                } finally {part.delete();}
            }
            install(app,background);
        },done);
    }

    static void installReady(Context context){
        Context app=context.getApplicationContext();
        run(app,()->{
            InstallResult.abandon(app);
            install(app,false);
        },null);
    }
    private static void install(Context app,boolean background) throws IOException {
        if(!app.getPackageManager().canRequestPackageInstalls()){
            status(app,"Update downloaded. Allow installs from Drift to continue.");
            InstallResult.notifyUser(app,"Allow Drift to install your update",null);
            return;
        }
        SharedPreferences data=prefs(app);
        UpdateFeed.verify(app,file(app),data.getString("sha",""),data.getString("ready",""));
        if(Thread.currentThread().isInterrupted())return;
        FutureTask<Boolean> safe=new FutureTask<>(()->!PlaybackService.hasVideo()&&!TimerReceiver.alerting());
        main.post(safe);
        try {
            if(!safe.get(5,TimeUnit.SECONDS)){
                status(app,"Update ready. Close the video or wait for the alert to finish.");
                return;
            }
        } catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        catch(ExecutionException|TimeoutException e){throw new IOException(e);}
        if(!background||automatic(app))InstallResult.submit(app,file(app));
    }

    private interface Work {void execute() throws IOException,GeneralSecurityException;}
    private static synchronized Future<?> run(Context app,Work work,Runnable done){
        if(busy())return null;
        FutureTask<Void> next=new FutureTask<Void>(()->{
            try {work.execute();}
            catch(UpdateFeed.AccessDenied|GeneralSecurityException e){
                status(app,"Check your private GitHub token and its read access to Drift.");
                if(connected(app))InstallResult.notifyUser(app,"Reconnect GitHub to resume updates",null);
            } catch(UpdateFeed.Invalid e){
                discard(app);
                status(app,"Update verification failed. Nothing was installed.");
            } catch(IOException|RuntimeException e){
                status(app,ready(app)?"Couldn’t install the update. Try again.":"Couldn’t check for updates. Try again when connected.");
            }
            return null;
        }){
            @Override protected void done(){
                main.post(()->{
                    UpdatesActivity.refresh();
                    if(done!=null&&!isCancelled())done.run();
                });
            }
        };
        task=next;
        worker.execute(next);
        return next;
    }
}
