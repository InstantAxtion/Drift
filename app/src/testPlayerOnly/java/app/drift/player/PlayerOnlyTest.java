package app.drift.player;

import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
public class PlayerOnlyTest {
    private final Application app=RuntimeEnvironment.getApplication();

    @Test public void separateInstallHasOnlyPlaybackServicesAndNoAlarmPermissions() throws Exception {
        assertEquals("app.drift.player.solo",app.getPackageName());
        assertEquals("Drift Player",app.getString(R.string.app_name));
        assertEquals("DriftPlayer.apk",BuildConfig.APK_NAME);
        var info=app.getPackageManager().getPackageInfo(app.getPackageName(),PackageManager.GET_PERMISSIONS
                |PackageManager.GET_SERVICES|PackageManager.GET_RECEIVERS|PackageManager.GET_ACTIVITIES);
        List<String> permissions=Arrays.asList(info.requestedPermissions);
        assertTrue(permissions.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"));
        for(String permission:List.of("SCHEDULE_EXACT_ALARM","USE_EXACT_ALARM","VIBRATE","FOREGROUND_SERVICE_SPECIAL_USE")){
            assertFalse(permissions.contains("android.permission."+permission));
        }
        assertTrue(Arrays.stream(info.services).anyMatch(s->s.name.equals(PlaybackService.class.getName())));
        assertFalse(Arrays.stream(info.services).anyMatch(s->"android.permission.BIND_NOTIFICATION_LISTENER_SERVICE".equals(s.permission)));
        for(String type:List.of("TimerActivity","TimerReceiver","TimerDisplay","TimerControls","IntervalTimer",
                "DiscordCalls","DiscordSettings","AlertAudio","CountdownService")){
            assertThrows(ClassNotFoundException.class,()->Class.forName("app.drift.player."+type));
        }
    }

    private void collect(View view,List<String> labels){
        if(view instanceof TextView text)labels.add(text.getText().toString());
        if(view.getContentDescription()!=null)labels.add(view.getContentDescription().toString());
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),labels);
    }
    private List<String> labels(Activity screen){
        List<String> result=new ArrayList<>();
        collect(screen.getWindow().getDecorView(),result);
        for(String text:result)assertFalse(text,text.toLowerCase(Locale.ROOT).matches("(?s).*(timer|check-in|discord|12-minute).*"));
        return result;
    }
    @Test public void homeSettingsAndPlaybackKeepMediaControlsOnly(){
        try(var home=Robolectric.buildActivity(MainActivity.class).setup()){
            assertTrue(labels(home.get()).containsAll(List.of("Drift Player","Open Stremio","Downloads","Open file","Open link")));
        }
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup()){
            assertTrue(labels(settings.get()).containsAll(List.of("Screen-off playback","Play during calls","App updates")));
        }
        var service=Robolectric.buildService(PlaybackService.class).create();
        try {
            var instance=service.get();
            var component=new android.content.ComponentName(app,PlaybackService.class);
            var bind=new Intent(androidx.media3.session.MediaSessionService.SERVICE_INTERFACE).setComponent(component);
            shadowOf(app).setComponentNameAndServiceForBindService(component,instance.onBind(bind));
            Intent open=new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://test/clip.mp4"),"video/mp4");
            try(var video=Robolectric.buildActivity(PlayerActivity.class,open).setup()){
                shadowOf(Looper.getMainLooper()).idle();
                assertTrue(labels(video.get()).containsAll(List.of("Close video","Download video")));
                video.pause().stop();
                assertTrue(instance.onGetSession(null).getPlayer().getPlayWhenReady());
            }
        } finally {service.destroy();}
        assertTrue(shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms().isEmpty());
    }
}
