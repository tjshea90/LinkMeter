package com.tj.linkmeter;

import static org.robolectric.Shadows.shadowOf;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import rikka.shizuku.Shizuku;

/**
 * The phone's half of the WARP switch: the real {@code Warp.set}, {@code Screen} and {@code PhonePin} against a pretend phone (screen, lock screen, shell), in
 * real time. Two requests meet on it in the ways that matter: a Wake, a finger, a call.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class WarpPhonePreviewTest {
    static Context app() { return RuntimeEnvironment.getApplication(); }
    static PowerManager pm() { return app().getSystemService(PowerManager.class); }
    static KeyguardManager km() { return app().getSystemService(KeyguardManager.class); }

    /** The pretend phone. */
    static final class World implements Shizuku.Shell {
        volatile boolean on;
        volatile boolean keyguard = true;
        volatile boolean deviceLocked = true;
        volatile boolean vpn;
        volatile boolean shut;
        volatile boolean leftOut; // the user has left LinkMeter out of the VPN, in the 1.1.1.1 app
        volatile String pin = "1234";
        volatile String app = ""; // what is in front when unlocked, or over the lock screen
        volatile boolean overLock; // an activity over the lock screen (a call): digits and swipes go there
        volatile long warpMs = 2500;
        volatile long wakeMs = 300;
        volatile int typed;
        volatile int pressesWhileLocked;
        final StringBuilder log = new StringBuilder();
        final long t0 = System.nanoTime();

        synchronized void note(String s) {
            log.append(String.format(java.util.Locale.US, "   %5.2f s  %s%n", (System.nanoTime() - t0) / 1e9, s));
        }

        void apply() {
            shadowOf(pm()).turnScreenOn(on);
            shadowOf(km()).setKeyguardLocked(keyguard);
            shadowOf(km()).setIsDeviceLocked(deviceLocked);
            shadowOf(km()).setIsKeyguardSecure(true);
        }

        android.net.Network vpnNet;

        /** The VPN as the app's process sees it, too; whose it is was asked before. */
        synchronized void vpn(boolean up) {
            vpn = up;
            android.net.ConnectivityManager cm = app().getSystemService(android.net.ConnectivityManager.class);
            if (vpnNet != null) { shadowOf(cm).removeNetwork(vpnNet); vpnNet = null; }
            if (up) {
                vpnNet = org.robolectric.shadows.ShadowNetwork.newInstance(17);
                android.net.NetworkCapabilities nc = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
                shadowOf(nc).addTransportType(android.net.NetworkCapabilities.TRANSPORT_VPN);
                android.net.NetworkInfo info = org.robolectric.shadows.ShadowNetworkInfo.newInstance(android.net.NetworkInfo.DetailedState.CONNECTED, 17, 0, true, android.net.NetworkInfo.State.CONNECTED);
                shadowOf(cm).addNetwork(vpnNet, info);
                if (!leftOut) { shadowOf(cm).setActiveNetworkInfo(info); }
                shadowOf(cm).setNetworkCapabilities(vpnNet, nc);
                try {
                    java.lang.reflect.Method m = Warp.class.getDeclaredMethod("know", String.class, int.class);
                    m.setAccessible(true);
                    m.invoke(null, "OK on 10234 " + vpnNet.getNetworkHandle(), 2);
                } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }
        }

        synchronized void wake(String who) { if (!on) { on = true; apply(); note("SCREEN ON (" + who + ")"); } }
        synchronized void sleep(String who) { if (on) { on = false; keyguard = true; deviceLocked = true; apply(); note("SCREEN OFF, locked (" + who + ")"); } }
        synchronized void unlock(String who) { if (keyguard) { keyguard = false; apply(); note("UNLOCKED (" + who + ")"); }
            new Thread(() -> { try { Thread.sleep(150); } catch (InterruptedException e) { } synchronized (World.this) { if (!keyguard) { deviceLocked = false; apply(); } } }).start(); }

        @Override
        public String exec(String cmd) throws InterruptedException {
            String c = cmd.replaceAll("^\\(", "").replaceAll("\\) 2>&1; echo.*$", "");
            if (c.contains("ShellMain warp ")) {
                boolean wantOn = c.trim().endsWith("on");
                Thread.sleep(700); // the helper's start
                note("helper: warp " + (wantOn ? "on" : "off") + " begins (screen " + (on ? "on" : "off") + ", " + (deviceLocked ? "locked" : "unlocked") + ")");
                boolean dark = !on;
                if (dark) { wake("helper"); }
                Thread.sleep(1200);
                boolean reaches = !(keyguard && deviceLocked);
                if (!reaches) { pressesWhileLocked++; }
                Thread.sleep(warpMs);
                if (reaches) { vpn(wantOn); }
                if (dark) { sleep("helper"); }
                note("helper: warp " + (wantOn ? "on" : "off") + (reaches ? " done" : ": the press never arrived"));
                return reaches ? wantOn ? "OK on 10234 " + vpnNet.getNetworkHandle() + (shut ? " shut" : "") : "OK off -1 0" : "ERR " + WarpRules.didNot(wantOn);
            }
            if (c.contains("ShellMain sleep")) {
                Thread.sleep(700);
                sleep("Sleep");
                return "OK";
            }
            if (c.contains("input swipe")) {
                Thread.sleep(150);
                wake("swipe");
                Thread.sleep(950);
                note("swiped up" + (overLock ? " in the activity over the lock screen" : keyguard ? " on the lock screen" : " IN AN APP: " + app));
                return "";
            }
            if (c.contains("input keyevent") && c.contains("input keyevent 66")) {
                Thread.sleep(250);
                typed++;
                String keys = c.replaceAll("^.*?input keyevent ", "").replaceAll(";.*$", "").trim();
                StringBuilder digits = new StringBuilder();
                for (String k : keys.split(" +")) { digits.append((char) ('0' + Integer.parseInt(k) - 7)); }
                note("PIN typed " + (overLock ? "INTO THE ACTIVITY OVER THE LOCK SCREEN" : keyguard ? "on the lock screen" : "INTO AN APP"));
                Thread.sleep(400);
                if (!overLock && keyguard && on && digits.toString().equals(pin)) { unlock("PIN"); }
                return "";
            }
            if (c.contains("input keyevent 224") || c.contains("KEYCODE_WAKEUP")) {
                Thread.sleep(wakeMs);
                wake("wake key");
                return "";
            }
            if (c.contains("input keyevent 223")) {
                Thread.sleep(200);
                sleep("sleep key");
                return "";
            }
            note("other: " + c);
            return "";
        }

        String state() { return "screen " + (on ? "ON" : "off") + ", " + (keyguard ? "LOCKED" : "UNLOCKED") + ", VPN " + (vpn ? "on" : "off"); }
    }

    World w;
    final AtomicBoolean ticking = new AtomicBoolean();
    Thread ticker;

    @Before
    public void setUp() throws Exception {
        w = new World();
        w.apply();
        Shizuku.shell = w;
        Cfg.setMode(app(), Cfg.PHONE);
        PhonePin.set(app(), "1234");
        org.robolectric.shadows.ShadowPackageManager spm = shadowOf(app().getPackageManager());
        android.content.pm.PackageInfo pi = new android.content.pm.PackageInfo();
        pi.packageName = WarpRules.PACKAGE;
        pi.applicationInfo = new android.content.pm.ApplicationInfo();
        pi.applicationInfo.packageName = WarpRules.PACKAGE;
        pi.applicationInfo.uid = 10234;
        spm.installPackage(pi);
        java.lang.reflect.Field f = Warp.class.getDeclaredField("uidAt");
        f.setAccessible(true);
        f.setLong(null, Long.MIN_VALUE / 2);
        ticking.set(true);
        final long[] at = {System.nanoTime()};
        ticker = new Thread(() -> {
            while (ticking.get()) {
                try { Thread.sleep(5); } catch (InterruptedException e) { return; }
                long now = System.nanoTime();
                long ms = (now - at[0]) / 1_000_000;
                if (ms > 0) { at[0] += ms * 1_000_000; ShadowSystemClock.advanceBy(Duration.ofMillis(ms)); }
            }
        }, "ticker");
        ticker.start();
    }

    @After
    public void tearDown() throws Exception {
        ticking.set(false);
        ticker.join();
        Shizuku.shell = null;
    }

    /** What the phone's request thread does with a request of the tablet. */
    static Thread request(World w, String what, long afterMs, Body b) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(afterMs);
                w.note("-> " + what);
                long s = System.nanoTime();
                String r = b.run();
                w.note("<- " + what + ": " + r + String.format(java.util.Locale.US, "  (%.1f s)", (System.nanoTime() - s) / 1e9));
            } catch (Exception e) {
                w.note("<- " + what + ": " + e);
            }
        }, what);
        t.start();
        return t;
    }

    interface Body { String run() throws Exception; }

    static String screen(String path) throws IOException {
        Http.Req r = new Http.Req();
        r.method = "POST";
        int q = path.indexOf('?');
        r.path = q < 0 ? path : path.substring(0, q);
        if (q >= 0) { for (String kv : path.substring(q + 1).split("&")) { String[] p = kv.split("="); r.query.put(p[0], p[1]); } }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Screen.serve(app(), r, out);
        String s = out.toString("UTF-8");
        return s.substring(s.indexOf("\r\n\r\n") + 4);
    }

    void end(String title, Thread... all) throws Exception {
        for (Thread t : all) { t.join(60_000); }
        Thread.sleep(500);
        System.out.println("==== " + title);
        System.out.print(w.log);
        System.out.println("   AT THE END: " + w.state() + "; PIN typed " + w.typed + " time(s), counts " + PhonePin.state(app()) + "; status " + Warp.status(app()));
        check(!Warp.status(app()).optBoolean("busy"), "never left busy");
    }

    static void check(boolean ok, String what) {
        if (!ok) { throw new AssertionError(what); }
    }

    void darkAndLocked(String why) { check(!w.on && w.keyguard && w.deviceLocked, why + ": " + w.state()); }

    void openInTheHand(String why) { check(w.on && !w.keyguard, why + ": " + w.state()); }

    boolean said(String part) { return w.log.indexOf(part) >= 0; }

    @Test
    public void darkAndLockedWithTheSavedPin() throws Exception {
        end("dark and locked, PIN saved, WARP on (over the hotspot)", request(w, "warp_on", 0, () -> Warp.set(app(), true, false)));
        check(w.vpn && w.typed == 1 && w.pressesWhileLocked == 0, "opened for the press");
        darkAndLocked("and locked again");
    }

    @Test
    public void aWakeThatWasOnItsWayStays() throws Exception {
        end("Wake pressed, and WARP 1.5 s later (Wake still types the PIN)",
                request(w, "Wake", 0, () -> screen("/screen/on")),
                request(w, "warp_on", 1500, () -> Warp.set(app(), true, false)));
        check(w.vpn, "on");
        openInTheHand("the phone was woken by the user, not by WARP");
    }

    @Test
    public void aWakeDuringTheSwitchStays() throws Exception {
        end("WARP pressed, Wake while the helper is at work",
                request(w, "warp_on", 0, () -> Warp.set(app(), true, false)),
                request(w, "Wake", 5000, () -> screen("/screen/on")));
        check(w.vpn, "on");
        openInTheHand("not put to sleep under the Wake");
    }

    @Test
    public void aFingerThatOpensThePhoneKeepsIt() throws Exception {
        w.wakeMs = 700;
        Thread t = request(w, "warp_on", 0, () -> Warp.set(app(), true, false));
        Thread f = request(w, "the user's finger opens the phone", 1000, () -> { w.unlock("finger"); w.app = "Maps"; return "in the hand"; });
        end("the user opens the phone by finger just as WARP begins", t, f);
        check(w.vpn, "on");
        openInTheHand("the phone does not go dark in the hand");
    }

    @Test
    public void aPhoneInUseIsLeftAlone() throws Exception {
        w.on = true; w.keyguard = false; w.deviceLocked = false; w.app = "Maps"; w.apply();
        end("the phone is in use, unlocked", request(w, "warp_on", 0, () -> Warp.set(app(), true, false)));
        check(w.vpn && w.typed == 0, "nothing typed");
        openInTheHand("still in use");
    }

    /** A call's screen lies over the lock screen: the PIN would be typed into the call. */
    @Test
    public void duringACallThePinIsNotTyped() throws Exception {
        w.overLock = true;
        app().getSystemService(android.media.AudioManager.class).setMode(android.media.AudioManager.MODE_IN_CALL);
        end("a call is on (its screen lies over the lock screen), WARP on", request(w, "warp_on", 0, () -> Warp.set(app(), true, true)));
        check(w.typed == 0 && !w.vpn && said("a call is on"), "refused with the reason");
        w.overLock = false;
        app().getSystemService(android.media.AudioManager.class).setMode(android.media.AudioManager.MODE_NORMAL);
        end("the call is over", request(w, "warp_on", 0, () -> Warp.set(app(), true, true)));
        check(w.vpn && w.typed == 1, "afterwards it works, the PIN was not used up");
    }

    /** Dark for a few seconds only, so not locked yet at the press; it is locked when "on" has to be taken back. */
    @Test
    public void aVpnThatShutsTheTabletOutIsTakenBackFromALockedPhone() throws Exception {
        w.keyguard = false; w.deviceLocked = false; w.shut = true; w.apply();
        end("dark, not locked yet; the VPN shuts the tablet out", request(w, "warp_on", 0, () -> Warp.set(app(), true, false)));
        check(!w.vpn && said("NotDone"), "taken back, and said");
        darkAndLocked("dark and locked at the end");
    }

    /** The user has left LinkMeter out of the VPN: it goes on hearing the hotspot, whatever the VPN takes. */
    @Test
    public void aVpnThatLeavesLinkMeterOutStaysOn() throws Exception {
        w.shut = true; w.leftOut = true;
        end("the VPN takes everything, but not LinkMeter", request(w, "warp_on", 0, () -> Warp.set(app(), true, false)));
        check(w.vpn && !said("NotDone"), "stays on");
    }

    @Test
    public void aWrongPinIsNotTypedForEver() throws Exception {
        w.pin = "9999";
        for (int i = 1; i <= 3; i++) {
            end("wrong PIN saved, press " + i, request(w, "warp_on", 0, () -> Warp.set(app(), true, true)));
        }
        check(w.typed == 2 && !w.vpn, "twice, never a third time");
        darkAndLocked("locked");
    }

    @Test
    public void withoutAPinItIsSaidAtOnce() throws Exception {
        PhonePin.set(app(), "");
        end("no PIN saved", request(w, "warp_on", 0, () -> Warp.set(app(), true, false)));
        check(!w.vpn && w.typed == 0 && !said("SCREEN ON") && said("locked"), "nothing lit, the reason said");
    }
}
