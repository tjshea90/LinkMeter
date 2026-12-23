package com.tj.linkmeter;

import android.app.Dialog;
import android.os.PowerManager;
import android.view.WindowManager;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Not pictures but checks (round 64): who holds the tablet's screen on. The Screen tab lets go while a Run app window covers it,
 * also after Home and back; a Run app window that has given up lets the tablet time out, and takes the screen back on "try again".
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class HoldAwakePreviewTest {
    static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static void run(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        m.invoke(o, args);
    }

    static boolean kept(android.view.Window w) {
        return (w.getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
    }

    static boolean locked(MainActivity a) throws Exception {
        PowerManager.WakeLock w = (PowerManager.WakeLock) get(a, "awakeLock");
        return w != null && w.isHeld();
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
        System.out.println("ok: " + what);
    }

    static MainActivity screenTab() throws Exception {
        PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.via = "wifi";
        p.status = PreviewTest.Pretend.status(true, true);
        p.install();
        MainActivity a = PreviewTest.tablet();
        PreviewTest.settle();
        a.openTab(Tab.SCREEN);
        PreviewTest.settle();
        PreviewTest.later(3000);
        return a;
    }

    @Test
    public void screenTabLetsGoUnderARunAppWindow() throws Exception {
        MainActivity a = screenTab();
        Object screen = get(a, "cur");
        check(kept(a.getWindow()) && locked(a), "the Screen tab alone holds the tablet awake");
        run(screen, "pauseForApp", new Class<?>[0]);
        check(!kept(a.getWindow()) && !locked(a), "a Run app window over it: the tab lets go");
        PreviewTest.lastTablet.pause();
        PreviewTest.lastTablet.resume();
        PreviewTest.settle();
        PreviewTest.later(3000);
        check(!kept(a.getWindow()) && !locked(a), "Home and back under the Run app window: still let go");
        check(get(screen, "ctl") == null && !(Boolean) get(screen, "ctlTrying"), "and no touch line of its own under it");
        run(screen, "resumeAfterApp", new Class<?>[] {boolean.class}, false);
        PreviewTest.settle();
        check(kept(a.getWindow()) && locked(a), "the Run app window closed: the tab holds the tablet again");
    }

    @Test
    public void aRunAppWindowThatGaveUpLetsTheTabletSleep() throws Exception {
        MainActivity a = screenTab();
        Cfg.setStr(a, "host", "127.0.0.1"); // on the hotspot (without one Run app lets go while it waits, round 69: AuditR69PreviewTest)
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
        c.setAccessible(true);
        Object app = c.newInstance(a, "com.example.app", "Example");
        run(app, "show", new Class<?>[0]);
        PreviewTest.settle();
        Dialog d = (Dialog) get(app, "dlg");
        check(kept(d.getWindow()), "Run app holds the screen while it plays");
        run(app, "ended", new Class<?>[] {int.class, String.class, int.class}, get(app, "gen"), "The phone said no.", 403);
        TextView msg = (TextView) get(app, "msg");
        check(msg.getText().toString().contains("Tap here to try again"), "it gave up: " + msg.getText().toString().replace('\n', ' '));
        check(!kept(d.getWindow()), "given up: the tablet may time out");
        msg.performClick();
        check(kept(d.getWindow()), "try again: held again");
        // gave up again, then the tablet timed out (the pause) and "continue" was tapped: one busy answer must not give up at once
        run(app, "ended", new Class<?>[] {int.class, String.class, int.class}, get(app, "gen"), "The phone said no.", 403);
        ((Runnable) get(app, "autoPause")).run();
        check(msg.getText().toString().contains("Paused to save the batteries") && !kept(d.getWindow()), "paused after giving up: let go");
        Field ready = AppStream.class.getDeclaredField("surfaceReady");
        ready.setAccessible(true);
        ready.set(app, true);
        msg.performClick();
        PreviewTest.settle();
        check(kept(d.getWindow()), "continue: held again");
        run(app, "ended", new Class<?>[] {int.class, String.class, int.class}, get(app, "gen"), "the phone is busy", 503);
        check(!msg.getText().toString().contains("Tap here to try again"), "continue counts from nothing: " + msg.getText());
        d.dismiss();
        Cfg.setStr(a, "host", "");
        PreviewTest.settle();
    }
}
