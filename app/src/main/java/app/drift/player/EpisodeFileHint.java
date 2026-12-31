package app.drift.player;

import android.net.Uri;
import androidx.media3.datasource.*;
import java.util.regex.*;

/** Read the filename from the existing playback response, without another stream request. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class EpisodeFileHint implements TransferListener {
    private static final Pattern NAME=Pattern.compile("(?i)(?:^|;)\\s*filename\\*?\\s*=\\s*(?:UTF-8''|\"?)([^\";]+)");
    private record Hint(Uri source,String filename,boolean torBox){}
    private volatile Hint last;
    String forUri(Uri uri){
        Hint hint=last;
        return hint!=null&&hint.source.equals(uri)?hint.filename:null;
    }
    boolean torBox(Uri uri){
        Hint hint=last;
        return hint!=null&&hint.source.equals(uri)&&hint.torBox;
    }
    static String filename(String disposition){
        if(disposition==null||disposition.length()>1024)return null;
        Matcher name=NAME.matcher(disposition);
        while(name.find()){
            String text=Uri.decode(name.group(1).trim());
            if(Episode.parse(text)!=null)return text;
        }
        return null;
    }
    @Override public void onTransferStart(DataSource data,DataSpec spec,boolean network){
        if(!network||forUri(spec.uri)!=null)return;
        String name=null;
        for(var header:data.getResponseHeaders().entrySet()){
            if("Content-Disposition".equalsIgnoreCase(header.getKey())&&!header.getValue().isEmpty())
                name=filename(header.getValue().get(0));
            if(name!=null)break;
        }
        if(name==null&&data.getUri()!=null&&!spec.uri.equals(data.getUri()))
            name=data.getUri().getLastPathSegment();
        boolean torBox=TorBoxFile.host(data.getUri());
        if(torBox&&Episode.parse(name)==null)name=data.getUri().getQueryParameter("filename");
        if(Episode.parse(name)==null)name=null;
        if(name!=null||torBox)last=new Hint(spec.uri,name,torBox);
    }
    @Override public void onTransferInitializing(DataSource data,DataSpec spec,boolean network){}
    @Override public void onBytesTransferred(DataSource data,DataSpec spec,boolean network,int bytes){}
    @Override public void onTransferEnd(DataSource data,DataSpec spec,boolean network){}
}
