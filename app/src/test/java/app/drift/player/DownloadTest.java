package app.drift.player;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.DialogInterface;
import android.net.Uri;
import androidx.media3.common.*;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import java.lang.reflect.Proxy;
import java.util.List;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class DownloadTest {
    private Player player(boolean live) {
        Format avc=new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setContainerMimeType("video/mp4").build();
        Tracks.Group group=new Tracks.Group(new TrackGroup(avc),false,new int[]{C.FORMAT_HANDLED},new boolean[]{true});
        return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},
                (self,method,args)->switch(method.getName()) {
                    case "getCurrentTracks" -> new Tracks(List.of(group));
                    case "getCurrentTimeline" -> new SinglePeriodTimeline(60000000,true,false,false,null,MediaItem.EMPTY);
                    case "isCurrentMediaItemLive","isCurrentMediaItemDynamic" -> live;
                    case "getCurrentManifest" -> null;
                    default -> throw new AssertionError(method.getName());
                });
    }
    @Test public void downloadNeedsConfirmationAndDefaultsToWifi() {
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity screen=activity.get();
            var manager=shadowOf(screen.getSystemService(DownloadManager.class));
            Uri link=Uri.parse("https://example.org/watch.mp4?access=private");
            Source source=new Source(link,"S1E2","video/mp4",5600);
            new VideoDownload(screen).confirm(source,player(false));
            assertEquals(0,manager.getRequestCount());
            AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(String.valueOf(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()),1,manager.getRequestCount());
            DownloadManager.Request queued=manager.getRequest(0);
            if(queued==null)queued=manager.getRequest(1);
            var request=shadowOf(queued);
            assertEquals(link,request.getUri());
            assertTrue(request.getDestination().getPath().endsWith("/"+screen.getString(R.string.app_name)+"/S1E2.mp4"));
            assertEquals(DownloadManager.Request.NETWORK_WIFI,request.getAllowedNetworkTypes());
        }
    }
    @Test public void noDownloadForLiveOrPlaylistVideo() {
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity screen=activity.get();
            var manager=shadowOf(screen.getSystemService(DownloadManager.class));
            for(String path:new String[]{"stream.mp4","stream.m3u8","stream.mpd"}) {
                Source source=new Source(Uri.parse("https://example.org/"+path),"Live","video/*",0);
                new VideoDownload(screen).confirm(source,player(path.endsWith(".mp4")));
                AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            shadowOf(android.os.Looper.getMainLooper()).idle();
                assertEquals(0,manager.getRequestCount());
            }
        }
    }
}
