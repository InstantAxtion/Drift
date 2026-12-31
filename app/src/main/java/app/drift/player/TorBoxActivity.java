package app.drift.player;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import static app.drift.player.Ui.*;

public final class TorBoxActivity extends Activity {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Ui u;
    private Pending pending;
    private LinearLayout body;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        u=new Ui(this);
        LinearLayout page=u.screen();
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,6);
        header.addView(u.text("TorBox autoplay",24,WHITE,true),u.grow());
        page.addView(header,u.lp(MATCH,58));
        u.gap(page,20);
        body=u.column();
        page.addView(body,u.lp(MATCH,WRAP));
        pending=(Pending)getLastNonConfigurationInstance();
        if(pending==null)pending=new Pending();
        pending.screen=this;
        render();
    }
    @Override public Object onRetainNonConfigurationInstance(){return pending;}
    @Override protected void onResume(){
        super.onResume();
        pending.visible=true;
        pending.resume();
    }
    @Override protected void onPause(){
        pending.visible=false;
        pending.handler.removeCallbacks(pending.poll);
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(pending.screen==this)pending.screen=null;
        if(!isChangingConfigurations())pending.cancel();
        super.onDestroy();
    }
    private void verify(){
        if(pending.login==null)return;
        try {startActivity(new Intent(Intent.ACTION_VIEW,pending.login.page).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(ActivityNotFoundException|SecurityException missing){u.toast("Open tor.box/link and enter the code.");}
    }
    private void render(){
        boolean connected=TorBoxApi.connected(this);
        body.removeAllViews();
        LinearLayout card=u.column();
        card.setBackground(u.surface(PANEL,22));
        u.pad(card,20,21);
        LinearLayout top=u.row();
        top.addView(u.icon(connected?PLAY:LINK,ACCENT,23),u.lp(25,25));
        u.gap(top,12);
        String heading=connected?"TorBox connected":pending.login==null?"Play episodes in a row":"Approve on TorBox";
        top.addView(u.text(heading,19,WHITE,true),u.grow());
        card.addView(top,u.lp(MATCH,WRAP));
        u.gap(card,14);
        String info="Choose a TorBox episode in Stremio. Drift Player queues a matching file from your library and keeps playing with the screen off.";
        if(pending.login!=null){
            info="Approve the connection in your browser, then return here. If asked, enter this code at tor.box/link within 10 minutes.";
        } else if(connected){
            if(!Settings.enabled(this,Settings.NEXT))info="Turn on Next episode in Settings to use TorBox autoplay.";
            else if(!Settings.enabled(this,Settings.BACKGROUND))info="Turn on Screen-off playback in Settings to keep listening while locked.";
            else info="Choose a TorBox episode in Stremio. When TorBox appears on the Next episode button, you can lock your phone and keep listening.";
        }
        card.addView(u.text(info,15,MUTED,false));
        if(pending.login!=null){
            u.gap(card,16);
            TextView code=u.text(pending.login.code,30,WHITE,true);
            code.setLetterSpacing(.14f);
            code.setGravity(Gravity.CENTER);
            card.addView(code,u.lp(MATCH,WRAP));
        }
        body.addView(card,u.lp(MATCH,WRAP));
        u.gap(body,18);
        if(pending.message!=null){
            body.addView(u.text(pending.message,14,ACCENT,false));
            u.gap(body,14);
        }
        if(connected){
            body.addView(u.button("Disconnect TorBox",LINK,false,v->{
                Settings.preferences(this).edit().remove(TorBoxApi.ACCESS).apply();
                worker.execute(DeviceSecret.TORBOX::clear);
                render();
            }),u.lp(MATCH,WRAP));
        } else if(pending.login!=null){
            body.addView(u.button("Open TorBox",OUT,true,v->verify()),u.lp(MATCH,WRAP));
            u.gap(body,8);
            body.addView(u.button("Cancel",BACK,false,v->{pending.cancel();render();}),u.lp(MATCH,WRAP));
        } else if(!pending.busy){
            body.addView(u.button("Connect TorBox",OUT,true,v->pending.start()),u.lp(MATCH,WRAP));
        }
        u.gap(body,25);
        body.addView(u.text("What plays next",17,WHITE,true));
        u.gap(body,8);
        body.addView(u.text("A season pack works best. Drift checks the next episode number and release. If it can’t find a safe match, it won’t pick a different stream or open Stremio while locked.",14,MUTED,false));
        u.gap(body,20);
        body.addView(u.text("Account access",17,WHITE,true));
        u.gap(body,8);
        body.addView(u.text("TorBox grants an account token. Drift encrypts it on this phone and uses it to read your library and request playback links. It never adds or deletes files. Disconnect to remove the token.",14,MUTED,false));
        u.gap(body,12);
        body.addView(u.text("Stremio can receive a watched result only for the episode it opened. Later episodes save their progress here.",14,MUTED,false));
    }

    // Only poll while the page is visible. Keep the private device code in memory
    // across configuration changes, without storing it in saved instance state.
    private static final class Pending {
        private final TorBoxApi api=new TorBoxApi();
        private final Handler handler=new Handler(Looper.getMainLooper());
        private final Runnable poll=this::resume;
        private TorBoxActivity screen;
        private TorBoxApi.Login login;
        private String message;
        private long expiry,next;
        private int generation;
        private boolean busy,visible;

        void cancel(){
            handler.removeCallbacks(poll);
            generation++;
            busy=false;
            message=null;
            login=null;
        }
        private void fail(String reason){
            cancel();
            message=reason;
            if(screen!=null)screen.render();
        }
        void start(){
            if(busy)return;
            busy=true;
            int id=++generation;
            message="Connecting to TorBox…";
            screen.render();
            worker.execute(()->{
                try {
                    TorBoxApi.Login code=api.start();
                    handler.post(()->{
                        if(generation!=id)return;
                        busy=false;
                        message=null;
                        login=code;
                        expiry=SystemClock.elapsedRealtime()+code.expiresMs;
                        next=SystemClock.elapsedRealtime()+code.intervalMs;
                        if(screen!=null){
                            screen.render();
                            if(visible)screen.verify();
                            resume();
                        }
                    });
                } catch(Exception unavailable){
                    handler.post(()->{if(id==generation)fail("Couldn’t reach TorBox. Check your connection and try again.");});
                }
            });
        }
        void resume(){
            handler.removeCallbacks(poll);
            if(!visible||login==null||busy||screen==null)return;
            long now=SystemClock.elapsedRealtime();
            if(now>=expiry){fail("This code expired. Connect again to get a new one.");return;}
            if(now<next){handler.postDelayed(poll,Math.min(next,expiry)-now);return;}
            busy=true;
            int id=generation;
            TorBoxApi.Login request=login;
            Context app=screen.getApplicationContext();
            worker.execute(()->{
                try {
                    String token=api.authorize(request);
                    String encrypted=token==null?null:DeviceSecret.TORBOX.protect(token);
                    handler.post(()->{
                        if(id!=generation)return;
                        busy=false;
                        if(encrypted==null){
                            next=SystemClock.elapsedRealtime()+request.intervalMs;
                            resume();
                        } else {
                            cancel();
                            Settings.preferences(app).edit().putString(TorBoxApi.ACCESS,encrypted).apply();
                            if(screen!=null)screen.render();
                        }
                    });
                } catch(Exception unavailable){
                    handler.post(()->{if(id==generation)fail("Couldn’t finish connecting. Start again and approve the new code.");});
                }
            });
        }
    }
}
