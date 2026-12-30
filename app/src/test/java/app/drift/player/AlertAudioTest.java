package app.drift.player;

import android.app.*;
import android.media.*;
import android.os.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static android.media.AudioDeviceInfo.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class AlertAudioTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final AudioManager manager=app.getSystemService(AudioManager.class);
    private final AudioDeviceInfo phone=AudioDeviceInfoBuilder.newBuilder().setType(TYPE_BUILTIN_SPEAKER).build();
    private final AudioDeviceInfo buds=AudioDeviceInfoBuilder.newBuilder().setType(TYPE_BLUETOOTH_A2DP).build();

    @Test public void preferBluetoothAndAllowSpeakerAgainOnDisconnect(){
        assertEquals(AudioAttributes.USAGE_MEDIA,AlertAudio.MEDIA.getUsage());
        assertTrue(AlertAudio.bluetooth(TYPE_BLE_HEADSET));
        assertTrue(AlertAudio.bluetooth(TYPE_BLE_SPEAKER));
        assertTrue(AlertAudio.bluetooth(TYPE_BLUETOOTH_SCO));
        assertFalse(AlertAudio.bluetooth(TYPE_BUILTIN_SPEAKER));
        shadowOf(manager).setOutputDevices(List.of(phone,buds));
        assertSame(buds,AlertAudio.preferred(manager));
        assertFalse(AlertAudio.audible(AlertAudio.preferred(manager),phone));
        assertTrue(AlertAudio.audible(buds,buds));
        shadowOf(manager).setOutputDevices(List.of(phone));
        assertNull(AlertAudio.preferred(manager));
        assertTrue(AlertAudio.audible(AlertAudio.preferred(manager),phone));
        assertTrue(AlertAudio.audible(null,null));
    }
    @Test @Config(sdk={33,35}) public void mediaClipSurvivesAnEarbudDisconnect() throws Exception {
        shadowOf(manager).setOutputDevices(List.of(phone,buds));
        ShadowAudioTrack.setRoutedDevice(buds);
        AlertAudio audio=new AlertAudio(app,AlertAudio.clip(app,true));
        try {
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(manager).removeOutputDevice(buds,true);
            ShadowAudioTrack.setRoutedDevice(phone);
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(AlertAudio.preferred(manager));
            assertTrue(AlertAudio.audible(AlertAudio.preferred(manager),phone));
        } finally {
            audio.close();
        }
    }
    @Test @Config(sdk={33,35}) public void callVolumeTracksConfirmedMuteAndPrivateInternetCallMute(){
        assertEquals(1f,AlertAudio.gain(manager,AudioManager.MODE_NORMAL,false),0);
        assertEquals(.25f,AlertAudio.callGain(AudioManager.MODE_IN_CALL,null),0);
        manager.setMicrophoneMute(false);
        assertEquals(0f,AlertAudio.gain(manager,AudioManager.MODE_IN_CALL,false),0);
        // VoIP apps can mute locally while the system microphone stays open.
        assertEquals(.25f,AlertAudio.gain(manager,AudioManager.MODE_IN_COMMUNICATION,false),0);
        assertEquals(.25f,AlertAudio.gain(manager,AudioManager.MODE_NORMAL,true),0);
        manager.setMicrophoneMute(true);
        assertEquals(.5f,AlertAudio.gain(manager,AudioManager.MODE_IN_COMMUNICATION,true),0);
        assertEquals(.5f,AlertAudio.gain(manager,AudioManager.MODE_IN_CALL,false),0);
        assertEquals(1f,AlertAudio.gain(manager,AudioManager.MODE_NORMAL,false),0);
        manager.setMicrophoneMute(false);
    }
    @Test public void voicePlaybackCanIdentifyAnInternetCallEvenWhenModeIsNormal(){
        var voice=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build();
        shadowOf(manager).setActivePlaybackConfigurationsFor(List.of(AlertAudio.MEDIA,voice));
        assertTrue(AlertAudio.voiceActive(manager));
        shadowOf(manager).setActivePlaybackConfigurationsFor(List.of(AlertAudio.MEDIA));
        assertFalse(AlertAudio.voiceActive(manager));
    }
    @Test public void unmutedPhoneCallsVibrateWithoutCreatingAudioOrChangingPhoneVolume(){
        int before=manager.getStreamVolume(AudioManager.STREAM_MUSIC);
        IntervalTimer timer=new IntervalTimer(app);
        timer.ring(true);
        manager.setMode(AudioManager.MODE_IN_CALL);
        manager.setMicrophoneMute(false);
        List<Integer> clips=new ArrayList<>();
        ShadowAudioTrack.OnAudioDataWrittenListener capture=(track,data,format)->clips.add(data.length);
        ShadowAudioTrack.addAudioDataListener(capture);
        try {
            for(boolean checkIn:new boolean[]{true,false}){
                timer.checkIns(checkIn);
                new TimerReceiver().onReceive(app,new android.content.Intent(TimerReceiver.PREVIEW));
                assertTrue(shadowOf(app.getSystemService(Vibrator.class)).isVibrating());
                TimerReceiver.silence();
            }
            assertTrue(clips.isEmpty());
            assertEquals(before,manager.getStreamVolume(AudioManager.STREAM_MUSIC));
            manager.setMicrophoneMute(true);
            new TimerReceiver().onReceive(app,new android.content.Intent(TimerReceiver.PREVIEW));
            assertEquals(List.of(144_000),clips);
            assertEquals(before,manager.getStreamVolume(AudioManager.STREAM_MUSIC));
        } finally {
            TimerReceiver.silence();
            ShadowAudioTrack.removeAudioDataListener(capture);
            manager.setMicrophoneMute(false);
            manager.setMode(AudioManager.MODE_NORMAL);
        }
    }
    @Test public void turnSoundOffForBothAudibleAlarms() {
        shadowOf(app.getSystemService(AlarmManager.class)).setCanScheduleExactAlarms(true);
        IntervalTimer timer=new IntervalTimer(app,SystemClock::elapsedRealtime);
        ArrayList<Integer> clips=new ArrayList<>();
        ShadowAudioTrack.OnAudioDataWrittenListener capture=(track,data,format)->clips.add(data.length);
        ShadowAudioTrack.addAudioDataListener(capture);
        TimerReceiver receiver=new TimerReceiver();
        try {
            timer.start();
            for(boolean enabled:new boolean[]{true,false}){
                clips.clear();
                timer.ring(enabled);
                // Put the next check-in 30 minutes away to isolate the regular ring.
                SystemClock.sleep(timer.checkAt()-SystemClock.elapsedRealtime());
                timer.syncCheckIn();
                SystemClock.sleep(720_000);
                receiver.handle(app,IntervalTimer.FIRE,timer);
                assertTrue(shadowOf(app.getSystemService(Vibrator.class)).isVibrating());
                TimerReceiver.silence();
                SystemClock.sleep(timer.checkAt()-SystemClock.elapsedRealtime());
                receiver.handle(app,IntervalTimer.CHECK_IN,timer);
                assertTrue(shadowOf(app.getSystemService(Vibrator.class)).isVibrating());
                TimerReceiver.silence();
                assertEquals(enabled?List.of(144_000,168_000):List.of(),clips);
            }
        } finally {
            ShadowAudioTrack.removeAudioDataListener(capture);
            TimerReceiver.silence();
            timer.stop();
        }
    }
}
