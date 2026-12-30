package app.drift.player;

import java.io.*;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;

/**
 * A tiny, device-local rolling position for the active video. Android can coalesce
 * dirty pages instead of serializing the full preference file every two seconds.
 * The normal pause, seek, close and history paths still use preferences.
 */
final class PositionSlot {
    private final File path;
    private MappedByteBuffer bytes;
    private boolean unavailable;

    PositionSlot(File directory){path=new File(directory,"playback.position");}

    private boolean open(){
        if(bytes!=null)return true;
        if(unavailable)return false;
        try(RandomAccessFile file=new RandomAccessFile(path,"rw")){
            bytes=file.getChannel().map(FileChannel.MapMode.READ_WRITE,0,24);
            return true;
        } catch(IOException|RuntimeException error){
            unavailable=true;
            return false;
        }
    }
    boolean write(long generation,long ms){
        if(generation==0||ms<0||!open())return false;
        // A mismatched generation or interrupted write falls back to the last
        // full checkpoint. The slot never stores any title or stream address.
        bytes.putLong(0,0);
        bytes.putLong(8,ms);
        bytes.putLong(16,~ms);
        bytes.putLong(0,generation);
        return true;
    }
    long read(long generation,long fallback){
        if(generation==0||!open()||bytes.getLong(0)!=generation)return fallback;
        long ms=bytes.getLong(8);
        return ms>=0&&bytes.getLong(16)==~ms?ms:fallback;
    }
    void reset(){
        if(open())bytes.putLong(0,0);
    }
}
