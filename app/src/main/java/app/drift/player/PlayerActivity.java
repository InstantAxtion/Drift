package app.drift.player;

import android.app.*;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.*;
import android.text.TextUtils;
import android.util.Rational;
import android.view.*;
import android.widget.*;
import androidx.core.view.*;
import androidx.media3.common.*;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.*;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.UUID;
import static app.drift.player.Ui.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlayerActivity extends Activity {
    static final String RESUME="app.drift.player.RESUME";
    private Ui u;
    private PlayerView video;
    private LinearLayout toolbar,error;
    private TextView title,explanation;
    private View download;
    private VideoDownload downloads;
    private TimerControls timerControls;
    private TextView timerLabel;
    private TimerDisplay timerDisplay;
    private void refreshTimer(){
        IntervalTimer timer=timerControls.timer;
        timerLabel.setText(timer.running()?IntervalTimer.clock(timer.remaining()):timer.paused()?"Paused":"Timer off");
    }
    private Source source;
    private WatchHistory history;
    private ListenableFuture<MediaController> future;
    private MediaController controller;
    private boolean started,canPip,closed,opening;
    private String itemId;

    private final Player.Listener listener=new Player.Listener() {
        @Override public void onEvents(Player player,Player.Events events) { sync(); }
        @Override public void onPlayerError(PlaybackException e) {
            String message=switch(e.errorCode) {
                case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                        source!=null&&Source.web(source.uri)
                                ?"This link may have expired. Choose the same episode in Stremio to get a fresh link."
                                :"The file is missing or access expired. Open it again from the file picker.";
                case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Check your connection. For a Stremio stream, also keep Stremio running.";
                case PlaybackException.ERROR_CODE_DECODING_FAILED,PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                     PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                        "This device can’t decode this video. Try a different format or stream.";
                default -> "Try another stream or a fresh direct video link.";
            };
            long saved=source==null?0:history.restore(source.at(0)).position;
            if(saved>0)message+="\n\nSaved at "+WatchHistory.time(saved)+".";
            problem(message);
        }
        @Override public void onTracksChanged(Tracks tracks) {
            if(!tracks.isEmpty()&&tracks.containsType(C.TRACK_TYPE_AUDIO)&&!tracks.isTypeSupported(C.TRACK_TYPE_AUDIO))
                u.toast("Your phone doesn’t support this audio format. Try another stream.");
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        history=new WatchHistory(this);
        u=new Ui(this);
        downloads=new VideoDownload(this);
        canPip=getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        buildPlayer();
        if(!readIntent(getIntent(),state)) return;
        future=new MediaController.Builder(this,new SessionToken(this,new ComponentName(this,PlaybackService.class))).buildAsync();
        future.addListener(()->{
            if(isDestroyed()||closed) return;
            try {
                controller=future.get();
                controller.addListener(listener);
                if(started) attach();
            } catch(Exception e) {problem("Couldn’t connect to playback. Close the player and open the video again.");}
        },getMainExecutorCompat());
    }
    private java.util.concurrent.Executor getMainExecutorCompat() {
        return androidx.core.content.ContextCompat.getMainExecutor(this);
    }
    private boolean readIntent(Intent intent,Bundle state) {
        if(RESUME.equals(intent.getAction())) {opening=false;return true;}
        try { source=Source.read(this,intent); } catch(RuntimeException invalid) {source=null;}
        if(source==null) {
            u.toast("Open a video file or share a direct HTTP or HTTPS video link.");
            finish();return false;
        }
        title.setText(source.title);
        if(state!=null) {
            itemId=state.getString("itemId");
            source=source.at(state.getLong("position",source.position));
        }
        if(itemId==null) itemId=UUID.randomUUID().toString();
        opening=true;
        return true;
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if(RESUME.equals(intent.getAction())) return;
        setIntent(intent);
        itemId=null;
        if(readIntent(intent,null)&&started&&controller!=null) attach();
    }
    private void attach() {
        video.setPlayer(controller);
        MediaItem current=controller.getCurrentMediaItem();
        if(opening&&source!=null&&(current==null||!current.mediaId.equals(itemId))) {
            error.setVisibility(View.GONE);
            timerVisibility();
            video.setUseController(!isInPictureInPictureMode());
            PlaybackService.checkpoint();
            WatchHistory.Entry live=PlaybackService.current();
            Source attached=Source.from(current);
            if(live!=null&&attached!=null&&source.uri.equals(live.source.uri)
                    &&source.uri.equals(attached.uri)&&WatchHistory.key(source).equals(WatchHistory.key(live.source))){
                // Returning from home or a second Stremio handoff must not reload
                // an already playing stream at a stale external offset.
                itemId=current.mediaId;
                source=live.source;
                if(!TimerReceiver.alerting())controller.play();
            } else {
                source=history.restore(source);
                controller.setMediaItem(source.item(itemId),source.position);
                controller.prepare();
                controller.play();
            }
        } else if(current==null) {
            finish();return;
        } else if(source==null||!current.mediaId.equals(itemId)) {
            itemId=current.mediaId;
            source=Source.from(current);
        }
        opening=false;
        if(source!=null) title.setText(source.title);
        download.setVisibility(source!=null&&Source.web(source.uri)?View.VISIBLE:View.GONE);
        if(controller.getPlayerError()!=null) listener.onPlayerError(controller.getPlayerError());
        sync();
    }

    private void buildPlayer() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        FrameLayout frame=new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        video=new PlayerView(this);
        video.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        video.setShowPreviousButton(false);
        video.setShowNextButton(false);
        video.setShowSubtitleButton(true);
        video.setControllerShowTimeoutMs(3600);
        video.setFullscreenButtonClickListener(fullscreen->setRequestedOrientation(fullscreen?
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        DefaultTimeBar bar=video.findViewById(androidx.media3.ui.R.id.exo_progress);
        if(bar!=null) {
            bar.setPlayedColor(LILAC);
            bar.setScrubberColor(LILAC);
            bar.setOnTouchListener(new SeekGesture(bar));
        }
        View controls=video.findViewById(androidx.media3.ui.R.id.exo_controller);
        frame.addView(video,new FrameLayout.LayoutParams(MATCH,MATCH));
        toolbar=u.row();
        u.pad(toolbar,5,5);
        toolbar.addView(u.tool("Close video",BACK,v->close()),u.lp(48,48));
        title=u.text("Video",16,WHITE,true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setSingleLine();
        toolbar.addView(title,u.grow());
        timerControls=new TimerControls(this);
        timerDisplay=new TimerDisplay(timerControls.timer,this::refreshTimer);
        LinearLayout timerButton=u.row();
        u.pad(timerButton,9,7);
        timerButton.addView(u.icon(TimerControls.TIMER,LILAC,18),u.lp(19,22));
        u.gap(timerButton,6);
        timerLabel=u.text("Timer off",13,WHITE,true);
        timerButton.addView(timerLabel);
        u.action(timerButton,0xd52d293f,25,v->timerControls.showPlayerOptions());
        toolbar.addView(timerButton,u.lp(WRAP,44));
        download=u.tool("Download video",DOWNLOAD,v->downloads.confirm(source,controller));
        download.setVisibility(View.GONE);
        toolbar.addView(download,u.lp(48,48));
        if(canPip) toolbar.addView(u.tool("Picture-in-picture",PIP,v->floatVideo(true)),u.lp(48,48));
        frame.addView(toolbar,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.TOP));
        video.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) state->{
            toolbar.setVisibility(isInPictureInPictureMode()?View.GONE:state);
            timerVisibility();
        });
        error=u.column();
        error.setGravity(Gravity.CENTER);
        u.pad(error,24,10);
        error.setBackgroundColor(BG);
        error.addView(u.text("Can’t play this video",22,WHITE,true),u.lp(WRAP,WRAP));
        u.gap(error,12);
        explanation=u.text("",15,MUTED,false);
        explanation.setGravity(Gravity.CENTER);
        error.addView(explanation);
        u.gap(error,24);
        LinearLayout actions=u.row();
        actions.addView(u.button("Close",BACK,false,v->close()));
        u.gap(actions,10);
        actions.addView(u.button("Retry",RIGHT,true,v->{
            if(controller==null||controller.getCurrentMediaItem()==null){recreate();return;}
            error.setVisibility(View.GONE);
            timerVisibility();
            if(source!=null){
                long saved=history.restore(source).position;
                if(saved>0)controller.seekTo(saved);
            }
            controller.prepare();controller.play();
        }));
        error.addView(actions);
        error.setVisibility(View.GONE);
        frame.addView(error,new FrameLayout.LayoutParams(MATCH,MATCH));
        ViewCompat.setOnApplyWindowInsetsListener(frame,(view,insets)->{
            androidx.core.graphics.Insets cutout=insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            view.setPadding(cutout.left,cutout.top,cutout.right,cutout.bottom);
            // Reserve the navigation edge even in immersive mode. Only move the
            // controls, so the video itself still fills the screen.
            if(controls!=null) {
                int bottom=insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()
                        |WindowInsetsCompat.Type.mandatorySystemGestures()).bottom;
                int clearance=Math.max(u.d(24),bottom)-cutout.bottom;
                controls.setPadding(0,0,0,Math.max(0,clearance));
            }
            return insets;
        });
        setContentView(frame);
        hideSystemBars();
    }

    private void hideSystemBars() {
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.systemBars());
    }
    private void problem(String message) {
        explanation.setText(message);
        error.setVisibility(View.VISIBLE);
        timerVisibility();
        sync();
    }
    private boolean playing() {
        return controller!=null&&!closed&&controller.getPlayWhenReady()
                &&controller.getPlaybackState()!=Player.STATE_ENDED&&controller.getPlaybackState()!=Player.STATE_IDLE;
    }
    private PictureInPictureParams params() {
        VideoSize size=controller==null?VideoSize.UNKNOWN:controller.getVideoSize();
        float aspect=size.height==0?16/9f:size.width*size.pixelWidthHeightRatio/size.height;
        Rational ratio=new Rational(Math.round(Math.min(2.38f,Math.max(.42f,aspect))*1000),1000);
        PictureInPictureParams.Builder p=new PictureInPictureParams.Builder().setAspectRatio(ratio);
        android.graphics.Rect rect=new android.graphics.Rect();
        View surface=video.getVideoSurfaceView();
        if(surface!=null&&surface.getGlobalVisibleRect(rect)) p.setSourceRectHint(rect);
        if(Build.VERSION.SDK_INT>=31) p.setAutoEnterEnabled(playing()&&Settings.enabled(this,Settings.PIP));
        return p.build();
    }
    private void sync() {
        video.setKeepScreenOn(playing());
        if(canPip&&!isFinishing()&&!isDestroyed()) {
            try {setPictureInPictureParams(params());}
            catch(IllegalStateException|IllegalArgumentException ignored) {}
        }
    }
    private void floatVideo(boolean manual) {
        if(!canPip||isInPictureInPictureMode()||controller==null||isFinishing()) return;
        try {if(enterPictureInPictureMode(params())) return;}
        catch(IllegalStateException|IllegalArgumentException ignored) {}
        if(manual) u.toast("Allow picture-in-picture for Drift in Android settings.");
    }
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if(Build.VERSION.SDK_INT<31&&playing()&&Settings.enabled(this,Settings.PIP)) floatVideo(false);
    }
    @Override public void onPictureInPictureModeChanged(boolean pip, Configuration config) {
        super.onPictureInPictureModeChanged(pip,config);
        video.setUseController(!pip);
        if(pip) {video.hideController();toolbar.setVisibility(View.GONE);}
        else if(started) {hideSystemBars();video.showController();}
        timerVisibility();
    }
    private void timerVisibility(){
        if(started&&!isInPictureInPictureMode()&&toolbar.getVisibility()==View.VISIBLE
                &&error.getVisibility()!=View.VISIBLE)timerDisplay.start();
        else timerDisplay.stop();
    }
    @Override protected void onStart() {
        super.onStart();
        started=true;
        PlaybackService.videoWindow(true);
        timerControls.timer.ensureNotice();
        timerVisibility();
        video.onResume();
        if(controller!=null) attach();
    }
    @Override protected void onResume() {
        super.onResume();
        hideSystemBars();sync();
    }
    @Override protected void onStop() {
        PlaybackService.checkpoint();
        started=false;
        timerDisplay.stop();
        timerControls.timer.ensureNotice();
        video.onPause();
        video.setPlayer(null);
        PlaybackService.videoWindow(false);
        if(controller!=null&&!Settings.enabled(this,Settings.BACKGROUND)&&!isChangingConfigurations()) controller.pause();
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("itemId",itemId);
        if(controller!=null) out.putLong("position",controller.getCurrentPosition());
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==TimerControls.NOTIFICATIONS)timerControls.start();
        else downloads.permissionResult(request,results);
    }
    @Override public void onBackPressed(){ close(); }
    private void close() {
        if(closed) return;
        closed=true;
        PlaybackService.checkpoint();
        if(controller!=null&&controller.getCurrentMediaItem()!=null&&controller.getCurrentMediaItem().mediaId.equals(itemId)) {
            WatchHistory.Entry live=PlaybackService.current();
            long position=live==null?controller.getCurrentPosition():live.source.position;
            long duration=live==null?controller.getDuration():live.duration;
            boolean ended=controller.getPlaybackState()==Player.STATE_ENDED;
            if(!ended&&controller.getPlayerError()!=null&&source!=null)position=history.restore(source).position;
            setResult(RESULT_OK,new Intent("com.mxtech.intent.result.VIEW")
                    .putExtra("position",(int)Math.min(position,Integer.MAX_VALUE))
                    .putExtra("duration",(int)Math.min(Math.max(0,duration),Integer.MAX_VALUE))
                    .putExtra("end_by",ended?"playback_completion":"user"));
            controller.stop();
            controller.clearMediaItems();
        }
        finish();
    }
    @Override protected void onDestroy() {
        if(controller!=null)controller.removeListener(listener);
        if(future!=null) MediaController.releaseFuture(future);
        super.onDestroy();
    }
}
