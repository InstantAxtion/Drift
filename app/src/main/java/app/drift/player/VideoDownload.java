package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.View;
import android.widget.*;
import androidx.media3.common.*;
import java.util.Locale;
import static app.drift.player.Ui.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class VideoDownload {
    private static final int WRITE_REQUEST=121;
    private final Activity host;
    private final Ui ui;
    private DownloadManager.Request pending;

    VideoDownload(Activity host) { this.host=host; ui=new Ui(host); }

    void confirm(Source source,Player player) {
        if(source==null||!Source.web(source.uri)) {
            ui.info("Local video","This video is already on your device.");return;
        }
        if(player==null||player.getCurrentTimeline().isEmpty()||player.getCurrentTracks().isEmpty()) {
            ui.info("Still loading","Wait for the video to start, then tap Download again.");return;
        }
        String path=source.uri.getPath();
        String container="";
        boolean drm=false;
        for(Tracks.Group group:player.getCurrentTracks().getGroups()) {
            for(int i=0;i<group.length;i++) {
                Format format=group.getTrackFormat(i);
                drm|=format.drmInitData!=null;
                if(group.getType()==C.TRACK_TYPE_VIDEO&&format.containerMimeType!=null)
                    container=format.containerMimeType;
            }
        }
        if(drm||player.isCurrentMediaItemLive()||player.isCurrentMediaItemDynamic()
                ||player.getCurrentManifest()!=null||VideoFiles.playlist(path==null?"":path,source.type)
                ||VideoFiles.playlist("",container)) {
            ui.info("Streaming only","You can save direct video files. Protected video, live streams and segmented playlists need a connection.");return;
        }
        String last=source.uri.getLastPathSegment();
        String hint=PlaybackService.filename(source);
        String name=VideoFiles.filename(hint!=null&&Episode.parse(source.title)==null?hint:source.title,
                last==null?"":last,container);
        String ext=name.substring(name.lastIndexOf('.'));
        LinearLayout form=ui.column();
        ui.pad(form,20,8);
        EditText title=new EditText(host);
        title.setText(name.substring(0,name.length()-ext.length()));
        title.setSingleLine(true);
        title.setContentDescription("Video filename");
        title.setSelectAllOnFocus(true);
        form.addView(title,ui.lp(MATCH,52));
        CheckBox wifi=new CheckBox(host);
        wifi.setChecked(true);
        wifi.setText("Wi-Fi only");
        wifi.setTextColor(WHITE);
        form.addView(wifi,ui.lp(MATCH,54));
        TextView note=ui.text("The full video will be saved in Downloads/"+host.getString(R.string.app_name)+". Keep Stremio running if it supplies the stream.",14,MUTED,false);
        form.addView(note);
        ui.show(new AlertDialog.Builder(host).setTitle("Download video?").setView(form)
                .setPositiveButton("Download",(dialog,which)->{
                    String filename=VideoFiles.filename(title.getText().toString()+ext,"","");
                    try {
                        pending=new DownloadManager.Request(source.uri)
                            .setTitle(filename).setDescription(host.getString(R.string.app_name)+" • Offline video")
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                        String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.substring(1).toLowerCase(Locale.ROOT));
                        pending.setMimeType(mime==null?"video/mp4":mime);
                        if(wifi.isChecked()) pending.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
                        pending.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,host.getString(R.string.app_name)+"/"+filename);
                        if(Build.VERSION.SDK_INT<29&&host.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){
                            host.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},WRITE_REQUEST);
                        } else enqueue();
                    } catch(RuntimeException e){ ui.toast("Couldn’t start the download. Check your storage."); }
                }).setNegativeButton("Cancel",null));
    }
    void permissionResult(int request,int[] results) {
        if(request!=WRITE_REQUEST||pending==null) return;
        if(results.length!=0&&results[0]==PackageManager.PERMISSION_GRANTED) enqueue();
        else {pending=null;ui.toast("Storage permission is required to save in Downloads on this Android version.");}
    }
    private void enqueue() {
        try {
            host.getSystemService(DownloadManager.class).enqueue(pending);
            ui.toast("Download queued. Check Downloads for progress.");
        } catch(RuntimeException e){ ui.toast("Android couldn’t queue this link. Check Download Manager."); }
        finally { pending=null; }
    }
}
