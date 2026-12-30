package app.drift.player;

import android.content.*;
import androidx.core.content.ContextCompat;
import android.media.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static android.media.AudioDeviceInfo.*;

/** One short clip. Keep routing local to this track and leave call audio alone. */
final class AlertAudio extends AudioDeviceCallback implements AudioRouting.OnRoutingChangedListener {
    // Alarm streams can be mirrored to the speaker even with headphones connected.
    static final AudioAttributes MEDIA=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private final AudioManager manager;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final AudioTrack track;
    private boolean closed;
    private Runnable stopWatching;
    private Runnable stopMuteWatch;
    private boolean watchingPlayback;
    private boolean voiceAudio;
    private final Runnable discordWatch=this::checkOutput;
    private final AudioManager.AudioPlaybackCallback playbackWatch=new AudioManager.AudioPlaybackCallback(){
        @Override public void onPlaybackConfigChanged(java.util.List<AudioPlaybackConfiguration> active){
            boolean voice=hasVoiceAudio(active);
            if(voice==voiceAudio||closed)return;
            voiceAudio=voice;
            checkOutput();
        }
    };
    private float level;
    private int mode;

    AlertAudio(Context context,byte[] samples) {
        manager=context.getSystemService(AudioManager.class);
        track=new AudioTrack.Builder().setAudioAttributes(MEDIA)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(24000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.length).build();
        try {
            if(track.write(samples,0,samples.length)!=samples.length)throw new IllegalStateException("Incomplete alert");
            track.addOnRoutingChangedListener(this,handler);
            manager.registerAudioDeviceCallback(this,handler);
            try {mode=manager.getMode();}
            catch(RuntimeException unavailable){mode=AudioManager.MODE_INVALID;}
            try {
                manager.registerAudioPlaybackCallback(playbackWatch,handler);
                watchingPlayback=true;
            } catch(RuntimeException ignored){ /* Call mode remains available. */ }
            voiceAudio=voiceActive(manager);
            DiscordCalls.observe(discordWatch);
            if(Build.VERSION.SDK_INT>=28){
                try {stopMuteWatch=watchMute(context.getApplicationContext());}
                catch(RuntimeException ignored){ /* Poll only for the rest of this clip. */ }
            }
            if(Build.VERSION.SDK_INT>=31){
                try {stopWatching=watchMode();}
                catch(RuntimeException ignored){ /* Use the short compatibility check below. */ }
            }
            if(stopWatching==null||stopMuteWatch==null)handler.postDelayed(pollMode,250);
            route();
            track.play();
            checkOutput();
        } catch(RuntimeException error) {
            close();
            throw error;
        }
    }

    // Monitor mode only during an audible alert. Never change the system's media,
    // alarm or call volume and never request access to the phone's call state.
    @androidx.annotation.RequiresApi(28)
    private Runnable watchMute(Context app){
        BroadcastReceiver receiver=new BroadcastReceiver(){
            @Override public void onReceive(Context context,Intent intent){
                if(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED.equals(intent.getAction()))checkOutput();
            }
        };
        ContextCompat.registerReceiver(app,receiver,new IntentFilter(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        return ()->app.unregisterReceiver(receiver);
    }
    @androidx.annotation.RequiresApi(31)
    private Runnable watchMode(){
        AudioManager.OnModeChangedListener listener=value->{
            mode=value;
            checkOutput();
        };
        manager.addOnModeChangedListener(handler::post,listener);
        return ()->manager.removeOnModeChangedListener(listener);
    }
    private final Runnable pollMode=new Runnable(){
        @Override public void run(){
            if(closed)return;
            try {mode=manager.getMode();}
            catch(RuntimeException unavailable){mode=AudioManager.MODE_INVALID;}
            if(level!=gain(manager,mode,voiceAudio))checkOutput();
            handler.postDelayed(this,250);
        }
    };
    private static boolean hasVoiceAudio(java.util.List<AudioPlaybackConfiguration> active){
        for(AudioPlaybackConfiguration config:active){
            int usage=config.getAudioAttributes().getUsage();
            if(usage==AudioAttributes.USAGE_VOICE_COMMUNICATION
                    ||usage==AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)return true;
        }
        return false;
    }
    // Some internet callers use voice playback without switching Android into
    // communication mode. Use only the public audio usage, never app identities.
    static boolean voiceActive(AudioManager manager){
        try {return hasVoiceAudio(manager.getActivePlaybackConfigurations());}
        catch(RuntimeException unavailable){return false;}
    }
    static float gain(AudioManager manager,int mode,boolean voice){
        DiscordCalls.Mic discord=DiscordCalls.current();
        if(discord==DiscordCalls.Mic.NO_CALL&&!voice
                &&(mode==AudioManager.MODE_NORMAL||mode==AudioManager.MODE_RINGTONE))return 1f;
        Boolean muted=null;
        try {muted=manager.isMicrophoneMute();}
        catch(RuntimeException unavailable){ /* Discord may still report its own mic state. */ }
        if(Boolean.TRUE.equals(muted))return .5f;
        // An unmuted cellular call must stay quiet even if Discord is also connected.
        if(mode==AudioManager.MODE_IN_CALL||discord==DiscordCalls.Mic.NO_CALL)return callGain(mode,muted);
        return switch(discord){
            case OPEN -> 0f;
            case MUTED -> .5f;
            default -> .25f;
        };
    }
    static float callGain(int mode,Boolean muted){
        if(Boolean.TRUE.equals(muted))return .5f;
        // A system mute applies to every app. An open system mic does not reveal
        // an internet caller's private mute switch, so its status is uncertain.
        if(Boolean.FALSE.equals(muted)&&mode==AudioManager.MODE_IN_CALL)return 0;
        return .25f;
    }
    static boolean canSound(Context context){
        AudioManager manager=context.getSystemService(AudioManager.class);
        int mode;
        try {mode=manager.getMode();}
        catch(RuntimeException unavailable){mode=AudioManager.MODE_INVALID;}
        return gain(manager,mode,voiceActive(manager))>0;
    }
    private void volume(float gain){
        level=gain;
        track.setVolume(gain);
    }
    static boolean bluetooth(int type) {
        if(Build.VERSION.SDK_INT>=33&&type==TYPE_BLE_BROADCAST)return true;
        if(Build.VERSION.SDK_INT>=31&&(type==TYPE_BLE_HEADSET||type==TYPE_BLE_SPEAKER))return true;
        if(Build.VERSION.SDK_INT>=28&&type==TYPE_HEARING_AID)return true;
        return type==TYPE_BLUETOOTH_A2DP||type==TYPE_BLUETOOTH_SCO;
    }

    static AudioDeviceInfo preferred(AudioManager manager) {
        if(Build.VERSION.SDK_INT>=33) {
            try {
                for(AudioDeviceInfo device:manager.getAudioDevicesForAttributes(MEDIA))
                    if(bluetooth(device.getType()))return device;
            } catch(RuntimeException ignored) { /* Try the connected outputs instead. */ }
        }
        AudioDeviceInfo handsFree=null;
        try {
            for(AudioDeviceInfo device:manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if(device.getType()==TYPE_BLUETOOTH_SCO)handsFree=device;
                else if(bluetooth(device.getType()))return device;
            }
        } catch(RuntimeException ignored) { /* Unknown route uses Android's media output. */ }
        return handsFree;
    }

    private void route(){
        if(closed)return;
        AudioDeviceInfo device=preferred(manager);
        volume(device==null?gain(manager,mode,voiceAudio):0);
        try {track.setPreferredDevice(device);}
        catch(RuntimeException ignored){ /* The device might have disconnected. */ }
        if(track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING)checkOutput();
    }

    // With a known Bluetooth output, prevent audio on a confirmed conflicting route.
    // When Android cannot report a connection, let the normal media route play.
    static boolean audible(AudioDeviceInfo connected,AudioDeviceInfo routed) {
        return connected==null||routed==null||bluetooth(routed.getType());
    }
    private void checkOutput(){
        if(closed)return;
        AudioDeviceInfo actual;
        try {actual=track.getRoutedDevice();} catch(RuntimeException ignored){actual=null;}
        volume(audible(preferred(manager),actual)?gain(manager,mode,voiceAudio):0);
    }
    @Override public void onRoutingChanged(AudioRouting router){checkOutput();}
    @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices){route();}
    @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices){route();}
    void close(){
        if(closed)return;
        closed=true;
        DiscordCalls.remove(discordWatch);
        handler.removeCallbacks(pollMode);
        try {
            if(watchingPlayback)manager.unregisterAudioPlaybackCallback(playbackWatch);
            if(stopMuteWatch!=null)stopMuteWatch.run();
            if(stopWatching!=null)stopWatching.run();
            manager.unregisterAudioDeviceCallback(this);
            track.removeOnRoutingChangedListener(this);
        } finally {track.release();}
    }

    private static final class Buzzer {
        static final byte[] PCM=build();
        private static byte[] build(){
            short[] pulses=TimerReceiver.pulses();
            ByteBuffer buffer=ByteBuffer.allocate(pulses.length*2).order(ByteOrder.LITTLE_ENDIAN);
            buffer.asShortBuffer().put(pulses);
            return buffer.array();
        }
    }
    static byte[] clip(Context context,boolean checkIn) throws IOException {
        if(!checkIn)return Buzzer.PCM;
        // Bundled offline recording, mono signed 16-bit little-endian PCM at 24 kHz.
        byte[] bytes=new byte[48*TimerReceiver.CHECK_MS];
        try(DataInputStream input=new DataInputStream(context.getResources().openRawResource(R.raw.check_in))){
            input.readFully(bytes);
        }
        return bytes;
    }
}
