package app.drift.player;

import android.net.Uri;
import java.io.*;
import java.time.Instant;
import java.util.*;
import org.json.*;

/** Resolve by library file identity, never by incrementing a file index or a signed URL. */
final class TorBoxLibrary {
    private static final int MAX_PAGES=4;
    private final TorBoxApi api;
    private final Cinemeta.Fetch catalog;
    TorBoxLibrary(TorBoxApi api,Cinemeta.Fetch catalog){this.api=api;this.catalog=catalog;}

    record Hint(long torrent,long file,String hash,String filename,Episode episode) {
        static Hint identify(Source source,EpisodeFileHint hints){
            if(source==null)return null;
            TorBoxFile saved=TorBoxFile.saved(source);
            if(saved!=null)return new Hint(saved.torrent(),saved.file(),null,saved.name(),saved.episode());
            Uri uri=source.uri;
            if(!Source.web(uri))return null;
            String hash=null;
            List<String> path=uri.getPathSegments();
            // Torrentio embeds the release hash after a private path component.
            // Never copy/reuse that component or forward the playback URL.
            if("https".equals(uri.getScheme())&&"torrentio.strem.fun".equalsIgnoreCase(uri.getHost())
                    &&path.size()>=5&&"resolve".equals(path.get(0))&&"torbox".equals(path.get(1))
                    &&path.get(3).matches("(?i)[a-f0-9]{40}(?:[a-f0-9]{24})?"))hash=path.get(3);
            if(hash==null&&!TorBoxFile.host(uri)&&!hints.torBox(uri))return null;
            long id=0,file=-1;
            if("api.torbox.app".equalsIgnoreCase(uri.getHost())&&"/v1/api/torrents/requestdl".equals(uri.getPath())){
                try {
                    id=Long.parseLong(uri.getQueryParameter("torrent_id"));
                    file=Long.parseLong(uri.getQueryParameter("file_id"));
                } catch(NumberFormatException invalid){return null;}
                if(id<=0||file<0)return null;
            }
            String name=hints.forUri(uri);
            if(name==null&&TorBoxFile.host(uri))name=uri.getQueryParameter("filename");
            if(!VideoFiles.videoName(name))name=uri.getLastPathSegment();
            if(name!=null&&name.contains("/"))name=name.substring(name.lastIndexOf('/')+1);
            if(!VideoFiles.videoName(name))name=source.title;
            Episode episode=Episode.parse(name);
            if(episode==null)episode=Episode.identify(source,null);
            if(id==0&&episode==null&&(hash==null||!VideoFiles.videoName(name)))return null;
            if(id==0&&hash==null&&!VideoFiles.videoName(name))return null;
            return new Hint(id,file,hash,name,episode);
        }
        boolean matches(TorBoxFile current){
            if(torrent>0){
                if(torrent!=current.torrent()||file!=current.file())return false;
                return episode==null||sameEpisode(episode,current.episode());
            }
            if(episode!=null&&!sameEpisode(episode,current.episode()))return false;
            if(hash!=null&&episode!=null)return true;
            return current.name().equalsIgnoreCase(filename)
                    ||hash!=null&&current.name().toLowerCase(Locale.ROOT).endsWith(" "+filename.toLowerCase(Locale.ROOT));
        }
        private static boolean sameEpisode(Episode a,Episode b){
            return a.number()==b.number()&&a.season()==b.season()&&(a.show().isEmpty()
                    ||a.show().equals(b.show())&&a.year()==b.year());
        }
    }
    private static boolean available(JSONObject pack){
        return pack!=null&&pack.optBoolean("download_present")&&pack.optBoolean("download_finished")
                &&!pack.optBoolean("infected")&&!pack.optBoolean("airlocked")&&pack.optJSONArray("files")!=null;
    }
    private static void collect(JSONObject pack,List<TorBoxFile> files){
        if(!available(pack))return;
        JSONArray rows=pack.optJSONArray("files");
        for(int i=0;i<rows.length();i++){
            JSONObject item=rows.optJSONObject(i);
            TorBoxFile file=item==null?null:TorBoxFile.read(pack,item);
            if(file!=null)files.add(file);
        }
    }

    TorBoxFile next(Hint hint,String access) throws IOException,JSONException {
        ArrayList<TorBoxFile> files=new ArrayList<>();
        TorBoxFile current=null;
        long identified=hint.torrent();
        boolean listed=false;
        if(identified>0){
            JSONObject pack=api.item(access,identified);
            if(pack.optLong("id")!=identified)return null;
            collect(pack,files);
            for(TorBoxFile video:files)if(hint.matches(video)){
                if(current!=null)return null;
                current=video;
            }
            if(current==null)return null;
            if(hasFollowing(current,files))return choose(current,files);
        }
        // A new Stremio handoff may have just put the release in the library.
        // Bound the scan and stop as soon as an identified pack supplies the next file.
        for(int page=0;page<MAX_PAGES;page++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            JSONArray packs=api.list(access,page*TorBoxApi.PAGE);
            for(int i=0;i<packs.length();i++){
                JSONObject pack=packs.optJSONObject(i);
                boolean release=hint.hash()!=null&&pack!=null&&hint.hash().equalsIgnoreCase(pack.optString("hash"));
                if(release)listed=true;
                if(!available(pack)||pack.optLong("id")==identified)continue;
                int start=files.size();
                collect(pack,files);
                if(hint.torrent()!=0||hint.hash()!=null&&!release)continue;
                for(int n=start;n<files.size();n++){
                    TorBoxFile candidate=files.get(n);
                    if(!hint.matches(candidate))continue;
                    if(current!=null)return null;
                    current=candidate;
                }
                if(current!=null&&hint.hash()!=null){
                    identified=current.torrent();
                    if(hasFollowing(current,files))return choose(current,files);
                }
            }
            if(packs.length()<TorBoxApi.PAGE)break;
        }
        if(!listed&&hint.hash()!=null)throw new IOException("Release not in library yet");
        return current==null?null:choose(current,files);
    }
    private static boolean hasFollowing(TorBoxFile current,List<TorBoxFile> files){
        for(TorBoxFile f:files)if(f.torrent()==current.torrent()
                &&f.episode().immediatelyFollows(current.episode()))return true;
        return false;
    }

    TorBoxFile choose(TorBoxFile current,List<TorBoxFile> files) throws IOException,JSONException {
        Episode episode=current.episode();
        TorBoxFile inPack=null,separate=null;
        int inCount=0,otherCount=0;
        boolean nextSeason=false;
        for(TorBoxFile file:files){
            if(!current.sameShow(file))continue;
            boolean same=current.torrent()==file.torrent();
            if(same&&file.file()==current.file())continue;
            if(!current.sameRelease(file))continue;
            if(file.episode().immediatelyFollows(episode)){
                if(same){inCount++;inPack=file;}
                else {otherCount++;separate=file;}
            } else if(file.episode().season()==episode.season()+1&&file.episode().number()==1)nextSeason=true;
        }
        if(inCount>0)return inCount==1?inPack:null;
        if(otherCount>0)return otherCount==1?separate:null;
        // Never assume that the last file of an incomplete pack is a season finale.
        if(!nextSeason||Thread.currentThread().isInterrupted())return null;
        Episode verified=Cinemeta.next(episode,catalog,Instant.now());
        if(verified==null||verified.season()!=episode.season()+1||verified.number()!=1)return null;
        TorBoxFile match=null;
        for(TorBoxFile file:files){
            if(!current.sameShow(file)||!current.sameRelease(file)
                    ||file.episode().season()!=verified.season()||file.episode().number()!=1)continue;
            if(match!=null)return null;
            match=file;
        }
        return match;
    }
}
