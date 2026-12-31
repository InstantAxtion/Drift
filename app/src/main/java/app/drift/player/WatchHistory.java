package app.drift.player;

import android.content.*;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.*;

/** Local playback positions. Only the most recent unfinished video keeps a replayable URL. */
final class WatchHistory {
    private static final int LIMIT=50;
    private static final Pattern EPISODE=Pattern.compile(
            "\\b(?:s(?:eason)?\\s*(\\d{1,3})\\s*e(?:p(?:isode)?)?\\s*(\\d{1,4})|(\\d{1,3})\\s*x\\s*(\\d{1,4}))\\b");
    private static final Pattern AUTH=Pattern.compile(
            "(?i)token|access_token|auth|authorization|api_?key|signature|sig|exp|expires|expiry|policy|key-pair-id|x-amz-.*|x-goog-.*");
    private static final Pattern NUMBERED=Pattern.compile(
            "(?iu)\\b(?:episode|ep|part)\\s*\\d+\\b|\\bs\\d+e\\d+\\b");
    private final SharedPreferences prefs;
    private final PositionSlot slot;
    private Source active;
    private long generation;

    WatchHistory(Context context){
        prefs=context.getSharedPreferences("watch",Context.MODE_PRIVATE);
        slot=new PositionSlot(context.getNoBackupFilesDir());
    }

    static String time(long millis){
        long seconds=Math.max(0,millis)/1000;
        return seconds>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
                :String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
    private static String episode(String value){
        if(value==null)return null;
        String clean=value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
        Matcher match=EPISODE.matcher(clean);
        if(!match.find())return null;
        String series=clean.substring(0,match.start()).trim();
        if(series.isEmpty()||series.equals("video")||series.equals("episode"))return null;
        int offset=match.group(1)!=null?1:3;
        return "episode:"+series+":"+Integer.parseInt(match.group(offset))+":"+Integer.parseInt(match.group(offset+1));
    }
    private static String identity(Source source){
        Uri uri=source.uri;
        if(!Source.network(uri))return uri.toString();
        // A signed CDN location can change completely between Stremio handoffs.
        String episode=episode(source.title);
        if(episode==null)episode=episode(uri.getLastPathSegment());
        if(episode!=null)return episode;
        // Keep content selectors such as id and file_id. Never merge unrelated
        // episodes just because the player supplied the same show title.
        Uri.Builder url=uri.buildUpon().fragment(null).clearQuery();
        for(String key:new TreeSet<>(uri.getQueryParameterNames())){
            if(!AUTH.matcher(key).matches())
                for(String value:uri.getQueryParameters(key))url.appendQueryParameter(key,value);
        }
        String location=url.build().toString();
        // An endpoint can reuse a single path with a rotating access token for
        // several episodes. Even a plain "Episode 4" distinguishes those files.
        if(NUMBERED.matcher(source.title).find())
            location+="|"+source.title.toLowerCase(Locale.ROOT);
        return location;
    }
    static String key(Source source){
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(identity(source).getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(digest,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP);
        } catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }

    static final class Entry {
        final Source source;
        final long duration;
        Entry(Source source,long duration){this.source=source;this.duration=Math.max(0,duration);}
        Intent open(Context context){
            if(TorBoxFile.internal(source.uri))return new Intent(context,PlayerActivity.class)
                    .setAction(PlayerActivity.SAVED_FILE).putExtra("ref",source.uri.toString());
            return Source.open(context,source.uri,source.title)
                    .setDataAndType(source.uri,source.type.isEmpty()?"video/*":source.type)
                    .putExtra("position",source.position);
        }
    }
    Source restore(Source incoming){
        return incoming.at(position(key(incoming),incoming.position));
    }
    private long position(String id,long fallback){
        long saved=prefs.getLong("at."+id,fallback);
        if(!id.equals(prefs.getString("last",null)))return saved;
        return slot.read(prefs.getLong("generation",0),saved);
    }
    Entry last(){
        String location=prefs.getString("uri",null);
        if(location==null)return null;
        Uri uri=Uri.parse(location);
        if(!Source.network(uri)&&!"content".equals(uri.getScheme()))return null;
        String id=prefs.getString("last","");
        Source source=new Source(uri,prefs.getString("title","Video"),prefs.getString("type",""),
                position(id,0));
        return new Entry(source,prefs.getLong("length",0));
    }
    void playing(Source source,long ms,long duration){
        if(source==active&&generation==prefs.getLong("generation",0)
                &&(duration<=0||duration==prefs.getLong("length",0))
                &&slot.write(generation,ms))return;
        save(source,ms,duration);
    }
    void save(Source source,long position,long duration){
        String id=key(source);
        String previous=prefs.getString("last",null);
        boolean same=id.equals(previous);
        String uri=source.uri.toString();
        if(position<0)return;
        if(same&&duration<=0)duration=prefs.getLong("length",0);
        active=source;
        generation=prefs.getLong("generation",0);
        if(same&&generation!=0&&position==prefs.getLong("at."+id,-1)
                &&position==slot.read(generation,position)&&duration==prefs.getLong("length",0)
                &&uri.equals(prefs.getString("uri",null)))return;
        SharedPreferences.Editor edit=prefs.edit();
        if(!same){
            if(previous!=null)edit.putLong("at."+previous,position(previous,0));
            List<String> ids=ids();
            ids.remove(id);
            ids.add(0,id);
            while(ids.size()>LIMIT)edit.remove("at."+ids.remove(ids.size()-1));
            edit.putString("ids",String.join(",",ids));
        }
        generation++;
        edit.putLong("generation",generation).putString("last",id).putString("uri",uri).putString("type",source.type)
                .putString("title",source.title).putLong("length",Math.max(0,duration))
                .putLong("at."+id,position).apply();
    }
    private List<String> ids(){
        String ids=prefs.getString("ids","");
        return ids.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(ids.split(",")));
    }
    void finish(Source source){
        active=null;
        String id=key(source);
        List<String> ids=ids();
        ids.remove(id);
        SharedPreferences.Editor edit=prefs.edit().remove("at."+id).putString("ids",String.join(",",ids));
        if(id.equals(prefs.getString("last",null)))
            edit.remove("last").remove("uri").remove("title").remove("type").remove("length");
        edit.apply();
    }
    void clear(){
        active=null;
        slot.reset();
        prefs.edit().clear().apply();
    }
}
