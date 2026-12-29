package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

/** Throwaway checks of F7 and F8 on the real screens (review of round 75). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevActivityTest {
    static void say(String s) { System.out.println("REV " + s); }

    static void boxes(View v, List<EditText> out) {
        if (v instanceof EditText) out.add((EditText) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) boxes(((ViewGroup) v).getChildAt(i), out);
    }

    static AlertDialog question() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        return d != null && d.isShowing() ? d : null;
    }

    static void type(AlertDialog d, String... s) {
        List<EditText> b = new ArrayList<>();
        boxes(d.getWindow().getDecorView(), b);
        for (int i = 0; i < s.length; i++) b.get(i).setText(s[i]);
    }

    static boolean viewer() throws Exception {
        Field f = ActivityLogView.class.getDeclaredField("current");
        f.setAccessible(true);
        return f.get(null) != null;
    }

    static void slow() throws Exception {
        for (int i = 0; i < 12; i++) { Thread.sleep(250); settle(); }
    }

    @Test
    public void passwordAsksAgainAndCancelHolds() throws Exception {
        pretendPhone("wifi", true, true);
        MainActivity a = tablet();
        settle();
        a.openTab(Tab.SETTINGS);
        settle();
        // F8, create: Save, then Cancel while it is being made
        View root = a.getWindow().getDecorView();
        android.widget.TextView t = PreviewTest.findText(root, "Keep an Activity Log on this device");
        say("the switch is on the screen: " + (t != null));
        Object card = null;
        SettingsTab st = a.tabOf(SettingsTab.class);
        for (Field f : SettingsTab.class.getDeclaredFields()) if (f.getType() == ActivityLogCard.class) { f.setAccessible(true); card = f.get(st); }
        if (card == null) { card = new ActivityLogCard(a); say("(card made by hand)"); }
        java.lang.reflect.Method on = ActivityLogCard.class.getDeclaredMethod("onToggle", boolean.class);
        on.setAccessible(true);
        on.invoke(card, true);
        AlertDialog d = question();
        say("create: a question is open: " + (d != null));
        type(d, "abcd", "abcd");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        slow();
        say("F8 create, Save then Cancel at once: password set = " + Cfg.activityPasswordSet(a) + ", log on = " + Cfg.activityLogOn(a));
        on.invoke(card, true);
        d = question();
        type(d, "abcd", "abcd");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow();
        say("create for real: password set = " + Cfg.activityPasswordSet(a) + ", log on = " + Cfg.activityLogOn(a));
        java.lang.reflect.Method view = ActivityLogCard.class.getDeclaredMethod("viewLog");
        view.setAccessible(true);
        view.invoke(card);
        settle();
        say("View right after: question " + (question() != null) + ", viewer open " + viewer());
        lastTablet.pause();
        later(60_000);
        lastTablet.resume();
        settle();
        say("F7 away for one minute: viewer open " + viewer());
        lastTablet.pause();
        later(121_000);
        lastTablet.resume();
        settle();
        say("F7 away for two minutes and a second: viewer open " + viewer());
        view.invoke(card);
        settle();
        d = question();
        say("F7 then View asks for the password: " + (d != null) + ", viewer open " + viewer());
        type(d, "abcd");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        slow();
        say("F8 Unlock then Cancel at once: viewer open " + viewer());
        view.invoke(card);
        d = question();
        type(d, "wrong");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow();
        say("wrong password: question still open " + (question() != null) + ", viewer " + viewer());
        type(d, "abcd");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow();
        say("right password: question open " + (question() != null) + ", viewer " + viewer());
        ActivityLogView.closeOpen();
        // another tab for three minutes
        a.openTab(Tab.FILES);
        later(180_000);
        lastTablet.pause();
        lastTablet.resume();
        a.openTab(Tab.SETTINGS);
        settle();
        for (Field f : SettingsTab.class.getDeclaredFields()) if (f.getType() == ActivityLogCard.class) { f.setAccessible(true); card = f.get(st); }
        view.invoke(card);
        settle();
        say("F7 another tab for three minutes (Home in between): asks again: " + (question() != null) + ", viewer " + viewer());
    }

    static boolean keyboard(MainActivity a) { return org.robolectric.Shadows.shadowOf((android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).isSoftInputVisible(); }
    static void keyboardUp(MainActivity a, AlertDialog d) {
        List<EditText> b = new ArrayList<>(); boxes(d.getWindow().getDecorView(), b); b.get(0).requestFocus();
        ((android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).showSoftInput(b.get(0), 0);
    }

    /** F11: which dialogs put their keyboard away on Cancel (Android 10 does not do it for a "stateHidden" window when a dialog closes). */
    @Test
    public void f11_keyboardOnCancel() throws Exception {
        pretendPhone("wifi", true, true);
        MainActivity a = tablet();
        settle();
        a.openTab(Tab.SETTINGS);
        settle();
        FileDialogs.prompt(a, "Rename", "photo.jpg", "Rename", true, n -> { });
        settle();
        AlertDialog d = question(); keyboardUp(a, d); d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); settle();
        say("f11 rename, Cancel: dialog open " + (question() != null) + ", keyboard still up " + keyboard(a));
        Object card = new ActivityLogCard(a);
        java.lang.reflect.Method on = ActivityLogCard.class.getDeclaredMethod("onToggle", boolean.class); on.setAccessible(true);
        on.invoke(card, true); settle();
        d = question(); keyboardUp(a, d); d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); settle();
        say("f11 the log's new password, Cancel: dialog open " + (question() != null) + ", keyboard still up " + keyboard(a));
        ((android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(a.getWindow().getDecorView().getWindowToken(), 0);
        on.invoke(card, true); settle();
        d = question(); type(d, "abcd", "abcd"); keyboardUp(a, d); d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); slow();
        say("f11 the log's new password, Save: password set " + Cfg.activityPasswordSet(a) + ", keyboard still up " + keyboard(a));
        later(180_000);
        java.lang.reflect.Method relock = ActivityLogCard.class.getDeclaredMethod("viewLog"); relock.setAccessible(true);
        Field l = ActivityLogCard.class.getDeclaredField("LOCK"); l.setAccessible(true); ((ActivityLock) l.get(null)).relock();
        relock.invoke(card); settle();
        d = question(); keyboardUp(a, d); d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); settle();
        say("f11 the log's password question, Cancel: dialog open " + (question() != null) + ", keyboard still up " + keyboard(a));
    }
}
