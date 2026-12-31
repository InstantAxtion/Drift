package app.drift.player;

import android.app.*;
import android.content.Intent;
import android.media.AudioManager;
import android.os.*;
import android.service.notification.StatusBarNotification;
import java.time.ZoneId;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowNotificationListenerService;
import org.robolectric.util.ReflectionHelpers;
import static app.drift.player.DiscordCalls.Mic.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
public class DiscordCallsTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final AudioManager audio=app.getSystemService(AudioManager.class);
    private ServiceController<DiscordCalls> service;
    private DiscordCalls listener;

    @Before public void start(){
        service=Robolectric.buildService(DiscordCalls.class).create();
        listener=service.get();
        listener.onListenerConnected();
        audio.setMicrophoneMute(false);
    }
    @After public void finish(){
        TimerReceiver.silence();
        audio.setMicrophoneMute(false);
        service.destroy();
        assertFalse(DiscordCalls.connected());
    }
    private Notification.Builder builder(String channel,String... labels){
        var note=new Notification.Builder(app,channel).setOngoing(true).setSmallIcon(R.drawable.ic_timer);
        for(String label:labels)note.addAction(new Notification.Action.Builder(null,label,null).build());
        return note;
    }
    static StatusBarNotification notification(String pkg,int id,Notification note){
        return new StatusBarNotification(pkg,pkg,id,null,android.os.Process.myUid(),123,0,note,
                android.os.Process.myUserHandle(),System.currentTimeMillis());
    }
    private StatusBarNotification voice(String... labels){
        return notification("com.discord",42,builder("com.discord.notif.voice",labels).build());
    }
    private float gain(){return AlertAudio.gain(audio,AudioManager.MODE_NORMAL,false);}

    @Test public void buttonShowsTheOppositeOfTheCurrentMicStateEvenInNormalAudioMode(){
        assertEquals(1f,gain(),0);
        listener.onNotificationPosted(voice("Mute","Deafen","Disconnect"));
        assertEquals(OPEN,DiscordCalls.current());
        assertEquals(0f,gain(),0);
        assertFalse(AlertAudio.canSound(app));
        listener.onNotificationPosted(voice("  UNMUTE MIC  ","Disconnect"));
        assertEquals(MUTED,DiscordCalls.current());
        assertEquals(.5f,gain(),0);
        assertTrue(AlertAudio.canSound(app));
        listener.onNotificationPosted(voice("Disconnect"));
        assertEquals(UNKNOWN,DiscordCalls.current());
        assertEquals(.25f,gain(),0);
        listener.onNotificationRemoved(voice());
        assertEquals(NO_CALL,DiscordCalls.current());
        assertEquals(1f,gain(),0);
    }

    @Test public void ignoreMessagesIncomingCallsAndOtherAppsEvenWithMuteActions(){
        var message=builder("calls","Mute").setCategory(Notification.CATEGORY_MESSAGE)
                .setContentText("Disconnect").build();
        listener.onNotificationPosted(notification("com.discord",1,message));
        listener.onNotificationPosted(notification("other",2,builder("voice","Unmute").build()));
        listener.onNotificationPosted(notification("com.discord",3,builder("voice","Mute").setOngoing(false).build()));
        listener.onNotificationPosted(notification("com.discord",4,builder("calls","Answer","Decline").build()));
        listener.onNotificationPosted(notification("com.discord",5,builder("general","Mute")
                .setContentTitle("Voice connected").setContentText("Unmute").build()));
        assertEquals(NO_CALL,DiscordCalls.current());
        assertEquals(1f,gain(),0);
    }

    @Test @Config(sdk=35) public void androidCallStyleDistinguishesAnIncomingCallFromAnOngoingOne(){
        var note=builder("calls").setCategory(Notification.CATEGORY_CALL).build();
        note.extras.putInt(Notification.EXTRA_CALL_TYPE,Notification.CallStyle.CALL_TYPE_INCOMING);
        listener.onNotificationPosted(notification("com.discord",42,note));
        assertEquals(NO_CALL,DiscordCalls.current());
        note.extras.putInt(Notification.EXTRA_CALL_TYPE,Notification.CallStyle.CALL_TYPE_ONGOING);
        listener.onNotificationPosted(notification("com.discord",42,note));
        assertEquals(UNKNOWN,DiscordCalls.current());
        assertEquals(.25f,gain(),0);
    }

    @Test public void useSemanticControlsAndOnlyTrustUnambiguousMicActions(){
        var semantic=new Notification.Action.Builder(null,"Activer le micro",null)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_UNMUTE).build();
        var call=builder("generic").setCategory(Notification.CATEGORY_CALL).addAction(semantic).build();
        listener.onNotificationPosted(notification("com.discord",42,call));
        assertEquals(.5f,gain(),0);
        assertEquals(0f,AlertAudio.gain(audio,AudioManager.MODE_IN_CALL,false),0);
        listener.onNotificationPosted(voice("Mute","Unmute"));
        assertEquals(.25f,gain(),0);
        listener.onNotificationPosted(voice("Undeafen"));
        assertEquals(.25f,gain(),0);
        audio.setMicrophoneMute(true);
        assertEquals(.5f,gain(),0);
    }

    @Test public void reconnectRebuildsStateAndDisconnectionReturnsToAndroidSignals(){
        listener.onListenerDisconnected();
        ShadowNotificationListenerService shadow=Shadow.extract(listener);
        shadow.addActiveNotification(voice("Mute microphone"));
        listener.onListenerConnected();
        assertEquals(OPEN,DiscordCalls.current());
        listener.onNotificationPosted(notification("com.discord",71,builder("voice","Disconnect").build()));
        assertEquals(0f,gain(),0);
        listener.onNotificationRemoved(voice());
        assertEquals(.25f,gain(),0);
        listener.onListenerDisconnected();
        assertEquals(NO_CALL,DiscordCalls.current());
        assertEquals(.25f,AlertAudio.gain(audio,AudioManager.MODE_IN_COMMUNICATION,false),0);
        assertEquals(1f,gain(),0);
    }

    private AlertAudio tone(){
        Object current=ReflectionHelpers.getStaticField(TimerReceiver.class,"current");
        assertNotNull(current);
        assertTrue(shadowOf(app.getSystemService(Vibrator.class)).isVibrating());
        return ReflectionHelpers.getField(current,"tone");
    }
    private void assertGain(float expected){
        AlertAudio clip=tone();
        assertNotNull(clip);
        float level=ReflectionHelpers.getField(clip,"level");
        assertEquals(expected,level,0);
    }
    @Test public void scheduledRingCheckInAndPreviewRespectMuteAndChangesDuringTheClip(){
        shadowOf(app.getSystemService(AlarmManager.class)).setCanScheduleExactAlarms(true);
        var timer=new IntervalTimer(app,SystemClock::elapsedRealtime);
        var receiver=new TimerReceiver();
        long origin=IntervalTimer.nextCheckIn(SystemClock.elapsedRealtime(),ZoneId.systemDefault());
        SystemClock.setCurrentTimeMillis(origin);
        int before=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        timer.ring(true);
        timer.start();
        try {
            SystemClock.sleep(720_000);
            listener.onNotificationPosted(voice("Unmute"));
            receiver.handle(app,IntervalTimer.FIRE,timer);
            assertGain(.5f);
            listener.onNotificationPosted(voice("Mute"));
            assertGain(0);
            TimerReceiver.silence();
            SystemClock.sleep(720_000);
            receiver.handle(app,IntervalTimer.FIRE,timer);
            assertNull(tone());
            TimerReceiver.silence();
            SystemClock.sleep(360_000);
            listener.onNotificationPosted(voice("Disconnect"));
            receiver.handle(app,IntervalTimer.CHECK_IN,timer);
            assertGain(.25f);
            listener.onNotificationPosted(voice("Unmute"));
            assertGain(.5f);
            listener.onNotificationPosted(voice("Mute"));
            assertGain(0);
            TimerReceiver.silence();
            receiver.onReceive(app,new Intent(TimerReceiver.PREVIEW));
            assertNull(tone());
            TimerReceiver.silence();
            timer.ring(false);
            listener.onNotificationPosted(voice("Unmute"));
            receiver.onReceive(app,new Intent(TimerReceiver.PREVIEW));
            assertNull(tone());
            assertEquals(before,audio.getStreamVolume(AudioManager.STREAM_MUSIC));
            assertEquals(origin+36*60_000,timer.deadline());
        } finally {timer.stop();}
    }
}
