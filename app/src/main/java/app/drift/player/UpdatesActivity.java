package app.drift.player;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;

import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import static app.drift.player.Ui.*;

public final class UpdatesActivity extends Activity {
    private static WeakReference<UpdatesActivity> visible=new WeakReference<>(null);
    private static final String REFRESH="M20 11A8 8 0 1 0 19 16M20 5V11H14";
    private static final String SHIELD="M12 3L20 6V11C20 16 16 20 12 22C8 20 4 16 4 11V6ZM8 12L11 15L16 9";
    private final SharedPreferences.OnSharedPreferenceChangeListener observer=(prefs,key)->{
        if("status".equals(key)||"session".equals(key))render();
    };
    private Ui u;
    private boolean waitingForPermission;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        u=new Ui(this);
        waitingForPermission=state!=null&&state.getBoolean("waiting");
        render();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("waiting",waitingForPermission);
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume(){
        super.onResume();
        visible=new WeakReference<>(this);
        Updates.prefs(this).registerOnSharedPreferenceChangeListener(observer);
        if(waitingForPermission){
            waitingForPermission=false;
            if(getPackageManager().canRequestPackageInstalls()&&Updates.ready(this))Updates.installReady(this);
        }
        render();
    }
    @Override protected void onPause(){
        if(visible.get()==this)visible.clear();
        Updates.prefs(this).unregisterOnSharedPreferenceChangeListener(observer);
        super.onPause();
    }
    static void refresh(){
        UpdatesActivity screen=visible.get();
        if(screen!=null)screen.render();
    }
    static boolean requestApproval(){
        UpdatesActivity screen=visible.get();
        return screen!=null&&InstallResult.approve();
    }
    private void render(){
        boolean connected=Updates.connected(this);
        boolean busy=Updates.busy();
        SharedPreferences prefs=Updates.prefs(this);
        LinearLayout page=u.screen();
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,6);
        header.addView(u.text("Updates",25,WHITE,true),u.grow());
        header.addView(u.text("Drift "+BuildConfig.VERSION_NAME,14,MUTED,false));
        page.addView(header,u.lp(MATCH,58));
        u.gap(page,18);
        LinearLayout card=u.column();
        u.pad(card,18,18);
        card.setBackground(u.surface(PANEL,22));
        LinearLayout title=u.row();
        title.addView(u.icon(connected?REFRESH:SHIELD,LILAC,24),u.lp(25,30));
        u.gap(title,10);
        title.addView(u.text("Automatic updates",18,WHITE,true),u.grow());
        if(connected){
            Switch toggle=u.toggle();
            toggle.setContentDescription("Automatic updates");
            toggle.setChecked(Updates.automatic(this));
            toggle.setEnabled(!busy);
            toggle.setOnCheckedChangeListener((button,on)->{Updates.automatic(this,on);render();});
            title.addView(toggle,u.lp(48,48));
        }
        card.addView(title,u.lp(MATCH,WRAP));
        u.gap(card,10);
        String detail=connected&&!Updates.automatic(this)?"Automatic checks are off. You can still check for updates here."
                :"Drift checks about every 12 hours and downloads verified updates. Android may ask you to approve installation.";
        card.addView(u.text(detail,15,MUTED,false));
        page.addView(card,u.lp(MATCH,WRAP));
        String status=prefs.getString("status","");
        if(!status.isEmpty()){
            u.gap(page,16);
            page.addView(u.text(status,15,LILAC,true));
        }
        if(busy){
            u.gap(page,16);
            ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            progress.setIndeterminate(true);
            page.addView(progress,u.lp(MATCH,8));
            return;
        }
        if(!connected){
            u.gap(page,24);
            page.addView(u.text("Connect your private repository",18,WHITE,true));
            u.gap(page,8);
            page.addView(u.text("Create a fine-grained GitHub token for InstantAxtion/Drift only. Set Contents to Read-only. Paste it here once and Drift will encrypt it on this phone.",15,MUTED,false));
            u.gap(page,14);
            page.addView(u.button("Create GitHub token",OUT,false,v->tokenSetup()),u.lp(MATCH,WRAP));
            u.gap(page,14);
            EditText token=new EditText(this);
            token.setSingleLine(true);
            token.setHint("Fine-grained token");
            token.setHintTextColor(MUTED);
            token.setTextColor(WHITE);
            token.setTextSize(16);
            token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            token.setSaveEnabled(false);
            page.addView(token,u.lp(MATCH,54));
            u.gap(page,14);
            page.addView(u.button("Enable automatic updates",RIGHT,true,v->{
                String access=token.getText().toString().trim();
                if(!access.matches("github_pat_[A-Za-z0-9_]{20,240}")){
                    token.setError("Use a fine-grained GitHub token.");
                    return;
                }
                token.setText("");
                Updates.check(this,access,false,null);
                render();
            }),u.lp(MATCH,WRAP));
            return;
        }
        boolean allowed=getPackageManager().canRequestPackageInstalls();
        long checked=prefs.getLong("checked",0);
        if(checked>0){
            u.gap(page,6);
            page.addView(u.text("Last check  ·  "+java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(new java.util.Date(checked)),14,MUTED,false));
        }
        if(!allowed){
            u.gap(page,20);
            page.addView(u.text("Turn on “Allow from this source” for Drift in Android settings.",15,WHITE,false));
            u.gap(page,10);
            page.addView(u.button("Allow installs",SHIELD,true,v->allowInstalls()),u.lp(MATCH,WRAP));
        }
        u.gap(page,12);
        if(Updates.ready(this)&&allowed){
            String label=InstallResult.needsConfirmation()?"Confirm update":"Install Drift "+prefs.getString("ready","");
            page.addView(u.button(label,DOWNLOAD,true,v->{
                if(!InstallResult.approve())Updates.installReady(this);
                render();
            }),u.lp(MATCH,WRAP));
        } else {
            page.addView(u.button("Check now",REFRESH,allowed,v->{
                Updates.check(this,null,false,null);
                render();
            }),u.lp(MATCH,WRAP));
        }
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            u.gap(page,12);
            page.addView(u.button("Allow update notices",INFO,false,v->
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},23)),u.lp(MATCH,WRAP));
        }
        u.gap(page,24);
        page.addView(u.text("Connected to InstantAxtion/Drift",14,MUTED,false));
        u.gap(page,8);
        TextView disconnect=u.text("Disconnect GitHub",15,LILAC,true);
        u.pad(disconnect,0,14);
        u.action(disconnect,android.graphics.Color.TRANSPARENT,8,v->
                u.show(new AlertDialog.Builder(this).setTitle("Disconnect GitHub?")
                        .setMessage("Remove the token from this phone and stop automatic updates. You can reconnect with a new token.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Disconnect",(d,w)->{
                            Updates.disconnect(this);
                            render();
                        })));
        page.addView(disconnect);
    }
    private void allowInstalls(){
        try {
            waitingForPermission=true;
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
        } catch(ActivityNotFoundException e){u.toast("Open Android settings and allow Drift to install apps.");}
    }
    private void tokenSetup(){
        // This is only account setup. Update checks and downloads always run inside Drift.
        Uri setup=Uri.parse("https://github.com/settings/personal-access-tokens/new").buildUpon()
                .appendQueryParameter("name","Drift updates").appendQueryParameter("target_name","InstantAxtion")
                .appendQueryParameter("contents","read").build();
        try {startActivity(new Intent(Intent.ACTION_VIEW,setup));}
        catch(ActivityNotFoundException e){u.toast("Create a fine-grained token in GitHub developer settings.");}
    }
}
