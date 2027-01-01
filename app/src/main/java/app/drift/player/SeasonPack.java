package app.drift.player;

import android.net.Uri;
import java.io.IOException;
import java.net.URL;
import java.util.regex.*;
import org.json.*;

/** Optional, one-file lookahead. The private portion of the original URL is opaque.
 * Public metadata supplies only a file name and index, never a playback destination. */
final class SeasonPack {
    private static final String HOST="torrentio.strem.fun";
    private static final Pattern PATH=Pattern.compile(
            "^/resolve/torbox/[A-Za-z0-9_-]{1,512}/([A-Fa-f0-9]{40})/([^/]{1,1536})/(0|[1-9][0-9]{0,6})/\\2$");
    private static final Pattern EXTRA=Pattern.compile(
            "(?i)(?:^|[\\W_])(sample|trailer|extras?|preview|bonus)(?:$|[\\W_])|(?:e\\d{1,4})[-+ ]e?\\d{1,4}\\b");
    private static final Pattern RESOLUTION=Pattern.compile("(?i)\\b(480|576|720|1080|1440|2160|4320)[pi]\\b");

    static JSONObject fetch(String id) throws IOException,JSONException {
        if(!id.matches("tt\\d{7,10}:\\d{1,3}:\\d{1,4}"))throw new IOException();
        return Cinemeta.fetchPublic(new URL("https://"+HOST+"/stream/series/"+id+".json"));
    }
    private static String resolution(String name){
        Matcher m=RESOLUTION.matcher(name.replace('_','.'));
        return m.find()?m.group(1):"";
    }
    private static boolean video(String name){
        return name!=null&&name.length()<=512&&name.matches("(?i).+\\.(mkv|mp4|m4v|avi|webm|ts)")
                &&!EXTRA.matcher(name).find()&&!name.contains("\uFFFD")&&!name.matches(".*\\p{Cf}.*");
    }
    static Source match(Source source,Episode current,Episode next,Cinemeta.Fetch publicList){
        Uri uri=source.uri;
        if(!"https".equals(uri.getScheme())||!HOST.equals(uri.getEncodedAuthority())
                ||uri.getEncodedQuery()!=null||uri.getEncodedFragment()!=null
                ||next.imdb()==null||!next.imdb().matches("tt\\d{7,10}")
                ||!current.show().equals(next.show())||current.year()!=next.year()
                ||!(next.immediatelyFollows(current)||next.season()==current.season()+1&&next.number()==1))return null;
        Matcher path=PATH.matcher(uri.getEncodedPath());
        if(!path.matches())return null;
        String original=Uri.decode(path.group(2));
        if(!video(original)||!current.equals(Episode.parse(original))||Thread.currentThread().isInterrupted())return null;
        try {
            JSONArray entries=publicList.get(next.imdb()+":"+next.season()+":"+next.number()).getJSONArray("streams");
            Source selected=null;
            for(int i=0;i<entries.length();i++){
                if(Thread.currentThread().isInterrupted())return null;
                JSONObject stream=entries.optJSONObject(i);
                if(stream==null||!path.group(1).equalsIgnoreCase(stream.optString("infoHash")))continue;
                JSONObject hints=stream.optJSONObject("behaviorHints");
                if(hints==null||!(hints.opt("filename") instanceof String name)||!video(name))continue;
                Episode candidate=Episode.parse(name);
                if(candidate==null||!candidate.show().equals(next.show())||candidate.year()!=next.year()
                        ||candidate.season()!=next.season()||candidate.number()!=next.number()
                        ||!resolution(original).equals(resolution(name)))continue;
                if(!(stream.opt("fileIdx") instanceof Integer index)||index<0||index>9999999
                        ||index==Integer.parseInt(path.group(3)))return null;
                // Preserve the entire authority, provider, private path and pack hash byte for byte.
                String base=uri.getEncodedPath().substring(0,path.start(2));
                String encoded=Uri.encode(name);
                Uri link=uri.buildUpon().encodedPath(base+encoded+"/"+index+"/"+encoded).build();
                if(selected!=null&&!link.equals(selected.uri))return null;
                selected=new Source(link,name,"video/*",0);
            }
            return selected;
        }catch(IOException|JSONException|RuntimeException unavailable){
            return null;
        }
    }
}
