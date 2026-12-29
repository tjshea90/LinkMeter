package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

/** Throwaway checks of F6 and F40 with real touches (review of round 75). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevContactsTest {
    static void say(String s) { System.out.println("REV " + s); }

    @After
    public void tearDown() {
        TextsTab.testLink = null;
        TextsVault.testKey = null;
        TextsTab.relock();
    }

    static void touch(View root, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        root.dispatchTouchEvent(d);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(60));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        MotionEvent u = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        root.dispatchTouchEvent(u);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(200));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
    }

    static void tapOn(MainActivity a, View v) {
        int[] p = new int[2];
        v.getLocationInWindow(p);
        touch(a.getWindow().getDecorView(), p[0] + v.getWidth() / 2f, p[1] + v.getHeight() / 2f);
    }

    static Sms.Person person(String n, String num) { Sms.Person p = new Sms.Person(); p.name = n; p.number = num; return p; }

    static String row(View v) {
        StringBuilder sb = new StringBuilder();
        RevTextsTest.texts(v, sb);
        return sb.toString();
    }

    @Test
    public void tapsAndRows() throws Exception {
        PretendSms ph = TextsPreviewTest.phone();
        for (int i = 0; i < 80; i++) ph.people.add(person(String.format("Person %02d", i), String.format("+1555777%04d", i)));
        ph.people.add(person("Voicemail", "*86"));
        ph.people.add(person("Office line", "+1 555 888 1234,22"));
        MainActivity a = tablet();
        a.openTab(Tab.TEXTS);
        settle();
        TextsTab t = a.tabOf(TextsTab.class);
        RevTextsTest.call(t, "showContacts", new Class<?>[0]);
        settle();
        View root = a.getWindow().getDecorView();
        ListView lv = TextsPreviewTest.findList(root);
        say("contacts listed: " + lv.getAdapter().getCount() + ", on the screen: " + lv.getChildCount());
        // F40: the rows while scrolling by pages say what they should
        int bad = 0, seen = 0;
        for (int pos = 0; pos < lv.getAdapter().getCount(); pos += 7) {
            lv.setSelection(pos);
            settleQuick();
            root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, root.getWidth(), root.getHeight());
            for (int i = 0; i < lv.getChildCount(); i++) {
                Object e = lv.getAdapter().getItem(lv.getFirstVisiblePosition() + i);
                String name = (String) HoldAwakePreviewTest.get(e, "name");
                String num = (String) HoldAwakePreviewTest.get(e, "number");
                String r = row(lv.getChildAt(i));
                seen++;
                if (!r.contains("[" + name + "]") || !r.contains("[" + PhoneNumbers.pretty(num) + "]") || !r.contains("[" + PhoneNumbers.initials(name) + "]")) { bad++; if (bad < 5) say("wrong row for " + name + ": " + r); }
            }
        }
        say("F40 rows looked at while scrolling: " + seen + ", wrong: " + bad);
        lv.setSelection(0);
        settle();
        View first = lv.getChildAt(0);
        say("F6 first row: " + row(first) + ", takes the touch itself: " + first.isClickable());
        tapOn(a, first);
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        say("F6 a real tap on it: a menu opens = " + (d != null && d.isShowing()));
        if (d != null && d.isShowing()) {
            say("F6 menu: " + row(d.getWindow().getDecorView()));
            d.getListView().performItemClick(d.getListView().getChildAt(0), 0, 0);
            settle();
            say("F6 Send a text: " + RevTextsTest.shows(a).substring(0, Math.min(200, RevTextsTest.shows(a).length())));
        }
        for (String odd : new String[] {"Voicemail", "Office line"}) {
            RevTextsTest.call(t, "closeDetail", new Class<?>[0]);
            RevTextsTest.call(t, "showContacts", new Class<?>[0]);
            settle();
            lv = TextsPreviewTest.findList(root);
            for (int i = 0; i < lv.getAdapter().getCount(); i++) {
                Object e = lv.getAdapter().getItem(i);
                if (odd.equals(HoldAwakePreviewTest.get(e, "name"))) lv.getOnItemClickListener().onItemClick(lv, null, i, i);
            }
            settle();
            d = ShadowAlertDialog.getLatestAlertDialog();
            if (d == null || !d.isShowing()) { say("no menu for " + odd); continue; }
            d.getListView().performItemClick(d.getListView().getChildAt(0), 0, 0);
            settle();
            say("odd number " + odd + ", Send a text: " + RevTextsTest.shows(a));
            EditText b = RevTextsTest.box(a);
            if (b != null) {
                b.setText("hello");
                TextsPreviewTest.click(a, "Send");
                settle();
                later(2000);
                say("odd number " + odd + " sent: " + RevTextsTest.shows(a) + "; phone's record " + ph.outbox.size());
            }
        }
    }

    static void settleQuick() { org.robolectric.shadows.ShadowLooper.idleMainLooper(); }
}
