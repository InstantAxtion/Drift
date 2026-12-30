package app.drift.player;

import android.content.Context;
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
            route();
            track.play();
            checkOutput();
        } catch(RuntimeException error) {
            close();
            throw error;
        }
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
        track.setVolume(device==null?AudioTrack.getMaxVolume():0);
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
        track.setVolume(audible(preferred(manager),actual)?AudioTrack.getMaxVolume():0);
    }
    @Override public void onRoutingChanged(AudioRouting router){checkOutput();}
    @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices){route();}
    @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices){route();}
    void close(){
        if(closed)return;
        closed=true;
        try {
            manager.unregisterAudioDeviceCallback(this);
            track.removeOnRoutingChangedListener(this);
        } finally {track.release();}
    }

    static byte[] clip(Context context,boolean checkIn) throws IOException {
        if(!checkIn){
            short[] pulses=TimerReceiver.pulses();
            ByteBuffer buffer=ByteBuffer.allocate(pulses.length*2).order(ByteOrder.LITTLE_ENDIAN);
            buffer.asShortBuffer().put(pulses);
            return buffer.array();
        }
        // Bundled offline recording, mono signed 16-bit little-endian PCM at 24 kHz.
        byte[] bytes=new byte[48*TimerReceiver.CHECK_MS];
        try(DataInputStream input=new DataInputStream(context.getResources().openRawResource(R.raw.check_in))){
            input.readFully(bytes);
        }
        return bytes;
    }
}
