package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.later;
import static com.tj.linkmeter.PreviewTest.settle;
import static com.tj.linkmeter.PreviewTest.tablet;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

/**
 * Round 75: what its pre-release review and the look at the repairs found (docs/PRERELEASE_REVIEW_v0.2.369.md, R2 to R5, R7 and N1), on the real screens. Every
 * test here failed on the code that was reviewed, except {@link #aNewMessageWaitsWhileThePhoneIsAsked}, which guards what was right already.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class Round75PreviewTest {
    private static final String ALEX = "5551234567";
    private static final Class<?>[] NONE = new Class<?>[0];

    @After
    public void tearDown() {
        CallWatch.testLink = null;
        TextsTab.testLink = null;
        TextsVault.testKey = null;
        TextsTab.relock();
        Client.portOverride = 0;
    }

    private static void check(boolean ok, String what) {
        HoldAwakePreviewTest.check(ok, what);
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    private static Object get(Object o, String field) throws Exception {
        return HoldAwakePreviewTest.get(o, field);
    }

    private static View decor(MainActivity a) {
        return a.getWindow().getDecorView();
    }

    /** The message box of the open conversation. */
    private static EditText box(MainActivity a) {
        EditText e = TextsPreviewTest.findEdit(decor(a), "Text message");
        check(e != null, "a conversation with its message box is on the screen");
        return e;
    }

    private static boolean sees(MainActivity a, String words) {
        return TextsPreviewTest.findText(decor(a), words) != null;
    }

    private static void open(TextsTab t, String key, String name, String number) throws Exception {
        t.openThread(key, name, Collections.singletonList(number));
        settle();
    }

    private static void close(TextsTab t) throws Exception {
        call(t, "closeDetail", NONE);
        settle();
    }

    /** The tablet on its Calls tab; "Message" for Alex is pressed there. Nothing of the texts was loaded before. */
    private static MainActivity messageFromCalls() throws Exception {
        CallWatch.testLink = new PretendCalls().link();
        Cfg.setCallsWatch(RuntimeEnvironment.getApplication(), true);
        MainActivity a = tablet();
        a.openTab(Tab.CALLS);
        settle();
        call(a.tabOf(CallsTab.class), "openMessage", new Class<?>[] {String.class}, "+15551234567");
        settle();
        return a;
    }

    // ------------------------------------------------------------ R2: a conversation that a message took the place of

    @Test
    public void theListComesBackAfterThePhoneWasAway() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        ph.offline = true;
        MainActivity a = messageFromCalls();
        ph.offline = false;
        PreviewTest.press(a, "Try again");
        settle();
        later(1000);
        check(sees(a, "Mom") && sees(a, "Sam Patel"), "the list is on the screen after Try again");
        check(a.tabOf(TextsTab.class).current() == null, "and no conversation is open");
        PreviewTest.save(decor(a), "round75-list-after-try-again");
        TextsTab t = a.tabOf(TextsTab.class);
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("hello");
        TextsPreviewTest.click(a, "Send");
        settle();
        later(3000);
        check(ph.outbox.size() == 1 && sees(a, "hello"), "a conversation opened from it works");
    }

    @Test
    public void theListComesAfterTextsWereSwitchedOn() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        ph.on = false; // as on a new phone
        MainActivity a = messageFromCalls();
        check(sees(a, "Texts are switched off"), "it is said that texts are switched off");
        ph.on = true;
        PreviewTest.press(a, "Check again");
        settle();
        later(1000);
        check(sees(a, "Mom") && !sees(a, "Pick a conversation"), "the list is on the screen after Check again");
    }

    @Test
    public void theListComesAfterTextsWereOffAndOnAgain() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("typed before texts were switched off");
        ph.on = false;
        PreviewTest.lastTablet.pause();
        PreviewTest.lastTablet.resume();
        settle();
        later(3000);
        check(sees(a, "Texts are switched off"), "it is said that texts are switched off");
        ph.on = true;
        PreviewTest.press(a, "Check again");
        settle();
        later(1000);
        check(sees(a, "Mom") && !sees(a, "Pick a conversation"), "the list is on the screen after Check again");
        check(t.local().draft(ALEX).isEmpty(), "nothing typed stayed on the tablet when texts were switched off");
    }

    /** The New message screen is not a conversation: what was typed there is still there when the phone answers again. */
    @Test
    public void aNewMessageWaitsWhileThePhoneIsAsked() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        call(t, "showNew", NONE);
        settle();
        ((EditText) get(t, "newInput")).setText("half a message");
        ((java.util.List<?>) get(t, "threads")).clear(); // a phone with no texts yet: then the answer takes the whole screen
        ph.offline = true;
        call(t, "loadState", NONE);
        settle();
        check(sees(a, "Try again"), "the phone does not answer, and it is said");
        ph.offline = false;
        PreviewTest.press(a, "Try again");
        settle();
        EditText e = TextsPreviewTest.findEdit(decor(a), "Text message");
        check(e != null && "half a message".contentEquals(e.getText()), "the New message screen is back with what was typed");
    }

    // ------------------------------------------------------------ R3, R4: forwarding

    @Test
    public void aForwardThatWasGivenUpIsForgotten() throws Exception {
        TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("draft for Alex");
        close(t);
        open(t, "5552223333", "Sam Patel", "+15552223333");
        t.forward("private words of Sam");
        settle();
        close(t); // Back
        open(t, ALEX, "Alex Rivera", "+15551234567");
        check("draft for Alex".contentEquals(box(a).getText()), "Alex's box holds Alex's draft, not a text that was to be forwarded: " + box(a).getText());
        t.forward("private words of Sam");
        settle();
        call(t, "showNew", NONE); // a new message instead (the round button beside the list)
        settle();
        close(t);
        open(t, "5559876543", "Mom", "+15559876543");
        check(box(a).getText().length() == 0, "Mom's box is empty: " + box(a).getText());
        t.forward("private words of Sam");
        settle();
        a.openTab(Tab.HOME); // left by another tab: the New message screen is gone when Texts is opened again
        settle();
        a.openTab(Tab.TEXTS);
        settle();
        t = a.tabOf(TextsTab.class);
        open(t, "5559876543", "Mom", "+15559876543");
        check(box(a).getText().length() == 0, "Mom's box is still empty: " + box(a).getText());
    }

    /** N1: Forward, choose who, Send. The New message screen used to come up with an empty box and said "Write the message first." */
    @Test
    public void aForwardGoesOut() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("my unsent draft");
        close(t);
        open(t, "5552223333", "Sam Patel", "+15552223333");
        t.forward("words to pass on");
        settle();
        check("words to pass on".contentEquals(box(a).getText()), "the words are in the box of the New message screen: " + box(a).getText());
        PreviewTest.lastTablet.pause(); // the tablet put down for a moment in between is not giving up
        PreviewTest.lastTablet.resume();
        settle();
        PreviewTest.save(decor(a), "round75-forward");
        ((EditText) get(t, "toInput")).setText("+15551234567");
        TextsPreviewTest.click(a, "Send");
        settle();
        later(500);
        check(ph.outbox.size() == 1 && TextsPreviewTest.lastSent(ph).equals("words to pass on"), "one text went out, with those words: " + TextsPreviewTest.lastSent(ph));
        check("my unsent draft".contentEquals(box(a).getText()), "and the draft that waited there is back in the box: " + box(a).getText());
        close(t);
        check(t.local().draft(ALEX).equals("my unsent draft"), "and still kept after closing: " + t.local().draft(ALEX));
        t.forward("words to pass on");
        settle();
        box(a).setText("other words instead");
        ((EditText) get(t, "toInput")).setText("+15552223333");
        TextsPreviewTest.click(a, "Send");
        settle();
        later(500);
        check(ph.outbox.size() == 2 && TextsPreviewTest.lastSent(ph).equals("other words instead") && box(a).getText().length() == 0,
                "what stands in the box is what goes, once: " + TextsPreviewTest.lastSent(ph) + " / " + box(a).getText());
    }

    /** Sideways the list stays beside the New message screen: a conversation tapped there gets the words, its own draft waits behind them. */
    @Test
    @Config(sdk = 29, qualifiers = "w916dp-h565dp-land-170dpi")
    public void aForwardGoesToAConversationTappedInTheList() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        check(t.isWide(), "the list and a conversation stand side by side");
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("my unsent draft");
        open(t, "5552223333", "Sam Patel", "+15552223333");
        t.forward("words to pass on");
        settle();
        box(a).setText("words to pass on, and more");
        open(t, ALEX, "Alex Rivera", "+15551234567");
        check("words to pass on, and more".contentEquals(box(a).getText()), "the words as they stood in the box: " + box(a).getText());
        TextsPreviewTest.click(a, "Send");
        settle();
        later(500);
        check(TextsPreviewTest.lastSent(ph).equals("words to pass on, and more") && "my unsent draft".contentEquals(box(a).getText()), "sent, and the draft is back: " + box(a).getText());
        open(t, "5552223333", "Sam Patel", "+15552223333");
        check(box(a).getText().length() == 0, "the next conversation gets nothing: " + box(a).getText());
    }

    @Test
    public void twoTextsInOneGoKeepTheDraft() throws Exception {
        TextsPreviewTest.phone();
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        open(t, ALEX, "Alex Rivera", "+15551234567");
        box(a).setText("my unsent draft");
        t.current().putNew("first text");
        t.current().putNew("second text");
        check("second text".contentEquals(box(a).getText()), "the newest text is in the box");
        t.current().submit();
        settle();
        later(500);
        String left = box(a).getText().toString();
        check(left.contains("first text") && left.contains("my unsent draft"), "the first text and the draft are both back in the box: " + left);
        close(t);
        check(t.local().draft(ALEX).contains("my unsent draft"), "and the draft is still kept after closing: " + t.local().draft(ALEX));
    }

    // ------------------------------------------------------------ R5: the sound under "Tap here to try again"

    @Test
    public void noSoundIsAskedForAfterThePictureGaveUp() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        final AtomicInteger asked = new AtomicInteger();
        try (ServerSocket phone = new ServerSocket(0)) {
            Thread th = new Thread(() -> {
                try {
                    while (true) {
                        try (Socket s = phone.accept()) {
                            byte[] b = new byte[400];
                            int n = s.getInputStream().read(b);
                            if (n > 0 && new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1).contains("/screen/audio")) {
                                asked.incrementAndGet();
                            }
                        }
                    }
                } catch (java.io.IOException e) {
                    // the test is over
                }
            });
            th.setDaemon(true);
            th.start();
            Client.portOverride = phone.getLocalPort();
            Cfg.setStr(a, "host", "127.0.0.1");
            Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
            c.setAccessible(true);
            Object app = c.newInstance(a, "com.example.shop", "Example shop");
            HoldAwakePreviewTest.run(app, "show", NONE);
            settle();
            for (String f : new String[] {"surfaceReady", "started", "gotFrame"}) {
                PreviewTest.setField(app, f, true);
            }
            HoldAwakePreviewTest.run(app, "startSound", NONE);
            settle();
            check(asked.get() == 1 && (Integer) get(app, "soundFails") == 1, "the sound was asked for and broke; its next try is planned");
            HoldAwakePreviewTest.run(app, "ended", new Class<?>[] {int.class, String.class, int.class}, get(app, "gen"), "The phone said no.", 403);
            settle();
            check(((TextView) get(app, "msg")).getText().toString().contains("Tap here to try again"), "then the picture gave up");
            for (int i = 0; i < 6; i++) {
                later(1600);
            }
            check(asked.get() == 1, "no sound is asked for under that card: " + (asked.get() - 1));
            PreviewTest.setField(app, "gaveUp", false); // as startVideo() does
            HoldAwakePreviewTest.run(app, "startSound", NONE);
            settle();
            check(asked.get() == 2, "a new picture brings the sound back");
            ((Dialog) get(app, "dlg")).dismiss();
            Cfg.setStr(a, "host", "");
            settle();
        }
    }

    // ------------------------------------------------------------ R7: the keyboard of the Activity Log's password questions

    private static InputMethodManager keyboard(MainActivity a) {
        return (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private static AlertDialog question() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        check(d != null && d.isShowing(), "a question is open");
        return d;
    }

    /** The keyboard comes up for the question's first box, as it does on a device. */
    private static void typing(MainActivity a, AlertDialog d) {
        EditText e = TextsPreviewTest.findEdit(d.getWindow().getDecorView(), "Password");
        check(e != null, "it has a box for the password");
        e.requestFocus();
        keyboard(a).showSoftInput(e, 0);
        check(Shadows.shadowOf(keyboard(a)).isSoftInputVisible(), "the keyboard is up");
    }

    @Test
    public void thePasswordQuestionsTakeTheirKeyboardAlong() throws Exception {
        PreviewTest.pretendPhone("wifi", true, true);
        MainActivity a = tablet();
        settle();
        a.openTab(Tab.SETTINGS);
        settle();
        ActivityLogCard card = new ActivityLogCard(a);
        call(card, "onToggle", new Class<?>[] {boolean.class}, true);
        settle();
        AlertDialog d = question();
        PreviewTest.save(d.getWindow().getDecorView(), "round75-log-new-password");
        typing(a, d);
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        settle();
        check(!d.isShowing() && !Shadows.shadowOf(keyboard(a)).isSoftInputVisible(), "a new password, Cancel: the keyboard is gone");
        check(!Cfg.activityPasswordSet(a), "and no password was made");

        call(card, "onToggle", new Class<?>[] {boolean.class}, true);
        settle();
        d = question();
        d.cancel(); // Back, or a tap beside it
        settle();
        check(!d.isShowing() && !Cfg.activityPasswordSet(a), "Back closes it as before");

        call(card, "onToggle", new Class<?>[] {boolean.class}, true);
        settle();
        d = question();
        TextsPreviewTest.findEdit(d.getWindow().getDecorView(), "Password").setText("abcd");
        check(!d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled(), "Save waits for the second box");
        TextsPreviewTest.findEdit(d.getWindow().getDecorView(), "Type it again").setText("abcd");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow(() -> Cfg.activityPasswordSet(a));
        check(Cfg.activityPasswordSet(a) && !d.isShowing(), "Save makes the password and closes the question");

        java.lang.reflect.Field l = ActivityLogCard.class.getDeclaredField("LOCK");
        l.setAccessible(true);
        ((ActivityLock) l.get(null)).relock();
        call(card, "viewLog", NONE);
        settle();
        d = question();
        PreviewTest.save(d.getWindow().getDecorView(), "round75-log-password");
        typing(a, d);
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        settle();
        check(!d.isShowing() && !Shadows.shadowOf(keyboard(a)).isSoftInputVisible(), "the password question, Cancel: the keyboard is gone");

        call(card, "viewLog", NONE);
        settle();
        final AlertDialog u = question();
        TextsPreviewTest.findEdit(u.getWindow().getDecorView(), "Password").setText("wrong");
        u.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow(() -> TextsPreviewTest.findText(u.getWindow().getDecorView(), "Wrong password.") != null);
        check(u.isShowing() && TextsPreviewTest.findText(u.getWindow().getDecorView(), "Wrong password.") != null, "a wrong password leaves it open");
        TextsPreviewTest.findEdit(u.getWindow().getDecorView(), "Password").setText("abcd");
        u.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        slow(() -> !u.isShowing());
        check(!u.isShowing(), "the right one opens the log");
        ActivityLogView.closeOpen();
        settle();
    }

    private interface Done {
        boolean done();
    }

    /** Making and checking a password takes a while on purpose. */
    private static void slow(Done d) throws Exception {
        for (int i = 0; i < 40 && !d.done(); i++) {
            settle();
        }
    }
}
