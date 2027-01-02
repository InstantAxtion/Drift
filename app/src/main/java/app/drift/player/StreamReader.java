package app.drift.player;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.*;
import java.io.*;
import java.util.*;

/** Inspect bytes already in flight. Never make another request for chapters. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class StreamReader implements DataSource {
    private final DataSource input;
    private final ChapterIndex chapters;
    private ChapterIndex.Probe probe;
    private long remaining;
    StreamReader(DataSource input,ChapterIndex chapters){
        this.input=input;
        this.chapters=chapters;
    }
    @Override public void addTransferListener(TransferListener listener){input.addTransferListener(listener);}
    @Override public Uri getUri(){return input.getUri();}
    @Override public Map<String,List<String>> getResponseHeaders(){return input.getResponseHeaders();}
    @Override public long open(DataSpec spec)throws IOException{
        long size=input.open(spec);
        remaining=C.LENGTH_UNSET;
        if(size>0&&Source.web(spec.uri)&&spec.httpMethod==DataSpec.HTTP_METHOD_GET
                &&spec.length==C.LENGTH_UNSET){
            for(var header:getResponseHeaders().entrySet()){
                if("Content-Length".equalsIgnoreCase(header.getKey()))remaining=size;
                if("Content-Encoding".equalsIgnoreCase(header.getKey())&&
                        !"identity".equalsIgnoreCase(header.getValue().isEmpty()?"":header.getValue().get(0))){
                    remaining=C.LENGTH_UNSET;
                    break;
                }
            }
        }
        probe=spec.position==0?chapters.probe(spec.uri):null;
        return size;
    }
    @Override public int read(byte[] bytes,int offset,int length)throws IOException{
        int count=input.read(bytes,offset,length);
        // A dropped TCP connection must not masquerade as the natural end of
        // an episode. Only trust explicit, uncompressed HTTP content lengths.
        if(count==C.RESULT_END_OF_INPUT&&remaining>0)throw new EOFException("Interrupted video transfer");
        if(count>0){
            if(remaining>0)remaining-=count;
            if(probe!=null&&probe.feed(bytes,offset,count))probe=null;
        }
        return count;
    }
    @Override public void close()throws IOException{
        probe=null;
        input.close();
    }
}
