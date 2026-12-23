package com.tj.linkmeter;

import android.app.AlertDialog;
import android.app.Dialog;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/** Not pictures but checks (round 69, the AI Hub audit): the state fixes that no offline test can reach, on the real screens. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class AuditR69PreviewTest {
    private static void set(String field, Object v) throws Exception {
        Field f = AppStream.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, v);
    }

    private static boolean owed() throws Exception {
        Field f = AppStream.class.getDeclaredField("closeOwed");
        f.setAccessible(true);
        return f.getBoolean(null);
    }

    /** F9: the phone goes silent: after two minutes without a touch the tablet is let go; the first answer takes it back. */
    @Test
    public void aSilentPhoneLetsTheTabletSleep() throws Exception {
        PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.status = PreviewTest.Pretend.status(true, true);
        p.screenState = "{\"on\":true,\"locked\":false,\"vn\":\"0.2.352\",\"ds\":2}";
        p.install();
        MainActivity a = PreviewTest.tablet();
        PreviewTest.settle();
        a.openTab(Tab.SCREEN);
        PreviewTest.settle();
        PreviewTest.later(3000);
        HoldAwakePreviewTest.check(HoldAwakePreviewTest.locked(a), "the phone answers: held awake");
        for (int i = 0; i < 4; i++) {
            PreviewTest.later(50000);
        }
        HoldAwakePreviewTest.check(HoldAwakePreviewTest.locked(a), "it answers for over three minutes, nobody touches the tab: still held, as before");
        p.wifiFails = true;
        PreviewTest.later(15000);
        PreviewTest.later(60000);
        HoldAwakePreviewTest.check(HoldAwakePreviewTest.locked(a), "silent for a minute: still held");
        PreviewTest.later(50000);
        PreviewTest.later(15000);
        PreviewTest.later(15000);
        HoldAwakePreviewTest.check(!HoldAwakePreviewTest.locked(a) && !HoldAwakePreviewTest.kept(a.getWindow()), "silent for over two minutes: let go");
        p.wifiFails = false;
        PreviewTest.later(16000);
        HoldAwakePreviewTest.check(HoldAwakePreviewTest.locked(a), "the phone answers again: held again");
    }

    /** F8: Run app without a hotspot does not hold the tablet's screen; with one it does. */
    @Test
    public void runAppWaitingForTheHotspotLetsTheTabletSleep() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
        c.setAccessible(true);
        Object app = c.newInstance(a, "com.example.app", "Example");
        HoldAwakePreviewTest.run(app, "show", new Class<?>[0]);
        PreviewTest.settle();
        Dialog d = (Dialog) HoldAwakePreviewTest.get(app, "dlg");
        Cfg.setStr(a, "host", "");
        HoldAwakePreviewTest.check(Net.phoneHost(a).isEmpty(), "setup: no hotspot");
        HoldAwakePreviewTest.run(app, "startVideo", new Class<?>[0]);
        HoldAwakePreviewTest.check(!HoldAwakePreviewTest.kept(d.getWindow()), "waiting for the hotspot: the tablet may time out");
        Cfg.setStr(a, "host", "127.0.0.1");
        HoldAwakePreviewTest.check(!Net.phoneHost(a).isEmpty(), "setup: the hotspot is back");
        HoldAwakePreviewTest.run(app, "startVideo", new Class<?>[0]);
        HoldAwakePreviewTest.check(HoldAwakePreviewTest.kept(d.getWindow()), "the hotspot is back: held");
        d.dismiss();
        Cfg.setStr(a, "host", "");
        PreviewTest.settle();
    }

    /** F5: whoever waits to hear that its app is gone hears it when another screen takes Run app over, once. */
    @Test
    public void theTabThatWaitsIsToldWhenAnotherTakesOver() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        final int[] screen = {0};
        final int[] texts = {0};
        // the Screen tab's app was closed for another one (the list is loading), then "Run app" is pressed again: still owed, not told yet
        AppStream.pick(a, () -> { }, done -> screen[0]++);
        set("closeOwed", true);
        AppStream.pick(a, () -> { }, done -> screen[0]++);
        HoldAwakePreviewTest.check(screen[0] == 0 && owed(), "Run app pressed again while the list loads: the debt stays");
        // now the Texts tab opens Messages
        AppStream.open(a, "com.example.messages", "Messages", () -> { }, done -> texts[0]++);
        HoldAwakePreviewTest.check(screen[0] == 1 && texts[0] == 0 && !owed(), "Texts takes over: the Screen tab is told, once");
        // Texts' app was closed for another one, then the Screen tab's Run app is pressed: Texts is told
        set("closeOwed", true);
        AppStream.pick(a, () -> { }, done -> screen[0]++);
        HoldAwakePreviewTest.check(texts[0] == 1 && !owed(), "the Screen tab takes over: Texts is told, once");
        // review R1: a second copy of the main screen (opened from a notification) takes over: the first copy's tab is told
        final int[] other = {0};
        int before = screen[0];
        set("closeOwed", true);
        MainActivity b = PreviewTest.tablet();
        PreviewTest.settle();
        AppStream.pick(b, () -> { }, done -> other[0]++);
        HoldAwakePreviewTest.check(screen[0] == before + 1 && other[0] == 0 && !owed(), "another copy of the app takes over: the first is told, once");
        AppStream.hooksGone(b);
        for (Dialog d : ShadowDialog.getShownDialogs()) {
            d.dismiss();
        }
        PreviewTest.settle();
    }

    /** F13: the name field has the focus at once, with the name still preselected. F12: no "Connecting…" under an error. */
    @Test
    public void theNameFieldHasTheFocusAndTheErrorStandsAlone() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        FileDialogs.prompt(a, "Rename", "photo.jpg", "Rename", true, s -> { });
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        View f = d.getCurrentFocus();
        HoldAwakePreviewTest.check(f instanceof android.widget.EditText, "the field has the focus: " + f);
        android.widget.EditText et = (android.widget.EditText) f;
        HoldAwakePreviewTest.check(et.getSelectionStart() == 0 && et.getSelectionEnd() == 5, "the name without its ending is still preselected");
        d.dismiss();
        Object tab = HoldAwakePreviewTest.get(a, "cur");
        PhoneScreenView v = new PhoneScreenView(a);
        for (Object[] x : new Object[][] {{"pics", v}, {"polling", true}}) {
            Field g = ScreenTab.class.getDeclaredField((String) x[0]);
            g.setAccessible(true);
            g.set(tab, x[1]);
        }
        HoldAwakePreviewTest.check("Connecting…".equals(HoldAwakePreviewTest.get(v, "note")), "setup: the picture view says Connecting");
        Class<?> fc = Class.forName("com.tj.linkmeter.ScreenTab$Frame");
        Constructor<?> k = fc.getDeclaredConstructor();
        k.setAccessible(true);
        Object frame = k.newInstance();
        Field note = fc.getDeclaredField("note");
        note.setAccessible(true);
        note.set(frame, "Couldn't reach the phone");
        HoldAwakePreviewTest.run(tab, "show", new Class<?>[] {fc}, frame);
        HoldAwakePreviewTest.check("".equals(HoldAwakePreviewTest.get(v, "note")), "only the error shows");
    }
}
