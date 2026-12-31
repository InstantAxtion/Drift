package app.drift.player;

import android.Manifest;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import java.io.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="w390dp-h840dp-xhdpi")
public class UpdatesTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private static final String APK=BuildConfig.APK_NAME;
    private static final String PIN="1923bdec97241c8f640a5b19b6a99780b9f5ec44";
    private JSONObject release() throws Exception {
        return new JSONObject().put("tag_name","v2.10.0").put("draft",false).put("prerelease",false)
                .put("body","[**Download Drift for Android**](https://github.com/InstantAxtion/Drift/raw/"+PIN+"/"+APK+")");
    }
    @Test public void onlyNewerStableVersionsFromThePinnedRepositoryAreAccepted() throws Exception {
        JSONObject json=release();
        UpdateFeed.Release latest=UpdateFeed.parse(json.toString(),"2.3");
        assertEquals("2.10.0",latest.name);
        assertEquals("contents/"+APK+"?ref="+PIN,latest.path(APK));
        assertNull(UpdateFeed.parse(json.toString(),"2.10"));
        assertNull(UpdateFeed.parse(json.toString(),"3.0"));
        assertNull(UpdateFeed.parse(release().put("prerelease",true).toString(),"2.3"));
        assertNull(UpdateFeed.parse(release().put("draft",true).toString(),"2.3"));
        assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(release().put("tag_name","bad").toString(),"2.3"));
        assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(json.toString().replace("InstantAxtion","Other"),"2.3"));
        assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(json.toString().replace(PIN,"main"),"2.3"));
    }
    @Test public void combinedReleaseSelectsOnlyThisEditionsArtifact() throws Exception {
        String other=APK.equals("DriftPlayer.apk")?"Drift.apk":"DriftPlayer.apk";
        String base="https://github.com/InstantAxtion/Drift/raw/";
        String wrong="[Other]("+base+"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/"+other+")";
        String correct="[This]("+base+PIN+"/"+APK+")";
        for(String notes:new String[]{wrong+"\n"+correct,correct+"\n"+wrong}){
            assertEquals(PIN,UpdateFeed.parse(release().put("body",notes).toString(),"2.9").commit);
        }
        assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.parse(release().put("body",wrong).toString(),"2.9"));
    }
    private static class Reply extends java.net.HttpURLConnection {
        private final byte[] data;
        Reply(java.net.URL url,int code,byte[] data){
            super(url);
            responseCode=code;
            this.data=data;
        }
        @Override public boolean usingProxy(){return false;}
        @Override public void connect(){}
        @Override public void disconnect(){}
        @Override public int getResponseCode(){return responseCode;}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(data);}
    }
    @Test public void downloadsBinaryAndChecksumFromOneImmutableRelease() throws Exception {
        String hash="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        byte[][] data={release().put("tag_name","v999.1.0").toString().getBytes(),
                (hash+"  "+APK+"\n").getBytes(),new byte[]{97,98,99}};
        java.util.ArrayList<Reply> requests=new java.util.ArrayList<>();
        UpdateFeed client=new UpdateFeed("test-access",url->{
            Reply reply=new Reply(url,200,data[requests.size()]);
            requests.add(reply);
            return reply;
        });
        UpdateFeed.Release stable=client.latest();
        String expected=client.download(stable,Updates.file(app));
        assertTrue(UpdateFeed.matches(Updates.file(app),expected));
        String[] paths={"releases/latest","contents/"+APK+".sha256?ref="+PIN,"contents/"+APK+"?ref="+PIN};
        for(int i=0;i<paths.length;i++){
            Reply request=requests.get(i);
            assertEquals(UpdateFeed.API+paths[i],request.getURL().toString());
            assertEquals("Bearer test-access",request.getRequestProperty("Authorization"));
            assertFalse(request.getInstanceFollowRedirects());
            if(i>0)assertEquals("application/vnd.github.raw+json",request.getRequestProperty("Accept"));
        }
    }
    @Test public void rejectsRedirectsAccessFailuresAndOversizedResponses(){
        UpdateFeed denied=new UpdateFeed("test",url->new Reply(url,401,new byte[0]));
        assertThrows(UpdateFeed.AccessDenied.class,denied::latest);
        UpdateFeed redirect=new UpdateFeed("test",url->new Reply(url,302,new byte[0]));
        assertThrows(IOException.class,redirect::latest);
        UpdateFeed large=new UpdateFeed("test",url->new Reply(url,200,new byte[256*1024+1]));
        assertThrows(UpdateFeed.Invalid.class,large::latest);
    }
    @Test public void verifiesTheExactDownloadedBytes() throws Exception {
        File candidate=Updates.file(app);
        try(FileOutputStream output=new FileOutputStream(candidate)){output.write(new byte[]{97,98,99});}
        String hash="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assertTrue(UpdateFeed.matches(candidate,hash));
        try(FileOutputStream output=new FileOutputStream(candidate,true)){output.write(0);}
        assertFalse(UpdateFeed.matches(candidate,hash));
        assertThrows(UpdateFeed.Invalid.class,()->UpdateFeed.verify(app,candidate,hash,"3.0"));
        Updates.discard(app);
    }
    private PackageInfo apk(String name,int code,int key) {
        PackageInfo info=new PackageInfo();
        info.packageName=BuildConfig.APPLICATION_ID;
        info.setLongVersionCode(code);
        info.versionName=name;
        info.signingInfo=new SigningInfo();
        shadowOf(info.signingInfo).setSignatures(new Signature[]{new Signature(new byte[]{(byte)key})});
        return info;
    }
    @Test @Config(sdk={33,35}) public void mustBeSameAppSameKeyAndStrictlyNewer() throws Exception {
        int code=BuildConfig.VERSION_CODE;
        PackageInfo current=apk(BuildConfig.VERSION_NAME,code,1);
        PackageInfo next=apk("999.1",code+1,1);
        assertTrue(UpdateFeed.trusted(current,next,"999.1.0"));
        assertFalse(UpdateFeed.trusted(current,apk("999.1",code+1,2),"999.1.0"));
        assertFalse(UpdateFeed.trusted(current,apk("999.1",code,1),"999.1.0"));
        assertFalse(UpdateFeed.trusted(current,apk("999.1",code-1,1),"999.1.0"));
        assertFalse(UpdateFeed.trusted(current,next,"999.1.1"));
        assertFalse(UpdateFeed.trusted(current,null,"999.1"));
        next.packageName=BuildConfig.FLAVOR.equals("standard")?"app.drift.player.solo":"app.drift.player";
        assertFalse(UpdateFeed.trusted(current,next,"999.1"));
        next.packageName="other.package";
        assertFalse(UpdateFeed.trusted(current,next,"999.1"));
    }
    @Test public void upgradeRemovesTheLegacyJobButKeepsPrivateAccess(){
        JobScheduler scheduler=app.getSystemService(JobScheduler.class);
        ComponentName oldService=new ComponentName(app.getPackageName(),app.getPackageName()+".UpdateJob");
        scheduler.schedule(new JobInfo.Builder(2305,oldService)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(12*60*60*1000L).build());
        assertNotNull(scheduler.getPendingJob(2305));
        Updates.prefs(app).edit().putString("access","test ciphertext").putBoolean("auto",true).apply();
        new InstallResult().onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertNull(scheduler.getPendingJob(2305));
        assertTrue(Updates.connected(app));
        assertFalse(Updates.prefs(app).contains("auto"));
        assertFalse(Updates.busy());
    }
    @Test @Config(sdk={33,35}) public void openingAppOrUpdateSettingsDoesNotCheckForUpdates(){
        Updates.prefs(app).edit().putString("access","test ciphertext").putBoolean("auto",true)
                .putString("status","No check requested").apply();
        try(var screen=Robolectric.buildActivity(MainActivity.class).setup()){
            screen.pause().stop().restart().start().resume();
            shadowOf(Looper.getMainLooper()).idle();
        }
        try(var screen=Robolectric.buildActivity(UpdatesActivity.class).setup()){
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
        }
        assertNull(app.getSystemService(JobScheduler.class).getPendingJob(2305));
        assertFalse(Updates.busy());
        assertFalse(Updates.prefs(app).contains("checked"));
        assertEquals("No check requested",Updates.prefs(app).getString("status",""));
    }
    @Test @Config(sdk={33,35}) public void requestedUpdateStillUsesAndroidInstaller(){
        int mode=ReflectionHelpers.getField(InstallResult.params(123),"requireUserAction");
        assertEquals(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED,mode);
    }
    @Test @Config(sdk={33,35}) public void passesSelfUpdateToAndroidInstaller() throws Exception {
        PackageInstaller installer=app.getPackageManager().getPackageInstaller();
        try(var out=new FileOutputStream(Updates.file(app))){out.write(new byte[]{1,2,3});}
        InstallResult.submit(app,Updates.file(app));
        int id=Updates.prefs(app).getInt("session",-1);
        assertTrue(id>=0);
        assertEquals(BuildConfig.APPLICATION_ID,installer.getSessionInfo(id).getAppPackageName());
        InstallResult.abandon(app);
        assertNull(installer.getSessionInfo(id));
        assertFalse(Updates.prefs(app).contains("session"));
    }
    @Test public void installConfirmationAndPackageReplacementClearStagedState() throws Exception {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        Updates.prefs(app).edit().putInt("session",42).putString("ready","999.1").apply();
        assertTrue(Updates.file(app).createNewFile());
        Intent request=new Intent(BuildConfig.APPLICATION_ID+".INSTALL_RESULT")
                .putExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID,77)
                .putExtra(Intent.EXTRA_INTENT,new Intent("android.content.pm.action.CONFIRM_INSTALL"));
        InstallResult receiver=new InstallResult();
        receiver.onReceive(app,request);
        assertFalse(InstallResult.needsConfirmation());
        receiver.onReceive(app,request.putExtra(PackageInstaller.EXTRA_SESSION_ID,42));
        assertTrue(InstallResult.needsConfirmation());
        assertNotNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(InstallResult.NOTICE));
        receiver.onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertFalse(InstallResult.needsConfirmation());
        assertFalse(Updates.ready(app));
        assertFalse(Updates.file(app).exists());
        assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(InstallResult.NOTICE));
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void updateSettingsStayInsideDrift() throws Exception {
        try(var screen=Robolectric.buildActivity(UpdatesActivity.class).setup()){
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
            for(String phase:new String[]{"setup","enabled"}){
                if(phase.equals("enabled")){
                    Updates.prefs(app).edit().putString("access","test ciphertext").putString("status","You’re up to date.").apply();
                    shadowOf(Looper.getMainLooper()).idle();
                }
                View root=screen.get().getWindow().getDecorView();
                root.measure(View.MeasureSpec.makeMeasureSpec(780,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1680,View.MeasureSpec.EXACTLY));
                root.layout(0,0,780,1680);
                Bitmap image=Bitmap.createBitmap(780,1680,Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(image));
                try(var out=new FileOutputStream("build/reports/"+BuildConfig.FLAVOR+"-updates-"+phase+".png")){
                    image.compress(Bitmap.CompressFormat.PNG,100,out);
                }
                assertNull(shadowOf(screen.get()).getNextStartedActivity());
            }
        }
    }
}
