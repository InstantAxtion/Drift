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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import static app.drift.player.Ui.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlayerActivity extends Activity {
    static final String RESUME=BuildConfig.APPLICATION_ID+".RESUME";
    static final String SAVED_FILE=BuildConfig.APPLICATION_ID+".SAVED_FILE";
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
    private Intent firstResult;
    private String itemId;
    private static final ExecutorService episodeWorker=Executors.newSingleThreadExecutor();
    private Future<?> lookup;
    private NextEpisode next;
    private TextView nextButton;
    private boolean resumed;

    private final Player.Listener listener=new Player.Listener() {
        @Override public void onEvents(Player player,Player.Events events) {
            if(!closed&&events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))follow(player.getCurrentMediaItem());
            sync();
            if(events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED,Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION)){
                findNext();
                updateControlVisibility();
            }
            if(events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED))checkCompletion();
        }
        @Override public void onPlayerError(PlaybackException e) {
            clearNext();
            String message=switch(e.errorCode) {
                case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                        source!=null&&Source.network(source.uri)
                                ?"This link may have expired. Choose the same episode in Stremio to get a fresh link."
                                :"The file is missing or access expired. Open it again from the file picker.";
                case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Check your connection. For a Stremio stream, also keep Stremio running.";
                case PlaybackException.ERROR_CODE_DECODING_FAILED,PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                     PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                        "This device can’t decode this video. Try a different format or stream.";
                default -> "Try another stream or a fresh direct video link.";
            };
            if(source!=null&&TorBoxFile.internal(source.uri)&&e.errorCode>=2000&&e.errorCode<3000)
                message="Check your connection and retry. If TorBox access expired, reconnect in Settings or choose the episode in Stremio.";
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
        String ref=state==null?null:state.getString("torBoxRef");
        if(ref!=null||SAVED_FILE.equals(intent.getAction())){
            if(ref==null)ref=intent.getStringExtra("ref");
            Player session=PlaybackService.currentPlayer();
            if(state!=null&&session!=null&&TorBoxQueue.follows(state.getString("itemId"),session.getCurrentMediaItem()))
                ref=session.getCurrentMediaItem().requestMetadata.mediaUri.toString();
            WatchHistory.Entry entry=PlaybackService.current();
            if(entry==null||!entry.source.uri.toString().equals(ref))entry=history.last();
            if(entry==null||TorBoxFile.saved(entry.source)==null||!entry.source.uri.toString().equals(ref)
                    ||!TorBoxApi.connected(this)&&!PlaybackService.hasVideo()){
                u.toast("Reconnect TorBox in Settings or open this episode in Stremio.");
                finish();return false;
            }
            source=entry.source;
        } else {
            try { source=Source.read(this,intent); } catch(RuntimeException invalid) {source=null;}
        }
        if(source==null) {
            u.toast("Open a video file or share a direct HTTP or HTTPS video link.");
            finish();return false;
        }
        title.setText(source.title);
        if(state!=null) {
            resultKey=state.getString("resultKey");
            itemId=state.getString("itemId");
            firstResult=state.getParcelable("firstResult");
            if(firstResult!=null)setResult(RESULT_OK,firstResult);
            source=source.at(state.getLong("position",source.position));
        }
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
                if(Edition.canResume())controller.play();
            } else {
                source=history.restore(source);
                PlaybackService.resumeFile(source);
                controller.setMediaItem(source.item(itemId),source.position);
                controller.prepare();
                controller.play();
            }
        } else if(current==null) {
            finish();return;
        } else if(source==null||!current.mediaId.equals(itemId)) {
            if(resultKey!=null&&itemId!=null){finish();return;}
            clearNext();
            itemId=current.mediaId;
            source=Source.from(current);
        }
        opening=false;
        if(source!=null) title.setText(source.title);
        download.setVisibility(source!=null&&Source.network(source.uri)?View.VISIBLE:View.GONE);
        if(controller.getPlayerError()!=null) listener.onPlayerError(controller.getPlayerError());
        sync();
        findNext();
        updateControlVisibility();
        checkCompletion();
    }

    private void follow(MediaItem current){
        if(!TorBoxQueue.follows(itemId,current))return;
        Source nextSource=Source.from(current);
        if(TorBoxFile.saved(nextSource)==null)return;
        rememberResult();
        clearNext();
        itemId=current.mediaId;
        source=nextSource;
        opening=false;
        title.setText(source.title);
        download.setVisibility(View.VISIBLE);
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
            bar.setPlayedColor(ACCENT);
            bar.setScrubberColor(ACCENT);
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
        addon=Edition.player(u,toolbar);
        download=u.tool("Download video",DOWNLOAD,v->{
            Source file=PlaybackService.download(source);
            if(file!=null)downloads.confirm(file,controller);
            else u.toast("Wait for the episode to start, then try again.");
        });
        download.setVisibility(View.GONE);
        toolbar.addView(download,u.lp(48,48));
        if(canPip) toolbar.addView(u.tool("Picture-in-picture",PIP,v->floatVideo(true)),u.lp(48,48));
        frame.addView(toolbar,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.TOP));
        nextButton=u.text("",14,INK,true);
        nextButton.setGravity(Gravity.CENTER);
        nextButton.setMinimumHeight(u.d(48));
        nextButton.setVisibility(View.GONE);
        u.pad(nextButton,16,8);
        u.action(nextButton,ACCENT,24,v->advance());
        FrameLayout.LayoutParams nextLayout=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.END|Gravity.TOP);
        nextLayout.topMargin=u.d(64);
        nextLayout.setMarginEnd(u.d(14));
        frame.addView(nextButton,nextLayout);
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
        updateControlVisibility();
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
        if(manual) u.toast("Allow picture-in-picture for "+getString(R.string.app_name)+" in Android settings.");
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
        updateControlVisibility();
    }
    private void updateControlVisibility(){
        boolean visible=started&&!isInPictureInPictureMode()&&toolbar.getVisibility()==View.VISIBLE
                &&error.getVisibility()!=View.VISIBLE;
        addon.controlsVisible(visible);
        TorBoxFile queued=queued();
        Episode target=queued!=null?queued.episode():next==null?null:next.episode();
        if(target!=null){
            String label=getString(R.string.next_episode,target.season(),target.number());
            nextButton.setText(queued==null?label:"TorBox · "+label);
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
        if(!Settings.enabled(this,Settings.NEXT))clearNext();
        else findNext();
        hideSystemBars();sync();
    }
    @Override protected void onPause(){
        resumed=false;
        super.onPause();
    }
    @Override protected void onStop() {
        PlaybackService.checkpoint();
        started=false;
        addon.hide();
        video.onPause();
        video.setPlayer(null);
        PlaybackService.videoWindow(false);
        if(!closed&&owns(controller)&&!Settings.enabled(this,Settings.BACKGROUND)&&!isChangingConfigurations()) controller.pause();
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("resultKey",resultKey);
        out.putString("itemId",itemId);
        if(firstResult!=null)out.putParcelable("firstResult",firstResult);
        if(source!=null&&TorBoxFile.internal(source.uri))out.putString("torBoxRef",source.uri.toString());
        if(controller!=null) out.putLong("position",controller.getCurrentPosition());
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(!addon.handlePermission(request))downloads.permissionResult(request,results);
    }
    @Override public void onBackPressed(){ close(); }
    private boolean owns(Player player) {
        MediaItem item=player==null?null:player.getCurrentMediaItem();
        return item!=null&&item.mediaId.equals(itemId);
    }
    private boolean returningEpisode() {
        return resultKey!=null&&source!=null&&resultKey.equals(WatchHistory.key(source));
    }
    private boolean continuing(){
        return resultKey!=null&&itemId!=null&&itemId.contains("|")&&source!=null&&TorBoxFile.internal(source.uri);
    }
    private TorBoxFile queued(){
        if(closed||!owns(controller)||!TorBoxApi.connected(this))return null;
        int index=controller.getCurrentMediaItemIndex()+1;
        if(index>=controller.getMediaItemCount())return null;
        MediaItem item=controller.getMediaItemAt(index);
        return TorBoxQueue.follows(itemId,item)?TorBoxFile.saved(Source.from(item)):null;
    }
    private void clearNext(){
        if(lookup!=null)lookup.cancel(true);
        lookup=null;
        next=null;
        nextButton.setVisibility(View.GONE);
    }
    private void findNext(){
        if(controller==null||lookup!=null||source==null||opening||closed||!started||!owns(controller)
                ||controller.getPlaybackState()!=Player.STATE_READY||controller.isCurrentMediaItemLive()
                ||controller.isCurrentMediaItemDynamic()||!Settings.enabled(this,Settings.NEXT))return;
        String caller=getCallingPackage();
        boolean local=NextEpisode.download(source.uri)&&resultKey==null;
        if(!local&&(!NextEpisode.stremio(caller)||!(returningEpisode()||continuing())||!Source.network(source.uri)))return;
        Source current=source;
        Episode episode=Episode.identify(current,PlaybackService.filename(current));
        if(episode==null)return;
        String expected=itemId;
        android.content.Context app=getApplicationContext();
        lookup=episodeWorker.submit(()->{
            NextEpisode found=NextEpisode.find(app,current,episode,caller,Cinemeta::fetch);
            if(found!=null&&!Thread.currentThread().isInterrupted())
                runOnUiThread(()->nextReady(expected,found));
        });
    }
    void nextReady(String expected,NextEpisode found){
        if(isDestroyed()||closed||!expected.equals(itemId)||!owns(controller)
                ||!Settings.enabled(this,Settings.NEXT))return;
        next=found;
        updateControlVisibility();
    }
    private boolean advance(){
        if(closed||opening||!owns(controller)||!Settings.enabled(this,Settings.NEXT)
                ||controller.getPlayerError()!=null||controller.isCurrentMediaItemLive()
                ||controller.isCurrentMediaItemDynamic())return false;
        Player session=PlaybackService.currentPlayer();
        if(session!=null&&!owns(session))return false;
        if(queued()!=null&&controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)){
            controller.seekToNextMediaItem();
            if(Edition.canResume())controller.play();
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
        // Never bring another app to the front while locked, in PiP, or in the background.
        if(!resumed||isInPictureInPictureMode()||!(returningEpisode()||continuing())||!NextEpisode.stremio(getCallingPackage())
                ||getSystemService(KeyguardManager.class).isKeyguardLocked()
                ||!getSystemService(PowerManager.class).isInteractive())return false;
        // Finish the original request first so the new episode cannot replace its watched result.
        close();
        try {startActivity(open);}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            u.toast("Open the next episode in Stremio.");
        }
        return true;
    }
    private void checkCompletion() {
        // Keep listening while stopped (screen off) and in PiP. Android delivers an
        // activity result only on finish, so do not wait for a final Back press.
        if(opening||closed||isFinishing()||isDestroyed()||!owns(controller)
                ||controller.getPlaybackState()!=Player.STATE_ENDED||controller.getPlayerError()!=null
                ||controller.isCurrentMediaItemLive()||controller.isCurrentMediaItemDynamic())return;
        if(!advance()&&(returningEpisode()||continuing()))close();
    }
    private void close() {
        if(closed)return;
        if(continuing())rememberResult();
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
            boolean returning=returningEpisode();
            if(firstResult==null&&(resultKey==null||returning)){
                Intent result=PlaybackResult.create(position,player.getContentDuration(),
                        player.getPlaybackState(),finite,returning);
                if(PlaybackResult.canDeliver(this,getCallingPackage(),result))setResult(RESULT_OK,result);
            }
            controller.stop();
            controller.clearMediaItems();
        }
        finish();
    }
    @Override protected void onDestroy() {
        clearNext();
        if(controller!=null)controller.removeListener(listener);
        if(future!=null) MediaController.releaseFuture(future);
        super.onDestroy();
    }
}
