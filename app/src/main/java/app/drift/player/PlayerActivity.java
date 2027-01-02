package app.drift.player;

import android.app.*;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.AudioManager;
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
import java.lang.ref.WeakReference;
import java.util.UUID;
import static app.drift.player.Ui.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlayerActivity extends Activity {
    static final String RESUME=BuildConfig.APPLICATION_ID+".RESUME";
    private Ui u;
    private PlayerView video;
    private LinearLayout toolbar,error;
    private TextView title,explanation;
    private View download;
    private VideoDownload downloads;
    private ScreenAddon addon=ScreenAddon.NONE;
    private Source source;
    private WatchHistory history;
    private ListenableFuture<MediaController> future;
    private MediaController controller;
    private boolean started,canPip,closed,opening;
    private String resultKey;
    private String itemId;
    private Intent firstResult;
    // Android sends a result only through the window that Stremio launched.
    // A notification or Resume can open a second window onto the same player.
    private static WeakReference<PlayerActivity> originalWindow=new WeakReference<>(null);
    private final EpisodeQueue.Observer observer=this::nextReady;
    private NextEpisode next;
    private TextView nextButton;
    private TextView fitButton;
    private boolean fullscreen,fill;
    private boolean resumed;
    private boolean heldSideways;
    private OrientationEventListener rotation;
    private final Runnable exitOnPortrait=()->{
        if(rotation!=null&&fullscreen&&resumed&&!closed&&!isFinishing()&&!isInPictureInPictureMode())
            setFullscreen(false);
    };
    private int priorOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private PlaybackOverlay overlay;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable chapters=this::updateChapter;
    private final Runnable advanceAfterAlert=()->playNext(false);
    private boolean heldAtEnd,cancelled,showResume;
    private long lastAction=-1000;
    private PictureInPictureParams pipParams;
    private Rational pipRatio;
    private Rect pipRect;
    private boolean autoPip;

    private final Player.Listener listener=new Player.Listener() {
        @Override public void onEvents(Player player,Player.Events events) {
            if(!closed&&events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))follow(player.getCurrentMediaItem());
            sync();
            if(events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED,Player.EVENT_TIMELINE_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION)){
                findNext();
                updateControlVisibility();
            }
            if(events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED,Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,Player.EVENT_POSITION_DISCONTINUITY,Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,Player.EVENT_TIMELINE_CHANGED)){
                if(owns(player)&&!opening)updatePlayback();
                checkCompletion();
            }
        }
        @Override public void onPlayWhenReadyChanged(boolean ready,int reason){
            if(opening||closed||!owns(controller))return;
            if(!ready&&reason==Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM&&queued()!=null)
                heldAtEnd=true;
            if(ready&&heldAtEnd)resetEnd();
            if(reason==Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST&&manualAction()&&Edition.canResume())
                overlay.show(ready?"Playing":"Paused",true);
        }
        @Override public void onPositionDiscontinuity(Player.PositionInfo from,Player.PositionInfo to,int reason){
            if(opening||closed||reason!=Player.DISCONTINUITY_REASON_SEEK||!owns(controller))return;
            resetEnd();
            if(from.mediaItemIndex!=to.mediaItemIndex||!manualAction())return;
            long delta=to.positionMs-from.positionMs;
            overlay.show(Math.abs(Math.abs(delta)-10000)<300?(delta<0?"−10 s":"+10 s"):
                    "Seek to "+WatchHistory.time(to.positionMs),true);
        }
        @Override public void onPlayerError(PlaybackException e) {
            clearNext();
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
        if(state!=null){
            fullscreen=state.getBoolean("fullscreen");
            heldSideways=state.getBoolean("heldSideways");
            fill=state.getBoolean("fill");
            priorOrientation=state.getInt("priorOrientation",priorOrientation);
        }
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
        if(state!=null){
            resultKey=state.getString("resultKey");
            itemId=state.getString("itemId");
            firstResult=state.getParcelable("firstResult");
            if(firstResult!=null)setResult(RESULT_OK,firstResult);
            if(itemId!=null&&itemId.contains("|")){
                // Never reload the original handoff after a background transition.
                WatchHistory.Entry live=PlaybackService.current();
                if(live==null)live=history.last();
                if(live==null){finish();return false;}
                source=live.source;
                opening=!PlaybackService.hasVideo();
                return true;
            }
        }
        if(RESUME.equals(intent.getAction())) {opening=false;return true;}
        try { source=Source.read(this,intent); } catch(RuntimeException invalid) {source=null;}
        if(source==null) {
            u.toast("Open a video file or share a direct HTTP or HTTPS video link.");
            finish();return false;
        }
        title.setText(source.title);
        if(state!=null)source=source.at(state.getLong("position",source.position));
        // Android associates the result with the original launch. A singleTop
        // re-entry may resume this episode or switch to a completely different one.
        if(resultKey==null&&PlaybackResult.requested(intent,getCallingPackage()))
            resultKey=WatchHistory.key(source);
        if(itemId==null) itemId=UUID.randomUUID().toString();
        opening=true;
        return true;
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if(RESUME.equals(intent.getAction())) return;
        clearNext();
        setIntent(intent);
        itemId=null;
        if(readIntent(intent,null)&&started&&controller!=null) attach();
    }
    private void attach() {
        boolean reconnect=source==null;
        if(started)video.setPlayer(controller);
        MediaItem current=controller.getCurrentMediaItem();
        follow(current);
        if(opening&&source!=null&&(current==null||!current.mediaId.equals(itemId))) {
            error.setVisibility(View.GONE);
            updateControlVisibility();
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
                if(Edition.canResume()&&!cancelled&&!overlay.counting())controller.play();
            } else {
                source=history.restore(source);
                controller.setMediaItem(source.item(itemId,getCallingPackage()),source.position);
                controller.prepare();
                controller.play();
            }
            showResume=source.position>0;
        } else if(current==null) {
            finish();return;
        } else if(source==null||!current.mediaId.equals(itemId)) {
            if(resultKey!=null&&itemId!=null){finish();return;}
            clearNext();
            itemId=current.mediaId;
            source=Source.from(current);
            showResume=reconnect&&controller.getContentPosition()>0;
        }
        opening=false;
        if(returningEpisode()&&NextEpisode.stremio(getCallingPackage()))
            originalWindow=new WeakReference<>(this);
        if(source!=null) title.setText(source.title);
        download.setVisibility(source!=null&&Source.web(source.uri)?View.VISIBLE:View.GONE);
        if(controller.getPlayerError()!=null) listener.onPlayerError(controller.getPlayerError());
        sync();
        if(resumed)registerWindow();
        updatePlayback();
        findNext();
        updateControlVisibility();
        checkCompletion();
    }

    private void follow(MediaItem current){
        if(!EpisodeQueue.follows(itemId,current))return;
        Source nextSource=Source.from(current);
        if(nextSource==null)return;
        rememberResult();
        clearNext();
        itemId=current.mediaId;
        source=nextSource;
        opening=false;
        title.setText(source.title);
        download.setVisibility(Source.web(source.uri)?View.VISIBLE:View.GONE);
        error.setVisibility(View.GONE);
        updateControlVisibility();
    }
    private void rememberResult(){
        if(firstResult==null&&resultKey!=null){
            Intent result=PlaybackService.originalResult(itemId,resultKey);
            if(result!=null&&PlaybackResult.canDeliver(this,getCallingPackage(),result)){
                firstResult=result;
                setResult(RESULT_OK,result);
            }
        }
    }

    private void buildPlayer() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams layout=getWindow().getAttributes();
            layout.layoutInDisplayCutoutMode=Build.VERSION.SDK_INT>=30?
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS:
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(layout);
        }
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        FrameLayout frame=new FrameLayout(this);
        video=new PlayerView(this);
        View surface=video.getVideoSurfaceView();
        if(surface!=null)surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->sync());
        video.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        video.setShowPreviousButton(false);
        video.setShowNextButton(false);
        video.setShowSubtitleButton(true);
        video.setControllerShowTimeoutMs(3600);
        video.setFullscreenButtonClickListener(this::setFullscreen);
        video.setFullscreenButtonState(fullscreen);
        DefaultTimeBar bar=video.findViewById(androidx.media3.ui.R.id.exo_progress);
        if(bar!=null) {
            bar.setPlayedColor(ACCENT);
            bar.setScrubberColor(ACCENT);
            bar.setOnTouchListener(new SeekGesture(bar));
        }
        View controls=video.findViewById(androidx.media3.ui.R.id.exo_controller);
        root.addView(video,new FrameLayout.LayoutParams(MATCH,MATCH));
        root.addView(frame,new FrameLayout.LayoutParams(MATCH,MATCH));
        toolbar=u.row();
        u.pad(toolbar,5,5);
        toolbar.addView(u.tool("Close video",BACK,v->close()),u.lp(48,48));
        title=u.text("Video",16,WHITE,true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setSingleLine();
        toolbar.addView(title,u.grow());
        addon=Edition.player(u,toolbar);
        download=u.tool("Download video",DOWNLOAD,v->downloads.confirm(source,controller));
        download.setVisibility(View.GONE);
        toolbar.addView(download,u.lp(48,48));
        if(canPip) toolbar.addView(u.tool("Picture-in-picture",PIP,v->floatVideo(true)),u.lp(48,48));
        frame.addView(toolbar,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.TOP));
        nextButton=u.text("",14,INK,true);
        nextButton.setGravity(Gravity.CENTER);
        nextButton.setMinimumHeight(u.d(48));
        nextButton.setVisibility(View.GONE);
        u.pad(nextButton,16,8);
        u.action(nextButton,ACCENT,24,v->{
            overlay.show("Playing next",true);
            if(!advance(true)){
                updateControlVisibility();
                u.toast("The next episode isn’t available right now. Open it in Stremio.");
            }
        });
        FrameLayout.LayoutParams nextLayout=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.END|Gravity.TOP);
        nextLayout.topMargin=u.d(64);
        nextLayout.setMarginEnd(u.d(14));
        frame.addView(nextButton,nextLayout);
        fitButton=u.text("",14,WHITE,true);
        fitButton.setGravity(Gravity.CENTER);
        fitButton.setMinimumHeight(u.d(48));
        u.pad(fitButton,16,8);
        u.action(fitButton,0xe6102d50,24,v->{
            fill=!fill;
            resize(isInPictureInPictureMode());
            overlay.show(fill?"Screen filled":"Full picture",true);
        });
        FrameLayout.LayoutParams fitLayout=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.START|Gravity.TOP);
        fitLayout.topMargin=u.d(64);
        fitLayout.setMarginStart(u.d(14));
        frame.addView(fitButton,fitLayout);
        fitButton.setVisibility(View.GONE);
        resize(isInPictureInPictureMode());
        overlay=new PlaybackOverlay(u,frame,()->playNext(false),()->playNext(true),this::cancelNext,this::skipChapter);
        video.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) state->{
            toolbar.setVisibility(isInPictureInPictureMode()?View.GONE:state);
            updateControlVisibility();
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
            updateControlVisibility();
            if(source!=null){
                long saved=history.restore(source).position;
                if(saved>0)controller.seekTo(saved);
            }
            controller.prepare();controller.play();
        }));
        error.addView(actions);
        error.setVisibility(View.GONE);
        frame.addView(error,new FrameLayout.LayoutParams(MATCH,MATCH));
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets cutout=insets.getInsets(WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.statusBars());
            frame.setPadding(cutout.left,cutout.top,cutout.right,cutout.bottom);
            // Reserve the navigation edge even in immersive mode. Only move the
            // controls, so the video itself still fills the screen.
            if(controls!=null) {
                var nav=insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()
                        |WindowInsetsCompat.Type.mandatorySystemGestures());
                controls.setPadding(Math.max(cutout.left,nav.left),0,Math.max(cutout.right,nav.right),
                        Math.max(u.d(24),Math.max(nav.bottom,cutout.bottom)));
            }
            return insets;
        });
        setContentView(root);
        configureSystemBars();
    }

    private void setFullscreen(boolean enabled){
        if(enabled==fullscreen)return;
        if(enabled)priorOrientation=getRequestedOrientation();
        fullscreen=enabled;
        heldSideways=false;
        fill=enabled;
        video.setFullscreenButtonState(enabled);
        resize(isInPictureInPictureMode());
        watchRotation(!isInPictureInPictureMode());
        setRequestedOrientation(enabled?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:priorOrientation);
        updateControlVisibility();
        configureSystemBars();
    }
    private void watchRotation(boolean inPlayer){
        if(!inPlayer||!fullscreen||!resumed){
            if(rotation!=null)rotation.disable();
            rotation=null;
            ui.removeCallbacks(exitOnPortrait);
            return;
        }
        if(rotation!=null)return;
        // The full-screen orientation request pins the window to landscape.
        // Read the phone's physical angle, even with Android auto-rotate off.
        Display.Mode mode=getWindowManager().getDefaultDisplay().getMode();
        int offset=mode.getPhysicalWidth()>mode.getPhysicalHeight()?90:0;
        rotation=new OrientationEventListener(this,android.hardware.SensorManager.SENSOR_DELAY_NORMAL){
            private boolean pending;
            @Override public void onOrientationChanged(int angle){
                if(rotation!=this)return;
                int fromHorizontal=Math.abs((angle+offset)%180-90);
                // Tapping Full screen while upright must give the user time
                // to turn the phone. Flat and diagonal positions don't count.
                if(angle!=ORIENTATION_UNKNOWN&&fromHorizontal<=30)heldSideways=true;
                boolean portrait=angle!=ORIENTATION_UNKNOWN&&heldSideways&&fromHorizontal>=60;
                if(portrait==pending)return;
                pending=portrait;
                if(portrait)ui.postDelayed(exitOnPortrait,300);
                else ui.removeCallbacks(exitOnPortrait);
            }
        };
        if(rotation.canDetectOrientation())rotation.enable();
    }
    private void resize(boolean pip){
        // A uniform crop keeps circles round, even on tall phones. Always fit
        // the complete frame in the floating window and restore on return.
        boolean landscape=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        video.setResizeMode(fill&&!pip&&(fullscreen||landscape)?
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM:AspectRatioFrameLayout.RESIZE_MODE_FIT);
        fitButton.setText(fill?"Fit video":"Fill screen");
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(video==null)return;
        resize(isInPictureInPictureMode());
        updateControlVisibility();
        ViewCompat.requestApplyInsets(getWindow().getDecorView());
    }
    private void configureSystemBars() {
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        // Keep Android’s call controls and incoming call indicator accessible.
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.navigationBars());
        bars.show(WindowInsetsCompat.Type.statusBars());
    }
    private void problem(String message) {
        overlay.clear();
        explanation.setText(message);
        error.setVisibility(View.VISIBLE);
        updateControlVisibility();
        sync();
    }
    private boolean playing() {
        return controller!=null&&!closed&&controller.getPlayWhenReady()
                &&controller.getPlaybackState()!=Player.STATE_ENDED&&controller.getPlaybackState()!=Player.STATE_IDLE;
    }
    private boolean visible(){
        return resumed&&started&&!closed&&!isInPictureInPictureMode()&&error.getVisibility()!=View.VISIBLE;
    }
    private boolean manualAction(){
        return visible()&&SystemClock.uptimeMillis()-lastAction<650;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_UP)lastAction=SystemClock.uptimeMillis();
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int key=event.getKeyCode();
        if(event.getAction()==KeyEvent.ACTION_UP)lastAction=SystemClock.uptimeMillis();
        boolean handled=super.dispatchKeyEvent(event);
        if(visible()&&event.getAction()==KeyEvent.ACTION_UP&&
                (key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)){
            AudioManager audio=getSystemService(AudioManager.class);
            if(audio.getMode()==AudioManager.MODE_NORMAL){
                int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                if(max>0)overlay.show("Media volume "+Math.round(100f*audio.getStreamVolume(AudioManager.STREAM_MUSIC)/max)+"%",true);
            }
        }
        return handled;
    }
    private void updatePlayback(){
        if(!visible()||!owns(controller))return;
        int state=controller.getPlaybackState();
        if(showResume&&state==Player.STATE_READY){
            showResume=false;
            long position=controller.getContentPosition();
            if(position>0)overlay.show("Resumed at "+WatchHistory.time(position),false);
        }
        overlay.waiting(state==Player.STATE_BUFFERING&&controller.getPlayWhenReady());
        updateChapter();
    }
    private ChapterIndex.Cue chapter(){
        if(!visible()||overlay.counting()||!owns(controller)||controller.getPlaybackState()!=Player.STATE_READY
                ||controller.isCurrentMediaItemLive()||!controller.isCurrentMediaItemSeekable())return null;
        return PlaybackOverlay.upcoming(PlaybackService.chapters(source),controller.getContentPosition(),controller.getContentDuration());
    }
    private void updateChapter(){
        ui.removeCallbacks(chapters);
        ChapterIndex.Cue cue=chapter();
        if(cue==null){overlay.skip(null);return;}
        long position=controller.getContentPosition();
        boolean active=position>=cue.start();
        overlay.skip(active?cue:null);
        if(controller.isPlaying()){
            long remaining=(active?cue.end():cue.start())-position;
            ui.postDelayed(chapters,Math.max(50,(long)Math.ceil(remaining/controller.getPlaybackParameters().speed)));
        }
    }
    private void skipChapter(){
        ChapterIndex.Cue cue=chapter();
        if(cue==null||cue.start()>controller.getContentPosition()){updateChapter();return;}
        lastAction=-1000;
        controller.seekTo(cue.end());
        overlay.show(cue.credits()?"Credits skipped":"Intro skipped",true);
        updateChapter();
    }
    private PictureInPictureParams params() {
        VideoSize size=controller==null?VideoSize.UNKNOWN:controller.getVideoSize();
        float aspect=size.height==0?16/9f:size.width*size.pixelWidthHeightRatio/size.height;
        Rational ratio=new Rational(Math.round(Math.min(2.38f,Math.max(.42f,aspect))*1000),1000);
        Rect rect=new Rect();
        View surface=video.getVideoSurfaceView();
        if(surface!=null&&!surface.getGlobalVisibleRect(rect))rect.setEmpty();
        boolean auto=playing()&&Settings.enabled(this,Settings.PIP);
        if(pipParams!=null&&ratio.equals(pipRatio)&&rect.equals(pipRect)&&auto==autoPip)return pipParams;
        pipRect=rect;
        pipRatio=ratio;
        autoPip=auto;
        PictureInPictureParams.Builder p=new PictureInPictureParams.Builder().setAspectRatio(ratio);
        if(!rect.isEmpty())p.setSourceRectHint(rect);
        if(Build.VERSION.SDK_INT>=31)p.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true);
        return p.build();
    }
    private void sync() {
        video.setKeepScreenOn(playing());
        if(started&&canPip&&!isInPictureInPictureMode()&&!isFinishing()&&!isDestroyed()) {
            try {
                PictureInPictureParams updated=params();
                if(updated!=pipParams){setPictureInPictureParams(updated);pipParams=updated;}
            }
            catch(IllegalStateException|IllegalArgumentException ignored) {pipParams=null;}
        }
    }
    private void floatVideo(boolean manual) {
        if(!canPip||isInPictureInPictureMode()||controller==null||isFinishing()) return;
        try {sync();if(pipParams!=null&&enterPictureInPictureMode(pipParams)) return;}
        catch(IllegalStateException|IllegalArgumentException ignored) {}
        if(manual) u.toast("Allow picture-in-picture for "+getString(R.string.app_name)+" in Android settings.");
    }
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if(Build.VERSION.SDK_INT<31&&playing()&&Settings.enabled(this,Settings.PIP)) floatVideo(false);
    }
    @Override public void onPictureInPictureModeChanged(boolean pip, Configuration config) {
        super.onPictureInPictureModeChanged(pip,config);
        watchRotation(!pip);
        resize(pip);
        video.setKeepContentOnPlayerReset(pip);
        video.setUseController(!pip);
        if(pip) {
            video.hideController();toolbar.setVisibility(View.GONE);
            if(owns(controller))PlaybackService.countdownWindow(false);
            leaveWindow(true);
        }
        else if(started) {configureSystemBars();video.showController();if(resumed)registerWindow();sync();}
        updateControlVisibility();
    }
    private void updateControlVisibility(){
        boolean visible=started&&!isInPictureInPictureMode()&&toolbar.getVisibility()==View.VISIBLE
                &&error.getVisibility()!=View.VISIBLE&&!overlay.counting();
        addon.controlsVisible(visible);
        boolean landscape=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        fitButton.setVisibility(visible&&(fullscreen||landscape)?View.VISIBLE:View.GONE);
        Source queued=queued();
        Episode target=target(queued);
        if(target!=null){
            String label=getString(R.string.next_episode,target.season(),target.number());
            nextButton.setText(queued==null?label:"Auto · "+label);
        }
        nextButton.setVisibility(visible&&target!=null&&Settings.enabled(this,Settings.NEXT)?View.VISIBLE:View.GONE);
    }
    @Override protected void onStart() {
        super.onStart();
        started=true;
        PlaybackService.videoWindow(true);
        addon.show();
        updateControlVisibility();
        video.onResume();
        if(controller!=null) attach();
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        watchRotation(!isInPictureInPictureMode());
        if(!Settings.enabled(this,Settings.NEXT))clearNext();
        else findNext();
        registerWindow();
        configureSystemBars();sync();
    }
    private void registerWindow(){
        if(!visible()||!owns(controller))return;
        PlaybackService.countdownWindow(true);
        PlaybackService.observeChapters(chapters,true);
        updatePlayback();
    }
    private void leaveWindow(boolean pip){
        ui.removeCallbacks(chapters);
        PlaybackService.observeChapters(chapters,false);
        boolean continuePlay=overlay.counting()&&!isChangingConfigurations()&&
                (pip||Settings.enabled(this,Settings.BACKGROUND));
        overlay.clear();
        if(continuePlay)playNext(false);
    }
    @Override protected void onPause(){
        resumed=false;
        watchRotation(false);
        if(owns(controller))PlaybackService.countdownWindow(false);
        super.onPause();
    }
    @Override protected void onStop() {
        PlaybackService.checkpoint();
        started=false;
        leaveWindow(false);
        PlaybackService.forgetNext(observer);
        addon.hide();
        video.onPause();
        video.setPlayer(null);
        PlaybackService.videoWindow(false);
        if(!closed&&owns(controller)&&!Settings.enabled(this,Settings.BACKGROUND)&&!isChangingConfigurations()) controller.pause();
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("fullscreen",fullscreen);
        out.putBoolean("heldSideways",heldSideways);
        out.putBoolean("fill",fill);
        out.putInt("priorOrientation",priorOrientation);
        out.putString("resultKey",resultKey);
        out.putString("itemId",itemId);
        if(firstResult!=null)out.putParcelable("firstResult",firstResult);
        if(controller!=null) out.putLong("position",controller.getCurrentPosition());
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(!addon.handlePermission(request))downloads.permissionResult(request,results);
    }
    @Override public void onBackPressed(){ if(overlay.counting())cancelNext();else close(); }
    private boolean owns(Player player) {
        MediaItem item=player==null?null:player.getCurrentMediaItem();
        return item!=null&&item.mediaId.equals(itemId);
    }
    private boolean returningEpisode() {
        return resultKey!=null&&source!=null&&resultKey.equals(WatchHistory.key(source));
    }
    private boolean continuing(){
        return resultKey!=null&&itemId!=null&&itemId.contains("|")&&source!=null;
    }
    private PlayerActivity resultWindow(){
        PlayerActivity original=originalWindow.get();
        if(resultKey==null&&original!=null&&original!=this&&!original.closed
                &&!original.isFinishing()&&!original.isDestroyed()&&itemId!=null
                &&itemId.equals(original.itemId)&&(original.returningEpisode()||original.continuing()))
            return original;
        return this;
    }
    private Source queued(){
        if(closed||!owns(controller))return null;
        int index=controller.getCurrentMediaItemIndex()+1;
        if(index>=controller.getMediaItemCount())return null;
        MediaItem item=controller.getMediaItemAt(index);
        return EpisodeQueue.follows(itemId,item)?Source.from(item):null;
    }
    private void clearNext(){
        resetEnd();
        showResume=false;
        overlay.clear();
        ui.removeCallbacks(chapters);
        PlaybackService.forgetNext(observer);
        next=null;
        nextButton.setVisibility(View.GONE);
    }
    private void findNext(){
        if(started&&!opening&&!closed&&owns(controller)&&Settings.enabled(this,Settings.NEXT))
            PlaybackService.watchNext(observer);
    }
    void nextReady(String expected,NextEpisode found){
        if(isDestroyed()||closed||!expected.equals(itemId)||!owns(controller)
                ||!Settings.enabled(this,Settings.NEXT))return;
        next=found;
        updateControlVisibility();
    }
    private Episode target(Source queued){
        return queued!=null?Episode.identify(queued,null):next==null?null:next.episode();
    }
    private void resetEnd(){
        heldAtEnd=cancelled=false;
        ui.removeCallbacks(advanceAfterAlert);
        if(overlay.counting())overlay.clear();
    }
    private void cancelNext(){
        resetEnd();
        cancelled=true;
        video.showController();
        updateControlVisibility();
        overlay.show("Autoplay cancelled",true);
    }
    private void playNext(boolean tapped){
        ui.removeCallbacks(advanceAfterAlert);
        if(closed||cancelled||!owns(controller)||isDestroyed()||isFinishing())return;
        if(!Edition.canResume()){
            ui.postDelayed(advanceAfterAlert,250);
            return;
        }
        overlay.clear();
        heldAtEnd=false;
        if(tapped)overlay.show("Playing next",true);
        if(!advance(tapped)&&(returningEpisode()||continuing()))close();
    }
    private boolean advance(boolean tapped){
        // Media3 can expose a temporary dynamic timeline when a controller
        // reconnects. Only the service can offer a target, after validating VOD.
        if(closed||opening||!owns(controller)||!Settings.enabled(this,Settings.NEXT)
                ||controller.getPlayerError()!=null||controller.isCurrentMediaItemLive()
                ||(!tapped&&controller.isCurrentMediaItemDynamic()))return false;
        Player session=PlaybackService.currentPlayer();
        if(session!=null&&!owns(session))return false;
        Player active=session!=null?session:controller;
        if(queued()!=null){
            int index=active.getCurrentMediaItemIndex()+1;
            if(index>=active.getMediaItemCount()||!EpisodeQueue.follows(itemId,active.getMediaItemAt(index)))
                return false;
            if(active.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))active.seekToNextMediaItem();
            else if(active.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM))active.seekToDefaultPosition(index);
            else return false;
            if(Edition.canResume())active.play();
            return true;
        }
        if(next==null)return false;
        Intent open=next.intent();
        if(next.local()){
            if(resultKey!=null||!NextEpisode.download(source.uri)
                    ||!started&&!Settings.enabled(this,Settings.BACKGROUND))return false;
            clearNext();
            setIntent(open);
            itemId=null;
            if(readIntent(open,null))attach();
            return true;
        }
        // The destination comes from the service's lookup for this exact media ID.
        // Reopening the player from a notification has no Activity caller.
        String caller=Source.caller(active.getCurrentMediaItem());
        if(!NextEpisode.stremio(open.getPackage())||caller!=null&&!caller.equals(open.getPackage())
                ||!started||(!resumed&&!(tapped&&hasWindowFocus()))||isInPictureInPictureMode()
                ||getSystemService(KeyguardManager.class).isKeyguardLocked()
                ||!getSystemService(PowerManager.class).isInteractive())return false;
        // Stremio 2.3.2's completion callback marks the current video before
        // navigating to its next video. Do not race it with a second navigation.
        if(close())return true;
        try {startActivity(open);}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            u.toast("Open the next episode in Stremio.");
        }
        return true;
    }
    private void checkCompletion() {
        // Keep listening while stopped (screen off) and in PiP. Android delivers an
        // activity result only on finish, so do not wait for a final Back press.
        if(opening||closed||cancelled||overlay.counting()||isFinishing()||isDestroyed()||!owns(controller)
                ||(!heldAtEnd&&controller.getPlaybackState()!=Player.STATE_ENDED)||controller.getPlayerError()!=null
                ||controller.isCurrentMediaItemLive()||controller.isCurrentMediaItemDynamic())return;
        Episode episode=target(queued());
        if(episode!=null&&visible()&&Settings.enabled(this,Settings.COUNTDOWN)&&Settings.enabled(this,Settings.NEXT)
                &&getSystemService(PowerManager.class).isInteractive()
                &&!getSystemService(KeyguardManager.class).isKeyguardLocked()){
            overlay.start(episode);
            video.hideController();
            updateControlVisibility();
            return;
        }
        playNext(false);
    }
    /** True if the original Stremio window will process its own Next action. */
    private boolean close() {
        if(closed)return false;
        boolean nativeNext=false;
        String receipt=null;
        closed=true;
        clearNext();
        PlaybackService.checkpoint();
        Player session=PlaybackService.currentPlayer();
        if(owns(controller)&&(session==null||owns(session))) {
            // Read the service's clock for background playback. A finished controller
            // already has the final timeline even if its service is shutting down.
            Player player=session==null||controller.getPlaybackState()==Player.STATE_ENDED?controller:session;
            long position=player.getContentPosition();
            boolean failed=player.getPlayerError()!=null;
            if(failed&&source!=null)position=history.restore(source).position;
            boolean finite=!failed&&!player.isCurrentMediaItemLive()&&!player.isCurrentMediaItemDynamic();
            PlayerActivity target=resultWindow();
            if(target.continuing())target.rememberResult();
            boolean returning=target.returningEpisode();
            String caller=target.getCallingPackage();
            if(target.firstResult!=null&&NextEpisode.stremio(caller)
                    &&"playback_completion".equals(target.firstResult.getStringExtra("end_by")))
                receipt="Watched result sent to Stremio for the first episode";
            if(target.firstResult==null&&(target.resultKey==null||returning)){
                Intent result=PlaybackResult.create(position,player.getContentDuration(),
                        player.getPlaybackState(),finite,returning,caller);
                if(PlaybackResult.canDeliver(this,caller,result)){
                    target.setResult(RESULT_OK,result);
                    if(returning&&NextEpisode.stremio(caller)&&"playback_completion".equals(result.getStringExtra("end_by")))
                        receipt="Watched result sent to Stremio";
                    nativeNext=returning&&"playback_completion".equals(result.getStringExtra("end_by"))
                            &&PlaybackResult.handlesNextOnCompletion(this,caller);
                }
            }
            if(target!=this){
                target.closed=true;
                target.clearNext();
                target.finish();
            }
            controller.stop();
            controller.clearMediaItems();
        }
        finish();
        if(receipt!=null)Toast.makeText(getApplicationContext(),receipt,Toast.LENGTH_SHORT).show();
        return nativeNext;
    }
    @Override protected void onDestroy() {
        watchRotation(false);
        PlaybackService.observeChapters(chapters,false);
        if(originalWindow.get()==this)originalWindow.clear();
        clearNext();
        if(controller!=null)controller.removeListener(listener);
        if(future!=null) MediaController.releaseFuture(future);
        super.onDestroy();
    }
}
