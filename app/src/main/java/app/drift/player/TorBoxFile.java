package app.drift.player;

import android.net.Uri;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

/** An already available video in the connected account, never a bearer URL. */
record TorBoxFile(long torrent,long file,String name,Episode episode) {
    private static final String SCHEME="drift-torbox";
    private static final Pattern EXTRA=Pattern.compile(
            "(?i)(?:^|[ ./_\\[(-])(?:sample|preview|trailer|extras?|featurette|behind.the.scenes)(?=$|[ ./_\\])-])");
    private static final Pattern MULTI=Pattern.compile(
            "(?i)(?:s\\d{1,3}[ ._-]*e|\\d{1,3}x)\\d{1,4}[ ._-]*(?:e\\d+|[-+]\\s*\\d{1,4}(?=$|[^\\p{L}\\d]))");
    private static final Pattern QUALITY=Pattern.compile("(?i)\\b(4320p|2160p|1080[pi]|720p|576p|480p|4k|8k)\\b");
    private static final Pattern PACK=Pattern.compile("(?i)^(.{1,100}?)[ ._-]+(?:s(?:eason)?[ ._-]*\\d{1,3}\\b|complete\\b)");
    private static final Pattern BARE=Pattern.compile("(?i)^(?:s\\d{1,3}[ ._-]*e\\d{1,4}|\\d{1,3}x\\d{1,4})\\b");

    static boolean host(Uri uri){
        if(uri==null||!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)return false;
        String host=uri.getHost().toLowerCase(Locale.ROOT);
        return host.equals("torbox.app")||host.endsWith(".torbox.app");
    }
    static boolean internal(Uri uri){return uri!=null&&SCHEME.equals(uri.getScheme());}

    static TorBoxFile read(JSONObject pack,JSONObject item){
        long torrent=pack.optLong("id",-1),file=item.optLong("id",-1);
        if(torrent<=0||file<0||item.optBoolean("infected")||item.optBoolean("zipped")
                ||item.optLong("size",1)<=0)return null;
        String path=item.optString("name","").replace('\\','/');
        String name=item.optString("short_name","");
        if(!VideoFiles.videoName(name))name=path.substring(path.lastIndexOf('/')+1);
        if(!VideoFiles.videoName(name)||name.length()>512||EXTRA.matcher(path).find()
                ||EXTRA.matcher(name).find()||MULTI.matcher(name).find())return null;
        if(BARE.matcher(name).find()){
            Matcher show=PACK.matcher(pack.optString("name",""));
            if(!show.find())return null;
            name=show.group(1)+" "+name;
        }
        Episode episode=Episode.parse(name);
        return episode==null?null:new TorBoxFile(torrent,file,name,episode);
    }
    boolean sameShow(TorBoxFile other){
        return episode.show().equals(other.episode.show())&&episode.year()==other.episode.year();
    }
    private static String release(String name){
        String lower=name.toLowerCase(Locale.ROOT).replace('_',' ');
        Matcher quality=QUALITY.matcher(lower);
        if(!quality.find())return null;
        // Across separate packs insist on the same technical suffix and a release group.
        String tail=lower.substring(quality.start());
        return tail.matches(".*(?:-[a-z0-9]{2,20}|\\[[a-z0-9]{2,20}\\])\\.[a-z0-9]{2,4}$")?tail:null;
    }
    boolean sameRelease(TorBoxFile other){
        if(torrent==other.torrent){
            Matcher a=QUALITY.matcher(name.replace('_',' ')),b=QUALITY.matcher(other.name.replace('_',' '));
            return !a.find()||!b.find()||a.group().equalsIgnoreCase(b.group());
        }
        String signature=release(name);
        return signature!=null&&signature.equals(release(other.name));
    }

    Source source(){
        // An unpredictable local reference is the only thing in the session and
        // Resume. Neither the account key nor a temporary CDN link is persisted.
        Uri uri=new Uri.Builder().scheme(SCHEME).authority("library")
                .appendPath(""+torrent).appendPath(""+file).appendPath(UUID.randomUUID().toString()).build();
        return new Source(uri,name,"video/*",0);
    }
    static TorBoxFile saved(Source source){
        if(source==null||!internal(source.uri)||!"library".equals(source.uri.getAuthority()))return null;
        List<String> parts=source.uri.getPathSegments();
        Episode episode=Episode.parse(source.title);
        if(parts.size()!=3||episode==null)return null;
        try {
            long id=Long.parseLong(parts.get(0)),file=Long.parseLong(parts.get(1));
            return id>0&&file>=0?new TorBoxFile(id,file,source.title,episode):null;
        } catch(NumberFormatException ignored){return null;}
    }
}
