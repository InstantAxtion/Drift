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
    static void cancelLegacyChecks(Context app){
        // Drift 2.3 persisted a periodic job across reboots. Keep the private access
        // token for user-initiated checks, but retire that job and its settings.
        app.getSystemService(android.app.job.JobScheduler.class).cancel(2305);
        prefs(app).edit().remove("auto").remove("attempt").apply();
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
        worker.execute(DeviceSecret.UPDATES::clear);
    }

    static synchronized boolean busy(){return task!=null&&!task.isDone();}
    static void check(Context context,String setupToken){
        Context app=context.getApplicationContext();
        run(app,()->{
            status(app,"Checking for updates…");
            String access=setupToken!=null?setupToken:DeviceSecret.UPDATES.read(prefs(app).getString("access",""));
            UpdateFeed feed=new UpdateFeed(access);
            UpdateFeed.Release release=feed.latest();
            if(Thread.currentThread().isInterrupted())return;
            if(setupToken!=null){
                prefs(app).edit().putString("access",DeviceSecret.UPDATES.protect(access)).apply();
            }
            prefs(app).edit().putLong("checked",System.currentTimeMillis()).apply();
            if(release==null){
                discard(app);
                status(app,"You’re up to date.");
                return;
            }
            if(!ready(app)||!release.name.equals(prefs(app).getString("ready",""))){
                status(app,"Downloading "+app.getString(R.string.app_name)+" "+release.name+"…");
                File part=new File(app.getNoBackupFilesDir(),"drift-update.part");
                try {
                    String hash=feed.download(release,part);
                    status(app,"Verifying "+app.getString(R.string.app_name)+" "+release.name+"…");
                    UpdateFeed.verify(app,part,hash,release.name);
                    if(Thread.currentThread().isInterrupted())return;
                    if(!part.renameTo(file(app)))throw new IOException();
                    prefs(app).edit().putString("ready",release.name).putString("sha",hash).apply();
                } finally {part.delete();}
            }
            install(app);
        });
    }

    static void installReady(Context context){
        Context app=context.getApplicationContext();
        run(app,()->{
            InstallResult.abandon(app);
            install(app);
        });
    }
    private static void install(Context app) throws IOException {
        if(!app.getPackageManager().canRequestPackageInstalls()){
            status(app,"Update downloaded. Allow installs from "+app.getString(R.string.app_name)+" to continue.");
            InstallResult.notifyUser(app,"Allow "+app.getString(R.string.app_name)+" to install your update",null);
            return;
        }
        SharedPreferences data=prefs(app);
        UpdateFeed.verify(app,file(app),data.getString("sha",""),data.getString("ready",""));
        if(Thread.currentThread().isInterrupted())return;
        if(prepareInstall(app))InstallResult.submit(app,file(app));
    }

    // Run on the installer worker. Only the player thread can read the live
    // position. An open video can keep playing until Android replaces Drift.
    static boolean prepareInstall(Context app) throws IOException {
        FutureTask<Void> capture=new FutureTask<>(PlaybackService::checkpoint,null);
        main.post(()->{
            int delay=Edition.installDelayMs();
            if(delay>0)main.postDelayed(capture,delay);
            else capture.run();
        });
        try {
            capture.get(10,TimeUnit.SECONDS);
        } catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
        catch(ExecutionException|TimeoutException e){throw new IOException(e);}
        finally {capture.cancel(false);}
        // A synchronous commit waits for outstanding apply() writes to the
        // same preferences. Flush before PackageInstaller can kill us.
        if(!app.getSharedPreferences("watch",Context.MODE_PRIVATE).edit().commit()
                ||!Edition.flushState(app))
            throw new IOException("Unable to save app state");
        return !Thread.currentThread().isInterrupted();
    }

    private interface Work {void execute() throws IOException,GeneralSecurityException;}
    private static synchronized void run(Context app,Work work){
        if(busy())return;
        FutureTask<Void> next=new FutureTask<Void>(()->{
            try {work.execute();}
            catch(UpdateFeed.AccessDenied|GeneralSecurityException e){
                status(app,"Check that your GitHub token has read access to InstantAxtion/Drift.");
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
                main.post(UpdatesActivity::refresh);
            }
        };
        task=next;
        worker.execute(next);
    }
}
