package app.drift.player;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import java.io.IOException;
import java.time.Instant;
import org.json.JSONException;

record NextEpisode(Episode episode,Intent intent,boolean local) {
    static boolean stremio(String caller){
        return "com.stremio.one".equals(caller)||"com.stremio.stremio".equals(caller);
    }
    static boolean download(Uri uri){
        return "content".equals(uri.getScheme())&&"downloads".equals(uri.getAuthority());
    }

    static NextEpisode find(Context app,Source source,Episode current,String caller,Cinemeta.Fetch catalog){
        try {
            if(download(source.uri))return downloadedAfter(app,source.uri,current,caller);
            if(!stremio(caller)||!Source.web(source.uri))return null;
            Episode next=Cinemeta.next(current,catalog,Instant.now());
            if(next==null)return null;
            String id=next.imdb();
            // Match Stremio Android's streamsWithAutoPlay route. Cinemeta validates
            // the IMDb ID, season and episode before any path is built.
            Uri detail=Uri.parse("stremio:///detail/series/"+id+"/"+id+":"+next.season()+":"+next.number()
                    +"?autoPlay=true");
            return new NextEpisode(next,new Intent(Intent.ACTION_VIEW,detail).setPackage(caller)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),false);
        } catch(IOException|JSONException|RuntimeException unavailable){
            // Missing files, network failures or catalog changes must never interrupt playback.
            return null;
        }
    }

    static NextEpisode downloadedAfter(Context app,Uri currentUri,Episode current,String caller){
        boolean fromStream=Source.web(currentUri)&&stremio(caller);
        if(!fromStream&&!download(currentUri))return null;
        DownloadManager manager=app.getSystemService(DownloadManager.class);
        DownloadManager.Query query=new DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL);
        boolean owned=fromStream;
        NextEpisode match=null;
        try(Cursor rows=manager.query(query)){
            if(rows==null)return null;
            int ids=rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            int names=rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE);
            while(rows.moveToNext()&&!Thread.currentThread().isInterrupted()){
                long id=rows.getLong(ids);
                String name=rows.getString(names);
                Episode candidate=Episode.parse(name);
                if(candidate==null)continue;
                if(candidate.equals(current)){
                    if(currentUri.equals(manager.getUriForDownloadedFile(id)))owned=true;
                } else if(candidate.immediatelyFollows(current)){
                    Uri file=manager.getUriForDownloadedFile(id);
                    if(file==null||file.equals(currentUri))continue;
                    if(match!=null)return null;
                    match=new NextEpisode(candidate,Source.open(app,file,name),true);
                }
            }
        } catch(RuntimeException unavailable){return null;}
        return owned?match:null;
    }
}
