package app.drift.player;

import android.net.Uri;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class TorBoxLibraryTest {
    private static final String HASH="0123456789abcdef0123456789abcdef01234567";
    private static final String BASE="https://torrentio.strem.fun/resolve/torbox/PRIVATE/"+HASH+"/null/58/";
    private static final String CURRENT="North.Shore.S01E04.The.Dock.1080p.WEB-DL.H265-CREW.mkv";
    private static final String NEXT="North.Shore.S01E05.Blue.1080p.WEB-DL.H265-CREW.mkv";
    private final JSONArray packs=new JSONArray();
    private final ArrayList<String> calls=new ArrayList<>();
    private final TorBoxApi api=new TorBoxApi((path,bearer,body)->{
        calls.add(path);
        assertNull(body);
        assertEquals("DEVICE",bearer);
        assertFalse(path.contains("PRIVATE"));
        assertFalse(path.contains(HASH));
        assertFalse(path.contains("North"));
        if(path.startsWith("torrents/mylist?"))return ok(packs);
        assertEquals("torrents/myitem?files=true&id=82",path);
        return ok(packs.getJSONObject(0));
    });
    private final TorBoxLibrary library=new TorBoxLibrary(api,path->{throw new AssertionError(path);});
    private static JSONObject ok(Object data)throws JSONException{
        return new JSONObject().put("success",true).put("data",data);
    }
    private JSONObject pack(long id,String hash) throws JSONException {
        JSONObject pack=new JSONObject().put("id",id).put("hash",hash).put("name","North.Shore.S01.1080p")
                .put("download_present",true).put("download_finished",true).put("files",new JSONArray());
        packs.put(pack);
        return pack;
    }
    private JSONObject file(JSONObject pack,int id,String name)throws JSONException{
        JSONObject file=new JSONObject().put("id",id).put("name","Season 1/"+name).put("short_name",name);
        pack.getJSONArray("files").put(file);
        return file;
    }
    private TorBoxLibrary.Hint hint(String url){
        return TorBoxLibrary.Hint.identify(new Source(Uri.parse(url),"Video","video/*",0),new EpisodeFileHint());
    }
    private TorBoxFile next()throws Exception{return library.next(hint(BASE+CURRENT),"DEVICE");}

    @Test public void torrentioUsesTheSelectedPackAndActualUnorderedFileId() throws Exception {
        JSONObject other=pack(1,"other");
        file(other,6,CURRENT);file(other,8,NEXT);
        JSONObject pack=pack(82,HASH);
        file(pack,0,NEXT);
        file(pack,90,CURRENT);
        file(pack,91,NEXT.replace("E05","E06"));
        file(pack,50,"North.Shore.S01E05.sample.mp4");
        file(pack,4,"North.Shore.S01E05.srt");
        TorBoxFile chosen=next();
        assertEquals(82,chosen.torrent());
        assertEquals(0,chosen.file());
        assertEquals(NEXT,chosen.name());
        assertEquals(1,calls.size());
        assertFalse(hint(BASE+CURRENT).toString().contains("PRIVATE"));
    }
    @Test public void directRequestIdAndSavedEpisodeNeedOnlyOnePack()throws Exception{
        JSONObject pack=pack(82,HASH);
        file(pack,50,CURRENT);file(pack,12,NEXT);file(pack,5,NEXT.replace("E05","E06"));
        TorBoxLibrary.Hint first=hint("https://api.torbox.app/v1/api/torrents/requestdl?token=PRIVATE&torrent_id=82&file_id=50&redirect=true");
        assertFalse(first.toString().contains("PRIVATE"));
        Source episode5=library.next(first,"DEVICE").source();
        assertEquals(12,TorBoxFile.saved(episode5).file());
        var start=TorBoxLibrary.Hint.identify(episode5,new EpisodeFileHint());
        assertEquals(5,library.next(start,"DEVICE").file());
        assertEquals(2,calls.size());
        assertTrue(calls.stream().allMatch(path->path.startsWith("torrents/myitem?")));
    }
    @Test public void noCrossProviderOrUnrelatedFileFallback()throws Exception{
        for(String url:List.of("https://random.test/"+CURRENT,"https://torbox.app.attacker.test/"+CURRENT,
                "https://evil.test@torbox.app/"+CURRENT,"https://example.test/resolve/torbox/key/"+HASH+"/x/"+CURRENT,
                "https://cdn.torbox.app/nothing?token="+CURRENT,"http://cdn.torbox.app/"+CURRENT,
                BASE.replace("/torbox/","/other/")+CURRENT))
            assertNull(url,hint(url));
        JSONObject other=pack(11,"wrong");
        file(other,1,CURRENT);file(other,2,NEXT);
        assertThrows(IOException.class,this::next);
        assertEquals(2,library.next(hint("https://cdn.torbox.app/files/"+CURRENT),"DEVICE").file());
        JSONObject duplicate=pack(83,"more");
        file(duplicate,3,CURRENT);file(duplicate,4,NEXT);
        assertNull(library.next(hint("https://cdn.torbox.app/files/"+CURRENT),"DEVICE"));
    }
    @Test public void separateFilesRequireSameShowQualityAndReleaseGroup()throws Exception{
        file(pack(82,HASH),9,CURRENT);
        file(pack(83,"a"),1,NEXT.replace("CREW","OTHER"));
        file(pack(84,"b"),5,NEXT.replace("1080p","2160p"));
        file(pack(85,"c"),8,NEXT.replace("North.","South."));
        file(pack(86,"d"),2,NEXT.replace("Shore.","Shore.2009."));
        assertNull(next());
        file(pack(87,"e"),3,NEXT);
        assertEquals(87,next().torrent());
        file(pack(88,"f"),4,NEXT);
        assertNull(next());
    }
    @Test public void missingNumbersDuplicatesAndUnavailableFilesDoNotPlay()throws Exception{
        JSONObject p=pack(82,HASH);
        file(p,4,CURRENT);file(p,1,NEXT.replace("E05","E06"));
        file(p,2,NEXT.replace("E05","E05E06"));file(p,3,NEXT.replace("E05","E05-E06"));
        file(p,9,NEXT).put("infected",true);
        file(p,10,NEXT).put("zipped",true);
        file(p,11,NEXT).put("size",0);
        file(p,12,NEXT.replace("1080p","720p"));
        assertNull(next());
        file(p,13,NEXT);
        for(String field:List.of("download_present","download_finished")){
            p.put(field,false);assertNull(next());p.put(field,true);
        }
        assertEquals(13,next().file());
        file(p,14,NEXT);
        assertNull(next());
    }
    @Test public void bareEpisodeNamesAreOnlyUsedInsideAnIdentifiedPack()throws Exception{
        JSONObject p=pack(82,HASH);
        file(p,90,"S01E04.mp4");file(p,0,"S01E05.mp4");
        var result=library.next(hint(BASE+"S01E04.mp4"),"DEVICE");
        assertEquals(0,result.file());
        assertEquals("north shore",result.episode().show());
        assertNull(hint("https://cdn.torbox.app/files/S01E04.mp4"));
    }
    @Test public void seasonBoundaryRequiresVerifiedPremiere()throws Exception{
        JSONObject p=pack(82,HASH);
        file(p,4,CURRENT);file(p,1,NEXT.replace("S01E05","S02E01"));
        String id="tt1234567";
        JSONArray videos=new JSONArray();
        for(int[] number:List.of(new int[]{1,4},new int[]{2,1})){
            videos.put(new JSONObject().put("id",id+":"+number[0]+":"+number[1]).put("season",number[0])
                    .put("episode",number[1]).put("released","2021-07-01T00:00:00Z"));
        }
        JSONObject series=new JSONObject().put("name","North Shore").put("id",id).put("type","series").put("videos",videos);
        var metadata=new TorBoxLibrary(api,path->{
            assertTrue(path.equals("catalog/series/top/search=north%20shore.json")||path.equals("meta/series/"+id+".json"));
            return new JSONObject().put("metas",new JSONArray().put(series)).put("meta",series);
        });
        assertEquals(2,metadata.next(hint(BASE+CURRENT),"DEVICE").episode().season());
        videos.put(new JSONObject().put("id",id+":1:5").put("season",1).put("episode",5).put("released","2021-07-02T00:00:00Z"));
        assertNull(metadata.next(hint(BASE+CURRENT),"DEVICE"));
    }
}
