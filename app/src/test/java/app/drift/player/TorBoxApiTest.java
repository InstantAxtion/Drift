package app.drift.player;

import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.datasource.DataSpec;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
public class TorBoxApiTest {
    private static final String TOKEN="mock_bearer_DO_NOT_SHARE";
    private static final String LINK="https://cdn.torbox.app/temporary/video?signature=example";
    private JSONObject ok(Object data)throws JSONException{return new JSONObject().put("data",data).put("success",true);}

    @Test public void deviceLoginOnlySendsPrivateCodeByPostToTorBox() throws Exception {
        AtomicInteger polls=new AtomicInteger();
        TorBoxApi api=new TorBoxApi((path,auth,body)->{
            assertNull(auth);
            if(body==null){
                assertTrue(path.startsWith("user/auth/device/start?app=DriftPlayer"));
                return ok(new JSONObject().put("device_code","private-device").put("code","012345")
                        .put("interval",7).put("expires_in",600)
                        .put("verification_url_complete","https://example.invalid/oauth/device?code=012345"));
            }
            assertEquals("user/auth/device/token",path);
            assertEquals("private-device",body.getString("device_code"));
            if(polls.incrementAndGet()==1)return new JSONObject().put("success",false).put("error","DEVICE_CODE_NOT_USED");
            return ok(new JSONObject().put("token_type","Bearer").put("access_token",TOKEN));
        });
        var login=api.start();
        assertEquals("torbox.app",login.page.getHost());
        assertEquals("012345",login.page.getQueryParameter("code"));
        assertFalse(login.page.toString().contains("private-device"));
        assertFalse(login.toString().contains("private-device"));
        assertEquals(7000,login.intervalMs);
        assertEquals(600_000,login.expiresMs);
        assertNull(api.authorize(login));
        assertEquals(TOKEN,api.authorize(login));
    }
    @Test public void requestLinkUsesOnlyVerifiedIdsAndRejectsCredentialBearingOrInsecureUrls() throws Exception {
        for(String url:List.of(LINK,"content://downloads/4","http://cdn.torbox.app/video",
                "https://api.torbox.app/v1/api/torrents/requestdl","https://cdn.torbox.app/?token="+TOKEN,
                "https://token@cdn.torbox.app/x")){
            var api=new TorBoxApi((path,auth,body)->{
                assertNull(auth);assertNull(body);
                assertEquals("torrents/requestdl?torrent_id=44&file_id=0&redirect=false&token="+TOKEN,path);
                return ok(url);
            });
            if(LINK.equals(url))assertEquals(LINK,api.link(TOKEN,44,0).toString());
            else assertThrows(IOException.class,()->api.link(TOKEN,44,0));
        }
    }
    @Test public void privateReferencesOnlyWorkOnceApprovedAndRenewAfterLongPauses() throws Exception {
        AtomicInteger requests=new AtomicInteger();
        TorBoxLinks links=new TorBoxLinks(file->{
            assertEquals(9,file.torrent());assertEquals(42,file.file());
            return Uri.parse(LINK+requests.incrementAndGet());
        });
        String name="North.Shore.S01E05.mkv";
        TorBoxFile next=new TorBoxFile(9,42,name,Episode.parse(name));
        var ticket=links.prepare(next);
        Source video=ticket.source;
        DataSpec spec=new DataSpec.Builder().setUri(video.uri).setPosition(34).setLength(85).build();
        assertThrows(IOException.class,()->links.resolveDataSpec(spec));
        links.queue(ticket);
        DataSpec resolved=links.resolveDataSpec(spec);
        assertEquals(34,resolved.position);
        assertEquals(85,resolved.length);
        assertEquals(LINK+"1",resolved.uri.toString());
        links.select(video);
        assertEquals(LINK+"1",links.resolveDataSpec(spec).uri.toString());
        assertEquals(LINK+"1",links.download(video).uri.toString());
        assertEquals(C.WAKE_MODE_NETWORK,PlaybackPower.wakeFor(video));
        SystemClock.sleep(46*60_000L);
        assertEquals(LINK+"2",links.resolveDataSpec(spec).uri.toString());
        links.select(null);
        assertThrows(IOException.class,()->links.resolveDataSpec(spec));
        DataSpec external=new DataSpec(Uri.parse("https://example.org/remote"));
        assertSame(external,links.resolveDataSpec(external));
        assertEquals(2,requests.get());
    }
    @Test public void watchHistoryAndCallerGetNoAccountCredentialOrExpiringLink() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        String name="North.Shore.S01E05.mkv";
        var links=new TorBoxLinks(file->Uri.parse(LINK));
        var source=links.prepare(new TorBoxFile(9,42,name,Episode.parse(name))).source;
        WatchHistory history=new WatchHistory(app);
        history.save(source,404_000,1_999_000);
        var entry=history.last();
        assertEquals(404_000,entry.source.position);
        assertEquals(42,TorBoxFile.saved(entry.source).file());
        assertNull(entry.open(app).getData());
        assertFalse(app.getSharedPreferences("watch",0).getAll().toString().contains("signature"));
        assertNull(Source.read(app,new Intent(Intent.ACTION_VIEW,entry.source.uri)));
        Source renewed=new Source(Uri.parse("https://cdn.torbox.app/new"),name,"video/*",0);
        assertEquals(404_000,history.restore(renewed).position);
        assertEquals(404_000,history.restore(TorBoxFile.saved(entry.source).source()).position);
    }
}
