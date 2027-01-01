package app.drift.player;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import java.util.Locale;

final class Source {
    final Uri uri;
    final String title;
    final String type;
    final long position;

    Source(Uri uri,String title,String type,long position) {
        this.uri=uri;
        this.title=title;
        this.type=type;
        this.position=position;
    }
    static boolean web(Uri uri) {
        if(uri==null||!("http".equals(uri.getScheme())||"https".equals(uri.getScheme()))) return false;
        return uri.getHost()!=null&&!uri.getHost().isEmpty()&&uri.getUserInfo()==null
                &&!uri.toString().matches("(?s).*[\\p{Cntrl} ].*");
    }
    static Intent open(Context context,Uri uri,String title) {
        return new Intent(context,PlayerActivity.class).setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri,"video/*").putExtra("title",title);
    }
    Source at(long ms) {return new Source(uri,title,type,ms);}
    static Source from(MediaItem item) {
        if(item==null)return null;
        Uri uri=item.requestMetadata.mediaUri;
        if(uri==null&&item.localConfiguration!=null)uri=item.localConfiguration.uri;
        if(uri==null)return null;
        CharSequence name=item.mediaMetadata.title;
        Bundle extras=item.requestMetadata.extras;
        return new Source(uri,name==null?"Video":name.toString(),
                extras==null?"":extras.getString("drift.mime",""),0);
    }
    static Source read(Context context,Intent intent) {
        Uri uri=intent.getData();
        if(Intent.ACTION_SEND.equals(intent.getAction())) {
            CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            uri=intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if(uri==null&&text!=null) uri=Uri.parse(text.toString().trim());
        }
        if(uri==null) return null;
        uri=uri.normalizeScheme();
        if(!web(uri)&&!"content".equals(uri.getScheme())) return null;
        String title=intent.getStringExtra("title");
        if(title==null||title.trim().isEmpty()) title=intent.getStringExtra(Intent.EXTRA_TITLE);
        if((title==null||title.trim().isEmpty())&&"content".equals(uri.getScheme())) {
            try(Cursor cursor=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
                if(cursor!=null&&cursor.moveToFirst()) title=cursor.getString(0);
            } catch(RuntimeException ignored) {}
        }
        if(title==null||title.trim().isEmpty()||title.contains("://")) {
            String file=uri.getLastPathSegment();
            title=file!=null&&file.length()<=120&&file.matches("(?i).+\\.[a-z\\d]{2,4}")?file:"Video";
        }
        title=title.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
        if(title.length()>200) title=title.substring(0,200);
        Bundle extras=intent.getExtras();
        long ms=extras==null?0:VideoFiles.position(extras.get(
                extras.containsKey("position")?"position":"startfrom"));
        String type=intent.getType();
        return new Source(uri,title,type!=null?type.toLowerCase(Locale.ROOT):"",ms);
    }
    static String caller(MediaItem item){
        Bundle extras=item==null?null:item.requestMetadata.extras;
        String caller=extras==null?null:extras.getString("drift.caller");
        return NextEpisode.stremio(caller)?caller:null;
    }
    MediaItem item(String id) {
        return item(id,null);
    }
    MediaItem item(String id,String caller) {
        Bundle extras=new Bundle();
        extras.putString("drift.mime",type);
        if(NextEpisode.stremio(caller))extras.putString("drift.caller",caller);
        MediaItem.Builder item=new MediaItem.Builder().setUri(uri).setMediaId(id)
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).build())
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).setExtras(extras).build());
        if(type.contains("mpegurl")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        if(type.contains("dash+xml")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        return item.build();
    }
}
