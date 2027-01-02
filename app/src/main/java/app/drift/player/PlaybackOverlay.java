package app.drift.player;

import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.List;
import static app.drift.player.Ui.*;

/** Scoped to a visible video window. The service owns playback and never needs a UI tick. */
final class PlaybackOverlay {
    private final Ui u;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final FrameLayout shade;
    private final LinearLayout notice;
    private final TextView heading,status,message,skip;
    private final View progress;
    private final Runnable advance;
    private final Runnable expire,fade;
    private long deadline;
    private final Runnable tick=this::tick;
    private final Runnable hide=this::hide;
    private final Runnable delay=this::buffering;
    private boolean waiting;

    PlaybackOverlay(Ui u,FrameLayout frame,Runnable advance,Runnable playNow,Runnable cancel,Runnable skipChapter){
        this.u=u;
        this.advance=advance;
        notice=u.row();
        notice.setBackground(u.surface(0xf2102d50,22));
        u.pad(notice,18,11);
        notice.addView(u.icon(PLAY,ACCENT,18),u.lp(20,20));
        u.gap(notice,9);
        message=u.text("",15,WHITE,true);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.addView(message);
        notice.setVisibility(View.GONE);
        FrameLayout.LayoutParams place=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.CENTER);
        place.bottomMargin=u.d(118);
        frame.addView(notice,place);
        expire=()->notice.setVisibility(View.GONE);
        fade=()->notice.animate().alpha(0).setDuration(170).withEndAction(expire).start();

        skip=u.text("",14,WHITE,true);
        skip.setGravity(Gravity.CENTER);
        skip.setMinimumHeight(u.d(48));
        u.pad(skip,18,8);
        u.action(skip,PANEL,24,v->skipChapter.run());
        skip.setVisibility(View.GONE);
        place=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.END|Gravity.BOTTOM);
        place.setMarginEnd(u.d(16));
        place.bottomMargin=u.d(106);
        frame.addView(skip,place);

        shade=new FrameLayout(u.a){
            @Override protected void onMeasure(int width,int height){
                int available=MeasureSpec.getSize(width)-getPaddingLeft()-getPaddingRight();
                getChildAt(0).getLayoutParams().width=Math.min(u.d(344),Math.max(0,available));
                super.onMeasure(width,height);
            }
        };
        shade.setBackgroundColor(0x99020916);
        shade.setClickable(true);
        shade.setVisibility(View.GONE);
        u.pad(shade,16,8);
        frame.addView(shade,new FrameLayout.LayoutParams(MATCH,MATCH));
        LinearLayout card=u.column();
        card.setBackground(u.surface(BG,24));
        u.pad(card,22,22);
        shade.addView(card,new FrameLayout.LayoutParams(MATCH,WRAP,Gravity.CENTER));
        LinearLayout top=u.row();
        TextView label=u.text("UP NEXT",12,ACCENT,true);
        label.setLetterSpacing(.12f);
        top.addView(label,u.grow());
        status=u.text("",14,MUTED,false);
        top.addView(status);
        card.addView(top,u.lp(MATCH,WRAP));
        u.gap(card,10);
        heading=u.text("",23,WHITE,true);
        card.addView(heading);
        u.gap(card,18);
        FrameLayout track=new FrameLayout(u.a);
        track.setBackground(u.surface(LINE,4));
        progress=new View(u.a);
        progress.setBackground(u.surface(ACCENT,4));
        progress.setPivotX(0);
        track.addView(progress,new FrameLayout.LayoutParams(MATCH,MATCH));
        card.addView(track,u.lp(MATCH,4));
        u.gap(card,20);
        LinearLayout actions=u.row();
        TextView stop=u.text("Cancel",15,WHITE,true);
        stop.setMinimumHeight(u.d(50));
        stop.setGravity(Gravity.CENTER);
        u.action(stop,PANEL,28,v->cancel.run());
        actions.addView(stop,u.grow());
        u.gap(actions,10);
        actions.addView(u.button("Play now",PLAY,true,v->playNow.run()),new LinearLayout.LayoutParams(0,WRAP,1.35f));
        card.addView(actions,u.lp(MATCH,WRAP));
    }
    boolean counting(){return shade.getVisibility()==View.VISIBLE;}
    void start(Episode episode){
        if(counting())return;
        clear();
        heading.setText(u.a.getString(R.string.up_next_episode,episode.season(),episode.number()));
        shade.setVisibility(View.VISIBLE);
        deadline=SystemClock.elapsedRealtime()+10_000;
        tick();
    }
    private void tick(){
        if(!counting())return;
        long left=deadline-SystemClock.elapsedRealtime();
        if(left<=0){advance.run();return;}
        long seconds=(left+999)/1000;
        status.setText(u.a.getString(R.string.playing_soon,seconds));
        progress.setScaleX(left/10000f);
        main.postDelayed(tick,left-(seconds-1)*1000);
    }
    void clear(){
        main.removeCallbacks(tick);
        shade.setVisibility(View.GONE);
        skip.setVisibility(View.GONE);
        waiting(false);
        hide();
    }
    void waiting(boolean active){
        if(active==waiting)return;
        waiting=active;
        main.removeCallbacks(delay);
        if(active)main.postDelayed(delay,1800);
        else if("Buffering…".contentEquals(message.getText()))hide();
    }
    private void buffering(){if(waiting&&!counting())show("Buffering…",false);}
    void show(String label,boolean touch){
        if(counting()||touch&&!Settings.enabled(u.a,Settings.TOUCH))return;
        hide();
        message.setText(label);
        notice.setVisibility(View.VISIBLE);
        notice.setAlpha(0);
        notice.setTranslationY(u.d(5));
        notice.animate().alpha(1).translationY(0).setDuration(120).start();
        if(touch)notice.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        main.postDelayed(fade,touch?850:2100);
    }
    private void hide(){
        main.removeCallbacks(fade);
        notice.animate().cancel();
        notice.setVisibility(View.GONE);
    }
    void skip(ChapterIndex.Cue cue){
        if(cue!=null)skip.setText(cue.credits()?"Skip credits":"Skip intro");
        skip.setVisibility(cue==null?View.GONE:View.VISIBLE);
    }
    // Only explicit early openings and late credits qualify. Respect the next
    // chapter boundary so a post-credit scene is still playable.
    static ChapterIndex.Cue upcoming(List<ChapterIndex.Cue> cues,long position,long duration){
        if(duration<=0||position<0||position>=duration)return null;
        for(ChapterIndex.Cue cue:cues){
            if(cue.credits()?cue.start()<duration-duration/4:cue.start()>=Math.min(900_000,duration/2))continue;
            long end=Math.min(cue.end(),duration);
            if(end>position&&end>cue.start()&&(cue.credits()||end<duration))
                return new ChapterIndex.Cue(cue.start(),end,cue.credits());
        }
        return null;
    }
}
