package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Throwaway proofs of the round 75 review (texts). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevTextsTest {
    static final String ALEX = "5551234567";
    static final String SAM = "5552223333";

    @After
    public void tearDown() {
        CallWatch.testLink = null;
        TextsTab.testLink = null;
        TextsVault.testKey = null;
        TextsTab.relock();
    }

    static View decor(MainActivity a) { return a.getWindow().getDecorView(); }
    static EditText box(MainActivity a) { return TextsPreviewTest.findEdit(decor(a), "Text message"); }
    static void say(String s) { System.out.println("REV " + s); }

    static Object call(Object o, String name, Class<?>[] t, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, t);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    static void set(Object o, String f, Object v) throws Exception {
        Field x = o.getClass().getDeclaredField(f);
        x.setAccessible(true);
        x.set(o, v);
    }

    static String shows(MainActivity a) {
        StringBuilder sb = new StringBuilder();
        texts(decor(a), sb);
        return sb.toString();
    }

    static void texts(View v, StringBuilder sb) {
        if (!v.isShown()) return;
        if (v instanceof TextView && ((TextView) v).getText().length() > 0) sb.append('[').append(((TextView) v).getText().toString().replace('\n', '|')).append(']');
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) texts(((android.view.ViewGroup) v).getChildAt(i), sb);
    }

    /** D4: Calls > Message, no saved copy, the state question fails, then "Try again" works. */
    @Test
    public void d4_deadConversation() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        PretendCalls pc = new PretendCalls();
        CallWatch.testLink = pc.link();
        Cfg.setCallsWatch(RuntimeEnvironment.getApplication(), true);
        MainActivity a = tablet();
        a.openTab(Tab.CALLS);
        settle();
        ph.offline = true; // the phone cannot be reached for a moment
        CallsTab calls = a.tabOf(CallsTab.class);
        try {
            call(calls, "openMessage", new Class<?>[] {String.class}, "+15551234567");
            settle();
        } catch (java.lang.reflect.InvocationTargetException e) {
            say("d4: Calls > Message itself crashed: " + e.getCause());
            return;
        }
        say("d4 while the phone is away, the screen shows: " + shows(a));
        ph.offline = false;
        android.widget.Button again = PreviewTest.findButton(decor(a), "Try again");
        say("d4 'Try again' is there: " + (again != null));
        if (again == null) return;
        again.performClick();
        settle();
        later(1000);
        TextsTab t = a.tabOf(TextsTab.class);
        say("d4 after Try again, the screen shows: " + shows(a));
        say("d4 tab.current() = " + call(t, "current", new Class<?>[0]) + ", detailShown = " + HoldAwakePreviewTest.get(t, "detailShown"));
        EditText b = box(a);
        if (b == null) { say("d4 no message box on the screen: no problem"); return; }
        b.setText("hello from the dead screen");
        settle();
        TextsPreviewTest.click(a, "Send");
        settle();
        for (int i = 0; i < 20; i++) later(3000);
        say("d4 the phone has the text in its record: " + ph.outbox.size() + "; one minute later the screen shows: " + shows(a));
    }

    /** D4 again: nothing of the texts was ever loaded (the phone did not answer the texts questions since the app began). */
    @Test
    public void d4b_nothingLoadedYet() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        ph.offline = true;
        PretendCalls pc = new PretendCalls();
        CallWatch.testLink = pc.link();
        Cfg.setCallsWatch(RuntimeEnvironment.getApplication(), true);
        MainActivity a = tablet();
        a.openTab(Tab.CALLS);
        settle();
        CallsTab calls = a.tabOf(CallsTab.class);
        try {
            call(calls, "openMessage", new Class<?>[] {String.class}, "+15551234567");
            settle();
        } catch (java.lang.reflect.InvocationTargetException e) {
            say("d4b: Calls > Message itself crashed: " + e.getCause());
            return;
        }
        say("d4b while the phone is away, the screen shows: " + shows(a));
        ph.offline = false;
        android.widget.Button again = PreviewTest.findButton(decor(a), "Try again");
        say("d4b 'Try again' is there: " + (again != null));
        if (again == null) return;
        again.performClick();
        settle();
        later(1000);
        TextsTab t = a.tabOf(TextsTab.class);
        say("d4b after Try again, the screen shows: " + shows(a));
        say("d4b tab.current() = " + call(t, "current", new Class<?>[0]) + ", detailShown = " + HoldAwakePreviewTest.get(t, "detailShown"));
        EditText b = box(a);
        if (b == null) { say("d4b no message box on the screen: no problem"); return; }
        b.setText("hello from the dead screen");
        settle();
        TextsPreviewTest.click(a, "Send");
        settle();
        for (int i = 0; i < 20; i++) later(3000);
        say("d4b the phone has the text in its record: " + ph.outbox.size() + "; one minute later the screen shows: " + shows(a));
        ph.arrives("5551234567", "+15551234567", "a new text from Alex");
        for (int i = 0; i < 20; i++) later(3000);
        say("d4b a new text came; the screen shows: " + shows(a));
    }

    /** D4, the likelier way: texts are switched off on the phone (as they are until the user switches them on), Calls > Message, switched on, "Check again". */
    @Test
    public void d4c_textsWereOff() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        ph.on = false;
        PretendCalls pc = new PretendCalls();
        CallWatch.testLink = pc.link();
        Cfg.setCallsWatch(RuntimeEnvironment.getApplication(), true);
        MainActivity a = tablet();
        a.openTab(Tab.CALLS);
        settle();
        CallsTab calls = a.tabOf(CallsTab.class);
        try {
            call(calls, "openMessage", new Class<?>[] {String.class}, "+15551234567");
            settle();
        } catch (java.lang.reflect.InvocationTargetException e) {
            say("d4c: Calls > Message itself crashed: " + e.getCause());
            return;
        }
        say("d4c with texts off on the phone, the screen shows: " + shows(a));
        ph.on = true;
        android.widget.Button again = PreviewTest.findButton(decor(a), "Check again");
        say("d4c 'Check again' is there: " + (again != null));
        if (again == null) return;
        again.performClick();
        settle();
        later(1000);
        TextsTab t = a.tabOf(TextsTab.class);
        say("d4c after Check again, the screen shows: " + shows(a));
        say("d4c tab.current() = " + call(t, "current", new Class<?>[0]) + ", detailShown = " + HoldAwakePreviewTest.get(t, "detailShown"));
        PreviewTest.save(decor(a), "rev-d4c");
        a.onBackPressed();
        settle();
        say("d4c after Back: " + shows(a));
    }

    /** D3: a forward is pending, a text is typed on the New message screen, and the person chosen has an unsent draft. */
    @Test
    public void d3_draftLost() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        box(a).setText("my unsent draft");
        call(t, "closeDetail", new Class<?>[0]);
        settle();
        say("d3 draft saved: " + t.local().draft(ALEX));
        t.openThread(SAM, "Sam Patel", Collections.singletonList("+15552223333"));
        settle();
        t.forward("the forwarded words");
        settle();
        ((EditText) HoldAwakePreviewTest.get(t, "toInput")).setText("+15551234567");
        ((EditText) HoldAwakePreviewTest.get(t, "newInput")).setText("typed on the new message screen");
        call(t, "sendNew", new Class<?>[0]);
        settle();
        later(500);
        say("d3 sent to the phone: " + ph.outbox.size() + "; box now: " + (box(a) == null ? "(none)" : box(a).getText()));
        say("d3 draft kept now: " + t.local().draft(ALEX).replace('\n', '|'));
        call(t, "closeDetail", new Class<?>[0]);
        settle();
        say("d3 draft kept after closing: " + t.local().draft(ALEX).replace('\n', '|'));
    }

    /** The ordinary case of F5: a draft there, a text typed on the New message screen. */
    @Test
    public void f5_ordinary() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        box(a).setText("my unsent draft");
        call(t, "closeDetail", new Class<?>[0]);
        settle();
        call(t, "showNew", new Class<?>[0]);
        settle();
        ((EditText) HoldAwakePreviewTest.get(t, "toInput")).setText("+15551234567");
        ((EditText) HoldAwakePreviewTest.get(t, "newInput")).setText("typed on the new message screen");
        call(t, "sendNew", new Class<?>[0]);
        settle();
        later(500);
        say("f5 sent: " + ph.outbox.size() + " box now: " + box(a).getText() + "; screen shows: " + shows(a));
    }

    /** D5: a forward that was not finished: Back, then another conversation. */
    @Test
    public void d5_forwardLeftOver() throws Exception {
        TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        box(a).setText("draft for Alex");
        call(t, "closeDetail", new Class<?>[0]);
        t.openThread(SAM, "Sam Patel", Collections.singletonList("+15552223333"));
        settle();
        t.forward("private words of Sam");
        settle();
        say("d5 New message screen after Forward shows: " + shows(a));
        call(t, "closeDetail", new Class<?>[0]); // Back: I thought better of it
        settle();
        later(60000);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        say("d5 a minute later Alex's conversation is opened; its box holds: " + box(a).getText());
    }

    /** R1, the older way in: a conversation is open (from the list) and the phone's owner switches texts off; later on again. */
    @Test
    public void d7_offWhileOpen() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        ph.on = false;
        PreviewTest.lastTablet.pause(); // the tablet was put down for a moment
        PreviewTest.lastTablet.resume();
        settle();
        for (int i = 0; i < 4; i++) later(3000);
        say("d7 texts switched off on the phone, the screen shows: " + shows(a));
        ph.on = true;
        android.widget.Button again = PreviewTest.findButton(decor(a), "Check again");
        if (again == null) { say("d7 no 'Check again' button"); return; }
        again.performClick();
        settle();
        later(1000);
        String s = shows(a);
        say("d7 switched on, Check again: detailShown = " + HoldAwakePreviewTest.get(t, "detailShown") + ", list shown = " + s.contains("Mom") + ", the screen shows: " + s.substring(0, Math.min(200, s.length())));
    }

    /** R2: the same as d5, but the next conversation has no draft; and leaving by another tab instead of Back. */
    @Test
    public void d5b_noDraftThere() throws Exception {
        TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        t.openThread(SAM, "Sam Patel", Collections.singletonList("+15552223333"));
        settle();
        t.forward("private words of Sam");
        settle();
        call(t, "closeDetail", new Class<?>[0]);
        settle();
        later(60000);
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        say("d5b Back, a minute later Alex (no draft there): the box holds: '" + box(a).getText() + "'");
        box(a).setText("");
        t.forward("private words of Sam");
        settle();
        a.openTab(Tab.HOME);
        settle();
        a.openTab(Tab.TEXTS);
        settle();
        t = a.tabOf(TextsTab.class);
        String s = shows(a);
        say("d5b left by another tab and came back, the screen shows: " + s.substring(0, Math.min(80, s.length())));
        t.openThread(ALEX, "Alex Rivera", Collections.singletonList("+15551234567"));
        settle();
        say("d5b then Alex: the box holds: '" + box(a).getText() + "'");
    }
}
