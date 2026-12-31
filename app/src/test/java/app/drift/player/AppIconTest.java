package app.drift.player;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import androidx.core.graphics.ColorUtils;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35})
public class AppIconTest {
    private final Application app=RuntimeEnvironment.getApplication();

    @Test public void launcherAndExternalPlayerShowTheCorrectEdition() throws Exception {
        String expected=BuildConfig.FLAVOR.equals("standard")?"Drift Player Timer":"Drift Player";
        var pm=app.getPackageManager();
        assertEquals(expected,app.getApplicationInfo().loadLabel(pm).toString());
        for(Class<?> activity:List.of(MainActivity.class,PlayerActivity.class)){
            var info=pm.getActivityInfo(new android.content.ComponentName(app,activity),0);
            assertEquals(expected,info.loadLabel(pm).toString());
        }
    }

    @Test public void themeMatchesTheBlueWaveAndHasReadableText() {
        assertEquals(Ui.BG,app.getColor(R.color.navy));
        assertEquals(Ui.WAVE,app.getColor(R.color.wave));
        assertEquals(Ui.ACCENT,app.getColor(R.color.accent));
        assertTrue(ColorUtils.calculateContrast(Ui.INK,Ui.ACCENT)>=4.5);
        for(int background:new int[]{Ui.BG,Ui.PANEL,Ui.WAVE}){
            for(int text:new int[]{Ui.WHITE,Ui.MUTED,Ui.ACCENT})
                assertTrue(ColorUtils.calculateContrast(text,background)>=4.5);
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void blueWaveHasLauncherThemedAndInAppArtwork() throws Exception {
        assertEquals(R.mipmap.drift_player_wave,app.getApplicationInfo().icon);
        AdaptiveIconDrawable launcher=(AdaptiveIconDrawable)app.getDrawable(R.mipmap.drift_player_wave);
        assertNotNull(launcher.getBackground());
        assertNotNull(launcher.getForeground());
        assertNotNull(launcher.getMonochrome());
        assertEquals(R.drawable.drift_badge,app.getApplicationInfo().logo);
        assertTrue(app.getApplicationInfo().loadLogo(app.getPackageManager()) instanceof BitmapDrawable);
        for(Class<?> activity:List.of(MainActivity.class,PlayerActivity.class)){
            var info=app.getPackageManager().getActivityInfo(new android.content.ComponentName(app,activity),0);
            assertEquals(R.mipmap.drift_player_wave,info.icon);
            assertTrue(info.loadIcon(app.getPackageManager()) instanceof AdaptiveIconDrawable);
        }

        Bitmap preview=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
        launcher.setBounds(0,0,192,192);
        launcher.draw(new Canvas(preview));
        assertEquals(255,android.graphics.Color.alpha(preview.getPixel(96,96)));
        File output=new File("build/reports/"+BuildConfig.FLAVOR+"-launcher-"+android.os.Build.VERSION.SDK_INT+".png");
        output.getParentFile().mkdirs();
        try(FileOutputStream file=new FileOutputStream(output)){
            assertTrue(preview.compress(Bitmap.CompressFormat.PNG,100,file));
        }
    }
}
