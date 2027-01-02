package app.drift.player;

import android.app.Activity;
import android.graphics.*;
import android.view.View;
import android.widget.FrameLayout;
import java.io.FileOutputStream;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="w390dp-h840dp-xhdpi")
public class PlaybackOverlayTest {
    @Test public void skipsRespectBoundariesAndKeepPostCreditsScene(){
        var intro=new ChapterIndex.Cue(9000,12000,false);
        var credits=new ChapterIndex.Cue(58000,59000,true);
        var cues=List.of(intro,credits);
        assertEquals(intro,PlaybackOverlay.upcoming(cues,0,60000));
        assertEquals(credits,PlaybackOverlay.upcoming(cues,12000,60000));
        assertNull(PlaybackOverlay.upcoming(cues,59000,60000));
        assertNull(PlaybackOverlay.upcoming(cues,0,-1));
        assertNull(PlaybackOverlay.upcoming(List.of(new ChapterIndex.Cue(3,100,true),
                new ChapterIndex.Cue(49000,53000,false)),0,60000));
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void countdownFitsInPortraitAndLandscape()throws Exception{
        try(var screen=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=screen.get();
            FrameLayout root=new FrameLayout(activity);
            // Measure the root independently of the host Activity's portrait clip.
            root.setBackgroundColor(0xff183d67);
            var overlay=new PlaybackOverlay(new Ui(activity),root,()->fail(),()->fail(),()->fail(),()->fail());
            overlay.start(Episode.parse("North Shore S01E05"));
            for(int width:new int[]{640,1600}){
                int height=width==640?1300:640;
                for(int i=0;i<2;i++){
                    root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                    root.layout(0,0,width,height);
                }
                var buttons=new ArrayList<View>();
                root.findViewsWithText(buttons,"Play now",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                assertEquals(1,buttons.size());
                var button=buttons.get(0);
                Rect bounds=new Rect();
                assertTrue(button.getGlobalVisibleRect(bounds));
                assertEquals(button.getHeight(),bounds.height());
                assertEquals(button.getWidth(),bounds.width());
                Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(image));
                try(var out=new FileOutputStream("build/reports/"+BuildConfig.FLAVOR+"-next-"+width+".png")){
                    assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
                }
            }
            overlay.clear();
            assertFalse(overlay.counting());
        }
    }
    @Test public void disablingTouchFeedbackLeavesResumeConfirmationsAvailable(){
        try(var screen=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=screen.get();
            FrameLayout root=new FrameLayout(activity);
            var overlay=new PlaybackOverlay(new Ui(activity),root,()->fail(),()->fail(),()->fail(),()->fail());
            Settings.preferences(activity).edit().putBoolean(Settings.TOUCH,false).apply();
            overlay.show("Paused",true);
            assertEquals(View.GONE,root.getChildAt(0).getVisibility());
            overlay.show("Resumed at 24:36",false);
            assertEquals(View.VISIBLE,root.getChildAt(0).getVisibility());
            overlay.clear();
            assertEquals(View.GONE,root.getChildAt(0).getVisibility());
        }
    }
}
