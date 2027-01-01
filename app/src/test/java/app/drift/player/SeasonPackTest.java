package app.drift.player;

import android.app.AlertDialog;
import android.net.Uri;
import android.view.View;
import android.widget.Switch;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
public class SeasonPackTest {
    private static final String HASH="0123456789abcdef0123456789abcdef01234567";
    private static final String BASE="https://torrentio.strem.fun/resolve/torbox/private-test-only/"+HASH+"/";
    private static final String FILE="North Shore.S01E04.1080p.mkv",NEXT="North Shore.S01E05.1080p.mkv";
    private final Episode current=Episode.parse(FILE);
    private final Episode target=new Episode("north shore","tt1234567",0,1,5);
    private final JSONArray streams=new JSONArray();
    private final List<String> requests=new ArrayList<>();
    private static String link(String name,int index){
        return BASE+Uri.encode(name)+"/"+index+"/"+Uri.encode(name);
    }
    private static Source source(String uri){
        return new Source(Uri.parse(uri),"Video","video/*",0);
    }
    private Source match(String uri){
        return SeasonPack.match(source(uri),current,target,id->{
            requests.add(id);
            return new JSONObject().put("streams",streams);
        });
    }
    private void add(String hash,Object index,String name)throws Exception{
        streams.put(new JSONObject().put("infoHash",hash).put("fileIdx",index)
                .put("url","https://wrong.example/redirect")
                .put("behaviorHints",new JSONObject().put("filename",name)));
    }
    @Test public void samePackUsesVerifiedIndexAndOnlyPublicIdForLookup()throws Exception{
        add("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",1,NEXT);
        add(HASH,32,NEXT);
        Source result=match(link(FILE,4));
        assertEquals(List.of("tt1234567:1:5"),requests);
        assertNotNull(result);
        assertEquals(NEXT,result.title);
        assertEquals(link(NEXT,32),result.uri.toString());
        assertEquals(0,result.position);
        add(HASH,33,NEXT);
        assertNull(match(link(FILE,4)));
    }
    @Test public void cannotChangeProviderOrGuessAFile()throws Exception{
        String uri=link(FILE,4);
        add(HASH,32,NEXT);
        for(String invalid:List.of(uri.replace("https","http"),uri+"?q=1",uri+"#fragment",
                uri.replace(".fun/",".fun.example/"),uri.replace(".fun/",".fun@evil.example/"),
                uri.replace("torbox","something"),uri.replace("/4/","/null/"),uri.replace("/4/","/../"),
                uri.replace("1080p","720p").replaceFirst("720p","480p"),uri.replace("S01E04","S02E04"),
                uri.replace(HASH,"123"),uri.replace("North","North%2F"))){
            assertNull(match(invalid));
        }
        assertTrue(requests.isEmpty());
        assertNull(SeasonPack.match(source(uri),current,target,id->{throw new IOException();}));
    }
    @Test public void skipUntrustedMismatchesAndAmbiguousMetadata()throws Exception{
        for(String bad:List.of("Other.S01E05.1080p.mkv",FILE,"../"+NEXT,NEXT+".html",
                NEXT.replace("1080p","sample.1080p"),NEXT.replace("1080p","720p"),
                NEXT.replace("E05","E05-E06"),NEXT.replace("S01","S02"),NEXT.replace("E05","E06"))){
            add(HASH,10,bad);
        }
        add("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",10,NEXT);
        assertNull(match(link(FILE,4)));
        for(Object badIndex:List.of(-1,4,"5",5.3)){
            streams.put(0,new JSONObject().put("infoHash",HASH).put("fileIdx",badIndex)
                    .put("behaviorHints",new JSONObject().put("filename",NEXT)));
            assertNull(match(link(FILE,4)));
        }
    }
    @Test public void firstUseRequiresConfirmationAndCancelLeavesItOff(){
        try(var screen=Robolectric.buildActivity(SettingsActivity.class).setup()){
            SettingsActivity app=screen.get();
            ArrayList<View> found=new ArrayList<>();
            app.getWindow().getDecorView().findViewsWithText(found,"Season pack autoplay",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            Switch toggle=(Switch)found.get(0);
            assertFalse(toggle.isChecked());
            toggle.performClick();
            assertFalse(Settings.enabled(app,Settings.PACKS));
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertFalse(toggle.isChecked());
            toggle.performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(toggle.isChecked());
            assertTrue(Settings.enabled(app,Settings.PACKS));
            toggle.performClick();
            assertFalse(Settings.enabled(app,Settings.PACKS));
        }
    }
}
