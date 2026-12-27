package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.later;
import static com.tj.linkmeter.PreviewTest.linkProved;
import static com.tj.linkmeter.PreviewTest.settle;
import static com.tj.linkmeter.PreviewTest.shot;
import static com.tj.linkmeter.PreviewTest.tablet;
import static com.tj.linkmeter.WifiFollowPreviewTest.check;
import static com.tj.linkmeter.WifiFollowPreviewTest.mustNotShow;
import static com.tj.linkmeter.WifiFollowPreviewTest.mustShow;
import static com.tj.linkmeter.WifiFollowPreviewTest.textContaining;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import com.tj.linkmeter.PreviewTest.Pretend;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Round 72 (docs/WARP.md): the WARP switch on the REAL Home tab against a pretend phone. Pictures: tools/uipreview/out/state-home-warp-*.png. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class WarpPreviewTest {
    private static final String LATER = "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}";

    /** A phone's status with what it says about WARP put in; null: says nothing (the app is not installed, or an older phone app). */
    static String status(String warp) {
        String s = Pretend.status(true, true);
        return warp == null ? s : s.replaceFirst("\\{", "{\"warp\":" + warp + ",");
    }

    static Switch warpSwitch(MainActivity a) {
        View title = textContaining(a.getWindow().getDecorView(), "WARP on the phone");
        return title == null ? null : (Switch) ((ViewGroup) title.getParent().getParent()).getChildAt(1);
    }

    /** Presses the whole line, as a finger does. */
    static void pressWarp(MainActivity a) {
        View line = (View) warpSwitch(a).getParent();
        check(line.isEnabled(), "the line can be pressed");
        line.performClick();
    }

    private static Pretend phone(String via, String warp) {
        Pretend p = new Pretend();
        p.via = via;
        p.bluetoothToo = true;
        p.status = status(warp);
        p.install();
        linkProved();
        return p;
    }

    /** No 1.1.1.1 app on the phone (or a phone app from before this): no line at all. */
    @Test
    public void nothingWithoutTheApp() throws Exception {
        phone("wifi", null);
        MainActivity a = tablet();
        settle();
        check(warpSwitch(a) == null, "no WARP line");
    }

    /** Over the hotspot: the phone answers first, then its status shows the result; the switch shows the press meanwhile and never flickers. */
    @Test
    public void onOverTheHotspot() throws Exception {
        Pretend p = phone("wifi", "{\"st\":\"off\"}");
        p.actReply = LATER;
        MainActivity a = tablet();
        settle();
        check(!warpSwitch(a).isChecked() && warpSwitch(a).isEnabled(), "off, and usable");
        pressWarp(a);
        settle();
        check(p.asked("/act?name=warp_on"), "asked of the phone");
        check(warpSwitch(a).isChecked() && !warpSwitch(a).isEnabled(), "shows the press, and waits");
        mustShow(a, "Connecting…");
        p.wifiFails = true; // the VPN's start cuts the phone app's connections for a moment
        p.btFails = true;
        later(3100);
        check(warpSwitch(a).isChecked(), "a lost answer is not a no");
        p.wifiFails = false;
        p.status = status("{\"st\":\"on\",\"said\":\"WARP is on.\"}");
        later(3100);
        check(warpSwitch(a).isChecked() && warpSwitch(a).isEnabled(), "on, and usable again");
        mustShow(a, "WARP is on.");
        mustShow(a, "This tablet's hotspot internet does not go through it");
        shot(a, "state-home-warp-on");
        p.status = status("{\"st\":\"on\",\"said\":\"WARP is on.\"}");
        pressWarp(a);
        settle();
        check(p.asked("/act?name=warp_off"), "and off again");
    }

    /** It did not connect: the switch goes back by itself, and the phone's reason is there. */
    @Test
    public void aPressThatCameToNothingGoesBack() throws Exception {
        Pretend p = phone("wifi", "{\"st\":\"off\"}");
        p.actReply = LATER;
        MainActivity a = tablet();
        settle();
        pressWarp(a);
        settle();
        p.status = status("{\"st\":\"off\",\"said\":\"WARP could not be switched on: the 1.1.1.1 app did not connect. The phone is locked: unlock it and try again.\"}");
        later(3100);
        check(!warpSwitch(a).isChecked() && warpSwitch(a).isEnabled(), "off again, and usable");
        mustShow(a, "The phone is locked: unlock it and try again.");
        shot(a, "state-home-warp-failed");
    }

    /** Over Bluetooth the answer is the result: no way back and forth until the next status. */
    @Test
    public void overBluetoothTheAnswerIsTheResult() throws Exception {
        Pretend p = phone("bt", "{\"st\":\"off\"}");
        p.actReply = "{\"ok\":true,\"out\":\"WARP is on.\"}";
        MainActivity a = tablet();
        settle();
        pressWarp(a);
        p.btDelayMs = 3000; // the next status takes a while and still says the old thing
        settle();
        check(warpSwitch(a).isChecked(), "stays on");
        mustShow(a, "WARP is on.");
        p.btDelayMs = 0;
    }

    /** Another tab and back while the press is on its way: the switch, built anew, still shows the press (review R8). */
    @Test
    public void aTabChangeKeepsThePress() throws Exception {
        Pretend p = phone("bt", "{\"st\":\"off\"}");
        p.actReply = "{\"ok\":true,\"out\":\"WARP is on.\"}";
        MainActivity a = tablet();
        settle();
        p.btDelayMs = 7000;
        pressWarp(a);
        settle();
        a.openTab(Tab.SPEED);
        settle();
        a.openTab(Tab.HOME);
        settle();
        check(warpSwitch(a).isChecked() && !warpSwitch(a).isEnabled(), "still the press");
        mustShow(a, "Connecting…");
        p.btDelayMs = 0;
        p.status = status("{\"st\":\"on\",\"said\":\"WARP is on.\"}");
        Thread.sleep(7000);
        settle();
        check(warpSwitch(a).isChecked() && warpSwitch(a).isEnabled(), "and then the answer");
    }

    /** What else can hold the phone's one VPN place. */
    @Test
    public void theOtherStates() throws Exception {
        Pretend p = phone("wifi", "{\"st\":\"dns\"}");
        MainActivity a = tablet();
        settle();
        check(warpSwitch(a).isChecked(), "connected");
        mustShow(a, "Only 1.1.1.1's DNS is on");
        p.status = status("{\"st\":\"other\"}");
        later(5100);
        check(!warpSwitch(a).isChecked() && warpSwitch(a).isEnabled(), "another VPN: off");
        mustShow(a, "Another VPN is on at the phone");
        p.status = status("{\"st\":\"own\"}");
        later(5100);
        check(!warpSwitch(a).isEnabled(), "LinkMeter's own: greyed");
        mustShow(a, "Activity Log is using the one VPN place");
        p.status = status("{\"st\":\"?\"}");
        later(5100);
        check(!warpSwitch(a).isEnabled(), "not known: greyed");
        mustShow(a, "whose it is could not be read");
    }
}
