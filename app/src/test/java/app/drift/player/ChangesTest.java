package app.drift.player;

import android.app.*;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.*;
import android.widget.*;
import java.io.FileOutputStream;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35},qualifiers="w390dp-h840dp-xhdpi")
public class ChangesTest {
    private final Application app=RuntimeEnvironment.getApplication();

    @Test public void notesMatchInstalledVersionAndEdition() throws Exception {
        ReleaseNote[] notes=Edition.changes();
        assertEquals("Add notes for this release",BuildConfig.VERSION_NAME,notes[0].version());
        boolean timer=BuildConfig.FLAVOR.equals("standard");
        assertEquals(timer?"1.0":"2.10",notes[notes.length-1].version());
        for(int i=0;i<notes.length;i++){
            ReleaseNote note=notes[i];
            if(i>0)assertTrue(UpdateFeed.compare(notes[i-1].version(),note.version())>0);
            assertFalse(note.title().trim().isEmpty());
            assertFalse(note.description().trim().isEmpty());
            if(!timer)assertFalse(note.toString().toLowerCase(Locale.ROOT)
                    .matches(".*(timer|check-in|discord|countdown).*"));
        }
        assertEquals(timer,Arrays.stream(notes).anyMatch(n->n.version().equals("2.16")));
    }

    private View find(Activity activity,String label){
        ArrayList<View> found=new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(found,label,
                View.FIND_VIEWS_WITH_TEXT|View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertFalse(label,found.isEmpty());
        return found.get(0);
    }

    private void tap(Activity activity,String label){
        View v=find(activity,label);
        while(!v.isClickable())v=(View)v.getParent();
        assertTrue(v.performClick());
    }

    @Test public void settingsOpensOfflineHistoryAndKeepsUpdateChecksSeparate(){
        assertFalse(Updates.connected(app));
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup()){
            tap(settings.get(),"What’s changed");
            Intent next=shadowOf(settings.get()).getNextStartedActivity();
            assertEquals(ChangesActivity.class.getName(),next.getComponent().getClassName());
            try(var history=Robolectric.buildActivity(ChangesActivity.class,next).setup()){
                var screen=history.get();
                find(screen,app.getString(R.string.app_name));
                find(screen,"Version "+BuildConfig.VERSION_NAME);
                find(screen,"Installed");
                find(screen,"Previous versions");
                for(ReleaseNote note:Edition.changes()){
                    find(screen,note.title());
                    find(screen,note.description());
                }
                assertNull(shadowOf(screen).getNextStartedActivity());
                assertFalse(Updates.busy());
                assertFalse(Updates.prefs(app).contains("checked"));
                tap(screen,"Back");
                assertTrue(screen.isFinishing());
            }
            tap(settings.get(),"App updates");
            assertEquals(UpdatesActivity.class.getName(),shadowOf(settings.get())
                    .getNextStartedActivity().getComponent().getClassName());
        }
    }

    @Test @Config(sdk=33) @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void historyScrollsOnCompactAndRegularScreens() throws Exception {
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup();
            var changes=Robolectric.buildActivity(ChangesActivity.class).setup()){
            render(settings.get(),"settings",780,1680);
            render(changes.get(),"changes",780,1680);
            render(changes.get(),"changes-small",640,1200);
            ScrollView scroll=changes.get().findViewById(R.id.release_scroll);
            assertTrue(scroll.canScrollVertically(1));
            scroll.scrollTo(0,scroll.getChildAt(0).getHeight());
            assertTrue(scroll.getScrollY()>0);
            assertFalse(scroll.canScrollVertically(1));
        }
    }

    @Test @Config(sdk=33) @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void torBoxSetupIsOptionalAndDisconnectLeavesPlaybackSettingsAlone() throws Exception {
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup()){
            tap(settings.get(),"TorBox autoplay");
            Intent open=shadowOf(settings.get()).getNextStartedActivity();
            assertEquals(TorBoxActivity.class.getName(),open.getComponent().getClassName());
            try(var page=Robolectric.buildActivity(TorBoxActivity.class,open).setup()){
                assertFalse(TorBoxApi.connected(app));
                assertNull(shadowOf(page.get()).getNextStartedActivity());
                find(page.get(),"Connect TorBox");
                render(page.get(),"torbox",780,1680);
                render(page.get(),"torbox-small",640,1200);
            }
            Settings.preferences(app).edit().putString(TorBoxApi.ACCESS,"mock-ciphertext").apply();
            try(var page=Robolectric.buildActivity(TorBoxActivity.class,open).setup()){
                find(page.get(),"TorBox connected");
                tap(page.get(),"Disconnect TorBox");
                assertFalse(TorBoxApi.connected(app));
                assertTrue(Settings.enabled(app,Settings.NEXT));
                assertTrue(Settings.enabled(app,Settings.BACKGROUND));
                assertFalse(Updates.busy());
            }
        }
    }

    private void render(Activity activity,String name,int width,int height) throws Exception {
        View root=activity.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        root.layout(0,0,width,height);
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        try(var out=new FileOutputStream("build/reports/"+BuildConfig.FLAVOR+"-"+name+".png")){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
        }
    }
}
