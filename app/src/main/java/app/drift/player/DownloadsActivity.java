package app.drift.player;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import static android.app.DownloadManager.*;
import static app.drift.player.Ui.*;

public final class DownloadsActivity extends Activity {
    private Ui u;
    private DownloadManager manager;
    private LinearLayout list;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private List<Entry> displayed;
    private boolean visible;
    private record Entry(long id,String title,long total,long done,int status,int reason) {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        u=new Ui(this);
        manager=getSystemService(DownloadManager.class);
        LinearLayout content=u.screen();
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,5);
        header.addView(u.text("Downloads",25,WHITE,true),u.grow());
        header.addView(u.tool("Open Android downloads",FILE,v->systemDownloads()),u.lp(48,48));
        content.addView(header,u.lp(MATCH,60));
        u.gap(content,22);
        list=u.column();
        content.addView(list,u.lp(MATCH,WRAP));
    }
    @Override protected void onStart() { super.onStart(); visible=true; refresh(); }
    @Override protected void onStop() { visible=false;main.removeCallbacksAndMessages(null);super.onStop(); }
    @Override protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }
    private void systemDownloads() {
        try { startActivity(new Intent(ACTION_VIEW_DOWNLOADS)); }
        catch(ActivityNotFoundException ex) { u.toast("Open Downloads in your phone’s Files app."); }
    }
    private void refresh() {
        if(!visible) return;
        io.execute(()->{
            List<Entry> files=new ArrayList<>();
            try(Cursor c=manager.query(new Query())) {
                if(c!=null) while(c.moveToNext()) {
                    files.add(new Entry(c.getLong(c.getColumnIndexOrThrow(COLUMN_ID)),
                        c.getString(c.getColumnIndexOrThrow(COLUMN_TITLE)),
                        c.getLong(c.getColumnIndexOrThrow(COLUMN_TOTAL_SIZE_BYTES)),
                        c.getLong(c.getColumnIndexOrThrow(COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                        c.getInt(c.getColumnIndexOrThrow(COLUMN_STATUS)),
                        c.getInt(c.getColumnIndexOrThrow(COLUMN_REASON))));
                }
            } catch(RuntimeException e) {
                main.post(()->{if(visible)u.toast("Android Download Manager is unavailable.");});
            }
            main.post(()->{if(visible)render(files);});
        });
    }
    private void render(List<Entry> files) {
        boolean active=false;
        for(Entry file:files) {
            if(file.status!=STATUS_FAILED&&file.status!=STATUS_SUCCESSFUL){active=true;break;}
        }
        // A paused or stalled download can report identical rows for hours.
        // Leave the existing views alone and back off while nothing is changing.
        boolean unchanged=files.equals(displayed);
        if(active)main.postDelayed(this::refresh,unchanged?4000:1500);
        if(unchanged)return;
        displayed=files;
        list.removeAllViews();
        if(files.isEmpty()) {
            LinearLayout empty=u.column();
            empty.setGravity(Gravity.CENTER);
            u.pad(empty,22,43);
            empty.setBackground(u.surface(PANEL,22));
            empty.addView(u.icon(DOWNLOAD,ACCENT,40),u.lp(60,60));
            u.gap(empty,16);
            empty.addView(u.text("No downloads yet",21,WHITE,true),u.lp(WRAP,WRAP));
            u.gap(empty,12);
            TextView hint=u.text("Tap the download arrow while a direct video is playing. Your saved files will appear here for offline playback.",15,MUTED,false);
            hint.setGravity(Gravity.CENTER);
            hint.setLineSpacing(0,1.22f);
            empty.addView(hint);
            list.addView(empty,u.lp(MATCH,WRAP));
            return;
        }
        for(Entry e:files) {
            String size=Formatter.formatShortFileSize(this,e.done);
            boolean ready=e.status==STATUS_SUCCESSFUL;
            boolean failed=e.status==STATUS_FAILED;
            String details=switch(e.status) {
                case STATUS_SUCCESSFUL -> "Ready offline  ·  "+size;
                case STATUS_FAILED -> switch(e.reason) {
                    case ERROR_FILE_ALREADY_EXISTS -> "Filename taken. Try a different name.";
                    case ERROR_INSUFFICIENT_SPACE -> "Not enough storage";
                    case ERROR_CANNOT_RESUME -> "Link expired. Start a new download.";
                    default -> "Download failed. Try a fresh video link.";
                };
                case STATUS_PAUSED -> e.reason==PAUSED_QUEUED_FOR_WIFI?"Waiting for Wi-Fi":"Waiting for a connection";
                case STATUS_PENDING -> "Queued";
                default -> e.total>0? "Downloading  ·  "+Math.min(100,e.done*100/e.total)+"%  ·  "+size:"Downloading  ·  "+size;
            };
            LinearLayout card=u.row();
            u.pad(card,17,19);
            card.addView(u.icon(ready?"M6 4L20 12L6 20Z":DOWNLOAD,ACCENT,24),u.lp(28,36));
            u.gap(card,14);
            LinearLayout copy=u.column();
            TextView name=u.text(e.title,16,WHITE,true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(name);
            u.gap(copy,6);
            copy.addView(u.text(details,13,failed?0xffffb4b4:MUTED,false));
            card.addView(copy,u.grow());
            card.addView(u.icon(ready?RIGHT:"M6 6L18 18M6 18L18 6",MUTED,21),u.lp(24,24));
            u.action(card,PANEL,18,v->{
                if(ready) {
                    Uri uri=manager.getUriForDownloadedFile(e.id);
                    if(uri==null) {u.toast("File missing. Check your Downloads folder.");refresh();}
                    else startActivity(Source.open(this,uri,e.title));
                } else {
                    u.show(new AlertDialog.Builder(this).setTitle(failed?"Dismiss failed download?":"Cancel download?")
                        .setMessage(e.title).setPositiveButton(failed?"Dismiss":"Cancel download",(d,w)->{
                            try(Cursor c=manager.query(new Query().setFilterById(e.id))) {
                                if(c!=null&&c.moveToFirst()&&c.getInt(c.getColumnIndexOrThrow(COLUMN_STATUS))!=STATUS_SUCCESSFUL)
                                    manager.remove(e.id);
                            }
                            refresh();
                        }).setNegativeButton("Keep",null));
                }
            });
            list.addView(card,u.lp(MATCH,WRAP));
            u.gap(list,12);
        }
    }
}
