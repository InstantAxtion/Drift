package app.drift.player;

import android.os.Looper;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import java.net.*;
import java.nio.file.*;
import java.io.*;
import java.time.Duration;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class NetworkBench {
    private static class Headless extends BaseRenderer {
        Headless(){super(C.TRACK_TYPE_VIDEO);}
        @Override public String getName(){return "Benchmark";}
        @Override public boolean isReady(){return isSourceReady();}
        @Override public boolean isEnded(){return false;}
        @Override public int supportsFormat(Format f){
            return RendererCapabilities.create(MimeTypes.isVideo(f.sampleMimeType)?C.FORMAT_HANDLED:C.FORMAT_UNSUPPORTED_TYPE);
        }
        @Override public void render(long time,long realtime){}
    }
    private final byte[] clip=readClip();
    private byte[] readClip(){
        try{return Files.readAllBytes(Paths.get("build/tmp/stream-benchmark/clip.mp4"));}catch(IOException e){throw new AssertionError(e);}
    }
    private long ms(){return System.nanoTime()/1000000L;}
    private volatile long firstByte;
    private long run(boolean drift,int mbps)throws Exception {
        firstByte=0;
        try(var server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            var sender=new Thread(()->{
                try(var sock=server.accept()){
                    sock.setTcpNoDelay(true);
                    var input=new BufferedReader(new InputStreamReader(sock.getInputStream()));
                    String line;
                    while((line=input.readLine())!=null&&!line.isEmpty()){}
                    var out=sock.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: "+clip.length+"\r\nConnection: close\r\n\r\n").getBytes());
                    firstByte=ms();
                    for(int n=0;n<clip.length;n+=5000){
                        int size=Math.min(5000,clip.length-n);
                        long delay=firstByte+((n+size)*8L)/(mbps*1000L)-ms();
                        if(delay>0)Thread.sleep(delay);
                        out.write(clip,n,size);
                    }
                }catch(Exception closed){}
            });
            sender.setDaemon(true);
            sender.start();
            var app=RuntimeEnvironment.getApplication();
            var control=drift?new StreamBuffer(256*1024*1024L,()->true,this::ms):new DefaultLoadControl();
            var player=new ExoPlayer.Builder(app,(a,b,c,d,e)->new Renderer[]{new Headless()})
                    .setLoadControl(control).build();
            try{
                player.setMediaItem(MediaItem.fromUri("http://127.0.0.1:"+server.getLocalPort()+"/clip.mp4"));
                long start=ms();
                player.prepare();
                player.play();
                while(ms()-start<6000){
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
                    if(player.getPlayerError()!=null)throw new AssertionError(player.getPlayerError());
                    if(player.getPlaybackState()==Player.STATE_READY){
                        long ready=ms();
                        System.out.println("HTTP "+mbps+" Mbps, "+(drift?"new":"old")+", prepare="+(ready-start)+", first byte to ready="+(ready-firstByte)+", buffer="+player.getBufferedPosition());
                        assertTrue(firstByte>0);
                        return ready-firstByte;
                    }
                    Thread.sleep(5);
                }
                fail("Timed out. First byte "+firstByte+" buffered "+player.getBufferedPosition());
                return -1;
            }finally{player.release();}
        }
    }
    @Test public void compare()throws Exception{
        run(false,8);
        run(true,8);
        for(int speed: new int[]{8,4}){
            long[] old=new long[5],next=new long[5];
            for(int i=0;i<old.length;i++){
                old[i]=run(false,speed);
                next[i]=run(true,speed);
            }
            Arrays.sort(old);Arrays.sort(next);
            System.out.println("Median "+speed+" Mbps old="+old[2]+" new="+next[2]);
        }
    }
}
