package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/** Throwaway proofs of the round 75 review: F9, F14, F28, F29, F30, F33. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevMoreTest {
    private static final Class<?>[] NONE = new Class<?>[0];
    static void say(String s) { System.out.println("REV " + s); }
    static Object get(Object o, String f) throws Exception { return HoldAwakePreviewTest.get(o, f); }
    static void run(Object o, String n, Class<?>[] t, Object... a) throws Exception { HoldAwakePreviewTest.run(o, n, t, a); }

    @Test
    public void f14_realScreenAppAfterAnHour() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        Object app = RevRunAppTest.window(a, "com.novig.app", "Novig");
        run(app, "unsay", NONE);
        run(app, "focus", new Class<?>[] {boolean.class}, true);
        run(app, "focus", new Class<?>[] {boolean.class}, false);
        setField(app, "stoppedAt", SystemClock.elapsedRealtime());
        setField(app, "surfaceReady", false);
        setField(app, "started", false);
        ((Runnable) get(app, "autoPause")).run();
        say("f14 real=" + get(app, "real") + " paused=" + get(app, "paused") + " card: " + ((TextView) get(app, "pausedTitle")).getText() + " / " + ((TextView) get(app, "pausedText")).getText());
        later(65 * 60_000);
        say("f14 an hour later the card says: " + ((TextView) get(app, "pausedTitle")).getText() + " / " + ((TextView) get(app, "pausedText")).getText());
        run(app, "focus", new Class<?>[] {boolean.class}, true);
        say("f14 back after an hour: paused=" + get(app, "paused") + ", words: " + ((TextView) get(app, "msg")).getText().toString().replace('\n', '|'));
        ((Dialog) get(app, "dlg")).dismiss();
        // the same, but paused by hand and not left: it stays paused
        app = RevRunAppTest.window(a, "com.novig.app", "Novig");
        run(app, "unsay", NONE);
        run(app, "focus", new Class<?>[] {boolean.class}, true);
        run(app, "pauseByHand", NONE);
        run(app, "cameBack", NONE);
        say("f14 paused by hand, never left: paused=" + get(app, "paused"));
        ((Dialog) get(app, "dlg")).dismiss();
        Cfg.setStr(a, "host", "");
        settle();
    }

    @Test
    public void f33_touchLineAfterRunApp() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        Object screen = get(a, "cur");
        java.net.ServerSocket ss = new java.net.ServerSocket(0);
        final java.util.List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        Thread t = new Thread(() -> { try { while (true) { java.net.Socket s = ss.accept(); byte[] b = new byte[400]; int n = s.getInputStream().read(b); asked.add(n > 0 ? new String(b, 0, n).split("\r?\n")[0] : ""); s.close(); } } catch (Exception e) { /* over */ } });
        t.setDaemon(true); t.start();
        Client.portOverride = ss.getLocalPort();
        run(screen, "pauseForApp", NONE);
        settle();
        Cfg.setStr(a, "host", "127.0.0.1");
        asked.clear();
        run(screen, "resumeAfterApp", new Class<?>[] {boolean.class}, false);
        settle();
        int ctl = 0; for (String s : asked) if (s.contains("ctl")) ctl++;
        say("f33 after the Run app window closed the touch line was asked for " + ctl + " time(s); asked: " + asked);
        Cfg.setStr(a, "host", ""); Client.portOverride = 0; ss.close(); settle();
    }

    @Test
    public void f28_speedStartAnswerAfterLeaving() throws Exception {
        final PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.via = "wifi"; p.status = PreviewTest.Pretend.status(true, true);
        p.install();
        final java.util.concurrent.atomic.AtomicInteger polls = new java.util.concurrent.atomic.AtomicInteger();
        Call.reach = new Reach(new Reach.Wifi() {
            public boolean known() { return true; }
            public Client.Resp call(String m, String t, int ms) throws java.io.IOException {
                if (t.startsWith("/speed/")) { Client.Resp r = new Client.Resp(); r.code = 200; if (t.startsWith("/speed/status")) { polls.incrementAndGet(); r.body = "{\"phase\":" + SpeedTest.DOWN + ",\"n\":0,\"pts\":[]}"; } else r.body = "{\"ok\":true}"; return r; }
                return p.answer(t);
            }
        }, new Reach.Bluetooth() { public boolean ready() { return false; } public Client.Resp call(String m, String t, int ms, boolean x) throws java.io.IOException { throw new java.io.IOException("no"); } }, SystemClock::elapsedRealtime);
        MainActivity a = PreviewTest.tablet(); settle();
        a.openTab(Tab.SPEED); settle();
        Object speed = get(a, "cur");
        setField(speed, "running", false);
        a.openTab(Tab.HOME); settle();
        a.openTab(Tab.SPEED);
        setField(speed, "running", false);
        run(speed, "toggle", NONE); // Start
        a.openTab(Tab.HOME);        // left before the answer is handled
        settle();
        int b = polls.get();
        for (int i = 0; i < 6; i++) later(1000);
        say("f28 left before the start's answer: polling=" + get(speed, "polling") + ", asked for the speed " + (polls.get() - b) + " more time(s) in about 6 s while another tab is shown");
        a.openTab(Tab.SPEED); settle();
        b = polls.get(); settle();
        say("f28 back on the tab: polling=" + get(speed, "polling") + " asked " + (polls.get() - b) + " time(s) in 1 s, button=" + ((TextView) get(speed, "button")).getText());
        a.openTab(Tab.HOME); settle();
    }

    @Test
    public void f29_fastExtra() throws Exception {
        final PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.install();
        MainActivity a = PreviewTest.tablet(); settle();
        Cfg.setFastWanted(a, false);
        run(a, "onNewIntent", new Class<?>[] {Intent.class}, new Intent(a, MainActivity.class).putExtra("fast", true));
        settle();
        say("f29 another app's intent with the extra: Fast Wi-Fi wanted = " + Cfg.fastWanted(a));
        Cfg.setFastWanted(a, false);
        try {
            Field f = MainActivity.class.getDeclaredField("fastAllowedUntil"); f.setAccessible(true); f.set(null, SystemClock.elapsedRealtime() + 60_000);
            later(40_000);
            run(a, "onNewIntent", new Class<?>[] {Intent.class}, new Intent(a, MainActivity.class).putExtra("fast", true));
            settle();
            say("f29 the tile's own press, 40 s in a lock screen: Fast Wi-Fi wanted = " + Cfg.fastWanted(a));
            Cfg.setFastWanted(a, false);
            run(a, "onNewIntent", new Class<?>[] {Intent.class}, new Intent(a, MainActivity.class).putExtra("fast", true));
            settle();
            say("f29 a second intent right after: Fast Wi-Fi wanted = " + Cfg.fastWanted(a));
        } catch (NoSuchFieldException e) { say("f29 (this version has no such check)"); }
        Cfg.setFastWanted(a, false);
    }

    @Test
    public void f30_sharesSurvive() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        File f = new File(c.getFilesDir(), "photo 1.jpg"); Files.write(f.toPath(), "PICTURE".getBytes());
        Uri u = null; Uri u2 = null;
        for (java.lang.reflect.Method m : ShareProvider.class.getDeclaredMethods()) if (m.getReturnType() == Uri.class && m.getParameterCount() == 2 && m.getParameterTypes()[1] == File.class) { m.setAccessible(true); u = (Uri) m.invoke(null, c, f); }
        Thread.sleep(500);
        Field files = ShareProvider.class.getDeclaredField("FILES"); files.setAccessible(true);
        ((Map<?, ?>) files.get(null)).clear(); // LinkMeter was closed: a new process knows nothing
        try { Field l = ShareProvider.class.getDeclaredField("loaded"); l.setAccessible(true); l.set(null, false); } catch (NoSuchFieldException e) { /* older */ }
        ShareProvider sp = Robolectric.buildContentProvider(ShareProvider.class).create("com.tj.linkmeter.share").get();
        try (ParcelFileDescriptor d = sp.openFile(u, "r"); FileInputStream in = new FileInputStream(d.getFileDescriptor())) { byte[] b = new byte[20]; int n = in.read(b); say("f30 after a restart the address gives: " + new String(b, 0, n)); }
        catch (Exception e) { say("f30 after a restart: " + e); }
        try { sp.openFile(u, "rw"); say("f30 writing: ALLOWED"); } catch (Exception e) { say("f30 writing: refused"); }
        try { sp.openFile(Uri.parse("content://com.tj.linkmeter.share/f/abcdef/x"), "r"); say("f30 a guess: ALLOWED"); } catch (Exception e) { say("f30 a guess: refused"); }
        // 130 shares in one go
        for (java.lang.reflect.Method m : ShareProvider.class.getDeclaredMethods()) if (m.getReturnType() == Uri.class && m.getParameterCount() == 2 && m.getParameterTypes()[1] == File.class) { m.setAccessible(true); long t0 = System.nanoTime(); for (int i = 0; i < 130; i++) u2 = (Uri) m.invoke(null, c, f); say("f30 130 shares: " + (System.nanoTime() - t0) / 1_000_000 + " ms on the caller's thread, kept " + ((Map<?, ?>) files.get(null)).size()); }
        Thread.sleep(1500);
        File list = new File(c.getFilesDir(), "shares.json");
        say("f30 the list on disk: " + (list.isFile() ? list.length() + " bytes, " + Json.parseObject(new String(Files.readAllBytes(list.toPath()))).size() + " entries" : "none"));
    }

    @Test
    public void f9_restoreOnce() throws Exception {
        final PreviewTest.Pretend p = new PreviewTest.Pretend();
        p.install();
        MainActivity a = PreviewTest.tablet(); settle();
        p.targets.clear();
        ControlTab.restoreDialog(a); ControlTab.restoreDialog(a); ControlTab.restoreDialog(a);
        settle();
        int n = 0; for (String s : p.targets) if (s.contains("name=restore")) n++;
        say("f9 three presses in a row: the phone was asked " + n + " time(s); dialog shown: " + (ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing()));
        ShadowDialog.getLatestDialog().dismiss();
        ControlTab.restoreDialog(a); settle();
        n = 0; for (String s : p.targets) if (s.contains("name=restore")) n++;
        say("f9 pressed again after the answer: " + n + " in all");
        ShadowDialog.getLatestDialog().dismiss();
    }
}
