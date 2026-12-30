package app.drift.player;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import static app.drift.player.Ui.*;

public final class MainActivity extends Activity {
    private Ui u;
    private TextView timerStatus;
    private IntervalTimer timer;
    private TimerDisplay timerDisplay;
    private WatchHistory history;
    private LinearLayout heroBody;
    private TextView elapsed;
    private ProgressBar progress;
    private Source shown;
    private final Runnable refreshVideo=this::showVideo;

    private void refreshTimer() {
        if(timer.running()) {
            timerStatus.setText(getString(R.string.next_alert_in,IntervalTimer.clock(timer.remaining())));
        } else {
            timerStatus.setText(timer.paused()?"Paused  ·  "+IntervalTimer.clock(timer.remaining()):"Every 12 minutes");
        }
    }
    private static final int OPEN_FILE=10;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        u=new Ui(this);
        history=new WatchHistory(this);
        LinearLayout page=u.screen();
        LinearLayout top=u.row();
        ImageView mark=new ImageView(this);
        mark.setImageResource(R.drawable.drift);
        top.addView(mark,u.lp(42,42));
        u.gap(top,10);
        TextView name=u.text("Drift",29,WHITE,true);
        name.setLetterSpacing(-.035f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(name,u.grow());
        View settings=u.tool("Settings",GEAR,v->startActivity(new Intent(this,SettingsActivity.class)));
        settings.setId(R.id.open_settings);
        top.addView(settings,u.lp(48,48));
        page.addView(top,u.lp(MATCH,58));
        u.gap(page,24);
        hero(page);
        u.gap(page,16);
        timer=new IntervalTimer(this);
        timerDisplay=new TimerDisplay(timer,this::refreshTimer);
        LinearLayout timerRow=u.row();
        u.pad(timerRow,20,22);
        ImageView timerIcon=u.icon(TimerControls.TIMER,LILAC,27);
        timerIcon.setBackground(u.surface(0xff302943,24));
        timerRow.addView(timerIcon,u.lp(48,48));
        u.gap(timerRow,15);
        LinearLayout timerTitle=u.column();
        timerTitle.addView(u.text("Timer only",21,WHITE,true));
        u.gap(timerTitle,4);
        timerStatus=u.text("",14,MUTED,false);
        timerTitle.addView(timerStatus);
        timerRow.addView(timerTitle,u.grow());
        timerRow.addView(u.icon(RIGHT,LILAC,20),u.lp(24,24));
        u.action(timerRow,PANEL,22,v->startActivity(new Intent(this,TimerActivity.class)));
        page.addView(timerRow,u.lp(MATCH,WRAP));
        u.gap(page,18);
        LinearLayout shortcuts=u.row();
        shortcut(shortcuts,"Downloads",DOWNLOAD,v->startActivity(new Intent(this,DownloadsActivity.class)));
        shortcut(shortcuts,"Open file",FILE,v->pickFile());
        shortcut(shortcuts,"Open link",LINK,v->openLink());
        page.addView(shortcuts,u.lp(MATCH,WRAP));
    }

    private void shortcut(LinearLayout parent,String label,String path,View.OnClickListener action) {
        LinearLayout item=u.column();
        item.setGravity(Gravity.CENTER);
        u.pad(item,1,10);
        ImageView icon=u.icon(path,LILAC,23);
        icon.setBackground(u.surface(PANEL,26));
        item.addView(icon,u.lp(52,52));
        u.gap(item,9);
        TextView name=u.text(label,14,WHITE,true);
        name.setGravity(Gravity.CENTER);
        item.addView(name,u.lp(MATCH,WRAP));
        u.action(item,Color.TRANSPARENT,20,action);
        parent.addView(item,u.grow());
    }

    @Override protected void onStart(){
        super.onStart();
        timer.ensureNotice();
        timerDisplay.start();
        showVideo();
    }
    @Override protected void onStop(){
        heroBody.removeCallbacks(refreshVideo);
        timerDisplay.stop();
        timer.ensureNotice();
        super.onStop();
    }
    private void hero(LinearLayout page) {
        FrameLayout card=new FrameLayout(this);
        View art=new View(this) {
            final Bitmap lake=BitmapFactory.decodeResource(getResources(),R.drawable.lake);
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            final BitmapShader shader=new BitmapShader(lake,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
                float scale=Math.max(w/(float)lake.getWidth(),h/(float)lake.getHeight());
                Matrix matrix=new Matrix();
                matrix.setScale(scale,scale);
                matrix.postTranslate((w-lake.getWidth()*scale)*.66f,(h-lake.getHeight()*scale)*.5f);
                shader.setLocalMatrix(matrix);
                paint.setShader(shader);
            }
            @Override protected void onDraw(Canvas canvas) {
                canvas.drawRoundRect(0,0,getWidth(),getHeight(),u.d(24),u.d(24),paint);
            }
        };
        card.addView(art,new FrameLayout.LayoutParams(MATCH,MATCH));
        heroBody=u.column();
        heroBody.setMinimumHeight(u.d(224));
        heroBody.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(heroBody,20,22);
        card.addView(heroBody,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.CENTER_VERTICAL));
        page.addView(card,u.lp(MATCH,WRAP));
    }
    private void showVideo(){
        heroBody.removeCallbacks(refreshVideo);
        WatchHistory.Entry live=PlaybackService.current();
        WatchHistory.Entry entry=live!=null?live:history.last();
        Source source=entry==null?null:entry.source;
        if(heroBody.getChildCount()==0||!java.util.Objects.equals(
                shown==null?null:shown.title,source==null?null:source.title))buildHero(source);
        shown=source;
        if(entry!=null){
            String position=WatchHistory.time(source.position);
            elapsed.setText(entry.duration>0?getString(R.string.watch_progress,position,WatchHistory.time(entry.duration)):position);
            progress.setVisibility(entry.duration>0?View.VISIBLE:View.GONE);
            if(entry.duration>0)progress.setProgress((int)Math.min(1000,1000d*source.position/entry.duration));
        }
        if(live!=null)heroBody.postDelayed(refreshVideo,1000);
    }
    private void buildHero(Source source){
        LinearLayout body=heroBody;
        body.removeAllViews();
        body.setBackground(source==null?null:u.surface(0x720d0923,24));
        if(source!=null){
            TextView label=u.text("CONTINUE WATCHING",12,LILAC,true);
            label.setLetterSpacing(.1f);
            body.addView(label);
            u.gap(body,9);
        }
        TextView headline=u.text(source==null?"Player + timer":source.title,source==null?25:22,WHITE,true);
        headline.setLetterSpacing(-.025f);
        headline.setTypeface(Typeface.DEFAULT_BOLD);
        headline.setMaxLines(2);
        headline.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(headline);
        if(source==null){
            u.gap(body,20);
            body.addView(u.button("Open Stremio",OUT,true,v->launchStremio()),u.lp(WRAP,WRAP));
            return;
        }
        u.gap(body,8);
        elapsed=u.text("",14,WHITE,true);
        elapsed.setFontFeatureSettings("tnum");
        body.addView(elapsed);
        u.gap(body,8);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(LILAC));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x60ffffff));
        body.addView(progress,u.lp(MATCH,8));
        u.gap(body,14);
        boolean stack=getResources().getConfiguration().screenWidthDp<370
                ||getResources().getConfiguration().fontScale>1.1f;
        LinearLayout buttons=stack?u.column():u.row();
        buttons.addView(u.button("Resume",TimerControls.PLAY,true,v->resumeVideo()),u.lp(stack?MATCH:WRAP,WRAP));
        u.gap(buttons,10);
        buttons.addView(u.button("Open Stremio",OUT,false,v->launchStremio()),stack?u.lp(MATCH,WRAP):u.grow());
        body.addView(buttons,u.lp(MATCH,WRAP));
    }
    private void resumeVideo(){
        WatchHistory.Entry entry=PlaybackService.current();
        if(entry==null)entry=history.last();
        if(entry==null){showVideo();return;}
        startActivity(entry.open(this).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    private void launchStremio() {
        for(String pkg:new String[]{"com.stremio.one","com.stremio.stremio"}) {
            Intent start=getPackageManager().getLaunchIntentForPackage(pkg);
            if(start!=null) {
                try { startActivity(start);return; } catch(ActivityNotFoundException ignored) {}
            }
        }
        u.show(new AlertDialog.Builder(this).setTitle("Open Stremio")
            .setMessage("Install Stremio for Android, then choose an external player in its playback settings. Start a video and select Drift.")
            .setPositiveButton("Get Stremio",(d,w)->{
                try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.stremio.com/downloads"))); }
                catch(ActivityNotFoundException ex){ u.toast("Visit stremio.com/downloads in your browser."); }
            }).setNegativeButton("Close",null));
    }
    private void openLink() {
        EditText input=new EditText(this);
        input.setHint("https://");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout content=u.column();
        u.pad(content,20,6);
        content.addView(input,u.lp(MATCH,54));
        AlertDialog dialog=u.show(new AlertDialog.Builder(this).setTitle("Open a video link")
            .setMessage("Paste a direct video or playlist URL, such as a TorBox file link.")
            .setView(content).setPositiveButton("Play",null).setNegativeButton("Cancel",null));
        Button play=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        play.setOnClickListener(v->{
            Uri url=Uri.parse(input.getText().toString().trim()).normalizeScheme();
            if(!Source.web(url)) { input.setError("Use a full HTTP or HTTPS link"); return; }
            dialog.dismiss();
            startActivity(Source.open(this,url,""));
        });
        input.setOnEditorActionListener((v,id,event)->{play.performClick();return true;});
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private void pickFile(){
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","application/octet-stream","application/x-matroska"}),OPEN_FILE);
        } catch(ActivityNotFoundException e){ u.toast("No file picker is installed."); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==OPEN_FILE&&result==RESULT_OK&&data!=null&&data.getData()!=null) {
            if((data.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0){
                try {getContentResolver().takePersistableUriPermission(data.getData(),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
                catch(SecurityException ignored){ /* Some providers grant only temporary access. */ }
            }
            startActivity(Source.open(this,data.getData(),""));
        }
    }
}
