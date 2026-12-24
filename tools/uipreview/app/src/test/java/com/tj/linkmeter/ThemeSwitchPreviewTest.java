package com.tj.linkmeter;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.lang.reflect.Constructor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

/**
 * Round 70: Android 10 switches its dark theme together with Battery saver, and rebuilds a screen that does not say it can live with that:
 * the Run app window closed and the app went back to its first tab. Robolectric decides from the app's own manifest, as Android does.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = ThemeSwitchPreviewTest.LIGHT)
public class ThemeSwitchPreviewTest {
    /** The tablet with Android's dark theme off and on. Always written out: a "+night" rounds the screen's size again, one point less. */
    static final String LIGHT = "w565dp-h916dp-port-notnight-170dpi";
    static final String DARK = "w565dp-h916dp-port-night-170dpi";

    /** Battery saver (or the dark theme) goes on or off while the app is open. The main screen that is there afterwards. */
    private static MainActivity dark(boolean on) throws Exception {
        Configuration c = new Configuration(PreviewTest.lastTablet.get().getResources().getConfiguration());
        c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (on ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        PreviewTest.lastTablet.configurationChange(c);
        PreviewTest.settle();
        MainActivity a = PreviewTest.lastTablet.get();
        HoldAwakePreviewTest.check((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == (on ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO), "setup: Android's dark theme is " + (on ? "on" : "off"));
        return a;
    }

    private static MainActivity open(String tab) throws Exception {
        PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.status = PreviewTest.Pretend.status(true, true);
        p.install();
        MainActivity a = PreviewTest.tablet();
        PreviewTest.settle();
        a.openTab(tab);
        PreviewTest.settle();
        return a;
    }

    @Test
    public void theTabStaysOnShow() throws Exception {
        MainActivity a = open(Tab.FILES);
        MainActivity b = dark(true);
        HoldAwakePreviewTest.check(Tab.FILES.equals(b.shownTitle()), "Battery saver on: the tab on show was Files and is " + b.shownTitle());
        HoldAwakePreviewTest.check(b == a && !a.isDestroyed(), "and it is the same screen, not a new one");
        b = dark(false);
        HoldAwakePreviewTest.check(b == a && Tab.FILES.equals(b.shownTitle()), "the charger is plugged in, Battery saver off: still the same");
    }

    @Test
    public void aRunAppWindowStaysOpen() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        Cfg.setStr(a, "host", "127.0.0.1");
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
        c.setAccessible(true);
        Object app = c.newInstance(a, "com.example.app", "Example");
        HoldAwakePreviewTest.run(app, "show", new Class<?>[0]);
        PreviewTest.settle();
        Dialog d = (Dialog) HoldAwakePreviewTest.get(app, "dlg");
        HoldAwakePreviewTest.check(d.isShowing() && (Boolean) HoldAwakePreviewTest.get(app, "open"), "setup: the phone's app is open");
        for (boolean on : new boolean[] {true, false}) {
            dark(on);
            HoldAwakePreviewTest.check(d.isShowing() && (Boolean) HoldAwakePreviewTest.get(app, "open"),
                    "Battery saver " + (on ? "on" : "off") + ": the phone's app is still open");
            HoldAwakePreviewTest.check(HoldAwakePreviewTest.kept(d.getWindow()), "and still holds the tablet awake");
        }
        d.dismiss();
        Cfg.setStr(a, "host", "");
        PreviewTest.settle();
    }

    private static int[] picture(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return px;
    }

    private static int different(int[] a, int[] b) {
        int n = Math.abs(a.length - b.length);
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            n += a[i] == b[i] ? 0 : 1;
        }
        return n;
    }

    /** The tab and a question on top of it; also kept as files, to look at when they differ. */
    private static int[][] pictures(MainActivity a, String name) throws Exception {
        PreviewTest.settle();
        View v = a.getWindow().getDecorView();
        int[] tab = picture(v);
        PreviewTest.save(v, name);
        FileDialogs.prompt(a, "Rename", "photo.jpg", "Rename", true, s -> { });
        PreviewTest.settle();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        int[] question = picture(d.getWindow().getDecorView());
        PreviewTest.save(d.getWindow().getDecorView(), name + "-question");
        d.dismiss();
        return new int[][] {tab, question};
    }

    /** The same tab, built while the dark theme is on, and given as long as {@link #dark} gives the other one. */
    private static int[][] built(String tab, String name) throws Exception {
        MainActivity a = open(tab);
        PreviewTest.settle();
        return pictures(a, name);
    }

    /** What a rebuild would have been good for: nothing. A screen that lived through the switch looks exactly like one built after it. */
    @Test
    public void itLooksLikeAScreenBuiltInTheDark() throws Exception {
        int compared = 0;
        String bad = "";
        for (String tab : new String[] {Tab.HOME, Tab.SPEED, Tab.SIGNAL, Tab.PHONE, Tab.FILES, Tab.SETTINGS}) {
            RuntimeEnvironment.setQualifiers(LIGHT);
            open(tab);
            int[][] lived = pictures(dark(true), "theme-" + tab + "-lived");
            RuntimeEnvironment.setQualifiers(DARK);
            int[][] built = built(tab, "theme-" + tab + "-built");
            int[][] again = built(tab, "theme-" + tab + "-again"); // the measure: a tab that never looks the same twice says nothing
            for (int i = 0; i < 2; i++) {
                String what = tab + (i == 0 ? "" : ", a question on top");
                int apart = different(built[i], again[i]);
                int n = different(lived[i], built[i]);
                System.out.println((apart != 0 ? "not compared, it never looks the same twice (" + apart + " points): " : n == 0 ? "ok: same picture: " : "DIFFERENT, " + n + " points: ") + what);
                compared += apart == 0 ? 1 : 0;
                bad += apart == 0 && n != 0 ? " " + what : "";
            }
        }
        HoldAwakePreviewTest.check(bad.isEmpty(), "no picture differs from one built in the dark:" + bad);
        HoldAwakePreviewTest.check(compared >= 8, "enough pictures compared: " + compared);
    }
}
