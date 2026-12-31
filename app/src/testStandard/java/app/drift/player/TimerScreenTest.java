package app.drift.player;

import android.Manifest;
import android.app.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="w390dp-h840dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TimerScreenTest {
    private View find(View root,String label) {
        if(root instanceof TextView tv&&label.contentEquals(tv.getText()))return root;
        if(root instanceof ViewGroup group) {
            for(int i=0;i<group.getChildCount();i++){
                View result=find(group.getChildAt(i),label);
                if(result!=null)return result;
            }
        }
        return null;
    }
    private void click(View root,String label) {
        View v=find(root,label);
        assertNotNull(label,v);
        while(!v.isClickable())v=(View)v.getParent();
        v.performClick();
    }
    @Test public void discordSetupIsOptionalAndShowsCurrentCallControls() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        try(var screen=Robolectric.buildActivity(SettingsActivity.class).setup()){
            View root=screen.get().getWindow().getDecorView();
            assertNotNull(find(root,"Set up mute detection"));
            click(root,"Discord call alerts");
            AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(prompt.isShowing());
            assertNull(shadowOf(screen.get()).getNextStartedActivity());
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(android.os.Looper.getMainLooper()).idle();
            var access=shadowOf(screen.get()).getNextStartedActivity();
            assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS,access.getAction());
            assertEquals(new android.content.ComponentName(app,DiscordCalls.class).flattenToString(),
                    access.getStringExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME));
            var service=Robolectric.buildService(DiscordCalls.class).create();
            try {
                service.get().onListenerConnected();
                assertNotNull(find(root,"Access on · No call controls detected"));
                Notification.Builder call=new Notification.Builder(app,"voice").setSmallIcon(R.drawable.ic_timer)
                        .setOngoing(true).addAction(new Notification.Action.Builder(null,"Unmute",null).build());
                service.get().onNotificationPosted(DiscordCallsTest.notification("com.discord",11,call.build()));
                assertNotNull(find(root,"Discord mic muted"));
                root.measure(View.MeasureSpec.makeMeasureSpec(780,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1680,View.MeasureSpec.EXACTLY));
                root.layout(0,0,780,1680);
                Bitmap result=Bitmap.createBitmap(780,1680,Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(result));
                try(var file=new FileOutputStream("build/reports/drift-discord.png")){
                    result.compress(Bitmap.CompressFormat.PNG,100,file);
                }
            } finally {service.destroy();}
            assertNotNull(find(root,"Set up mute detection"));
        }
    }
    @Test public void timerRunsWithoutVideoAndUpdatesStayInDrift() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        shadowOf(app.getSystemService(AlarmManager.class)).setCanScheduleExactAlarms(true);
        try(var home=Robolectric.buildActivity(MainActivity.class).setup()){
            View root=home.get().getWindow().getDecorView();
            assertNotNull(find(root,"Drift Player Timer"));
            assertEquals("Drift Player Timer · Discord call alerts",app.getString(R.string.discord_listener));
            assertEquals("Drift.apk",BuildConfig.APK_NAME);
            assertNull(find(root,"Check for updates"));
            assertNotNull(find(root,"Open Stremio"));
            assertNotNull(find(root,"Open file"));
            assertNotNull(find(root,"Open link"));
            click(root,"Downloads");
            assertEquals(DownloadsActivity.class.getName(),shadowOf(home.get()).getNextStartedActivity().getComponent().getClassName());
            click(root,"Timer only");
            assertEquals(TimerActivity.class.getName(),shadowOf(home.get()).getNextStartedActivity().getComponent().getClassName());
        }
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup()){
            click(settings.get().getWindow().getDecorView(),"App updates");
            assertEquals(UpdatesActivity.class.getName(),shadowOf(settings.get()).getNextStartedActivity().getComponent().getClassName());
        }
        try(var screen=Robolectric.buildActivity(TimerActivity.class).setup()){
            View root=screen.get().getWindow().getDecorView();
            IntervalTimer timer=new IntervalTimer(app);
            click(root,"Ring + vibrate");
            root.jumpDrawablesToCurrentState();
            assertTrue(timer.ring());
            assertNotNull(find(root,"Special ring, voice and vibration\nKeeps your 12-minute schedule"));
            click(root,"Test alert");
            shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(shadowOf(app.getSystemService(android.os.Vibrator.class)).isVibrating());
            assertFalse(timer.active());
            assertTrue(shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms().isEmpty());
            TimerReceiver.silence();
            click(root,"Check-ins at :28 and :58");
            assertFalse(timer.checkIns());
            click(root,"Check-ins at :28 and :58");
            assertTrue(timer.checkIns());
            click(root,"Start timer");
            assertTrue(timer.running());
            root.measure(View.MeasureSpec.makeMeasureSpec(780,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1680,View.MeasureSpec.EXACTLY));
            root.layout(0,0,780,1680);
            Bitmap result=Bitmap.createBitmap(780,1680,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(result));
            File output=new File("build/reports/drift-timer.png");
            output.getParentFile().mkdirs();
            try(FileOutputStream file=new FileOutputStream(output)) {result.compress(Bitmap.CompressFormat.PNG,100,file);}
            click(root,"Pause");
            assertTrue(timer.paused());
            click(root,"Resume");
            assertTrue(timer.running());
            click(root,"Stop");
            assertFalse(timer.active());
        }
    }
}
