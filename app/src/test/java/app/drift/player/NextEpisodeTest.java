package app.drift.player;

import android.net.Uri;
import android.content.Intent;
import android.widget.Switch;
import android.view.View;
import java.time.Instant;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class NextEpisodeTest {
    private static final String CALLER="com.stremio.one",ID="tt1234567";
    private static final String SHOW="North Shore";
    private final Source source=new Source(Uri.parse("https://video.test/user/private/North.Shore.S01E04.mkv?token=private"),
            "Video","video/*",0);
    private final Episode current=Episode.identify(source,null);
    private final List<String> queries=new ArrayList<>();
    private final JSONArray hits=new JSONArray(),videos=new JSONArray();
    private JSONObject catalog(String path) throws JSONException {
        queries.add(path);
        return path.startsWith("catalog")?new JSONObject().put("metas",hits):
            new JSONObject().put("meta",new JSONObject().put("id",ID).put("type","series").put("videos",videos));
    }
    private JSONObject video(int season,int episode) throws JSONException {
        JSONObject obj=new JSONObject().put("season",season).put("episode",episode)
                .put("id",ID+":"+season+":"+episode).put("released","2018-03-02T00:00:00.000Z");
        videos.put(obj);
        return obj;
    }
    private JSONObject show(String id,String year) throws JSONException {
        return new JSONObject().put("id",id).put("name",SHOW).put("type","series").put("releaseInfo",year);
    }
    @Before public void setup() throws Exception {
        hits.put(show(ID,"2016–2019"));
        video(1,4);
    }
    private NextEpisode find(){
        return NextEpisode.find(RuntimeEnvironment.getApplication(),source,current,CALLER,this::catalog);
    }
    @Test public void parsesOnlyNamedEpisodesAndFileResponseHints(){
        assertEquals(new Episode("north shore",null,0,1,4),current);
        assertEquals(current,Episode.parse("North_Shore - 1x04 - Episode.mkv"));
        assertEquals(current,Episode.parse("North Shore Season 1 Episode 04"));
        assertNull(Episode.parse("North Shore (2015).mkv"));
        assertNull(Episode.parse("S01E04.mp4"));
        assertNull(Episode.parse("North Shore S01E04E05.mkv"));
        assertNull(Episode.parse("North Shore S01E04 S01E05.mkv"));
        assertNull(Episode.parse("https://host/token/Name.S1E4.mp4"));
        Source opaque=new Source(Uri.parse("https://host/private?name=Wrong.S01E02.mkv"),"Video","",0);
        assertNull(Episode.identify(opaque,null));
        String header="attachment; filename*=UTF-8''North%20Shore.S01E04.mkv";
        assertEquals(current,Episode.identify(opaque,EpisodeFileHint.filename(header)));
    }
    @Test public void sendsOnlyShowNameAndIdAndUsesStremioAutoplayLink() throws Exception {
        video(2,1);video(1,6);video(0,1);video(1,5);
        var target=find();
        assertEquals(List.of("catalog/series/top/search=north%20shore.json","meta/series/"+ID+".json"),queries);
        assertEquals(Intent.ACTION_VIEW,target.intent().getAction());
        assertEquals(CALLER,target.intent().getPackage());
        assertEquals("stremio:///detail/series/"+ID+"/"+ID+":1:5?autoPlay=true",target.intent().getDataString());
        assertFalse(target.local());
        assertNull(target.intent().getExtras());
    }
    @Test public void exactSeriesIdCanAdvanceAcrossSeasonsWithoutSearching() throws Exception {
        video(2,1);
        Episode fromId=Episode.identify(new Source(Uri.parse("https://example.org/"+ID+"%3A1%3A4/a"),"Video","",0),null);
        var result=Cinemeta.next(fromId,this::catalog,Instant.now());
        assertEquals(2,result.season());
        assertEquals(1,result.number());
        assertEquals(List.of("meta/series/"+ID+".json"),queries);
    }
    @Test public void skipsAmbiguousShowsUnlessYearMatches() throws Exception {
        hits.put(show("tt9876543","2004"));video(1,5);
        assertNull(find());
        Episode dated=Episode.parse("North.Shore.2016.S01E04.mkv");
        assertEquals(ID,Cinemeta.next(dated,this::catalog,Instant.now()).imdb());
    }
    @Test public void noGuessAtTheEndOfAShowOrWhenAnEpisodeIsMissingOrUnaired() throws Exception {
        assertNull(find());
        video(1,6);video(2,1);
        assertNull(find());
        JSONObject next=video(1,5);
        next.put("released","2999-01-02T15:00:00Z");
        assertNull(find());
        next.remove("released");
        assertNull(find());
        hits.put(0,show(ID,"2016").put("name","Another series"));
        assertNull(find());
    }
    @Test public void failuresOrUnrelatedCallersCannotInterruptPlayback(){
        assertNull(NextEpisode.find(RuntimeEnvironment.getApplication(),source,current,"another.app",this::catalog));
        assertTrue(queries.isEmpty());
        assertNull(NextEpisode.find(RuntimeEnvironment.getApplication(),source,current,CALLER,path->{throw new java.io.IOException();}));
    }
    @Test public void downloadedFilesMustMatchSeriesYearSeasonAndNumber(){
        assertTrue(Episode.parse("North Shore S01E05.MKV").immediatelyFollows(current));
        for(String file:List.of("North Shore S01E06","North Shore S02E05","North Shore 2004 S01E05","Shore S01E05"))
            assertFalse(Episode.parse(file).immediatelyFollows(current));
    }
    @Test public void completedDownloadsUseTheExactLocalFileWithoutCatalogRequests(){
        var app=RuntimeEnvironment.getApplication();
        var manager=app.getSystemService(android.app.DownloadManager.class);
        Uri[] files=new Uri[2];
        for(int i=0;i<2;i++){
            var request=new android.app.DownloadManager.Request(Uri.parse("https://example.org/"+i+".mp4"))
                    .setTitle("North Shore S01E0"+(i+4)+".mp4");
            long id=manager.enqueue(request);
            org.robolectric.Shadows.shadowOf(request).setStatus(android.app.DownloadManager.STATUS_SUCCESSFUL);
            files[i]=manager.getUriForDownloadedFile(id);
            assertNotNull(files[i]);
        }
        Source video=new Source(files[0],"North Shore S01E04.mp4","video/mp4",0);
        NextEpisode target=NextEpisode.find(app,video,current,null,this::catalog);
        assertNotNull(target);
        assertTrue(target.local());
        assertEquals(files[1],target.intent().getData());
        assertEquals(files[1],EpisodeQueue.find(app,source,current,CALLER).source().uri);
        assertEquals(files[1],EpisodeQueue.find(app,video,current,null).source().uri);
        assertNull(EpisodeQueue.find(app,source,current,"unrelated.app"));
        assertNull(EpisodeQueue.find(app,source,current,null));
        assertTrue(queries.isEmpty());
    }
    @Test public void nextIsOnByDefaultAndOptionalAndHistoryDeletionIsGone(){
        try(var screen=Robolectric.buildActivity(SettingsActivity.class).setup()){
            var settings=screen.get();
            ArrayList<View> labels=new ArrayList<>();
            View root=settings.getWindow().getDecorView();
            root.findViewsWithText(labels,"Clear watch history",View.FIND_VIEWS_WITH_TEXT);
            assertTrue(labels.isEmpty());
            root.findViewsWithText(labels,"TorBox",View.FIND_VIEWS_WITH_TEXT|View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertTrue(labels.isEmpty());
            root.findViewsWithText(labels,"Next episode",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            Switch next=(Switch)labels.get(0);
            assertTrue(next.isChecked());
            next.performClick();
            assertFalse(Settings.enabled(settings,Settings.NEXT));
            assertTrue(Settings.enabled(settings,Settings.BACKGROUND));
        }
    }
}
