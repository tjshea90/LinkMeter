package com.tj.linkmeter;

import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

/**
 * Round 74: the pause of a Run app window on the tablet. By hand and by leaving, what the window says and until when, the return that goes on by itself, the
 * time that is over, and the window that comes back after Android ended LinkMeter behind another app. The phone is not here: its half was tried on a simulated one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RunAppPausePreviewTest {
    private static final Class<?>[] NONE = new Class<?>[0];

    private static void check(boolean ok, String what) {
        HoldAwakePreviewTest.check(ok, what);
    }

    private static Object get(Object o, String f) throws Exception {
        return HoldAwakePreviewTest.get(o, f);
    }

    private static void set(Object o, String f, Object v) throws Exception {
        PreviewTest.setField(o, f, v);
    }

    /** A window that shows an app: the phone said it can keep it, and the first picture came. */
    private static Object window(MainActivity a, String pkg, String label) throws Exception {
        Cfg.setStr(a, "host", "127.0.0.1");
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
        c.setAccessible(true);
        Object app = c.newInstance(a, pkg, label);
        HoldAwakePreviewTest.run(app, "show", NONE);
        PreviewTest.settle();
        playing(app);
        return app;
    }

    private static void playing(Object app) throws Exception {
        set(app, "surfaceReady", true);
        set(app, "started", true);
        set(app, "gotFrame", true);
        set(app, "phoneHolds", !(Boolean) get(app, "real"));
        HoldAwakePreviewTest.run(app, "unsay", NONE);
    }

    /** The picture stops now, as when the tablet's window goes out of sight. */
    private static void pictureStops(Object app) throws Exception {
        set(app, "stoppedAt", SystemClock.elapsedRealtime());
        set(app, "surfaceReady", false);
        set(app, "started", false);
    }

    private static void focus(Object app, boolean has) throws Exception {
        HoldAwakePreviewTest.run(app, "focus", new Class<?>[] {boolean.class}, has);
    }

    private static boolean paused(Object app) throws Exception {
        return (Boolean) get(app, "paused");
    }

    private static String title(Object app) throws Exception {
        return ((View) get(app, "pausedCard")).getVisibility() == View.VISIBLE ? ((TextView) get(app, "pausedTitle")).getText().toString() : "";
    }

    private static String text(Object app) throws Exception {
        return ((TextView) get(app, "pausedText")).getText().toString();
    }

    private static MainActivity tablet() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        return a;
    }

    private static void done(MainActivity a, Object app) throws Exception {
        ((Dialog) get(app, "dlg")).dismiss();
        Cfg.setStr(a, "host", "");
        PreviewTest.settle();
    }

    @Test
    public void pauseByHand() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        focus(app, true);
        set(app, "gotFrame", false);
        set(app, "phoneHolds", false);
        HoldAwakePreviewTest.run(app, "pauseByHand", NONE);
        check(!paused(app) && ShadowToast.getTextOfLatestToast().contains("Wait until"), "before the first picture there is nothing to pause: said, not done");
        set(app, "gotFrame", true);
        HoldAwakePreviewTest.run(app, "pauseByHand", NONE);
        check(!paused(app) && ShadowToast.getTextOfLatestToast().contains("newest LinkMeter"), "a phone that keeps nothing: said, and the app stays shown");
        playing(app);
        HoldAwakePreviewTest.run(app, "showPanel", NONE);
        PreviewTest.settle();
        View root = ((Dialog) get(app, "dlg")).getWindow().getDecorView();
        PreviewTest.save(root, "runapp-panel");
        pictureStops(app);
        set(app, "surfaceReady", true);
        HoldAwakePreviewTest.run(app, "pauseByHand", NONE);
        PreviewTest.settle();
        check(paused(app) && title(app).equals("Example shop is paused") && text(app).contains("exactly as it is until "), "paused: " + text(app));
        check(!HoldAwakePreviewTest.kept(((Dialog) get(app, "dlg")).getWindow()), "the tablet may time out");
        PreviewTest.save(root, "runapp-paused");
        focus(app, true);
        check(paused(app), "still here: it stays paused");
        HoldAwakePreviewTest.run(app, "send", new Class<?>[] {String.class}, "d 5 5");
        check(((HeldLines) get(app, "held")).isEmpty() && !(Boolean) get(app, "ctlTrying"), "a touch beside the words goes nowhere");
        focus(app, false);
        PreviewTest.later(60000);
        check(paused(app), "away: paused");
        focus(app, true);
        check(!paused(app) && title(app).isEmpty(), "back after a minute: it goes on by itself");
        check(((TextView) get(app, "msg")).getText().toString().startsWith("Going back to Example shop"), "and says so");
        check(HoldAwakePreviewTest.kept(((Dialog) get(app, "dlg")).getWindow()), "the screen is held again");
        done(a, app);
    }

    /** Review 2: a charger lights a tablet that has no lock screen, with the window still in front. */
    @Test
    public void nobodyIsThere() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        android.view.Window w = ((Dialog) get(app, "dlg")).getWindow();
        focus(app, true);
        BroadcastReceiver watch = (BroadcastReceiver) get(app, "screenWatch");
        watch.onReceive(a, new Intent(Intent.ACTION_SCREEN_OFF));
        pictureStops(app);
        ((Runnable) get(app, "autoPause")).run();
        check(paused(app) && !HoldAwakePreviewTest.kept(w), "the screen went off: paused, nothing holds it");
        watch.onReceive(a, new Intent(Intent.ACTION_SCREEN_ON));
        check(!paused(app), "it comes on again: the app goes on by itself");
        check(!HoldAwakePreviewTest.kept(w), "but nobody has touched it: the tablet may go dark again as usual");
        set(app, "video", null);
        HoldAwakePreviewTest.run(app, "somebodyIsHere", NONE);
        check(!(Boolean) get(app, "nobodyYet"), "the first touch: somebody is here");
        HoldAwakePreviewTest.run(app, "keepScreenOn", new Class<?>[] {boolean.class}, true);
        check(HoldAwakePreviewTest.kept(w), "held from then on");
        done(a, app);
    }

    @Test
    public void leavingPausesAndTheTimeEnds() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        View root = ((Dialog) get(app, "dlg")).getWindow().getDecorView();
        focus(app, true);
        focus(app, false);
        pictureStops(app);
        PreviewTest.later(10000);
        check(!paused(app), "ten seconds away: not paused yet (the phone keeps the app already)");
        ((Runnable) get(app, "autoPause")).run();
        check(paused(app) && title(app).equals("Example shop is paused"), "half a minute away: paused");
        PreviewTest.later(9 * 60000);
        check(title(app).equals("Example shop is paused"), "nine minutes: still waiting");
        PreviewTest.later(60000);
        check(title(app).equals("Example shop was closed") && text(app).contains("10 minutes"), "ten minutes: closed, said without a touch: " + text(app));
        focus(app, true);
        check(paused(app) && title(app).equals("Example shop was closed"), "back too late: it does not open by itself");
        PreviewTest.save(root, "runapp-closed");
        set(app, "surfaceReady", true);
        ((View) get(app, "pausedGo")).performClick();
        check(!paused(app) && !(Boolean) get(app, "expectKept"), "Open it again: a new start, nothing expected of the old one");
        done(a, app);
        // an app on the phone's own screen: no promise about closing
        Object novig = window(a, "com.novig.app", "Novig");
        check((Boolean) get(novig, "real"), "setup: it stays on the phone's own screen");
        focus(novig, true);
        focus(novig, false);
        pictureStops(novig);
        ((Runnable) get(novig, "autoPause")).run();
        check(title(novig).equals("Novig is paused") && text(novig).equals("It stays open on the phone's own screen."), "its words: " + text(novig));
        focus(novig, true);
        check(!paused(novig), "back: it goes on by itself");
        done(a, novig);
    }

    @Test
    public void itComesBackAfterAndroidEndedLinkMeter() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        pictureStops(app);
        Bundle b = new Bundle();
        AppStream.save(a, b);
        check(b.getString("runapp.pkg", "").equals("com.example.shop"), "written down while the window is open");
        done(a, app);
        Bundle none = new Bundle();
        AppStream.save(a, none);
        check(none.isEmpty(), "nothing is written down without a window");
        Cfg.setStr(a, "host", "127.0.0.1");
        int before = ShadowDialog.getShownDialogs().size();
        AppStream.restore(a, b);
        PreviewTest.settle();
        Object back = null;
        java.lang.reflect.Field f = AppStream.class.getDeclaredField("OPEN_NOW");
        f.setAccessible(true);
        back = f.get(null);
        check(back != null && ShadowDialog.getShownDialogs().size() == before + 1 && get(back, "pkg").equals("com.example.shop"), "the new main screen opens the window again");
        ((Dialog) get(back, "dlg")).dismiss();
        PreviewTest.settle();
        PreviewTest.later(10 * 60000);
        AppStream.restore(a, b);
        PreviewTest.settle();
        check(f.get(null) == null, "ten minutes later it does not: the phone has closed the app");
        Cfg.setStr(a, "host", "");
    }

    @Test
    public void theDrawerFollowsThePhone() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        set(app, "topSeen", false);
        AppDrawer d = (AppDrawer) get(app, "drawer");
        d.set("Recent apps", AppDrawer.model(new org.json.JSONObject("{\"apps\":[{\"n\":\"Example shop\",\"p\":\"com.example.shop\"},{\"n\":\"Chat\",\"p\":\"com.example.chat\"}]}"),
                "com.example.shop", new java.util.ArrayList<>(), ""), false, true);
        d.reveal();
        PreviewTest.settle();
        TextView chip = PreviewTest.findText(d, "Example shop (shown now)");
        ((View) chip.getParent()).performClick();
        check(((TextView) get(app, "msg")).getVisibility() == View.GONE && !d.showing(), "an older phone cannot say what is in front: the drawer just closes, as before");
        set(app, "phoneKnowsTop", true);
        d.reveal();
        ((View) PreviewTest.findText(d, "Example shop (shown now)").getParent()).performClick();
        check(((TextView) get(app, "msg")).getText().toString().startsWith("Opening Example shop"), "the phone has not said what is in front: a tap on the app shown now brings it there");
        set(app, "topSeen", true);
        HoldAwakePreviewTest.run(app, "unsay", NONE);
        d.reveal();
        ((View) PreviewTest.findText(d, "Example shop (shown now)").getParent()).performClick();
        check(((TextView) get(app, "msg")).getVisibility() == View.GONE && !d.showing(), "it has: the drawer just closes");
        done(a, app);
    }

    /** Round 75 (F12, F13): the window's own Copy and paste list is not "somebody left", and a pause puts the drawer away. */
    @Test
    public void ownMenuAndTheDrawer() throws Exception {
        MainActivity a = tablet();
        Object app = window(a, "com.example.shop", "Example shop");
        focus(app, true);
        android.app.AlertDialog menu = ClipShare.menu(a, a);
        check(menu != null && menu.isShowing(), "setup: the list is open");
        set(app, "ownMenu", menu);
        focus(app, false);
        ((Runnable) get(app, "autoPause")).run();
        check(!paused(app), "half a minute reading the list: not paused");
        PreviewTest.lastTablet.pause();
        ((Runnable) get(app, "autoPause")).run();
        check(paused(app), "Home pressed over the list: paused when looked at again");
        PreviewTest.lastTablet.resume();
        PreviewTest.settle();
        menu.dismiss();
        done(a, app);

        // paused by hand, then the list: closing it is not "coming back", so the app stays paused
        app = window(a, "com.example.shop", "Example shop");
        focus(app, true);
        pictureStops(app);
        HoldAwakePreviewTest.run(app, "pauseByHand", NONE);
        menu = ClipShare.menu(a, a);
        set(app, "ownMenu", menu);
        focus(app, false);
        menu.dismiss();
        focus(app, true);
        check(paused(app), "paused by hand, list opened and closed: still paused");
        done(a, app);
        check(get(app, "ownMenu") == null, "the window that ends lets go of its list");

        app = window(a, "com.example.shop", "Example shop");
        AppDrawer d = (AppDrawer) get(app, "drawer");
        d.reveal();
        check(d.showing(), "setup: the drawer is open");
        ((Runnable) get(app, "autoPause")).run();
        check(paused(app) && !d.showing(), "paused with the drawer open: the drawer is put away, the card can be read");
        done(a, app);
    }
}
