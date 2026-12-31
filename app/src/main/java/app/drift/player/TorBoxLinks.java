package app.drift.player;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.datasource.*;
import java.io.IOException;

/** Signed links live only in the playback service and are renewed on a later open or seek. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class TorBoxLinks implements ResolvingDataSource.Resolver {
    interface Fetch {Uri link(TorBoxFile file) throws Exception;}
    static final class Ticket {
        final Source source;
        private volatile Uri link;
        private long issued;

        Ticket(Source source){this.source=source;}
        boolean matches(Uri uri){return source.uri.equals(uri);}
        synchronized Uri get(Fetch fetch) throws IOException {
            if(link==null||SystemClock.elapsedRealtime()-issued>=45*60_000L){
                try {
                    Uri fresh=fetch.link(TorBoxFile.saved(source));
                    if(fresh==null)throw new IOException();
                    link=fresh;
                    issued=SystemClock.elapsedRealtime();
                } catch(Exception unavailable){throw new IOException("TorBox link unavailable");}
            }
            return link;
        }
    }
    private final Fetch fetch;
    private volatile Ticket current,queued;
    TorBoxLinks(Context app,TorBoxApi api){
        this(file->api.link(TorBoxApi.access(app),file.torrent(),file.file()));
    }
    TorBoxLinks(Fetch fetch){this.fetch=fetch;}
    Ticket prepare(TorBoxFile file) throws IOException {
        Ticket ticket=new Ticket(file.source());
        ticket.get(fetch);
        return ticket;
    }
    void queue(Ticket ticket){queued=ticket;}
    void resume(Source source){current=new Ticket(source);}
    void select(Source source){
        if(source!=null&&queued!=null&&queued.matches(source.uri))current=queued;
        else if(source==null||current==null||!current.matches(source.uri))current=null;
        queued=null;
    }
    Source download(Source source){
        Ticket ticket=current;
        if(ticket==null||!ticket.matches(source.uri)||ticket.link==null)return null;
        return new Source(ticket.link,source.title,source.type,source.position);
    }

    @Override public DataSpec resolveDataSpec(DataSpec spec) throws IOException {
        if(!TorBoxFile.internal(spec.uri))return spec;
        // Arbitrary external intents and playlists cannot name a TorBox file to
        // be fetched. Resolve only the exact private references approved here.
        Ticket ticket=current;
        if(ticket==null||!ticket.matches(spec.uri))ticket=queued;
        if(ticket==null||!ticket.matches(spec.uri))throw new IOException("Unknown library file");
        Uri cdn=ticket.get(fetch);
        if(ticket!=current&&ticket!=queued)throw new IOException("Playback changed");
        return spec.withUri(cdn);
    }
}
