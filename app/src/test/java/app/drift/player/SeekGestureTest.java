package app.drift.player;

import android.view.MotionEvent;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.TimeBar;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="mdpi")
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class SeekGestureTest {
    private DefaultTimeBar bar;
    private int starts,commits;
    private long target;

    @Before public void setUp() {
        bar=new DefaultTimeBar(RuntimeEnvironment.getApplication(),null);
        bar.setDuration(3_600_000);
        bar.setPosition(60_000);
        bar.layout(0,0,400,30);
        bar.setOnTouchListener(new SeekGesture(bar));
        bar.addListener(new TimeBar.OnScrubListener() {
            @Override public void onScrubStart(TimeBar timeBar,long position) {starts++;}
            @Override public void onScrubMove(TimeBar timeBar,long position) {}
            @Override public void onScrubStop(TimeBar timeBar,long position,boolean canceled) {
                if(!canceled) {commits++;target=position;}
            }
        });
    }

    private void touch(int action,int x,int y) {
        MotionEvent e=MotionEvent.obtain(100,110,action,x,y,0);
        try {bar.dispatchTouchEvent(e);}finally{e.recycle();}
    }
    @Test public void tapsAndVerticalSwipesNeverStartAScrub() {
        touch(MotionEvent.ACTION_DOWN,200,15);
        touch(MotionEvent.ACTION_UP,200,15);
        touch(MotionEvent.ACTION_DOWN,200,15);
        touch(MotionEvent.ACTION_MOVE,201,13);
        touch(MotionEvent.ACTION_MOVE,212,-35);
        touch(MotionEvent.ACTION_MOVE,300,-45);
        touch(MotionEvent.ACTION_UP,301,-50);
        assertEquals(0,starts);
        assertEquals(0,commits);
    }
    @Test public void canceledOrUpwardDragNeverSeeks(){
        touch(MotionEvent.ACTION_DOWN,200,15);
        touch(MotionEvent.ACTION_MOVE,225,13);
        touch(MotionEvent.ACTION_CANCEL,225,13);
        touch(MotionEvent.ACTION_DOWN,200,15);
        touch(MotionEvent.ACTION_MOVE,225,15);
        touch(MotionEvent.ACTION_MOVE,228,-80);
        touch(MotionEvent.ACTION_UP,230,-150);
        assertEquals(2,starts);
        assertEquals(0,commits);
    }
    @Test public void horizontalDragCommitsExactlyOnceOnRelease() {
        touch(MotionEvent.ACTION_DOWN,20,15);
        touch(MotionEvent.ACTION_MOVE,110,16);
        touch(MotionEvent.ACTION_MOVE,200,16);
        assertEquals(0,commits);
        touch(MotionEvent.ACTION_UP,200,16);
        assertEquals(1,starts);
        assertEquals(1,commits);
        assertEquals(1_800_000,target,10000);
    }
}
