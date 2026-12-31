package app.drift.player;

import android.app.Application;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.TextView;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="w390dp-h840dp-xhdpi")
public class WatchHistoryTest {
    private final Application app=RuntimeEnvironment.getApplication();
    private final WatchHistory history=new WatchHistory(app);

    @Test public void upgradingRemovesOnlyTheRetiredConnectionAndPreservesTheLatestBookmark(){
        Settings.preferences(app).edit().putString("torboxAccess","old ciphertext")
                .putBoolean(Settings.NEXT,false).apply();
        Updates.prefs(app).edit().putString("access","update ciphertext").apply();
        Source fresh=new Source(Uri.parse("https://example.org/from-stremio"),
                "North.Shore.S01E05.mkv","video/*",0);
        history.save(fresh,30_000,500_000);
        history.playing(fresh,32_345,500_000);
        // Version 2.20 stored the private reference alongside a normal episode ID.
        SharedPreferences watch=app.getSharedPreferences("watch",Context.MODE_PRIVATE);
        watch.edit().putString("uri","drift-torbox://library/4/5/opaque").apply();
        new InstallResult().onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertFalse(Settings.preferences(app).contains("torboxAccess"));
        assertFalse(Settings.enabled(app,Settings.NEXT));
        assertEquals("update ciphertext",Updates.prefs(app).getString("access",""));
        assertFalse(watch.contains("uri"));
        WatchHistory reopened=new WatchHistory(app);
        assertNull(reopened.last());
        assertEquals(32_345,reopened.restore(fresh).position);
    }

    @Test public void firstLaunchAlsoCleansUpAndKeepsOrdinaryStremioLinksPlayable(){
        Source source=new Source(Uri.parse("https://cdn.torbox.app/North.Shore.S01E05.mkv"),
                "North Shore S01E05","video/*",0);
        history.save(source,72_000,300_000);
        Settings.preferences(app).edit().putString("torboxAccess","old ciphertext").apply();
        WatchHistory again=new WatchHistory(app);
        assertFalse(Settings.preferences(app).contains("torboxAccess"));
        assertEquals(source.uri,again.last().source.uri);
        assertEquals(72_000,again.last().source.position);
        assertEquals(source.uri,Source.read(app,again.last().open(app)).uri);
    }

    @Test public void rotatingTokensAndOlderStremioTimeDoNotRewindOrMixEpisodeFiles(){
        Source first=new Source(Uri.parse("https://example.org/file?torrent_id=42&file_id=8&token=old"),
                "Episode 8","video/*",12_345);
        assertEquals(12_345,history.restore(first).position);
        history.save(first,1_394_568,2_712_000);
        Source rotated=new Source(Uri.parse("https://example.org/file?token=new&file_id=8&torrent_id=42"),
                "Episode 8","video/*",1_370_000);
        Source other=new Source(Uri.parse("https://example.org/file?torrent_id=42&file_id=9&token=old"),
                "Episode 9","video/*",800);
        WatchHistory again=new WatchHistory(app);
        assertEquals(1_394_568,again.restore(rotated).position);
        assertEquals(rotated.uri,again.restore(rotated).uri);
        assertEquals(800,again.restore(other).position);
        again.save(rotated,151_234,0);
        assertEquals(151_234,history.restore(first).position);
        assertEquals(2_712_000,history.last().duration);
        again.save(rotated,0,0);
        assertEquals(0,history.restore(first).position);
        assertFalse(app.getSharedPreferences("watch",0).getAll().toString().contains("token=old"));
    }
    @Test public void changingCdnAndReSelectingTheSameShowUsesANewLinkWithTheSavedTime(){
        Source first=new Source(Uri.parse("https://one.example.org/path/1"),
                "North Shore - 1x04 - The Return","video/*",4000);
        Source changed=new Source(Uri.parse("https://two.example.org/rotating/2/playlist.m3u8"),
                "North Shore S01E04","application/x-mpegurl",0);
        Source next=new Source(Uri.parse("https://two.example.org/rotating/3/playlist.m3u8"),
                "North Shore S01E05","application/x-mpegurl",333);
        history.save(first,1_234_567,2_000_000);
        history.save(next,231_045,2_000_000);
        assertEquals(1_234_567,history.restore(changed).position);
        assertEquals(231_045,history.restore(next).position);
        history.finish(first);
        assertEquals(0,history.restore(changed).position);
        assertEquals(next.uri,history.last().source.uri);
        history.finish(next);
        assertNull(history.last());
    }
    @Test public void simpleEpisodeNumbersStaySeparateOnSharedStreamingEndpoints(){
        Source first=new Source(Uri.parse("https://example.org/play?token=one"),"Episode 1","video/*",0);
        Source changed=new Source(Uri.parse("https://example.org/play?token=new"),"Episode 1","video/*",0);
        Source next=new Source(Uri.parse("https://example.org/play?token=two"),"Episode 2","video/*",0);
        history.save(first,451_900,1_500_000);
        assertEquals(451_900,history.restore(changed).position);
        assertEquals(0,history.restore(next).position);
    }
    @Test public void episodeFileNamesSurviveHostAndTokenChanges(){
        Source first=new Source(Uri.parse("https://one.example.org/a/North.Shore.S01E04.1080p.mkv"),"Video","video/*",0);
        Source changed=new Source(Uri.parse("https://two.example.org/b/North.Shore.S01E04.720p.mp4?sig=new"),"Video","video/*",0);
        history.save(first,782_654,1_600_000);
        assertEquals(782_654,history.restore(changed).position);
        assertEquals(changed.uri,history.restore(changed).uri);
    }
    @Test public void localVideoNamesDoNotMergeAndHistoryCanBeCleared(){
        Source first=new Source(Uri.parse("content://example.local/one"),"Sea S1E4","video/mp4",0);
        Source other=new Source(Uri.parse("content://example.local/two"),"Sea S1E4","video/mp4",0);
        history.save(first,7_656_432,8_000_000);
        assertEquals("2:07:36",WatchHistory.time(history.last().source.position));
        assertEquals(0,history.restore(other).position);
        assertEquals(first.uri,history.last().open(app).getData());
        history.clear();
        assertNull(history.last());
        assertEquals(0,history.restore(first).position);
        assertTrue(app.getSharedPreferences("watch",0).getAll().isEmpty());
    }
    @Test public void oldPositionsAreBoundedAndOnlyLatestVideoLinkIsKept(){
        for(int i=0;i<60;i++){
            Source s=new Source(Uri.parse("https://example.org/"+i+"?token=private-"+i),"Video","",0);
            history.save(s,550+i,1000);
        }
        assertEquals(0,history.restore(new Source(Uri.parse("https://example.org/0"),"Video","",0)).position);
        assertEquals(609,history.last().source.position);
        String data=app.getSharedPreferences("watch",0).getAll().toString();
        assertFalse(data.contains("private-40"));
        assertTrue(data.contains("private-59"));
    }

    private View find(View view,String text){
        if(view instanceof TextView label&&text.contentEquals(label.getText()))return view;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View match=find(group.getChildAt(i),text);
            if(match!=null)return match;
        }
        return null;
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void oneTapResumeFromColdHomeWithoutLaunchingStremio() throws Exception {
        Source stream=new Source(Uri.parse("https://example.org/tv?token=private"),
                "North Shore · S01E04","application/x-mpegurl",0);
        history.save(stream,1_394_568,2_712_000);
        try(var screen=Robolectric.buildActivity(MainActivity.class).setup()){
            View root=screen.get().getWindow().getDecorView();
            assertNotNull(find(root,"23:14  /  45:12"));
            assertNotNull(find(root,stream.title));
            assertNotNull(find(root,"Open Stremio"));
            root.measure(View.MeasureSpec.makeMeasureSpec(780,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1680,View.MeasureSpec.EXACTLY));
            root.layout(0,0,780,1680);
            Bitmap image=Bitmap.createBitmap(780,1680,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(image));
            try(var out=new FileOutputStream("build/reports/resume-home.png")){
                image.compress(Bitmap.CompressFormat.PNG,100,out);
            }
            View resume=find(root,"Resume");
            assertNotNull(resume);
            while(!resume.isClickable())resume=(View)resume.getParent();
            resume.performClick();
            Intent playback=shadowOf(screen.get()).getNextStartedActivity();
            assertEquals(PlayerActivity.class.getName(),playback.getComponent().getClassName());
            assertEquals(stream.uri,playback.getData());
            assertEquals(stream.type,playback.getType());
            assertEquals(1_394_568,Source.read(app,playback).position);
        }
    }
}
