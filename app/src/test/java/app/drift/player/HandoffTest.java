package app.drift.player;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.view.View;
import android.widget.Switch;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.File;
import java.io.FileOutputStream;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="w390dp-h840dp-xhdpi")
public class HandoffTest {
    private final Context context=RuntimeEnvironment.getApplication();

    @Test public void externalPlayerReceivesStreamAndResumePosition() {
        Uri uri=Uri.parse("https://example.org/stream?token=example-secret");
        Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/*")
                .putExtra("title","Episode 1").putExtra("position",15000);
        assertTrue(context.getPackageManager().queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)
                .stream().anyMatch(info->info.activityInfo.name.equals(PlayerActivity.class.getName())));
        Source source=Source.read(context,intent);
        assertEquals(15000L,source.position);
        assertEquals("Episode 1",source.title);
        assertEquals(uri,source.item("example").requestMetadata.mediaUri);
        assertEquals(uri,source.item("example").localConfiguration.uri);
    }

    @Test public void browserLinksAreRestrictedToMedia() {
        Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.org/"));
        assertFalse(context.getPackageManager().queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)
                .stream().anyMatch(info->info.activityInfo.name.equals(PlayerActivity.class.getName())));
    }

    @Test public void sharedLinksHideTokensAndRejectNonVideoSources() {
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT,"https://example.org/Pilot.mp4?secret=foo");
        assertEquals("Pilot.mp4",Source.read(context,share).title);
        for(String url:new String[]{"file:///data/private","javascript:alert(1)","https://","https://user:pass@example.org/x","text"}) {
            assertNull(Source.read(context,share.putExtra(Intent.EXTRA_TEXT,url)));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void homeRendersAndPlaybackPreferencesPersist() throws Exception {
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE,true);
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity screen=activity.get();
            View root=screen.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(780,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1680,View.MeasureSpec.EXACTLY));
            root.layout(0,0,780,1680);
            Bitmap result=Bitmap.createBitmap(780,1680,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(result));
            File output=new File("build/reports/"+BuildConfig.FLAVOR+"-home.png");
            output.getParentFile().mkdirs();
            try(FileOutputStream file=new FileOutputStream(output)) {result.compress(Bitmap.CompressFormat.PNG,100,file);}
            assertTrue(findSwitches(root).isEmpty());
            screen.findViewById(R.id.open_settings).performClick();
            assertEquals(SettingsActivity.class.getName(),shadowOf(screen).getNextStartedActivity().getComponent().getClassName());
        }
        try(var settings=Robolectric.buildActivity(SettingsActivity.class).setup()){
            SettingsActivity screen=settings.get();
            View root=screen.getWindow().getDecorView();
            assertEquals(8,findSwitches(root).size());
            assertTrue(Settings.enabled(screen,Settings.COUNTDOWN));
            assertTrue(Settings.enabled(screen,Settings.TOUCH));
            assertFalse(Settings.enabled(screen,Settings.SAVER));
            assertFalse(Settings.enabled(screen,Settings.PACKS));
            assertTrue(Settings.enabled(screen,Settings.BACKGROUND));
            assertTrue(Settings.enabled(screen,Settings.PIP));
            assertTrue(Settings.enabled(screen,Settings.MIX));
            assertTrue(Settings.enabled(screen,Settings.NEXT));
            for(View v:findSwitches(root)) {
                if("Play during calls".contentEquals(v.getContentDescription())) v.performClick();
            }
            assertFalse(Settings.enabled(screen,Settings.MIX));
            assertTrue(Settings.enabled(screen,Settings.NEXT));
        }
    }
    private java.util.List<View> findSwitches(View v) {
        java.util.ArrayList<View> result=new java.util.ArrayList<>();
        if(v instanceof Switch) result.add(v);
        if(v instanceof android.view.ViewGroup g)
            for(int i=0;i<g.getChildCount();i++) result.addAll(findSwitches(g.getChildAt(i)));
        return result;
    }
}
