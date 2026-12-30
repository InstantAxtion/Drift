package app.drift.player;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;

import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import static app.drift.player.Ui.*;

public final class MainActivity extends Activity {
    private Ui u;
    private TextView timerStatus;
    private IntervalTimer timer;
    private final Runnable updateTimer=new Runnable() {
        @Override public void run() {
            timerStatus.setText(timer.active()?(timer.paused()?"Paused  ·  ":"Next alert  ·  ")+IntervalTimer.clock(timer.remaining()):"Repeats every 12 minutes");
            timerStatus.postDelayed(this,750);
        }
    };
    private static final int OPEN_FILE=10;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        u=new Ui(this);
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
        LinearLayout downloads=u.row();
        u.pad(downloads,14,12);
        downloads.addView(u.icon(DOWNLOAD,LILAC,19),u.lp(20,20));
        u.gap(downloads,8);
        downloads.addView(u.text("Downloads",14,WHITE,true));
        u.action(downloads,PANEL,28,v->startActivity(new Intent(this,DownloadsActivity.class)));
        top.addView(downloads,u.lp(WRAP,48));
        page.addView(top,u.lp(MATCH,58));
        u.gap(page,20);
        hero(page);
        u.gap(page,13);
        LinearLayout files=u.row();
        files.addView(u.button("Open link",LINK,false,v->openLink()),u.grow());
        u.gap(files,12);
        files.addView(u.button("Open file",FILE,false,v->pickFile()),u.grow());
        page.addView(files,u.lp(MATCH,WRAP));
        u.gap(page,13);
        timer=new IntervalTimer(this);
        LinearLayout timerRow=u.row();
        u.pad(timerRow,17,14);
        timerRow.addView(u.icon(TimerControls.TIMER,LILAC,25),u.lp(26,30));
        u.gap(timerRow,15);
        LinearLayout timerTitle=u.column();
        timerTitle.addView(u.text("Timer only",17,WHITE,true));
        u.gap(timerTitle,4);
        timerStatus=u.text("",13,MUTED,false);
        timerTitle.addView(timerStatus);
        timerRow.addView(timerTitle,u.grow());
        timerRow.addView(u.icon(RIGHT,LILAC,20),u.lp(24,24));
        u.action(timerRow,PANEL,17,v->startActivity(new Intent(this,TimerActivity.class)));
        page.addView(timerRow,u.lp(MATCH,WRAP));
        u.gap(page,11);
        LinearLayout heading=u.row();
        heading.addView(u.text("Playback",20,WHITE,true),u.grow());
        heading.addView(u.tool("Playback help",INFO,v->help()),u.lp(48,48));
        page.addView(heading,u.lp(MATCH,54));
        u.gap(page,5);
        LinearLayout options=u.column();
        options.setBackground(u.surface(PANEL,21));
        option(options,MOON,"Screen-off playback","Keep listening when locked",Settings.BACKGROUND,true);
        line(options);
        boolean pip=getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        option(options,PIP,"Picture-in-picture",pip?"Float video when you go Home":"Unavailable on this device",Settings.PIP,pip);
        line(options);
        option(options,CALL,"Play during calls","Android may mute the audio",Settings.MIX,true);
        page.addView(options,u.lp(MATCH,WRAP));
        u.gap(page,15);
        LinearLayout update=u.row();
        u.pad(update,14,12);
        update.addView(u.icon("M20 11A8 8 0 1 0 19 16M20 5V11H14",LILAC,20),u.lp(25,25));
        u.gap(update,10);
        update.addView(u.text("Check for updates",15,LILAC,true),u.grow());
        update.addView(u.text("v2.0",14,MUTED,false));
        u.gap(update,9);
        update.addView(u.icon(OUT,MUTED,17),u.lp(20,20));
        u.action(update,Color.TRANSPARENT,16,v->{
            try {startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/InstantAxtion/Drift/releases/latest")));}
            catch(ActivityNotFoundException e){u.toast("Open github.com/InstantAxtion/Drift/releases/latest in a browser.");}
        });
        page.addView(update,u.lp(MATCH,WRAP));
    }
    @Override protected void onStart(){
        super.onStart();
        updateTimer.run();
    }
    @Override protected void onStop(){
        timerStatus.removeCallbacks(updateTimer);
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
        LinearLayout body=u.column();
        body.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(body,21,24);
        TextView headline=u.text("Player + timer",25,WHITE,true);
        headline.setLetterSpacing(-.027f);
        headline.setTypeface(Typeface.DEFAULT_BOLD);
        body.addView(headline);
        u.gap(body,9);
        TextView lead=u.text("Choose Drift in Stremio.\nThe timer is optional.",14,0xffe2deef,false);
        lead.setLineSpacing(0,1.24f);
        body.addView(lead);
        u.gap(body,18);
        body.addView(u.button("Open Stremio",OUT,true,v->launchStremio()),u.lp(WRAP,WRAP));
        card.setMinimumHeight(u.d(218));
        card.addView(body,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.CENTER_VERTICAL));
        page.addView(card,u.lp(MATCH,WRAP));
    }
    private void line(LinearLayout parent) {
        View line=new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH,1);
        p.setMarginStart(u.d(59)); p.setMarginEnd(u.d(18));
        parent.addView(line,p);
    }
    private void option(LinearLayout parent,String icon,String title,String label,String key,boolean available) {
        LinearLayout row=u.row();
        row.setMinimumHeight(u.d(80));
        u.pad(row,17,16);
        row.addView(u.icon(icon,LILAC,23),u.lp(26,30));
        u.gap(row,15);
        LinearLayout copy=u.column();
        copy.addView(u.text(title,16,WHITE,true));
        u.gap(copy,5);
        copy.addView(u.text(label,13,MUTED,false));
        row.addView(copy,u.grow());
        u.gap(row,6);
        Switch toggle=new Switch(this) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float center=getHeight()/2f;
                float mid=getWidth()/2f;
                float radius=u.d(13);
                paint.setColor(isChecked()?LILAC:0xff555466);
                canvas.drawRoundRect(mid-u.d(22),center-radius,mid+u.d(22),center+radius,radius,radius,paint);
                paint.setColor(isChecked()?INK:0xffe5e5ee);
                boolean right=isChecked()!=(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL);
                canvas.drawCircle(mid+(right?1:-1)*u.d(9),center,u.d(10),paint);
            }
        };
        toggle.setChecked(available&&Settings.enabled(this,key));
        toggle.setEnabled(available);
        toggle.setContentDescription(title);
        toggle.setOnCheckedChangeListener((button,checked)->Settings.preferences(this).edit().putBoolean(key,checked).apply());
        row.addView(toggle,u.lp(48,48));
        if(available) u.action(row,Color.TRANSPARENT,20,v->toggle.toggle());
        parent.addView(row,u.lp(MATCH,WRAP));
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
            startActivity(Source.open(this,data.getData(),""));
        }
    }
    private void help() {
        u.info("Playing with Drift","In Stremio, select an external player in the playback settings, or use the external player icon while watching. Choose Drift when Android asks.\n\nTap Timer off in the player to start a repeating 12-minute alert. You can also start it from Timer only and stop it in notifications.\n\nGo Home for a floating player. Lock your phone to keep listening. Back closes the video.\n\nPlay during calls lets audio mix with other apps. Your device or call app can still mute media.\n\nTo watch offline, tap the download arrow during playback. Direct video files can be saved. Live streams and playlists need a connection.");
    }
}
