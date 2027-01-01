package com.tj.linkmeter;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.WindowManager;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Phone only: lets the paired tablet see and control the phone's screen. A picture of the screen is
 * taken through Shizuku, shrunk to a small JPEG and sent; taps, swipes, keys, text and the PIN are
 * typed in through Shizuku too. Nothing runs unless the tablet's Screen tab is open and asks.
 * The PIN is checked to be digits, used once, and never stored or logged.
 */
final class Screen {
    /**
     * Keys the tablet may press: home, back, volume, power, menu, recents, sleep, wake, and the keys used
     * to type and move around (arrows, enter, tab, escape, backspace, delete, page and home/end keys).
     */
    private static final int[] KEYS = {3, 4, 24, 25, 26, 82, 187, 223, 224,
        19, 20, 21, 22, 23, 61, 66, 67, 92, 93, 111, 112, 122, 123};

    /** Video and touch connections that are open right now. While any is open the tablet is still there. */
    private static final AtomicInteger OPEN = new AtomicInteger();

    static int openStreams() {
        return OPEN.get();
    }

    private Screen() {}

    private static boolean allowedKey(int code) {
        for (int k : KEYS) {
            if (k == code) {
                return true;
            }
        }
        return false;
    }

    private static String body(Http.Req r, int max) throws IOException {
        int n = (int) Math.max(0, Math.min(r.length, max)); // audit 2026-12-13 (23): a negative length is an empty body, not a 500
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int k = r.body.read(b, off, n - off);
            if (k < 0) {
                break;
            }
            off += k;
        }
        return new String(b, 0, off, StandardCharsets.UTF_8);
    }

    private static void ok(OutputStream out, String text) throws IOException {
        Http.json(out, 200, "{\"ok\":true,\"out\":" + org.json.JSONObject.quote(text) + "}");
    }

    static void serve(Context c, Http.Req r, OutputStream out) throws IOException {
        if ("/screen/profile".equals(r.path)) {
            profile(c, r, out); // before the switch check: ending a session must always work
            return;
        }
        // Sleep, Wake and "is it on" are power switches (like Standby and Screen off, which never asked this switch): they pass.
        // Seeing the screen, touching it and typing stay behind the phone's "Let the tablet see and control this screen".
        if (!RemoteRoutes.screenPower(r.path) && !Cfg.screenControl(c)) {
            Http.err(out, 403, "Screen control is turned off on the phone.");
            return;
        }
        RemoteProfile.seen();
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        if ("/screen/state".equals(r.path)) {
            // "vn" is this phone's app version, so the tablet can tell if the phone was left on an older build.
            String vn = Updater.versionName(c).replaceAll("[^0-9A-Za-z._-]", "");
            Http.json(out, 200, "{\"on\":" + phoneAwake(c, pm) + ",\"locked\":" + km.isKeyguardLocked()
                    + ",\"prof\":" + RemoteProfile.isOn(c) + ",\"ds\":" + displayState(c) + ",\"vn\":\"" + vn + "\"}");
            return;
        }
        if (PhoneTidy.resting() && !RemoteRoutes.screenPower(r.path) && !"/screen/appdark".equals(r.path)) {
            // a moment after "put the phone to rest": a tablet that tries again now would light the screen, type the PIN and start the app
            // in the middle of the sleep (see PhoneTidy)
            Http.err(out, 409, "The phone is going to rest, so it shows nothing of itself for a moment.");
            return;
        }
        if (!Priv.ready()) {
            Http.err(out, 409, "The phone can't do that: " + Priv.stateText(Priv.state()) + ".");
            return;
        }
        try {
            switch (r.path) {
                case "/screen/frame":
                    frame(c, r, out, pm);
                    break;
                case "/screen/apps":
                    apps(c, out);
                    break;
                case "/screen/appicon": // round 42: one app's icon as a PNG for the tablet's app drawer (?p=package&px=24..192)
                    appIcon(c, out, r.q("p").replaceAll("[^0-9A-Za-z._]", ""), r.q("px"));
                    break;
                case "/screen/launch": // round 39: open another app on the display already shown on the tablet (no new display, no restart)
                    Http.json(out, 200, launchHere(c, r.q("app").replaceAll("[^0-9A-Za-z._]", ""), r.q("rw")));
                    break;
                case "/screen/top": // round 74: which app is really in front on the display shown on the tablet
                    Http.json(out, 200, topApp(c));
                    break;
                case "/screen/appclose": // the tablet's "Close app": stop the app that was shown there
                    // ?end=1 (round 74): the Run app window itself was closed, so nothing of it may wait for the tablet either
                    Http.json(out, 200, closeApp(c, r.q("app").replaceAll("[^0-9A-Za-z._]", ""), "1".equals(r.q("end"))));
                    break;
                case "/screen/appdark": // what the black screen / panel off did; ?restore=1 puts the phone's screen back now
                    if ("1".equals(r.q("restore"))) {
                        AppDark.restore(c);
                    }
                    Http.json(out, 200, "{\"s\":" + org.json.JSONObject.quote(AppDark.status()
                            + (AppSession.status().isEmpty() ? "" : " | " + AppSession.status())) + ",\"black\":" + BlackoutActivity.showing() + "}");
                    break;
                case "/screen/vstat": // round 47: how the video of the last built-in run is going, for the Run app's numbers
                    Http.json(out, 200, videoStats(c, pm));
                    break;
                case "/screen/video": {
                    OPEN.incrementAndGet();
                    // From here on the phone checks this connection itself and ends it if the tablet vanishes (StreamGuard, GuardRules).
                    StreamGuard.open(r.sock);
                    // While the picture of an app, or of the phone's screen with its panel off, is being sent, the phone must not fall asleep
                    // (an app on a display of its own stops with it, and a sleeping phone shows nothing). The dimmed screen lock does that: it
                    // is a short lease that the guard renews only while this stream is open and the tablet is heard, and it is let go when
                    // the video ends, and the screen/panel is put back by AppDark.stop.
                    PowerManager.WakeLock screenLock = null;
                    // round 43 (Gemini C3): also for the phone's own screen while the tablet keeps it on (?hold=1, sent when the Screen
                    // tab's "keep the phone's screen on" is more than 0): the phone's own screen timeout ended a video that was only watched
                    if (!r.q("app").isEmpty() || !r.q("launch").isEmpty() || "1".equals(r.q("panel")) || "1".equals(r.q("hold"))) {
                        screenLock = StreamGuard.holdScreen(c, "LinkMeter:app-display");
                    }
                    DARK_STARTED.set(Boolean.FALSE);
                    SESSION_BEGUN.set(Boolean.FALSE);
                    SESSION_GEN.set(-1);
                    // round 43 (Tj said yes): the phone's own screen at 60 Hz while the Screen tab shares it (?hz=60), put back after
                    // (MirrorRate). Never for Run app or an app kept on the phone's own screen (Novig).
                    final boolean rate60 = r.q("app").isEmpty() && r.q("launch").isEmpty() && "60".equals(r.q("hz")) && !"1".equals(r.q("panel")) && pm.isInteractive(); // review R10: not with the panel switched off (untried together)
                    if (rate60) {
                        MirrorRate.begin(c);
                    }
                    try {
                        video(c, r, out, pm);
                    } finally {
                        if (rate60) {
                            MirrorRate.end(c);
                        }
                        AppDark.stop(c, DARK_STARTED.get());
                        DARK_STARTED.set(Boolean.FALSE);
                        AppSession.end(c, SESSION_BEGUN.get(), SESSION_GEN.get());
                        SESSION_BEGUN.set(Boolean.FALSE);
                        SESSION_GEN.set(-1);
                        StreamGuard.release(screenLock);
                        StreamGuard.close(r.sock);
                        OPEN.decrementAndGet();
                        letGoLive(); // last: a newer app request waits for all of the above (round 40, H1)
                    }
                    break;
                }
                case "/screen/audio": // the phone's sound for an app shown on the tablet: AAC packets, see AudioHelper
                    OPEN.incrementAndGet();
                    StreamGuard.open(r.sock);
                    try {
                        audio(c, r, out);
                    } finally {
                        StreamGuard.close(r.sock);
                        OPEN.decrementAndGet();
                    }
                    break;
                case "/screen/clip": // round 50: the shared clipboard (GET reads the phone's, POST puts the tablet's text there)
                    clip(c, r, out);
                    break;
                case "/screen/shot": // round 62: the tablet's Screenshot button (?app=1: the app shown there; else the phone's own screen)
                    shot(c, r, out, pm);
                    break;
                case "/screen/ctl":
                    OPEN.incrementAndGet();
                    StreamGuard.open(r.sock);
                    try {
                        ctl(c, r, out);
                    } finally {
                        StreamGuard.close(r.sock);
                        OPEN.decrementAndGet();
                    }
                    break;
                case "/screen/tap":
                    run(out, "input tap " + num(r, "x") + " " + num(r, "y"), "Tapped.");
                    break;
                case "/screen/swipe": {
                    long ms = Math.max(50, Math.min(3000, r.qLong("ms", 300)));
                    run(out, "input swipe " + num(r, "x1") + " " + num(r, "y1") + " " + num(r, "x2") + " "
                            + num(r, "y2") + " " + ms, "Swiped.");
                    break;
                }
                case "/screen/key": {
                    int code = (int) r.qLong("code", -1);
                    if (!allowedKey(code)) {
                        Http.err(out, 400, "That key is not allowed.");
                    } else {
                        run(out, "input keyevent " + code, "Done.");
                    }
                    break;
                }
                case "/screen/on":
                    power(c, r, out, pm, true);
                    break;
                case "/screen/off":
                    power(c, r, out, pm, false);
                    break;
                case "/screen/text": {
                    String t = body(r, 120);
                    if (t.isEmpty() || !t.matches("[A-Za-z0-9 .,@_+:/=-]*")) {
                        Http.err(out, 400, "Only letters, numbers and simple punctuation can be typed.");
                    } else {
                        run(out, "input text '" + t.replace(" ", "%s") + "'", "Typed.");
                    }
                    break;
                }
                case "/screen/pin": { // a PIN typed by hand on the tablet: not counted (PhonePin), but never mixed with an automatic one (R6)
                    String pin = body(r, 40).trim();
                    String said;
                    synchronized (UNLOCK_LOCK) {
                        said = unlock(c, km, pm, pin, new int[1]);
                    }
                    ok(out, said);
                    break;
                }
                case "/screen/pinsave": { // the PIN kept on the phone (PhonePin): 4 to 16 digits, or empty to forget it
                    String p = body(r, 40).trim();
                    if (!p.isEmpty() && !PhonePin.valid(p)) {
                        Http.err(out, 400, "A PIN is 4 to 16 digits.");
                    } else {
                        // sync=1 (round 76, F2): the tablet only sends the PIN it has again, once per run. The same PIN is no news: the count of
                        // wrong tries stays, else a PIN that is no longer right was typed again after every restart of the tablet's app
                        if (!"1".equals(r.q("sync")) || !p.equals(PhonePin.get(c))) {
                            PhonePin.set(c, p);
                        }
                        ok(out, p.isEmpty() ? "The phone no longer keeps a PIN." : "The phone keeps the PIN and types it after a Wake.");
                    }
                    break;
                }
                case "/screen/location": { // the side bar's Location button: ?on=1|0 switches, none reads; during an app it goes back when the app is left
                    String on = r.q("on");
                    Http.json(out, 200, AppSession.location(c, on.isEmpty() ? null : Boolean.valueOf("1".equals(on))));
                    break;
                }
                case "/screen/pinstate":
                    Http.json(out, 200, "{\"pin\":\"" + PhonePin.state(c) + "\",\"locked\":" + km.isKeyguardLocked() + "}");
                    break;
                default:
                    Http.err(out, 404, "unknown request");
                    break;
            }
        } catch (IllegalArgumentException e) {
            Http.err(out, 400, String.valueOf(e.getMessage()));
        }
    }

    /**
     * The remote session's effect on the phone: POST ?keep=ms&dim=0..255 starts or updates it, POST ?end=1
     * puts everything back, GET says what it is doing. See RemoteProfile.
     */
    private static void profile(Context c, Http.Req r, OutputStream out) throws IOException {
        try {
            if ("POST".equals(r.method)) {
                if (!Priv.ready()) {
                    Http.err(out, 409, "The phone can't do that: " + Priv.stateText(Priv.state()) + ".");
                } else if ("1".equals(r.q("end"))) {
                    ok(out, RemoteProfile.end(c));
                } else if (!Cfg.screenControl(c)) {
                    Http.err(out, 403, "Screen control is turned off on the phone.");
                } else {
                    ok(out, RemoteProfile.begin(c, r.qLong("keep", 0), (int) r.qLong("dim", -1)));
                }
            } else {
                ok(out, RemoteProfile.status(c));
            }
        } catch (IOException e) {
            Http.err(out, 409, String.valueOf(e.getMessage()));
        } catch (IllegalArgumentException e) {
            Http.err(out, 400, String.valueOf(e.getMessage()));
        }
    }

    /** A whole number from the request, kept in a sane range so it can't carry anything else. */
    private static long num(Http.Req r, String key) {
        long v = r.qLong(key, Long.MIN_VALUE);
        if (v < 0 || v > 20000) {
            throw new IllegalArgumentException("bad " + key);
        }
        return v;
    }

    /** The display's own state: 1 off, 2 on, 3 doze (the Always-On Display), 4 doze suspended, 5 VR, 6 on suspended; 0 unknown. */
    private static int displayState(Context c) {
        try {
            DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            return d == null ? 0 : d.getState();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Is the phone itself in use? Android says "interactive" for the whole phone, and an app that waits on a display of its own (HeldApp) can
     * keep that true with the phone's own screen dark: its screen decides then.
     */
    static boolean phoneAwake(Context c, PowerManager pm) {
        return pm.isInteractive() && !(HeldApp.waiting() && displayState(c) == Display.STATE_OFF);
    }

    /** Runs one shell command for Sleep or Wake; what happened, in a few words, for the trace. */
    private static String press(String cmd) {
        try {
            Priv.Result res = Priv.run(cmd, 10);
            return res.ok() ? "done" : (res.out.isEmpty() ? "failed" : res.out);
        } catch (IOException e) {
            return String.valueOf(e.getMessage()); // Shizuku went away in the middle of it
        }
    }

    /**
     * Wakes or sleeps the phone with the steps in PowerSequence (the exact methods first, each checked, the power key last
     * and only if needed; tested on a computer with a simulated phone). The answer says what the phone really is afterwards
     * ("on" = awake, "ds" = the display state) and what was tried ("how"), so a Sleep that "does nothing" can be understood
     * from the tablet. With ?nodoze=1 the display goes fully dark instead of showing the Always-On Display.
     */
    private static void power(final Context c, Http.Req r, OutputStream out, final PowerManager pm, final boolean wantOn)
            throws IOException {
        final boolean noDoze = !wantOn && "1".equals(r.q("nodoze"));
        // Run app's Wake and Sleep say which tablet run and which pick they come from (PowerOrder); nothing else does
        final String origin = PowerOrder.origin(r.q("o"));
        final long gen = PowerOrder.gen(r.q("g"));
        final long arrived = System.currentTimeMillis();
        final long t0 = SystemClock.elapsedRealtime();
        PowerSequence.Result res = null;
        String unlocked = "";
        String waitNote = "";
        // One Wake or Sleep at a time, the PIN included: the tablet's Sleep (a Cancel in the app list) that arrives while its Wake is still
        // being carried out used to run in the middle of it, and the Wake then finished last: the phone stayed awake and unlocked.
        boolean held = false;
        long waited = 0;
        boolean late = false;
        PowerSequence.Result back = null; // the Sleep this Wake did itself when a later Sleep overtook it (round 35: its result is reported)
        if (wantOn) {
            USES.incrementAndGet();
        } else {
            // Said before the wait, not after it: a Wake of an earlier pick that is being carried out right now sees it before it unlocks
            // the phone (below), and so does one that the 20 s safety valve let run at the same time as this Sleep.
            ORDER.sleeping(origin, gen);
        }
        try {
            held = POWER.tryLock(POWER_WAIT_S, TimeUnit.SECONDS);
            waited = SystemClock.elapsedRealtime() - t0;
            if (!held) {
                // The safety valve (audit 4, D1b): the other Wake or Sleep is stuck (Shizuku slow to answer). Waiting for ever would hold one of the
                // request threads (16 at most) per press; the tablet gave up on this request already. Said in the answer and in the Probe's log.
                waitNote = "went ahead after waiting " + POWER_WAIT_S + " s for another Wake or Sleep";
            }
            if (wantOn && ORDER.overtaken(origin, gen)) {
                res = null; // a Sleep the tablet sent after this Wake was carried out already: the Wake is not
            } else {
                res = powerLocked(c, wantOn, noDoze); // (not powerNow: that would wait for the lock a second time when the wait above timed out)
                if (wantOn && ORDER.overtaken(origin, gen)) {
                    // the tablet's Sleep for a later pick came while the screen was coming on: no PIN, and the phone goes back to sleep
                    // (the Sleep itself may have run already, beside this Wake, when the safety valve let it go ahead)
                    back = powerLocked(c, false, false);
                    res = null;
                    late = true;
                } else {
                    unlocked = res.reached && wantOn ? unlockIfSaved(c) : "";
                    // looked at even when nothing was typed (round 36, audit Mica G6 residual): unlockIfSaved can wait a long time for
                    // another unlock before it finds nothing to do, and a Sleep may have come meanwhile
                    if (wantOn && res.reached && ORDER.overtaken(origin, gen)) {
                        // the Sleep came while the PIN was being typed (round 35, audit G6): typing it can take longer than the 20 s a Sleep
                        // waits, so that Sleep may have run already, beside this Wake, and the phone would be left awake and unlocked
                        back = powerLocked(c, false, false);
                        res = null;
                        late = true;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Http.err(out, 409, "The request was interrupted.");
            return;
        } finally {
            if (held) {
                POWER.unlock();
            }
        }
        String src = gen >= 0 && !origin.isEmpty() ? " (Run app, pick " + gen + ")" : " (tablet)";
        if (res == null) {
            String how = (late ? (unlocked.isEmpty() ? "woken, then put back to sleep without the PIN" : "woken and unlocked, then put back to sleep")
                    + ": a Sleep the tablet sent after it came meanwhile" + (back != null && !back.reached ? " (but the phone did NOT go back to sleep: "
                    + back.how + ")" : "") : "not carried out: a Sleep the tablet sent after it was carried out first") + (waitNote.isEmpty() ? "" : "; " + waitNote);
            logPower(arrived, true, src, waited, SystemClock.elapsedRealtime() - t0, how);
            Http.json(out, 200, "{\"ok\":true,\"skipped\":true,\"out\":\"Not woken: the tablet asked for Sleep after this.\",\"on\":"
                    + phoneAwake(c, pm) + ",\"ds\":" + displayState(c) + ",\"how\":" + org.json.JSONObject.quote(how) + "}");
            return;
        }
        String how = res.how + (unlocked.isEmpty() ? "" : "; " + unlocked) + (waitNote.isEmpty() ? "" : "; " + waitNote);
        logPower(arrived, wantOn, src, waited, SystemClock.elapsedRealtime() - t0, (res.reached ? "" : "NOT reached: ") + how);
        String state = ",\"on\":" + phoneAwake(c, pm) + ",\"ds\":" + displayState(c)
                + ",\"how\":" + org.json.JSONObject.quote(how);
        if (res.reached) {
            Http.json(out, 200, "{\"ok\":true,\"out\":\"" + (wantOn ? "Screen on." + (unlocked.startsWith("Unlocked") ? " Unlocked." : "") : "Screen off.") + "\"" + state + "}");
        } else {
            Http.json(out, 409, "{\"err\":" + org.json.JSONObject.quote("The phone did not "
                    + (wantOn ? "wake up" : "stay asleep") + ": " + res.how) + state + "}");
        }
    }

    /**
     * Orders the phone's Wake and Sleep (see {@link #power}); reentrant. A wait of more than {@link #POWER_WAIT_S} seconds goes ahead without it,
     * as before, and says so (the answer's "how", {@link #powerLog}).
     */
    private static final ReentrantLock POWER = new ReentrantLock();
    private static final long POWER_WAIT_S = 20;
    /** Run app's Wake that a later Sleep overtook on the way is not carried out (see {@link PowerOrder}). */
    private static final PowerOrder ORDER = new PowerOrder();

    /** The last few Wakes and Sleeps the phone carried out, oldest first, for the Probe: the order they really ran in, and any wait. */
    private static final java.util.ArrayDeque<String> POWER_LOG = new java.util.ArrayDeque<>();
    private static final int POWER_LOG_MAX = 8;

    private static void logPower(long arrived, boolean wantOn, String src, long waitedMs, long tookMs, String how) {
        String line = String.format(java.util.Locale.US, "%tT.%tL %s%s: waited %.1f s, done %.1f s after it came; %s",
                arrived, arrived, wantOn ? "Wake" : "Sleep", src, waitedMs / 1000.0, tookMs / 1000.0, how);
        synchronized (POWER_LOG) {
            if (POWER_LOG.size() >= POWER_LOG_MAX) {
                POWER_LOG.removeFirst();
            }
            POWER_LOG.addLast(line);
        }
    }

    /** The Probe's block: the last Wakes and Sleeps (time they came, where from, the wait for the one before, what happened), oldest first. */
    static String powerLog() {
        synchronized (POWER_LOG) {
            if (POWER_LOG.isEmpty()) {
                return "none since LinkMeter started";
            }
            StringBuilder sb = new StringBuilder();
            for (String s : POWER_LOG) {
                sb.append(s).append('\n');
            }
            return sb.toString().trim();
        }
    }

    /**
     * The checked Sleep or Wake itself (see {@link #power}), for callers without a request: the Standby action, the Control
     * tab's "Screen off" and the wake before an app is opened. Needs Shizuku.
     */
    static PowerSequence.Result powerNow(final Context c, final boolean wantOn, final boolean noDoze) throws InterruptedException {
        final long arrived = System.currentTimeMillis();
        final long t0 = SystemClock.elapsedRealtime();
        boolean held = POWER.tryLock(POWER_WAIT_S, TimeUnit.SECONDS);
        long waited = SystemClock.elapsedRealtime() - t0;
        PowerSequence.Result res;
        try {
            res = powerLocked(c, wantOn, noDoze);
        } finally {
            if (held) {
                POWER.unlock();
            }
        }
        if (!held) {
            res.how += "; went ahead after waiting " + POWER_WAIT_S + " s for another Wake or Sleep";
        }
        logPower(arrived, wantOn, " (an action on the phone)", waited, SystemClock.elapsedRealtime() - t0, (res.reached ? "" : "NOT reached: ") + res.how);
        return res;
    }

    private static PowerSequence.Result powerLocked(final Context c, final boolean wantOn, final boolean noDoze) throws InterruptedException {
        final PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (wantOn) {
            AppDark.panelOnIfWeSwitchedItOff(c); // a panel switched off for an app shown on the tablet must not stay dark after a Wake
        }
        return PowerSequence.run(new PowerSequence.Phone() {
                @Override
                public boolean awake() {
                    // Round 74: while an app waits (HeldApp) its own display may count as the phone being in use, on a phone that refused to put
                    // it to sleep (DisplayAwake.sleep): the phone's own screen decides then, or a Sleep that worked would end with the power key
                    return phoneAwake(c, pm);
                }

                @Override
                public boolean dozing() {
                    int ds = displayState(c);
                    return ds == 3 || ds == 4;
                }

                @Override
                public String pressKey(int keyCode) {
                    return press("input keyevent " + keyCode);
                }

                @Override
                public String sleepService(boolean nd) {
                    try {
                        Priv.Result sr = Priv.run(Cells.mainCommandExec(c, "sleep" + (nd ? " nodoze" : "")), 10);
                        return sr.out.isEmpty() ? "no answer" : sr.out;
                    } catch (IOException e) {
                        return "ERR " + e.getMessage();
                    }
                }

                @Override
                public void pause(long ms) throws InterruptedException {
                    Thread.sleep(ms);
                }

                @Override
                public long now() {
                    return SystemClock.elapsedRealtime();
                }
            }, wantOn, noDoze);
    }

    private static void run(OutputStream out, String cmd, String okText) throws IOException {
        Priv.Result res = Priv.run(cmd, 8);
        if (res.ok()) {
            ok(out, okText);
        } else {
            Http.err(out, 409, "The phone said: " + res.out);
        }
    }

    private static final Object UNLOCK_LOCK = new Object();

    /** How often the user asked for the phone's screen (a Wake, an app opened) since LinkMeter started. */
    private static final AtomicInteger USES = new AtomicInteger();

    /** For a switch that opens the phone for a moment ({@link Warp}): it puts the phone back to sleep only if this has not moved meanwhile. */
    static int uses() {
        return USES.get();
    }

    /**
     * After a Wake or before an app is shown: if the phone is locked and a PIN is kept on the phone ({@link PhonePin}), types it.
     * Returns what happened ("Unlocked.", a failure text) or "" when there was nothing to do. Never throws.
     */
    static String unlockIfSaved(Context c) {
        synchronized (UNLOCK_LOCK) {
            try {
                KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
                if (km == null) {
                    return "";
                }
                if (!km.isKeyguardLocked()) {
                    // pre-release N1: unlocked by hand, face or finger resets Android's own count, so LinkMeter's goes too; else doubts spread
                    // over days could still switch the PIN off for good without a word
                    if (PhonePin.hasCounts(c)) {
                        PhonePin.typed(c, UnlockTry.UNLOCKED);
                    }
                    return "";
                }
                if (!PhonePin.mayType(c)) {
                    return "";
                }
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                int[] verdict = {UnlockTry.UNSURE};
                String res = unlock(c, km, pm, PhonePin.get(c), verdict);
                PhonePin.typed(c, verdict[0]); // round 46: a dark screen counts for nothing, a doubt only toward its own cap (UnlockTry)
                return res;
            } catch (IOException | RuntimeException e) {
                return "Unlock failed: " + e.getMessage();
            }
        }
    }

    /**
     * Types the PIN on the lock screen. Only if the phone really is locked, so it never types into an app. verdict[0] says what the try
     * tells about the PIN (UnlockTry): round 46, only a try that surely reached a lit PIN pad can count as a wrong PIN.
     */
    private static String unlock(Context c, KeyguardManager km, PowerManager pm, String pin, int[] verdict) throws IOException {
        if (!pin.matches("[0-9]{4,16}")) {
            throw new IllegalArgumentException("A PIN is 4 to 16 digits.");
        }
        if (!km.isKeyguardLocked()) {
            verdict[0] = UnlockTry.UNLOCKED;
            return "The phone is already unlocked.";
        }
        // round 46: the digits go only to a lit lock screen. Both callers woke the phone already; from deep sleep it can take a moment
        if (!phoneAwake(c, pm)) {
            Priv.run("input keyevent 224", 8);
            long until = SystemClock.elapsedRealtime() + UnlockTry.WAKE_WAIT_MS;
            while (!phoneAwake(c, pm) && SystemClock.elapsedRealtime() < until && !Thread.currentThread().isInterrupted()) {
                nap(100);
            }
            if (!phoneAwake(c, pm)) {
                verdict[0] = UnlockTry.UNSURE;
                return "Still locked: the phone's screen did not come on, so the PIN was not typed.";
            }
            nap(400); // the lock screen draws itself
        }
        // pre-release R2: looked at again right before each step, so face unlock, Smart Lock or a finger that unlocked the phone meanwhile
        // never get the swipe or the digits typed into an app
        if (!km.isKeyguardLocked()) {
            verdict[0] = UnlockTry.UNLOCKED;
            return "The phone is already unlocked.";
        }
        Priv.run("S=$(wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${S%x*}; H=${S#*x}; input keyevent 224; "
                + "input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*20/100)) 250; sleep 0.7", 15);
        if (!km.isKeyguardLocked()) {
            verdict[0] = UnlockTry.UNLOCKED;
            return "Unlocked.";
        }
        if (!km.isDeviceLocked()) {
            verdict[0] = UnlockTry.UNSURE; // a lock screen that needs no PIN now (Smart Lock): digits could land in an app
            return "Still on the lock screen, but it asks for no PIN now: the PIN was not typed.";
        }
        StringBuilder keys = new StringBuilder();
        for (int i = 0; i < pin.length(); i++) {
            keys.append(7 + (pin.charAt(i) - '0')).append(' '); // KEYCODE_0 is 7
        }
        boolean awakeBefore = phoneAwake(c, pm);
        Priv.run("input keyevent " + keys + "; sleep 0.2; input keyevent 66", 15);
        long gone = SystemClock.elapsedRealtime() + UnlockTry.GONE_WAIT_MS; // the lock screen takes a moment to go (longer on Samsung)
        while (km.isKeyguardLocked() && SystemClock.elapsedRealtime() < gone && !Thread.currentThread().isInterrupted()) {
            nap(150);
        }
        boolean locked = km.isKeyguardLocked();
        verdict[0] = UnlockTry.judge(awakeBefore, phoneAwake(c, pm), locked, Thread.currentThread().isInterrupted());
        if (!locked) {
            return "Unlocked.";
        }
        return verdict[0] == UnlockTry.WRONG
                ? "Still locked. The PIN may be wrong, or this lock screen did not take the keys. "
                + "Too many wrong tries make Android lock you out for a while."
                : "Still locked: the phone's screen went dark while the PIN was typed.";
    }

    private static void nap(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Round 46: why an app on a display of its own showed nothing, when the reason is the lock screen (a locked phone keeps the app from
     * drawing). "" when the phone is not locked.
     */
    static String lockedNote(Context c, String unlockSaid) {
        try {
            KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null || !km.isKeyguardLocked()) {
                return "";
            }
        } catch (RuntimeException e) {
            return "";
        }
        String st = PhonePin.state(c);
        if ("none".equals(st)) {
            return " The phone is locked and no PIN is saved for LinkMeter to unlock it: unlock the phone, or save its PIN in the tablet's Settings.";
        }
        if ("failed".equals(st)) {
            return " The phone is locked: the saved PIN did not unlock it in its last tries, so LinkMeter stopped typing it. Save the PIN again in the"
                    + " tablet's Settings, or unlock the phone by hand.";
        }
        boolean said = unlockSaid != null && (unlockSaid.startsWith("Still") || unlockSaid.startsWith("Unlock failed")); // N2: never "locked: Unlocked."
        return " The phone is still locked" + (said ? ": " + unlockSaid : ".");
    }

    // ------------------------------------------------------------ live touch channel

    private static final long INJECTOR_WAIT_MS = 17000;
    private static Process injector;
    private static OutputStream injectorIn;
    private static String injectorErr = "";
    /**
     * Lines the tablet may send: d/m/u x y (finger down, move, up), k code (a key), p (still here), and
     * t followed by hex digits, 4 per character (typed text), and "i 1": this tablet wants the keyboard lines (round 38: RemoteKeyboard
     * tells it on this connection when the app wants the keyboard, lets it go, and where the cursor is; an older tablet never asks).
     */
    private static final Pattern CTL = Pattern.compile(
            "^(?:[dmu] \\d{1,5} \\d{1,5}|k \\d{1,3}|k 66 s|p|i 1|c 1|t [0-9a-f]{4,800})$"); // "k 66 s": a new line (Shift+Enter, round 39); "c 1": the clipboard notices (round 50)

    private static synchronized boolean injectorReady(Context c) {
        try {
            if (Priv.alive(injector)) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // treat as not running
        }
        if (injector != null) {
            closeInjectorIn();
            Priv.destroy(injector);
            injector = null;
        }
        Process made = null;
        try {
            final Process p = Priv.spawn(Cells.mainCommandExec(c, "inject") + " 2>&1");
            made = p;
            final String[] first = new String[1];
            Thread t = new Thread(() -> {
                StringBuilder noise = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (first[0] == null && (line.startsWith("OK") || line.startsWith("ERR"))) {
                            first[0] = line;
                        } else if (first[0] == null && noise.length() < 300) {
                            noise.append(line).append(' '); // stray output before the verdict
                        } else if (first[0] != null && PhoneClip.fromHelper(line)) {
                            // round 50: the shared clipboard's own lines (never counted, never logged: they can hold the copied text)
                        } else if (first[0] != null && PhoneShot.fromHelper(line)) {
                            // round 62: a screenshot's answer (PhoneShot.ask waits for it)
                        } else if (first[0] != null && line.startsWith("ERR")) {
                            // a touch or key Android refused or that failed (round 35): counted for the Probe, it used to vanish here
                            injectFailures++;
                            injectLastErr = line.length() > 200 ? line.substring(0, 200) : line;
                        }
                        // keep reading so the helper never blocks on a full pipe
                    }
                } catch (IOException | RuntimeException ignored) {
                    // the helper ended. RuntimeException too (round 55): Shizuku's process turns a dead binder into one, and one that
                    // escaped this thread would end the whole phone app (the touch line then says the helper did not start)
                }
                if (first[0] == null) {
                    first[0] = "ERR the helper ended: " + noise.toString().trim();
                }
            }, "linkmeter-inject-out");
            t.setDaemon(true);
            t.start();
            // Round 74: 17 s, was 10: this helper starts at the same moment as the video's and the sound's, on a phone that is just waking up,
            // and one that was given up was ended half started and begun again from nothing. The tablet waits 20 s for the answer.
            long end = SystemClock.elapsedRealtime() + INJECTOR_WAIT_MS;
            while (first[0] == null && SystemClock.elapsedRealtime() < end) {
                Thread.sleep(50);
            }
            if (first[0] != null && first[0].startsWith("OK")) {
                injector = p;
                injectorIn = p.getOutputStream();
                injectorDisplay = 0;
                PhoneClip.helperChanged(); // a new helper: it watches nothing yet (an open touch line that asked has it sent "c w" again)
                PhoneClip.ensureWatch(Screen::helperLine);
                return true;
            }
            injectorErr = first[0] == null ? "no answer in " + INJECTOR_WAIT_MS / 1000 + " seconds" : first[0];
            Priv.destroy(p);
        } catch (IOException e) {
            injectorErr = String.valueOf(e.getMessage());
        } catch (InterruptedException e) {
            injectorErr = String.valueOf(e.getMessage());
            Priv.destroy(made); // round 76 (F8): nobody waits for this helper any more, and nobody else knows of it
            Thread.currentThread().interrupt();
        }
        return false;
    }

    /** Round 57 (S5): the write end of the touch helper's input pipe is a file descriptor of this app: closed with the helper. */
    private static synchronized void closeInjectorIn() {
        java.io.OutputStream o = injectorIn;
        injectorIn = null;
        if (o != null) {
            try {
                o.close();
            } catch (IOException | RuntimeException ignored) {
                // gone already
            }
        }
    }

    /** The display the helper was last told to send events to. */
    private static int injectorDisplay;

    /** Sends one line to the touch helper, for the given display (0 = the phone's own screen). */
    private static synchronized void inject(String line, int want) throws IOException {
        if (injectorIn == null) {
            throw new IOException("the touch helper has stopped");
        }
        if (want != injectorDisplay) {
            injectorIn.write(("D " + want + "\n").getBytes(StandardCharsets.US_ASCII)); // events go to the app's display, or back to the screen
            injectorDisplay = want;
        }
        injectorIn.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        injectorIn.flush();
    }

    /** Open touch connections. The helper runs only while at least one is open. Guarded by Screen.class. */
    private static int ctlUsers;

    /** Starts the helper if needed and counts this connection, in one step so a closing one cannot stop it. */
    private static synchronized boolean ctlOpen(Context c) {
        if (!injectorReady(c)) {
            return false;
        }
        ctlUsers++;
        return true;
    }

    /** The last touch connection closing stops the helper, so nothing idles on the phone between uses. */
    private static synchronized void ctlClose() {
        if (--ctlUsers <= 0) {
            ctlUsers = 0;
            if (injector != null) {
                closeInjectorIn();
                Priv.destroy(injector);
                injector = null;
            }
            PhoneClip.helperChanged(); // the copied text it read goes with it
        }
    }

    /** Round 50: one line to the touch helper that is not a touch (the clipboard's "c" lines): no display change before it. */
    private static synchronized void helperLine(String line) throws IOException {
        if (injectorIn == null) {
            throw new IOException("the touch helper has stopped");
        }
        injectorIn.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        injectorIn.flush();
    }

    /** Round 50: one clipboard request at a time (each waits for the helper's own answer). */
    private static final Object CLIP_REQ = new Object();

    /**
     * Round 50, the shared clipboard (docs/CLIPBOARD.md). GET: what is on the phone's clipboard ({"k":kind,"t":text}); the newest text
     * the helper saw after a change, or with ?fresh=1 (or when it has seen none) a read now. POST: the body (UTF-8 text) goes on the phone's
     * clipboard. Both go through the touch helper (the shell user may read the clipboard whatever app has the focus); when no touch line
     * keeps it running, it is started for this request and stopped after.
     */
    private static void clip(Context c, Http.Req r, OutputStream out) throws IOException {
        boolean post = "POST".equals(r.method);
        String text = post ? body(r, ClipRules.MAX_BYTES) : null;
        if (post && (text.isEmpty() || text.length() > ClipRules.MAX_CHARS)) {
            Http.err(out, 400, text.isEmpty() ? "There is no text to put on the phone's clipboard." : "That text is too long to share.");
            return;
        }
        synchronized (CLIP_REQ) {
            if (!ctlOpen(c)) {
                Http.err(out, 409, "The phone's helper did not start: " + injectorErr);
                return;
            }
            try {
                if (post) {
                    String why = PhoneClip.set(Screen::helperLine, text, 4000);
                    if (why.isEmpty()) {
                        ok(out, "On the phone's clipboard.");
                    } else {
                        Http.err(out, 409, "The phone did not take it: " + why);
                    }
                    return;
                }
                boolean fresh = "1".equals(r.q("fresh"));
                ClipRules.Clip k = fresh ? null : PhoneClip.latest();
                if (k == null) {
                    k = PhoneClip.read(Screen::helperLine, 4000);
                }
                // pre-release R2: a copy its app marked sensitive (a password, a code) leaves the phone only for the tablet's Copy paste
                // button (fresh=1), never for the automatic fetch after a notice, which learns only its kind
                boolean give = k.hasText() && (fresh || k.kind != ClipRules.KIND_SECRET);
                Http.json(out, 200, "{\"ok\":true,\"k\":\"" + k.kind + "\",\"t\":" + org.json.JSONObject.quote(give ? k.text : "") + "}");
            } catch (IOException e) {
                Http.err(out, 409, "The phone could not read its clipboard: " + e.getMessage());
            } finally {
                ctlClose();
            }
        }
    }

    /** Round 62: one screenshot at a time (a second press while one is being saved is told so). */
    private static final java.util.concurrent.atomic.AtomicBoolean SHOT_BUSY = new java.util.concurrent.atomic.AtomicBoolean();
    /** The helper waits at most 4 s for Android's picture and 1.5 s for a mirror, then writes the file. */
    private static final long SHOT_WAIT_MS = 12000;

    /**
     * Round 62, the tablet's Screenshot button (docs/SCREENSHOT.md): a full-size picture of what the tablet shows, saved on the phone where
     * the phone keeps its own screenshots. ?app=1: the app on a display of its own (Run app); else the phone's own screen (the Screen tab,
     * and an app of Run app that stays there). The touch helper takes it (ShellShot); for the phone's own screen, screencap is the second way.
     */
    private static void shot(Context c, Http.Req r, OutputStream out, PowerManager pm) throws IOException {
        final boolean app = "1".equals(r.q("app"));
        final int display = app ? APP_DISPLAY.get() : 0;
        if (app && display == 0) {
            Http.err(out, 409, "no app is shown on the tablet right now."); // never the phone's own screen in its place
            return;
        }
        if (!app && !phoneAwake(c, pm)) {
            Http.err(out, 409, "the phone's screen is off. Wake it first.");
            return;
        }
        if (!SHOT_BUSY.compareAndSet(false, true)) {
            Http.err(out, 409, "the phone is still saving the last one.");
            return;
        }
        final long t0 = SystemClock.elapsedRealtime();
        try {
            ShotRules.Place place = PhoneShot.place(c);
            String name = ShotRules.fileName(new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()),
                    app ? appName(c, APP_SHOWN.get()) : "", place.ext);
            StringBuilder how = new StringBuilder(); // how it was taken, for the Probe
            String note;
            try {
                note = takeShot(c, app, display, place, name, how);
            } catch (IOException e) {
                PhoneShot.note((app ? "app" : "screen") + ": NOT saved: " + e.getMessage() + " " + how);
                Http.err(out, 409, String.valueOf(e.getMessage()));
                return;
            }
            PhoneShot.note((app ? "app" : "screen") + ": saved in " + place.folder + " as " + place.ext + ", " + how + ", "
                    + (SystemClock.elapsedRealtime() - t0) + " ms");
            ok(out, "Screenshot saved in the phone's gallery." + note);
        } finally {
            SHOT_BUSY.set(false);
        }
    }

    /** Takes the picture and saves it; returns what to add to "saved" ("" = nothing). An IOException says why nothing was saved. */
    private static String takeShot(Context c, boolean app, int display, ShotRules.Place place, String name, StringBuilder how) throws IOException {
        String why;
        if (ctlOpen(c)) { // running already while the tablet shows the phone; else started for this one picture
            ShotRules.Answer a = null;
            try {
                a = PhoneShot.ask(Screen::helperLine, display, place.ext, SHOT_WAIT_MS);
                why = a.why;
            } catch (IOException e) {
                why = String.valueOf(e.getMessage());
            } finally {
                ctlClose();
            }
            if (a != null && a.blocked) {
                throw new IOException(ShotRules.BLOCKED_TEXT);
            }
            if (a != null && a.ok) {
                final ShotRules.Answer pic = a;
                how.append(a.w).append('x').append(a.h).append(" by ").append(a.how).append(", ").append(a.black).append("% black");
                PhoneShot.save(c, place, name, o -> PhoneShot.copy(pic, place.ext, o));
                return ShotRules.note("window".equals(a.how), a.secure, a.black);
            }
        } else {
            why = "the phone's helper did not start: " + injectorErr;
        }
        if (app) {
            throw new IOException("the phone could not take it: " + why);
        }
        // the phone's own screen: the way the Screen tab's pictures are taken
        how.append("by screencap (the helper: ").append(why).append(")");
        synchronized (FRAME_LOCK) {
            try {
                final Bitmap bm;
                try {
                    bm = rawCapture();
                } catch (IOException | RuntimeException e) {
                    throw new IOException("the phone could not take it: " + why + "; " + e.getMessage());
                }
                int black = ShotRules.blackPercent(ShellShot.samples(bm));
                if (ShotRules.blocked(false, false, black)) {
                    throw new IOException(ShotRules.BLOCKED_TEXT);
                }
                PhoneShot.save(c, place, name, o -> {
                    if (!bm.compress("png".equals(place.ext) ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 95, o)) {
                        throw new IOException("the phone could not write the picture");
                    }
                });
                return ShotRules.note(false, false, black);
            } finally {
                frameDone();
            }
        }
    }

    /** The name an app shows under its icon, for the file's name; "" when the phone does not say. */
    private static String appName(Context c, String pkg) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            return pkg == null || pkg.isEmpty() ? "" : String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
            return "";
        }
    }

    /** A long connection: the tablet sends touch lines, the phone injects them at once. */
    private static void ctl(Context c, Http.Req r, OutputStream out) throws IOException {
        if (!ctlOpen(c)) {
            Http.err(out, 409, "The phone's touch helper did not start: " + injectorErr);
            return;
        }
        // ?app=1: this connection belongs to an app shown on the tablet. Its lines go to the app's display, and are dropped while that
        // display is not there (a touch must never land on the phone's own screen by accident); any other connection never goes to it.
        final boolean appCtl = "1".equals(r.q("app"));
        KeyboardLines kbLines = null; // set when the tablet asks for the keyboard lines ("i 1") or the clipboard notices ("c 1")
        boolean kbOn = false;
        boolean clipOn = false;
        boolean down = false; // a finger is held down (no "up" seen yet)
        int lx = 0;
        int ly = 0;
        try {
            // The tablet sends a "p" line every minute, so a connection that stays silent this long is gone.
            r.sock.setSoTimeout(3 * 60 * 1000);
            // Round 39: what this touch line understands, so a newer tablet never sends a line an older phone would drop (and an older
            // tablet, which reads no such header, keeps working as before). se = Shift+Enter ("k 66 s"), launch = /screen/launch.
            // round 50: clip = the shared clipboard ("c 1", the "clip" notices and /screen/clip); round 74: top = /screen/top
            Http.headOpen(out, "text/plain", "X-Caps: se,launch,clip,top\r\n");
            out.flush();
            BufferedReader br = new BufferedReader(new InputStreamReader(r.body, StandardCharsets.US_ASCII));
            String line;
            while ((line = br.readLine()) != null) {
                Presence.touch(); // any line from the tablet, even one that is ignored, says it is still there
                if (!CTL.matcher(line).matches()) {
                    continue;
                }
                char ch = line.charAt(0);
                if (ch == 'p') {
                    RemoteProfile.seen(); // the tablet is still there; nothing to inject
                    continue;
                }
                if (ch == 'i') {
                    if (appCtl && !kbOn) {
                        if (kbLines == null) {
                            kbLines = new KeyboardLines(out);
                        }
                        kbOn = true;
                        RemoteKeyboard.listen(kbLines);
                    }
                    continue;
                }
                if (ch == 'c') {
                    // round 50: this tablet wants to hear when the phone's clipboard changes (any touch line: Run app and the Screen tab)
                    if (!clipOn) {
                        if (kbLines == null) {
                            kbLines = new KeyboardLines(out);
                        }
                        clipOn = true;
                        PhoneClip.listen(kbLines, Screen::helperLine);
                    }
                    continue;
                }
                if (ch == 'k' && !allowedKey(TypingMirror.keyOf(line))) {
                    continue;
                }
                if (ch == 't') {
                    if (line.length() % 4 != 2) {
                        continue; // "t " and then whole characters of 4 hex digits
                    }
                    line = TypingFilter.filterLine(line); // NEVER * or # (they start phone service codes); the helper checks again
                    if (line == null) {
                        continue;
                    }
                }
                int target = appCtl ? APP_DISPLAY.get() : 0;
                if (appCtl && target == 0) {
                    // no app display now (round 40, Gemini C2): nothing at all, typing included, may reach the phone's own screen through
                    // the tablet's keyboard (RemoteKeyboard follows whatever field has the phone's focus)
                    continue;
                }
                // Typing for an app shown on the tablet goes straight into its text field when the tablet's keyboard is the phone's (round 38):
                // any character, in order with Backspace and the arrows, Enter as the field's own action. Anything else stays a key press.
                if (appCtl && ch == 't' && RemoteKeyboard.canType()) {
                    RemoteKeyboard.text(TypingFilter.hexText(line.substring(2)));
                    continue;
                }
                if (appCtl && ch == 'k' && RemoteKeyboard.canType() && RemoteKeyboard.ownsKey(TypingMirror.keyOf(line))) {
                    // Enter: the field's action; the tablet keyboard's Enter ("k 66 s") a new line in a field of several lines (round 40, M4)
                    RemoteKeyboard.key(TypingMirror.keyOf(line), TypingMirror.shifted(line));
                    continue;
                }
                inject(line, target);
                if (ch == 'd' || ch == 'm' || ch == 'u') {
                    String[] q = line.split(" ");
                    lx = Integer.parseInt(q[1]);
                    ly = Integer.parseInt(q[2]);
                    down = ch != 'u';
                }
            }
        } finally {
            if (kbLines != null) {
                if (kbOn) {
                    RemoteKeyboard.unlisten(kbLines);
                }
                if (clipOn) {
                    PhoneClip.unlisten(kbLines, Screen::helperLine);
                }
                kbLines.close();
            }
            int target = appCtl ? APP_DISPLAY.get() : 0;
            if (down && !(appCtl && target == 0)) {
                // The tablet went away mid-touch: lift the finger so the phone is not left holding a press. Not when the app's display has
                // gone already (round 35): its press went with it, and display 0 is the phone's own screen, which must never get a stray lift.
                try {
                    inject("u " + lx + " " + ly, target);
                } catch (IOException ignored) {
                    // the helper is gone anyway
                }
            }
            ctlClose();
        }
    }

    /**
     * The keyboard lines for one touch connection (round 38): written on a thread of their own, so RemoteKeyboard (on the phone's main
     * thread) never waits for the Wi-Fi; a connection that stopped reading is not waited for either (a line that cannot go is dropped).
     */
    private static final class KeyboardLines implements RemoteKeyboard.Listener {
        private final OutputStream out;
        private final java.util.concurrent.ExecutorService ex = Pools.single(r -> {
            Thread t = new Thread(r, "linkmeter-kb-lines");
            t.setDaemon(true);
            return t;
        });
        private final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger();

        KeyboardLines(OutputStream out) {
            this.out = out;
        }

        @Override
        public void line(final String line) {
            if (queued.get() > 32) {
                return; // the tablet is not reading: never pile up
            }
            queued.incrementAndGet();
            try {
                ex.execute(() -> {
                    queued.decrementAndGet();
                    try {
                        synchronized (out) {
                            out.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
                            out.flush();
                        }
                    } catch (IOException ignored) {
                        // the connection is going away; its reader loop ends it
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException closed) {
                queued.decrementAndGet();
            }
        }

        void close() {
            ex.shutdownNow();
        }
    }

    // ------------------------------------------------------------ live video

    private static int[] realSize(Context c) {
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            return new int[] {b.width(), b.height()};
        }
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return new int[] {p.x, p.y};
    }

    /** Where screenrecord's own error text goes, so the tablet can be told why video would not start. */
    private static final String SR_ERR = "/data/local/tmp/linkmeter-screenrecord.err";

    /**
     * H.264 video of the screen, made by the phone's own screenrecord tool (hardware encoder).
     * The stream is sent as packets, [4-byte length][bytes], cut where the pipe went quiet. That is only a
     * guess at where a picture ends (screenrecord marks nothing), so the tablet finds the real picture
     * boundaries itself (AnnexBFramer). A negative length means "the next -length bytes are a
     * message" (why video could not start). screenrecord stops after 3 minutes, so it is restarted.
     */
    /** Round 44 (Mica F12): the last 20 videos, for the Probe. */
    private static final VideoRing RING = new VideoRing();

    private static void video(Context c, Http.Req r, OutputStream out, PowerManager pm) throws IOException {
        VideoRing.Rec rec = new VideoRing.Rec(SystemClock.elapsedRealtime());
        try {
            videoRun(c, r, out, pm, rec);
        } catch (IOException | RuntimeException e) {
            if (rec.end.isEmpty()) {
                rec.end = "error: " + e.getMessage();
            }
            throw e;
        } finally {
            RING.add(VideoRing.line(rec, SystemClock.elapsedRealtime(),
                    new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())));
        }
    }

    private static void videoRun(Context c, Http.Req r, OutputStream out, PowerManager pm, VideoRing.Rec rec) throws IOException {
        r.sock.setSoTimeout(0);
        // ?app=<package>: the app runs on a display of its own (not on the phone's screen) and only this video shows it
        final String app = r.q("app").replaceAll("[^0-9A-Za-z._]", "");
        final boolean appMode = !app.isEmpty();
        // ?launch=<package>: an app that must stay on the phone's OWN screen (RealScreenRules on the tablet, Novig by default). The phone
        // opens it where a person would and the picture is the phone's own screen, made by screenrecord: NO display of its own is made for
        // it (the built-in engine makes one too, so it is never used here), and nothing of the phone is changed for it but the app that is
        // shown and, if asked, the location (?loc=1). Field report 2026-12-09: Novig refused the phone's location as spoofed or remotely
        // controlled when it ran on a display of its own, not when the phone's screen was shared the ordinary way.
        final String launch = appMode ? "" : r.q("launch").replaceAll("[^0-9A-Za-z._]", "");
        final boolean onScreen = !launch.isEmpty();
        rec.kind = appMode ? "app " + app : onScreen ? "on the phone's screen " + launch : "screen";
        // made here (round 40), not after the reply's head: a newer app request must be able to end this one from its very start
        final AtomicBoolean gone = new AtomicBoolean();
        final AtomicReference<Process> cur = new AtomicReference<>();
        // round 74: ?keep=seconds: when this video ends without Close app, the app waits that long for the tablet, as it is (HeldApp)
        final int keepS = appMode ? HoldRules.seconds(r.qLong("keep", 0), 0) : 0;
        final LiveApp mine;
        boolean oldMirrorLate = false;
        if (appMode && !mayClose(c, app)) {
            rec.end = "refused: not an app LinkMeter opens";
            // Round 44 (Gemini B4): an app LinkMeter never shows (itself, Shizuku, the system, no launcher icon) is refused here, before the
            // newest-wins step below ends the app the tablet shows now for a request that cannot start anything
            Http.err(out, 400, "That is not an app LinkMeter opens on the tablet.");
            return;
        }
        if (appMode || onScreen) {
            // Round 40 (H1 of docs/REVIEW_v0.2.279.md): the newest app request wins. The tablet asks again after a Wi-Fi drop, but the phone may
            // never hear that the old request lost its tablet (a still picture writes nothing, so nothing fails, and the video socket has no read
            // timeout): its display, its encoder and the app on it would run on for minutes beside the new one, and its end would later take the
            // live display's number with it (every tap dropped). So the old one is ended now, and waited for, before anything is opened. The same
            // for an app that stays on the phone's own screen (Novig): the app display before it is gone before it starts.
            LiveApp me = new LiveApp(gone, cur, r.sock, app);
            LIVE_MINE.set(me);
            mine = me;
            LiveApp old = LIVE_APP.getAndSet(me);
            if (old != null) {
                if (onScreen) {
                    old.noKeep = true; // round 74: no display of ours may be left when this app opens
                }
                // round 40 (pre-release R1): the old one now leaves after at most one start step. 15 s, was 10 (round 74 review 10): showing a
                // waiting app again and letting it wait once more take at most 8 + 5 s on a phone that hardly answers
                old.endAndWait(15000);
            }
            DISPLAY_APPS.clear(); // round 74 review 4: the display before this one; a late Close app of an app on it is not about this one
            if (onScreen) {
                HeldApp.end("an app on the phone's own screen was opened");
            } else {
                HeldApp.comingBack(c, app);
            }
        } else {
            // Round 43 (Mica D4): the newest video of the phone's own screen wins too. The Screen tab asks again after a drop, and the
            // phone may not have heard that the old request lost its tablet: its mirror display and encoder ran on beside the new one
            // (two encoders on one phone, the hotspot carrying both) until TCP gave up. Only the Screen tab asks for this video.
            LiveApp me = new LiveApp(gone, cur, r.sock, app);
            LIVE_MINE.set(me);
            mine = me;
            LiveApp old = LIVE_MIRROR.getAndSet(me);
            if (old != null && !old.endAndWait(10000)) {
                oldMirrorLate = true; // pre-release R13: a failed start next to it is not the engine's fault
                rec.oldLate = true;
            }
            if (gone.get()) {
                rec.end = "ended by a newer request";
                return; // round 44: a newer request of the phone's screen ended this one while it waited: it opens nothing
            }
        }
        if (!appMode && !onScreen && !phoneAwake(c, pm)) {
            rec.end = "the phone's screen was off";
            Http.json(out, 200, "{\"off\":true}");
            return;
        }
        String unlockSaid = ""; // round 46 (pre-release R7): what the PIN typing said, for the error when the app shows nothing
        if (appMode || onScreen) {
            USES.incrementAndGet();
            // an app on its own display needs a phone that is awake (it is kept awake, dimmed, while the app is shown) and unlocked
            // (a locked phone keeps the app from starting): wake it and type the PIN kept on the phone, so the user never has to
            try {
                if (!phoneAwake(c, pm)) {
                    powerNow(c, true, false);
                }
                unlockSaid = unlockIfSaved(c);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (gone.get()) {
                return; // round 40 (pre-release R1): a newer app request ended this one while it was starting: nothing more is opened
            }
            // ?dens=1: the phone's own density is set to the app display's (?dpi) so the app's text is the right size; ?loc=1: location on.
            // Both are put back by AppSession.end (called by serve() when this video ends). An app on the phone's own screen gets only ?loc.
            boolean dens = appMode && "1".equals(r.q("dens"));
            boolean loc = "1".equals(r.q("loc"));
            int fs = appMode ? (int) Math.max(0, Math.min(300, r.qLong("fs", 0))) : 0;
            // ?kb=1 (round 38): the phone's keyboard is the tablet's (RemoteKeyboard) while the app is shown, put back by AppSession.end too
            // round 41 (Mica B4.1): only for an app on a display of its own, as dens/fs/mo: the phone never trusts the tablet to leave an app
            // on its own screen alone (no tablet sends kb with launch=, this is the phone's own check)
            boolean kb = appMode && "1".equals(r.q("kb"));
            // ?mo=1 (round 39): the phone's animations off while the app is shown on its own display; never for the phone's own screen
            // round 39: mo=1 all animations 0, mo=2 the same but app animations at 0.1 (an older tablet sends neither: nothing changes)
            int mo = appMode ? ("2".equals(r.q("mo")) ? 2 : ("1".equals(r.q("mo")) ? 1 : 0)) : 0;
            if (onScreen) {
                // Round 40 (Gemini B3, Mica A3.1): an app that stays on the phone's own screen (Novig) must find the phone as the user left it.
                // Switching to it from an app on a display of its own used to start it inside the 5 s before that app's density, text size,
                // keyboard and animations were put back. They are put back NOW, before it opens (the location only when this app does not
                // ask for it: then it stays on, and its own end puts it back).
                AppDark.restore(c); // round 40 (pre-release R4): the black screen and a switched-off panel go first, not 5 s later
                if (!AppDark.holding(c).isEmpty()) {
                    HotspotJournal.note("before an app on the phone's own screen: " + AppDark.holding(c) + " (could not be undone yet)"); // round 41 R3c
                }
                String back = AppSession.restoreBeforeRealScreen(c, loc);
                if (!back.isEmpty()) {
                    HotspotJournal.note("before an app on the phone's own screen: " + back);
                }
                if (gone.get()) {
                    return; // round 41 (pre-release R1): a newer request owns the phone now; this one must not reset its session count
                }
                String left = AppSession.holding(c, !loc);
                if (!left.isEmpty()) {
                    // Round 41 (Mica B4.3): something could not be put back (Shizuku busy or restarting). One more try a moment later; if it is
                    // still changed the app is NOT opened: it would run on a phone whose settings are still LinkMeter's, and the retries that
                    // follow would change them under it. The tablet says why; the retries go on in the background, so the next try works.
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    if (gone.get()) {
                        return; // round 41 (pre-release R1): ended during the wait: the second restore would reset a newer request's count
                    }
                    String again = AppSession.restoreBeforeRealScreen(c, loc);
                    left = AppSession.holding(c, !loc);
                    if (!left.isEmpty()) {
                        HotspotJournal.note("app on the phone's own screen NOT opened: still changed: " + left + (again.isEmpty() ? "" : " (" + again + ")"));
                        Http.err(out, 409, launch + " was not opened: the phone's settings from the app before could not be put back yet ("
                                + left + "). LinkMeter keeps trying; try again in a moment." + (again.isEmpty() ? "" : " " + again));
                        return;
                    }
                }
            }
            if ((dens || loc || fs > 0 || kb || mo > 0) && !gone.get()) { // round 41 (pre-release R1): an ended request begins nothing
                SESSION_BEGUN.set(Boolean.TRUE);
                AppSession.begin(c, dens ? (int) Math.max(120, Math.min(640, r.qLong("dpi", 320))) : 0, loc, fs, kb, mo);
                SESSION_GEN.set(AppSession.beganGeneration()); // pre-release R3: a reset after this begin makes this end count for nothing
            }
            if (gone.get()) {
                return; // ended meanwhile (R1): serve() puts the settings back as for any ending request
            }
        }
        if (onScreen) {
            // The tablet stopped its own video of the phone's screen a moment ago (it may have been the built-in engine, whose mirror display
            // goes with its helper): let that helper end before the app opens, so no display of ours is there while the app starts.
            BuiltInVideo.awaitNone(4000);
            if (gone.get()) {
                return; // ended meanwhile (R1): the app is not opened
            }
            String openErr = showOnScreen(c, launch);
            if (openErr != null) {
                Http.err(out, 409, openErr);
                return;
            }
        }
        // Round 77 (OwnScreen): the phone's screen is shared and an app that stays on the phone's own screen is in front there: shown as onScreen
        // shows one, by screenrecord. Asked here, after the video before this one has ended.
        final boolean mirrorEngine = !appMode && !onScreen && "1".equals(r.q("eng"));
        final String ownWords = mirrorEngine ? RealScreenRules.arg(RealScreenRules.withDefault(r.q("rw"))) : "";
        boolean ownFront = mirrorEngine && OwnScreen.now();
        int[] real = realSize(c);
        String sizeNote = "";
        int tw = (int) Math.max(240, Math.min(1920, r.qLong("w", 720))) / 16 * 16;
        int th;
        if (appMode) {
            th = (int) Math.max(240, Math.min(1920, r.qLong("h", 1280))) / 16 * 16;
        } else {
            tw = Math.min(tw, 1080);
            // ?st=: where the tablet can show the picture (round 35): never encode many more pixels than it can show (MirrorSizing)
            int asked = tw;
            tw = MirrorSizing.width(tw, real[0], real[1], MirrorSizing.parseStages(r.q("st")));
            if (tw != asked) {
                sizeNote = ", " + tw + " wide for the tablet's screen (" + asked + " asked)";
            }
            th = Math.max(16, Math.round(real[1] * (float) tw / real[0] / 16f) * 16);
        }
        long br = Math.max(500000, Math.min(12000000, r.qLong("br", 3000000)));
        final int fps = (int) Math.max(0, Math.min(120, r.qLong("fps", 30)));
        final boolean smart = !"0".equals(r.q("smart"));
        // The built-in engine is opt-in for the phone's own screen (?eng=1) and the only way to show an app. If it does not give a
        // first picture the screen falls back to screenrecord, and the reason goes to the tablet in the X-Engine header.
        BuiltInVideo built = null;
        boolean again = false; // round 74: built is an app that waited, taken back (its first picture is read already)
        boolean asBefore = false; // and it was still there: the app is exactly where it was
        String codecNote = "";
        boolean hevcUsed = false;
        final StringBuilder why = new StringBuilder();
        String hevcFailed = null;
        final boolean eng = !onScreen && !ownFront && "1".equals(r.q("eng")); // an app that stays on the phone's own screen never gets the built-in engine (it makes a display)
        if (!appMode && eng && SystemClock.elapsedRealtime() < builtInBadUntil) {
            why.append("not tried again for a few minutes after it failed: ").append(builtInBadWhy); // each failed try costs seconds
        } else if (appMode || eng) {
            final int dpiAsked = (int) Math.max(120, Math.min(640, r.qLong("dpi", 320)));
            final boolean vbr = "1".equals(r.q("vbr"));
            HeldApp.Kept waited = appMode ? HeldApp.take(app, tw, th, dpiAsked) : null;
            if (waited != null) {
                StringBuilder whyNot = new StringBuilder();
                boolean[] asItWas = new boolean[1];
                APP_ASKED.set(waited.asked);
                APP_SHOWN.set(waited.shown);
                DISPLAY_APPS.clear();
                DISPLAY_APPS.addAll(waited.apps);
                int note = showAgain(c, waited, app, (int) (br / 1000), fps, "hevc".equals(r.q("codec")) && SystemClock.elapsedRealtime() >= hevcBadUntil,
                        vbr, gone, whyNot, asItWas);
                if (gone.get()) {
                    rec.end = "ended by the tablet or a newer request";
                    waitOrClose(c, mine, waited.video, keepS); // left again at once: it goes on waiting
                    return;
                }
                String locked = note == 0 ? lockedNote(c, unlockSaid) : "";
                if (note != 0) {
                    built = waited.video;
                    hevcUsed = note == ScreenEncoder.RESUMED_HEVC;
                    codecNote = hevcUsed ? ", H.265" : ", H.264";
                    again = true;
                    asBefore = asItWas[0];
                } else if (!locked.isEmpty() && waitOrClose(c, mine, waited.video, keepS)) {
                    // a locked phone shows nothing of any app: this one goes on waiting, for the moment the phone is unlocked
                    rec.end = "could not start: the phone is locked";
                    Http.err(out, 409, "The app still waits on the phone, but it cannot be shown." + locked);
                    return;
                } else {
                    waited.video.close();
                    HotspotJournal.note("the waiting app " + waited.asked + " was opened new: " + whyNot);
                }
            }
            // ?codec=hevc is H.265: about a third fewer bits for the same picture, if this phone's encoder and the tablet's decoder both do it
            if (again) {
                rec.kind += ", waited";
            } else if ("hevc".equals(r.q("codec")) && SystemClock.elapsedRealtime() < hevcBadUntil) {
                // round 44 (Mica F4): an H.265 encoder that failed is not tried again for 10 minutes: each try cost seconds of every start
                codecNote = ", H.264 (H.265 not tried again for a few minutes after it failed: " + hevcBadWhy + ")";
            } else if ("hevc".equals(r.q("codec"))) {
                StringBuilder whyHevc = new StringBuilder();
                built = BuiltInVideo.open(c, !appMode, tw, th, (int) (br / 1000), fps, dpiAsked, true, vbr, !appMode, whyHevc, gone, ownWords);
                if (!own(gone, cur, built)) {
                    return;
                }
                if (built == null && whyHevc.indexOf(OwnScreen.WHY) >= 0) {
                    ownFront = true; // not the encoder's fault
                } else if (built == null) {
                    codecNote = ", H.264 (H.265 not used: " + whyHevc.toString().replaceAll("[^\\x20-\\x7e]", " ") + ")";
                    hevcFailed = whyHevc.toString(); // remembered below only if H.264 then works (pre-release R6)
                } else {
                    codecNote = ", H.265";
                    hevcUsed = true;
                }
            }
            if (built == null && !ownFront) {
                if (codecNote.isEmpty()) {
                    codecNote = ", H.264";
                }
                built = BuiltInVideo.open(c, !appMode, tw, th, (int) (br / 1000), fps, dpiAsked, false, vbr, !appMode, why, gone, ownWords);
                if (!own(gone, cur, built)) {
                    return;
                }
                ownFront = built == null && why.indexOf(OwnScreen.WHY) >= 0;
                if (built != null && hevcFailed != null) {
                    noteHevcBad(hevcFailed); // H.264 opened where H.265 did not: the H.265 encoder is the problem, not the phone or Shizuku
                }
            }
            if (ownFront) {
                why.setLength(0); // nothing failed: the recorder takes over at once
                OwnScreen.came();
            } else if (built == null && !appMode && oldMirrorLate) {
                why.append(" (an earlier video was still ending)"); // pre-release R13: no pause of the built-in engine for this one
            } else if (built == null && !appMode) {
                // not tried again for 1 minute after a first failure, 3 after a second, 10 after more (a one-off failure, such as a
                // phone busy at that moment, no longer costs the built-in engine for ten minutes); a picture made resets it
                int n = Math.min(3, ++builtInFails);
                builtInBadUntil = SystemClock.elapsedRealtime() + (n == 1 ? 60 * 1000L : n == 2 ? 3 * 60 * 1000L : 10 * 60 * 1000L);
                builtInBadWhy = why.toString();
            } else if (built != null && !appMode) {
                builtInFails = 0;
            }
            if (built != null && appMode && !again) {
                // the new display is empty: open the app on it, then wait for the first picture (an app that starts cold takes a few seconds;
                // the tablet gives up on a silent phone after 15 s)
                // round 41 (Mica B2): a request ended meanwhile opens nothing on its display, and stops waiting for a picture at once
                String launchErr = gone.get() ? "ended by a newer request" : launchOnDisplay(c, app, built.displayId);
                if (launchErr == null && !built.awaitFirst(12000, why, gone)) {
                    launchErr = "The app was opened on the other display but it showed nothing: " + why + lockedNote(c, unlockSaid);
                }
                // never a second display for a request that was ended (R1); round 46: nor on a locked phone (H.264 shows nothing there either)
                if (launchErr != null && hevcUsed && !gone.get() && lockedNote(c, unlockSaid).isEmpty()) {
                    // an H.265 encoder that starts but makes no picture: the same again with H.264, instead of failing the app
                    built.close();
                    hevcUsed = false;
                    codecNote = ", H.264 (H.265 gave no picture: " + why.toString().replaceAll("[^\\x20-\\x7e]", " ") + ")";
                    String hevcWhy = "it gave no picture: " + why;
                    why.setLength(0);
                    built = BuiltInVideo.open(c, false, tw, th, (int) (br / 1000), fps, dpiAsked, false, vbr, false, why, gone, "");
                    if (!own(gone, cur, built)) {
                        return;
                    }
                    launchErr = built == null ? "The phone could not show that app on a display of its own: " + why
                            : gone.get() ? "ended by a newer request" : launchOnDisplay(c, app, built.displayId);
                    if (built != null && launchErr == null && !built.awaitFirst(12000, why, gone)) {
                        launchErr = "The app was opened on the other display but it showed nothing: " + why + lockedNote(c, unlockSaid);
                    }
                    if (launchErr == null) {
                        noteHevcBad(hevcWhy); // only when H.264 then worked: an app that shows nothing either way is not H.265's fault
                    }
                }
                if (launchErr != null) {
                    rec.end = "could not start: " + launchErr;
                    if (built == null) {
                        Http.err(out, 409, launchErr);
                        return;
                    }
                    built.close();
                    Http.err(out, 409, launchErr);
                    return;
                }
            }
        }
        if (appMode && built == null) {
            rec.end = "could not start: the built-in engine failed: " + why;
            Http.err(out, 409, "The phone could not show that app on a display of its own: " + why);
            return;
        }
        String engine = built != null ? "built-in" + codecNote + (again ? ", the app had waited" : built.setupNote(tw, th)) : ownFront ? OwnScreen.ENGINE
                : (why.length() > 0
                ? "screenrecord (the built-in engine failed: " + why.toString().replaceAll("[^\\x20-\\x7e]", " ") + ")" : "screenrecord");
        engine = (engine + sizeNote).replaceAll("[^\\x20-\\x7e]", " ");
        if (engine.length() > 400) {
            engine = engine.substring(0, 400);
        }
        // the size the encoder really took (it may have made a smaller picture than asked when the phone refused the first): the tablet
        // sizes its decoder from X-Video, and for an app on its own display that size is also the display's, which taps are scaled to
        int vw = built != null && built.width > 0 ? built.width : tw;
        int vh = built != null && built.height > 0 ? built.height : th;
        if (gone.get()) {
            // round 40: a newer app request ended this one while it was still starting (it waited for the first picture): its display goes now
            if (built != null) {
                if (again) {
                    waitOrClose(c, mine, built, keepS); // round 74: the newer request may be for this very app
                } else {
                    built.close();
                }
            }
            return;
        }
        try {
            Http.headOpen(out, "video/h264", "X-Size: " + (appMode ? vw + "x" + vh : real[0] + "x" + real[1]) + "\r\nX-Video: " + vw + "x" + vh
                    + "\r\nX-Engine: " + engine + "\r\nX-Codec: " + (hevcUsed ? "hevc" : "avc") + "\r\nX-Caps: " + VideoBeat.CAP
                    + (keepS > 0 ? "," + HoldRules.CAP : "") + (asBefore ? "," + HoldRules.CAP_KEPT : "") + "\r\n");
            try {
                r.sock.setTrafficClass(0xA0); // Wi-Fi priority class "video" (WMM): the picture goes ahead of ordinary traffic on the hotspot, where the radio supports it
            } catch (java.net.SocketException ignored) {
                // not supported: no harm
            }
            out.flush();
        } catch (IOException e) {
            if (built != null) {
                if (again) {
                    waitOrClose(c, mine, built, keepS);
                } else {
                    built.close(); // round 40: a tablet that left before the head was written no longer leaves the display and encoder running
                }
            }
            throw e;
        }
        DataOutputStream dout = new DataOutputStream(out);
        // round 43: an empty packet after 2 s (round 44; 1 s before) with nothing sent, so the tablet can tell a still picture from a dead link (VideoBeat)
        final VideoBeat beat = new VideoBeat(out, r.sock, gone);
        beat.start();
        int failures = 0;
        // The tablet sends nothing after its request, so a read that ends means it has gone away.
        // Without this watcher screenrecord would keep running on a still screen (it only writes when
        // the picture changes, so the write that would notice the closed connection never comes).
        Thread watch = new Thread(() -> {
            try {
                while (r.body.read() >= 0) {
                    // ignore anything the tablet might send
                }
            } catch (IOException ignored) {
                // the connection was closed
            }
            gone.set(true);
            Process q = cur.get();
            if (q != null) {
                Priv.destroy(q); // round 57: never throws (a dead Shizuku binder would have ended the app here)
            }
            Runnable n = mine.nudge.get();
            if (n != null) {
                n.run(); // round 74: an app that may wait: its helper lives on, only the pump ends
            }
        }, "linkmeter-video-watch");
        watch.setDaemon(true);
        watch.start();
        if (built != null) {
            cur.set(keepS > 0 ? null : built.proc); // round 74: an app that may wait is not ended through its helper (nudge)
            if (appMode) {
                if (!again) {
                    DISPLAY_APPS.clear();
                }
                DISPLAY_APPS.add(app);
                APP_ASKED.set(app);
                APP_DISPLAY.set(built.displayId); // round 40 (H1): only an app video sets it; the phone's own screen never touches it
                if (!again) {
                    APP_SHOWN.set(app); // round 41: what the next switch on this display starts from
                }
                SHOWN_VIA.set("");
            }
            startDark(c, r, appMode); // black screen and/or panel off, undone by AppDark.stop in serve()
            rec.engine = "built-in " + (hevcUsed ? "H.265" : "H.264");
            rec.firstMs = SystemClock.elapsedRealtime() - rec.t0;
            try {
                pumpBuiltIn(c, appMode, built, out, r.sock, br, fps, smart, hevcUsed, gone, beat, rec, mine.nudge);
                if (built.ownScreen && !gone.get()) {
                    rec.end = OwnScreen.OPENED;
                    OwnScreen.came();
                    synchronized (beat.lock) {
                        sendError(dout, OwnScreen.OPENED); // the tablet asks again, and gets the recorder
                    }
                }
                if (rec.end.isEmpty()) {
                    rec.end = !beat.endWhy.isEmpty() ? beat.endWhy : gone.get() ? "ended by the tablet or a newer request" : "the helper ended";
                }
            } catch (IOException e) {
                rec.end = !beat.endWhy.isEmpty() ? beat.endWhy : gone.get() ? "ended by the tablet or a newer request" : "the link was lost: " + e.getMessage();
                throw e;
            } finally {
                beat.stop();
                Awake.workDone(built);
                if (appMode) {
                    APP_DISPLAY.compareAndSet(built.displayId, 0); // only while it is still OURS: a newer request's display stays (H1)
                }
                cur.set(null);
                if (keepS > 0) {
                    boolean waits = waitOrClose(c, mine, built, keepS);
                    if (waits) {
                        rec.end += "; the app waits for the tablet";
                    }
                } else {
                    built.close();
                }
            }
            return;
        }
        if (!ownFront) {
            startDark(c, r, appMode);
        } else if ("1".equals(r.q("panel"))) {
            AppDark.restore(c); // round 77: the panel is on for an app on the phone's own screen, as with ?launch=, and not 5 s after the video before
        }
        rec.engine = ownFront ? "screenrecord (an app on the phone's own screen)" : "screenrecord";
        try {
            // battery audit 2026-12-21 (B-02): sized from the bitrate as the built-in engine's (VideoQueue.sendBuffer: 32 to 128 KB), not a flat
            // 128 KB that Android doubles: on a link that is too slow, screenrecord then feels the slow link sooner and seconds of old
            // picture are not encoded, sent and decoded for nothing. What the phone shows and makes (the display, the engine) is unchanged.
            r.sock.setSendBufferSize(VideoQueue.sendBuffer(br));
        } catch (java.net.SocketException ignored) {
            // the system's own size stays
        }
        final AtomicBoolean ownLeft = new AtomicBoolean(); // round 77: the app was left: this video ends, and the next is the usual engine's again
        final OwnScreen.Watch ownWatch = !ownFront ? null : new OwnScreen.Watch(c, ownWords, () -> {
            ownLeft.set(true);
            Process q = cur.get();
            if (q != null) {
                Priv.destroy(q);
            }
        });
        try {
            while (!gone.get() && !ownLeft.get()) {
                long started = SystemClock.elapsedRealtime();
                long bytes = 0;
                Process p = Priv.spawn("exec screenrecord --output-format=h264 --size " + tw + "x" + th
                        + " --bit-rate " + br + " - 2>" + SR_ERR);
                cur.set(p);
                Thread rd = null;
                try {
                    if (gone.get() || ownLeft.get()) {
                        break;
                    }
                    // A reader thread hands what screenrecord writes to PacketCutter, which sleeps until bytes arrive (no polling).
                    final InputStream in = p.getInputStream();
                    // a slow tablet slows screenrecord down (a full queue blocks the reader) instead of piling up. 32 reads, not 256 (round 35):
                    // 256 reads of up to 64 KB could hold seconds of video behind a slow link, all shown late; the socket's own buffer is set
                    // as the built-in engine's (pumpBuiltIn) for the same reason
                    // battery audit 2026-12-21 (B-02): 8 reads (up to 512 KB, far more than a keyframe of this video), no longer 32 (up to 2 MB)
                    final LinkedBlockingQueue<byte[]> q = new LinkedBlockingQueue<>(8);
                    rd = new Thread(() -> {
                        byte[] rb = new byte[64 * 1024];
                        try {
                            int n;
                            while ((n = in.read(rb)) >= 0) {
                                if (n > 0) {
                                    q.put(Arrays.copyOf(rb, n));
                                }
                            }
                        } catch (IOException ignored) {
                            // the process ended or was destroyed
                        } catch (InterruptedException e) {
                            q.offer(PacketCutter.END); // round 76 (F8): this run is over, nobody empties the queue: never wait for room in it
                            return;
                        }
                        try {
                            q.put(PacketCutter.END); // waits for room: the sender may still be draining a full queue
                        } catch (InterruptedException e) {
                            q.offer(PacketCutter.END);
                        }
                    }, "linkmeter-video-read");
                    rd.setDaemon(true);
                    rd.start();
                    bytes = PacketCutter.pump(q, pkt -> {
                        if (rec.firstMs < 0) {
                            rec.firstMs = SystemClock.elapsedRealtime() - rec.t0;
                        }
                        synchronized (beat.lock) {
                            dout.writeInt(pkt.length);
                            dout.write(pkt);
                            dout.flush();
                            beat.wrote();
                        }
                    });
                } finally {
                    cur.set(null);
                    Priv.destroy(p);
                    if (rd != null) {
                        rd.interrupt(); // a reader waiting on a full queue must not outlive this run
                    }
                }
                if (gone.get() || ownLeft.get()) {
                    break;
                }
                if (bytes == 0 && SystemClock.elapsedRealtime() - started < 2500) {
                    if (++failures >= 2) {
                        rec.end = "screenrecord did not run";
                        synchronized (beat.lock) {
                            sendError(dout, screenrecordError());
                        }
                        return; // screenrecord does not run here; the tablet falls back to pictures
                    }
                } else {
                    failures = 0;
                }
            }
            if (ownLeft.get() && !gone.get()) {
                rec.end = OwnScreen.LEFT;
                synchronized (beat.lock) {
                    sendError(dout, OwnScreen.LEFT);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (ownWatch != null) {
                ownWatch.close();
            }
            beat.stop();
            if (rec.end.isEmpty()) {
                rec.end = !beat.endWhy.isEmpty() ? beat.endWhy : gone.get() ? "ended by the tablet or a newer request" : "";
            }
        }
    }

    /** Round 44 (Mica F4): after H.265 failed on this phone it is not tried again for 10 minutes (H.264 then, with the reason). */
    private static volatile long hevcBadUntil;
    private static volatile String hevcBadWhy = "";

    private static void noteHevcBad(String why) {
        if (why.contains("ended by a newer request")) {
            return; // not the encoder's fault
        }
        hevcBadWhy = why.replaceAll("[^\\x20-\\x7e]", " ");
        if (hevcBadWhy.length() > 160) {
            hevcBadWhy = hevcBadWhy.substring(0, 160);
        }
        hevcBadUntil = SystemClock.elapsedRealtime() + 10 * 60 * 1000L;
    }

    /** After the built-in engine failed on this phone it is not tried again for a while (1, 3, then 10 minutes; the tablet sees why in X-Engine). */
    private static volatile long builtInBadUntil;
    private static volatile String builtInBadWhy = "";
    /** Failures of the built-in engine in a row (the wait before the next try grows with them). */
    private static volatile int builtInFails;

    /** An app LinkMeter may stop: one with a launcher icon, never LinkMeter itself, Shizuku or the system. */
    static boolean mayClose(Context c, String pkg) {
        return !(pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName()) || pkg.equals("moe.shizuku.privileged.api") || pkg.equals("android")
                || c.getPackageManager().getLaunchIntentForPackage(pkg) == null);
    }

    private static String closeApp(Context c, String pkg, boolean wholeWindow) {
        if (wholeWindow) {
            noneWaits(pkg);
        } else if (HeldApp.is(pkg)) {
            HeldApp.end("it was closed from the tablet's list");
        }
        if (!mayClose(c, pkg)) {
            return "{\"err\":\"That is not an app LinkMeter will close.\"}";
        }
        try {
            Priv.Result res = Priv.run("am force-stop " + pkg, 10);
            if (res.ok()) {
                OpenedApps.closed(c, pkg); // the tablet closed it itself: nothing left for the tidy-up before the phone rests
            }
            return res.ok() ? "{\"ok\":true}" : "{\"err\":" + org.json.JSONObject.quote("The phone could not close it: " + res.out) + "}";
        } catch (IOException e) {
            return "{\"err\":" + org.json.JSONObject.quote(String.valueOf(e.getMessage())) + "}";
        }
    }

    /** The apps that have a launcher icon on this phone, for the tablet's app picker: {"apps":[{"n":label,"p":package,"u":updated}, ...],"ic":1}. */
    private static void apps(Context c, OutputStream out) throws IOException {
        android.content.pm.PackageManager pm = c.getPackageManager();
        android.content.Intent li = new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> found = pm.queryIntentActivities(li, 0);
        // round 40 (Mica A8, Gemini S2): reading every app's name is the slow part (about a hundred labels). The last list is kept while
        // the same apps are there (an install or removal changes the key) and for at most 10 minutes (a changed language or name)
        java.util.TreeSet<String> pkgSet = new java.util.TreeSet<>();
        for (android.content.pm.ResolveInfo ri : found) {
            pkgSet.add(ri.activityInfo.packageName + "/" + ri.activityInfo.name);
        }
        String key = pkgSet.toString();
        synchronized (APPS_LOCK) {
            if (appsJson != null && key.equals(appsKey) && android.os.SystemClock.elapsedRealtime() - appsAt < 10 * 60_000L) {
                Http.json(out, 200, appsJson);
                return;
            }
        }
        java.util.TreeMap<String, String> byLabel = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        // round 42: when each app was last updated ("u"), so the tablet's icon cache knows when an icon changed; "ic":1 says this phone
        // answers /screen/appicon (an older phone has no icons: the tablet's drawer then shows letters)
        java.util.HashMap<String, Long> updated = new java.util.HashMap<>();
        for (android.content.pm.ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(c.getPackageName())) {
                continue;
            }
            String label = String.valueOf(ri.loadLabel(pm));
            byLabel.put(label + "\u0000" + pkg, pkg);
            if (!updated.containsKey(pkg)) {
                long u = 0;
                try {
                    u = pm.getPackageInfo(pkg, 0).lastUpdateTime;
                } catch (Exception e) {
                    u = 0; // removed meanwhile: no time, the icon is still asked for by its package
                }
                updated.put(pkg, u);
            }
        }
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            for (java.util.Map.Entry<String, String> e : byLabel.entrySet()) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("n", e.getKey().substring(0, e.getKey().indexOf('\u0000')));
                o.put("p", e.getValue());
                Long u = updated.get(e.getValue());
                if (u != null && u > 0) {
                    o.put("u", u.longValue());
                }
                arr.put(o);
            }
            String json = new org.json.JSONObject().put("apps", arr).put("ic", 1).toString();
            synchronized (APPS_LOCK) {
                appsJson = json;
                appsKey = key;
                appsAt = android.os.SystemClock.elapsedRealtime();
            }
            Http.json(out, 200, json);
        } catch (org.json.JSONException e) {
            Http.err(out, 500, "Could not list the apps: " + e.getMessage());
        }
    }

    /**
     * Round 42: one app's icon for the tablet's app drawer, drawn at the size the tablet shows it (px x px, 24 to 192) and sent as a PNG.
     * The last few are kept (about 1.5 MB at most) so scrolling the drawer back and forth costs the phone nothing; the tablet keeps its
     * own copies on disk, so a phone answers each icon about once per app update.
     */
    private static void appIcon(Context c, OutputStream out, String pkg, String pxText) throws IOException {
        int px;
        try {
            px = Integer.parseInt(pxText);
        } catch (NumberFormatException e) {
            px = 96;
        }
        px = Math.max(24, Math.min(192, px));
        if (pkg.isEmpty()) {
            Http.err(out, 400, "Which app?");
            return;
        }
        android.content.pm.PackageManager pm = c.getPackageManager();
        long u;
        // round 43 (Mica N1, Gemini B5): an app checked in the last minute is not asked about again (two calls to the package service
        // per icon, for every icon of every drawer opened); its update time from then still names the right icon in the cache
        long[] known;
        synchronized (ICONS) {
            known = ICON_CHECKED.get(pkg);
        }
        if (known != null && SystemClock.elapsedRealtime() - known[1] < 60000) {
            u = known[0];
        } else {
            try {
                u = pm.getPackageInfo(pkg, 0).lastUpdateTime;
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                Http.err(out, 404, "That app is not on the phone.");
                return;
            }
            if (pm.getLaunchIntentForPackage(pkg) == null) {
                Http.err(out, 404, "That is not an app with an icon on the phone."); // round 42 pre-release R11: only the apps the drawer lists
                return;
            }
            synchronized (ICONS) {
                ICON_CHECKED.put(pkg, new long[] {u, SystemClock.elapsedRealtime()});
            }
        }
        String key = pkg + "|" + px + "|" + u;
        byte[] png;
        synchronized (ICONS) {
            png = ICONS.get(key);
        }
        if (png == null) {
            try {
                android.graphics.drawable.Drawable d = pm.getApplicationIcon(pkg);
                android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(bm);
                d.setBounds(0, 0, px, px);
                d.draw(cv);
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(px * px);
                bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bo);
                bm.recycle();
                png = bo.toByteArray();
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
                // round 42 pre-release R1: removed meanwhile, or an icon that cannot be drawn: the tablet keeps the letter
                Http.err(out, 404, "No icon for that app.");
                return;
            }
            synchronized (ICONS) {
                ICONS.put(key, png);
            }
        }
        Http.send(out, 200, "image/png", png);
    }

    /** Round 43: when each app was last checked for an icon {its update time, when checked}; held with ICONS' lock. */
    private static final android.util.LruCache<String, long[]> ICON_CHECKED = new android.util.LruCache<>(256);

    /** The icons sent lately (round 42), by package, size and update time; at most about 1.5 MB. */
    private static final android.util.LruCache<String, byte[]> ICONS = new android.util.LruCache<String, byte[]>(1536 * 1024) {
        @Override
        protected int sizeOf(String k, byte[] v) {
            return v.length;
        }
    };

    /** The last app list sent to the tablet (round 40): its text, which apps it was made from, and when. */
    private static final Object APPS_LOCK = new Object();
    private static String appsJson;
    private static String appsKey;
    private static long appsAt;

    /**
     * The display an app shown to the tablet runs on (0 = none). Round 40 (H1): set only by an app video, and cleared only by the request
     * that set it (compareAndSet with its own display: display numbers are never reused while the phone is up), so an old request that
     * ends late can no longer take a newer one's number away.
     */
    private static final AtomicInteger APP_DISPLAY = new AtomicInteger();

    /** The app request that is live now (an app on a display of its own, or one on the phone's own screen); null when none. */
    private static final AtomicReference<LiveApp> LIVE_APP = new AtomicReference<>();
    /** Round 43: the video of the phone's own screen that is live now (null when none): a newer one ends it (Mica D4). */
    private static final AtomicReference<LiveApp> LIVE_MIRROR = new AtomicReference<>();
    /** The LiveApp of the request this thread serves: let go by serve() after AppDark and AppSession were put back. */
    private static final ThreadLocal<LiveApp> LIVE_MINE = new ThreadLocal<>();

    /** One app request: what a newer one needs to end it, and a latch that opens when its whole end (settings included) is done. */
    private static final class LiveApp {
        final AtomicBoolean gone;
        final AtomicReference<Process> cur;
        final java.net.Socket sock;
        /** The app it was asked for ("" for the phone's own screen). */
        final String app;
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        /** Round 74: this app must not be kept waiting when its video ends (Close app was pressed). Read and set with HeldApp's lock. */
        volatile boolean noKeep;
        /** Round 74: wakes the picture pump so that it sees gone. Set instead of cur for an app that may be kept: its helper lives on. */
        final AtomicReference<Runnable> nudge = new AtomicReference<>();

        LiveApp(AtomicBoolean gone, AtomicReference<Process> cur, java.net.Socket sock, String app) {
            this.app = app;
            this.gone = gone;
            this.cur = cur;
            this.sock = sock;
        }

        /** Ends it as if its tablet had hung up (the same as its watcher does), then waits for its end to finish. */
        /** Ends it and waits up to ms for it to be over; true when it was over in time. */
        boolean endAndWait(long ms) {
            gone.set(true);
            Process p = cur.get();
            if (p != null) {
                Priv.destroy(p);
            }
            Runnable n = nudge.get();
            if (n != null) {
                n.run();
            }
            try {
                sock.close(); // its writes fail and its watcher's read ends at once
            } catch (IOException | RuntimeException ignored) {
                // closed already
            }
            try {
                if (!done.await(ms, TimeUnit.MILLISECONDS)) {
                    HotspotJournal.note("old app video did not end within " + ms + " ms");
                    return false;
                }
                return true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /** The phone is put to rest: nothing shown on the tablet now is kept for it when its video ends in a moment (StreamGuard, review 9). */
    static void nothingMayWait(String why) {
        HeldApp.locked(() -> {
            LiveApp live = LIVE_APP.get();
            if (live != null) {
                live.noKeep = true;
            }
        });
        HeldApp.end(why);
    }

    /**
     * Round 74: Close app: the display that app was shown on does not wait for the tablet, neither when it waits already nor when its video
     * is only now ending. (By the app, so an order that comes late never touches the window opened after it.)
     */
    private static void noneWaits(String pkg) {
        HeldApp.locked(() -> {
            LiveApp live = LIVE_APP.get();
            if (live != null && (pkg.equals(live.app) || DISPLAY_APPS.contains(pkg))) {
                live.noKeep = true;
            }
        });
        if (HeldApp.has(pkg)) {
            HeldApp.end("Close app");
        }
    }

    /** Whether the app of this request may wait for the tablet once its video has ended (asked with HeldApp's lock held). */
    private static boolean mayWait(LiveApp me) {
        return me != null && !me.noKeep && SenderService.active && !PhoneTidy.resting();
    }

    /**
     * The end of an app's video: the app waits for the tablet as it is (HeldApp) when the tablet asked for that and may have it, else its
     * helper is closed, and the app's display and screens go with it, as before round 74.
     */
    private static boolean waitOrClose(Context c, LiveApp me, BuiltInVideo b, int keepS) {
        String shown = APP_SHOWN.get();
        HeldApp.Kept k = new HeldApp.Kept(b, APP_ASKED.get(), shown, new java.util.HashSet<>(DISPLAY_APPS));
        if (keepS > 0 && HeldApp.keep(c, k, HoldRules.seconds(keepS, Presence.idleMs()), () -> mayWait(me))) {
            return true;
        }
        b.close();
        return false;
    }

    /**
     * Round 74: an app that waited is shown again, as it was: a new encoder on the same display, and nothing opened, unless the display shows
     * nothing any more (the app ended meanwhile) or the tablet asks for another app that is open there. Returns the note of the helper
     * (ScreenEncoder.RESUMED_AVC or RESUMED_HEVC) with the first picture read; 0 when it could not, with the words in why.
     * asItWas[0]: the app was still there (false: it had ended while it waited, and was opened new).
     */
    private static int showAgain(Context c, HeldApp.Kept k, String app, int kbps, int fps, boolean hevc, boolean vbr, AtomicBoolean gone,
            StringBuilder why, boolean[] asItWas) {
        int note = k.video.resume(kbps, fps, hevc, vbr, 8000);
        if (note == 0) {
            why.append("the phone could not show the waiting app again");
            return 0;
        }
        int d = k.video.displayId;
        boolean there = false;
        String seen = "";
        long until = SystemClock.elapsedRealtime() + 2500;
        while (!there && !gone.get() && SystemClock.elapsedRealtime() < until) {
            try {
                seen = Priv.run(DisplayTop.READ_OWNER, 8).out;
                there = DisplayTop.resumed(seen).containsKey(d);
                if (DisplayTop.empty(seen, d)) {
                    break; // the app closed itself, or was opened on the phone's own screen meanwhile: nothing to wait for
                }
                if (!there) {
                    Thread.sleep(150); // its display has only just been switched on again
                }
            } catch (IOException e) {
                break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        boolean front = app.equals(k.asked) || app.equals(k.shown);
        // review 7: "it had closed" is said only when Android's list has nothing open on that display; an app that is only slow to come back,
        // or a list that could not be read, is brought to the front below, which changes nothing in an app that is there
        asItWas[0] = there || !DisplayTop.empty(seen, d);
        if ((!there || !front) && !gone.get()) {
            k.video.pictureDue(false);
            String err = launchOnDisplay(c, app, d);
            if (err != null) {
                why.append(err);
                return 0;
            }
            k.video.pictureDue(true);
            APP_SHOWN.set(app);
        }
        return k.video.awaitFirst(there ? 6000 : 12000, why, gone) ? note : 0;
    }

    /**
     * The helper of a just-opened engine belongs to this request from now on: a newer app request that ends this one destroys it. False
     * (and the engine closed) when a newer request already ended this one: it set gone before it looked at cur, so an engine opened
     * meanwhile is caught here (round 40, pre-release R1).
     */
    private static boolean own(AtomicBoolean gone, AtomicReference<Process> cur, BuiltInVideo built) {
        if (built != null) {
            cur.set(built.proc);
        }
        if (gone.get()) {
            if (built != null) {
                built.close();
            }
            return false;
        }
        return true;
    }

    /** Called by serve() when a video request has ended completely: it is no longer the live app request. */
    private static void letGoLive() {
        LiveApp me = LIVE_MINE.get();
        if (me != null) {
            LIVE_MINE.remove();
            LIVE_APP.compareAndSet(me, null);
            LIVE_MIRROR.compareAndSet(me, null);
            me.done.countDown();
        }
    }

    /**
     * The phone's sound as a stream: starts the shell helper (AudioHelper), checks that it opened the phone's audio output, then passes
     * its bytes on as they come ([int32 length][AAC packet], the first one the codec configuration) until the tablet goes away.
     */
    private static void audio(Context c, Http.Req r, OutputStream out) throws IOException {
        r.sock.setSoTimeout(0);
        int kbps = (int) Math.max(32, Math.min(320, r.qLong("kbps", 128)));
        final Process p = Priv.spawn(Cells.mainCommandExec(c, "audio " + kbps) + " 2>/data/local/tmp/linkmeter-audio.err");
        try {
            final java.io.InputStream in = p.getInputStream();
            final String[] first = new String[1];
            Thread rd = new Thread(() -> {
                try {
                    StringBuilder sb = new StringBuilder();
                    int ch;
                    while ((ch = in.read()) >= 0 && ch != '\n' && sb.length() < 400) {
                        sb.append((char) ch);
                    }
                    first[0] = sb.toString();
                } catch (IOException e) {
                    first[0] = "ERR " + e.getMessage();
                }
            }, "linkmeter-audio-first");
            rd.setDaemon(true);
            rd.start();
            try {
                rd.join(12000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            String line = first[0] == null ? "" : first[0].trim();
            if (!line.startsWith("LMAUDIO")) {
                Http.err(out, 409, "The phone could not capture its sound: " + (line.isEmpty() ? "no answer in 12 seconds" : line.replaceFirst("^ERR\\s*", "")));
                return;
            }
            Http.headOpen(out, "audio/aac", "X-Audio: " + line.substring(8).trim() + "\r\n");
            out.flush();
            try {
                r.sock.setTrafficClass(0xB8); // Wi-Fi priority class "voice" (WMM): small and urgent, where the radio supports it
            } catch (java.net.SocketException ignored) {
                // not supported: no harm
            }
            Thread watch = new Thread(() -> {
                try {
                    while (r.body.read() >= 0) {
                        // nothing is expected from the tablet
                    }
                } catch (IOException ignored) {
                    // closed
                }
                Priv.destroy(p); // round 57: never throws (a dead Shizuku binder would have ended the app here)
            }, "linkmeter-audio-watch");
            watch.setDaemon(true);
            watch.start();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                out.flush(); // a sound packet waits for nobody
            }
        } finally {
            Priv.destroy(p);
        }
    }

    /** The AppSession generation this request's session began in (round 40, R3). */
    private static final ThreadLocal<Integer> SESSION_GEN = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return -1;
        }
    };

    /** Set when AppSession.begin ran for the video request this thread serves; read by serve() when that request ends. */
    private static final ThreadLocal<Boolean> SESSION_BEGUN = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    /** Set by startDark on the thread that serves one video request; read by serve() when that request ends. */
    private static final ThreadLocal<Boolean> DARK_STARTED = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    /**
     * The phone's own screen while this video is sent: ?dark=1 (a black screen, apps only: on the phone's own shared screen it would be
     * what the tablet sees) and ?panel=1 (the display panel off, the phone awake: for an app and for the shared phone screen alike).
     */
    private static void startDark(Context c, Http.Req r, boolean appMode) {
        boolean dark = appMode && "1".equals(r.q("dark"));
        // round 41 (Mica B4.1): never for an app that stays on the phone's own screen (?launch=, Novig): the phone checks, whatever the tablet sends
        boolean panel = "1".equals(r.q("panel")) && (appMode || r.q("launch").isEmpty());
        if ((dark || panel) && !DARK_STARTED.get()) {
            DARK_STARTED.set(Boolean.TRUE);
            AppDark.start(c, dark, panel);
        }
    }

    /** The bitrate governor of the last built-in video run, for the Probe: blur that stays shows here as a low "now" or a "lowest" far under the choice. */
    private static volatile BitrateGovernor lastGov;
    private static volatile boolean lastGovSmart;
    /** The clean-picture rule of the last built-in video run, for the Probe: how often the screen settled and a keyframe was asked for. */
    private static volatile SettleKeyframe lastSettle;
    /** Round 47: the late-picture queue of the last built-in video run (Run app numbers, the Probe). */
    private static volatile VideoQueue lastQueue;
    private static volatile boolean lastApp;

    /** Touches and keys the helper could not inject since LinkMeter started, and the last reason (see injectorReady). */
    private static volatile int injectFailures;
    private static volatile String injectLastErr = "";

    static String videoLog(Context c) {
        String touch = "\nTouch helper: " + (injectFailures == 0 ? "no touch or key refused since LinkMeter started"
                : injectFailures + " touches/keys refused or failed, the last: " + injectLastErr)
                + "\nRun app keyboard: " + RemoteKeyboard.report()
                // round 41 (Mica B1.1, B10): which way the last switch went (and this phone's dump shape when it was not understood), and
                // what the phone's settings are doing for the app shown (text size, density, keyboard, animations)
                + "\nRun app switch: " + lastSwitch
                + "\nRun app settings: " + (AppSession.status().isEmpty() ? "nothing changed since LinkMeter started" : AppSession.status())
                + (AppSession.holding(c).isEmpty() ? "" : " (still held: " + AppSession.holding(c) + ")")
                + "\nScreen tab 60 Hz: " + MirrorRate.status() // round 43
                + "\nLast screenshot from the tablet: " + (PhoneShot.last().isEmpty() ? "none since LinkMeter started" : PhoneShot.last()) // round 62
                + "\nLast videos (oldest first):\n" + RING.report(); // round 44 (Mica F12)
        BitrateGovernor g = lastGov;
        if (g == null) {
            return "no built-in video since LinkMeter started" + touch;
        }
        SettleKeyframe s = lastSettle;
        return (lastGovSmart ? "Smart bitrate on: " : "Smart bitrate OFF (the rate stays at the choice): ") + g.summary()
                + (s != null ? "\nClean pictures: " + s.summary() : "") + touch;
    }

    /**
     * Round 47: the phone's half of the Run app numbers (the tablet asks every 2 s while they are shown): the bitrate now and chosen, the
     * share of time the video waited on the network, the skips to a fresh picture, the longest wait of a picture since the last ask, and
     * whether Android's Battery saver or heat is slowing the phone. {"run":false} before the first built-in video since LinkMeter started.
     */
    static String videoStats(Context c, PowerManager pm) {
        BitrateGovernor g = lastGov;
        VideoQueue q = lastQueue;
        StringBuilder sb = new StringBuilder("{\"run\":").append(g != null && q != null && lastApp && !q.closed());
        if (g != null && q != null) {
            sb.append(",\"kbps\":").append(g.target() / 1000).append(",\"cap\":").append(g.cap() / 1000)
                    .append(",\"smart\":").append(lastGovSmart).append(",\"busy\":").append(g.busyPct())
                    .append(",\"skips\":").append(q.skips()).append(",\"drop\":").append(q.dropped())
                    .append(",\"wait\":").append(q.takeWorstWait());
        }
        boolean saver = false;
        int heat = -1;
        try {
            saver = pm.isPowerSaveMode();
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                heat = pm.getCurrentThermalStatus(); // 0 none, 1 light, 2 moderate, 3 severe and up: the phone slows itself down
            }
        } catch (RuntimeException ignored) {
            // not known
        }
        return sb.append(",\"saver\":").append(saver).append(",\"heat\":").append(heat).append(",\"direct\":").append(FastDirect.up).append("}").toString();
    }

    /**
     * Hands the built-in engine's pictures to the tablet. The engine already makes exactly one picture per packet, so nothing
     * is cut or guessed here. While it runs, the time each picture takes to leave decides the bitrate (BitrateGovernor), and a screen
     * that settles after real change gets one clean picture (SettleKeyframe, round 37: the phone's encoder does not sharpen what stopped
     * moving, so without it a scroll's blocks stayed until the encoder's own keyframe 20 s later). The clean picture is about the
     * picture, not the link: it runs with Smart bitrate off too.
     */
    private static void pumpBuiltIn(Context c, boolean holdCpu, BuiltInVideo b, OutputStream out, java.net.Socket sock, long capBps, int fps, boolean smart,
            final boolean hevc, final AtomicBoolean gone, final VideoBeat beat, VideoRing.Rec rec, AtomicReference<Runnable> nudge) throws IOException {
        // a frame cap under 15 fps makes moving pictures 0.1 s apart too: no "the screen stopped" from the gap then (BitrateGovernor.STILL_MIN_MS)
        BitrateGovernor gov = new BitrateGovernor(capBps, fps == 0 || fps >= 15);
        SettleKeyframe settle = new SettleKeyframe(capBps, fps);
        final VideoQueue queue = new VideoQueue(smart ? VideoQueue.SKIP_GAP_MS : VideoQueue.SKIP_GAP_FIXED_MS); // pre-release R8
        lastGov = gov;
        lastGovSmart = smart;
        lastApp = holdCpu; // pre-release R7: the numbers speak of the Run app's video, not of a Screen tab mirror on the same engine
        lastSettle = settle;
        lastQueue = queue;
        nudge.set(queue::close); // round 74: whoever sets gone ends the wait below at once with this
        long heldAt = 0;
        byte[] buf = b.first;
        synchronized (beat.lock) {
            out.write(buf, 0, buf.length);
            out.flush();
            beat.wrote();
        }
        settle.onPicture(SystemClock.elapsedRealtime(), buf.length - 4, SettleKeyframe.startsWithHeader(buf, 4, buf.length - 4, hevc));
        try {
            // Little room in the send queue: a link that cannot keep up must slow the encoder (through BitrateGovernor), not hide
            // seconds of old pictures in a big queue. Round 47: sized from the bitrate (VideoQueue.sendBuffer), no longer a flat 128 KB
            // (Android doubles it: about 0.7 s of a 3 Mbit/s video waited there whenever the link was a little too slow).
            sock.setSendBufferSize(VideoQueue.sendBuffer(capBps));
        } catch (IOException | RuntimeException ignored) {
            // the default queue then
        }
        // Round 47: the helper's pipe is read all the time by its own thread, so pictures never wait in it (it held up to 64 KB more of
        // old pictures behind a slow link); this thread sends them, and jumps to a fresh keyframe when they have waited too long (VideoQueue).
        Thread reader = new Thread(() -> {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
            } catch (RuntimeException ignored) {
                // the ordinary priority then
            }
            try {
                while (!gone.get()) {
                    beat.reading();
                    int len;
                    byte[] pic;
                    synchronized (b.in) { // round 74: one packet, whole; after gone, BuiltInVideo.hold reads on from the next one
                        if (gone.get()) {
                            return; // hold has read on already: what comes next is not this video's (review 1)
                        }
                        len = b.in.readInt();
                        beat.helperAlive();
                        if (len == 0) { // round 44: a still screen's sign of life from the helper (ScreenEncoder.ALIVE_MS), not a picture
                            continue;
                        }
                        if (len == ScreenEncoder.WOKEN) { // round 61: the app's display had fallen asleep and was woken; said in the Probe
                            rec.woken++;
                            continue;
                        }
                        if (BuiltInVideo.isNote(len)) {
                            b.heldNote(len); // the video has ended and the app waits (HeldApp)
                            return;
                        }
                        if (len < 0 || len > (4 << 20)) {
                            b.ownScreen |= len == ScreenEncoder.OWN_SCREEN; // round 77; read again after the pump has ended
                            return; // the helper ended (or sent nonsense)
                        }
                        pic = new byte[len + 4];
                        pic[0] = (byte) (len >>> 24);
                        pic[1] = (byte) (len >>> 16);
                        pic[2] = (byte) (len >>> 8);
                        pic[3] = (byte) len;
                        beat.reading();
                        b.in.readFully(pic, 4, len);
                        beat.helperAlive();
                    }
                    queue.put(new VideoQueue.Pic(pic, len + 4, SettleKeyframe.startsWithHeader(pic, 4, len, hevc), SystemClock.elapsedRealtime()));
                }
            } catch (IOException | RuntimeException ignored) {
                // the helper ended or its pipe was closed (the video is ending)
            } finally {
                queue.close();
            }
        }, "linkmeter-video-read");
        reader.setDaemon(true);
        beat.watchHelper(); // round 44 (Mica F1): the helper's own signs of life count from here
        reader.start();
        int oldPriority = android.os.Process.getThreadPriority(android.os.Process.myTid());
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        } catch (RuntimeException ignored) {
            // the ordinary priority then
        }
        long wroteAt = SystemClock.elapsedRealtime();
        int skipsSeen = 0;
        try {
            while (!gone.get()) {
                long now = SystemClock.elapsedRealtime();
                // audit 2026-12-13 (15): the hold is refreshed on a still screen too (this loop wakes at least every 5 s, the refresh is due every 20 s)
                if (holdCpu && now - heldAt > 20000) {
                    // an app that runs for the tablet while the phone's own screen is off must not be put to sleep under it
                    heldAt = now;
                    Awake.work(c, b, 45000);
                }
                VideoQueue.Pic pic = queue.next(now);
                int skipsNow = queue.skips();
                if (skipsNow != skipsSeen) {
                    skipsSeen = skipsNow;
                    if (smart) {
                        long nb = gov.onSkip(now); // the link is clearly slower than the video: a quarter less at once
                        if (nb > 0) {
                            b.setBitrate(nb); // before the keyframe below, so the fresh picture is made at the new rate
                        }
                    }
                }
                if (queue.takeKeyAsk()) {
                    b.keyframe(); // pictures were dropped: the next one sent must be a keyframe (VideoQueue waits for it)
                    settle.askedElsewhere(now);
                }
                if (pic == null) {
                    if (queue.closedAndEmpty()) {
                        return; // the helper ended
                    }
                    // Battery audit 2026-12-21 (LM-P2): a picture, the end and a drop all wake this at once (VideoQueue notifies), so the wait
                    // only has to reach the next thing this loop does by itself: the CPU lease refresh (every 20 s) and, while pictures are
                    // being skipped, the new keyframe ask (VideoQueue.KEY_WAIT_MS). Never 0: VideoQueue.await(0) waits 1 ms.
                    long waitMs;
                    if (queue.skipping()) {
                        waitMs = 1000;
                    } else if (holdCpu) {
                        waitMs = Math.max(200, Math.min(5000, heldAt + 20000 - SystemClock.elapsedRealtime()));
                    } else {
                        waitMs = 5000;
                    }
                    try {
                        queue.await(waitMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                // how long the pump waited for this picture after the previous write ended (BitrateGovernor: a still screen's repeats);
                // a picture that was already waiting was not waited for
                long waited = Math.max(0, pic.at - wroteAt);
                int len = pic.len - 4;
                long t0;
                long t1;
                synchronized (beat.lock) { // round 43: a sign of life never lands inside a picture (VideoBeat)
                    t0 = SystemClock.elapsedRealtime();
                    out.write(pic.buf, 0, pic.len); // one write: the length and the picture leave together
                    out.flush();
                    t1 = SystemClock.elapsedRealtime();
                    beat.wrote();
                }
                wroteAt = t1;
                boolean ask = false;
                if (smart) {
                    long nb = gov.onPicture(t1, len, t1 - t0, waited);
                    if (nb > 0) {
                        b.setBitrate(nb); // sent before any keyframe below: the clean picture is made at the new rate
                    }
                    if (gov.takeKeyframe(t1)) {
                        ask = true; // the rate is back after a low time: draw the screen clean once (see BitrateGovernor.takeKeyframe)
                        settle.askedElsewhere(t1);
                    }
                } else {
                    gov.measureBusy(t1, t1 - t0); // pre-release R7: the numbers' "link busy" with Smart bitrate off too
                }
                if (settle.onPicture(t1, len, pic.key)) {
                    ask = true; // the screen settled after real change: draw it clean once (see SettleKeyframe)
                    if (smart) {
                        gov.keyframeAskedElsewhere(t1);
                    }
                }
                if (ask) {
                    b.keyframe();
                }
            }
        } finally {
            queue.release(); // pre-release R5: nothing kept in memory after the run
            try {
                android.os.Process.setThreadPriority(oldPriority); // this is a request thread of the phone's server: back to what it was
            } catch (RuntimeException ignored) {
                // stays
            }
            if (queue.skips() > 0) {
                rec.engine += ", " + queue.skips() + " skips to a fresh picture (" + queue.dropped() + " late pictures dropped)";
            }
        }
    }

    /**
     * Opens an app on the phone's own screen (it stays there, see RealScreenRules). Returns null when it did, else the reason in words.
     * Only an app with a launcher icon, never LinkMeter or Shizuku (the same rule as "Close app").
     */
    private static String showOnScreen(Context c, String pkg) {
        if (!mayClose(c, pkg)) {
            return "LinkMeter will not open that app (" + pkg + ").";
        }
        android.content.Intent li = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null || li.getComponent() == null) {
            return "That app has no screen to open (" + pkg + ").";
        }
        try {
            String err = Menus.openOnScreen(li.getComponent().flattenToString());
            if (err != null) {
                return "The phone could not open " + pkg + ": " + err;
            }
        } catch (IOException e) {
            return "The phone could not open " + pkg + ": " + e.getMessage();
        }
        OpenedApps.app(c, pkg); // written down: "put the phone to rest" closes it again (PhoneTidy)
        return null;
    }

    /**
     * Round 39 (in-stream switching, M5 of docs/RUN_APP_HUB_PLAN.md): the tablet's Apps/Home/Recents open another app on the display that
     * is already being shown. Nothing is torn down: the same display, the same video, the same touch line; the app shown before stays
     * open behind it (no force-stop), so going back to it finds it as it was. Only an app LinkMeter may open and close (mayClose), and
     * only while a display is being shown. The tablet never sends apps that stay on the phone's own screen (RealScreenRules) here.
     */
    private static String launchHere(Context c, String pkg, String tabletWords) {
        String refused = launchRefusal(c, pkg, tabletWords);
        if (refused != null) {
            return refused; // round 41 (pre-release R6b): a refused request does not count as a newer switch
        }
        int mine = LAUNCH_SEQ.incrementAndGet();
        synchronized (LAUNCH_LOCK) { // round 40 (pre-release R6): two quick switches run in the order they came, never at once
            if (mine != LAUNCH_SEQ.get()) {
                // round 41 (Mica B8): a newer switch came while this one waited for its turn: only the newest is opened (the tablet shows
                // no words for an older switch's answer, and it records only switches that opened)
                return "{\"err\":\"A newer switch replaced this one.\"}";
            }
            return launchHereLocked(c, pkg, tabletWords, mine);
        }
    }

    private static final Object LAUNCH_LOCK = new Object();
    /** Counts the switches asked for (round 41): a waiting one that is no longer the newest is not opened. */
    private static final AtomicInteger LAUNCH_SEQ = new AtomicInteger();
    /** The app last opened on the shown display (its video request's app, then each switch that opened): the "before" of the next switch. */
    private static final AtomicReference<String> APP_SHOWN = new AtomicReference<>("");
    /** Round 74: the app the tablet takes as shown: its video request's, then each switch that opened (a hand-off to another app or not). */
    private static final AtomicReference<String> APP_ASKED = new AtomicReference<>("");
    /** Round 74: every app the tablet opened on the display shown now (each is still open there, behind the one in front). */
    private static final java.util.Set<String> DISPLAY_APPS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Round 44 (pre-release R2): when APP_SHOWN is another app's screen that a switch handed off to, the app that was asked for; else "". */
    private static final AtomicReference<String> SHOWN_VIA = new AtomicReference<>("");
    /** Round 43: the one app resumed on the shown display at the last look of a switch ("" when none or several). */
    private static final AtomicReference<String> ONLY_ON_DISPLAY = new AtomicReference<>("");
    /** The last switch's confirmation for the Probe (round 41, Mica B1.1/B8): the outcome, how long, how many looks, what was seen. */
    private static volatile String lastSwitch = "no switch since LinkMeter started";

    /** Why this switch is not done at all, as the JSON answer; null when it may go ahead. */
    private static String launchRefusal(Context c, String pkg, String tabletWords) {
        if (APP_DISPLAY.get() == 0) {
            return "{\"err\":\"No app is being shown on the tablet now.\"}";
        }
        if (!mayClose(c, pkg)) {
            return "{\"err\":\"That is not an app LinkMeter opens on the tablet.\"}";
        }
        // round 40 (L5): the phone checks too, not only the tablet: Novig never goes on a display of its own. Round 41 (Mica B4.4): with the
        // app's label and the tablet's own list of words (an older tablet sends none: the default list still counts); each list is read on
        // its own (pre-release R5: joined, a long tablet list was cut at RealScreenRules' length limit)
        String label = appLabel(c, pkg);
        if (RealScreenRules.stays(pkg, label, RealScreenRules.DEFAULT_WORDS)
                || (tabletWords != null && !tabletWords.isEmpty() && RealScreenRules.stays(pkg, label, tabletWords))) {
            return "{\"err\":\"That app stays on the phone's own screen.\"}";
        }
        return null;
    }

    /** Whether a package has a launcher entry (an app the tablet's list can show and switch to). */
    private static boolean launchable(Context c, String p) {
        try {
            return c.getPackageManager().getLaunchIntentForPackage(p) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String launchHereLocked(Context c, String pkg, String tabletWords, int mine) {
        String refused = launchRefusal(c, pkg, tabletWords); // again, now that this switch has its turn (the display may have ended)
        if (refused != null) {
            return refused;
        }
        int d = APP_DISPLAY.get();
        if (d == 0) {
            return "{\"err\":\"No app is being shown on the tablet now.\"}"; // never display 0, the phone's own screen
        }
        String before = APP_SHOWN.get();
        if (pkg.equals(SHOWN_VIA.get())) {
            // pre-release R2: the app that handed off to the app shown now (a chat that opened a browser tab in its own task) is asked for
            // again: its task comes forward with the other app's screen still on top, which is it being there, as before round 44
            before = pkg;
        }
        boolean[] seen = new boolean[2];
        ONLY_ON_DISPLAY.set(""); // pre-release R1: only this switch's own look counts (a failed launch never looks)
        String err = launchOnDisplay(c, pkg, d);
        if (err == null) {
            if (APP_DISPLAY.get() == d) {
                DISPLAY_APPS.add(pkg); // round 74 review 5: it is open there now, also when the video ends before the look below says so
            }
            HeldApp.opened(d, pkg);
            err = confirmOnDisplay(pkg, d, before, mine, seen);
        }
        String onIt = ONLY_ON_DISPLAY.get();
        if (!onIt.isEmpty() && !onIt.equals(pkg) && !launchable(c, onIt)) {
            onIt = ""; // pre-release R12: a dialog or system screen (a permission prompt) is not an app the tablet can follow
        }
        if (err != null && APP_DISPLAY.get() == d && !onIt.isEmpty()) {
            // round 43 (Tj: "the new gui thinks one app is open and on screen even though it isn't"): a switch that failed still says what
            // the display really shows, so the next switch starts from it and the tablet can show the truth
            APP_SHOWN.set(onIt);
            SHOWN_VIA.set("");
            APP_ASKED.set(onIt); // the tablet follows it (round 43)
            DISPLAY_APPS.add(onIt);
            return "{\"err\":" + org.json.JSONObject.quote(err) + ",\"shown\":" + org.json.JSONObject.quote(onIt) + "}";
        }
        if (err == null && APP_DISPLAY.get() == d) {
            // round 41 (pre-release R6a): only a switch seen on the display is the "before" of the next one; one taken as done is not known
            // round 43 (Mica C1): a switch overtaken by a newer one was opened (am start said so), so it is what the display most likely
            // shows now: it is the newer switch's "before" (blank, the newer switch could never see its target hand off to another app)
            // Round 44 (Mica K2): the one app the last look saw on the display is the truth, not the app asked for. An app that handed off
            // to another app's screen leaves that app as the "before" (else the next switch takes the other app for its own hand-off and
            // says yes at once); a dialog or system screen (not an app of the list) leaves it unknown; a switch overtaken by a newer one
            // counts only when its look already saw it there. Unknown is the careful "before": nothing else is then taken for a hand-off.
            String sole = ONLY_ON_DISPLAY.get();
            String now = AppShown.after(pkg, sole, !sole.isEmpty() && launchable(c, sole), seen[0], seen[1]);
            APP_SHOWN.set(now);
            SHOWN_VIA.set(!now.isEmpty() && !now.equals(pkg) ? pkg : ""); // pre-release R2: the app that handed off to it
            APP_ASKED.set(pkg);
            DISPLAY_APPS.add(pkg);
        }
        return err == null ? "{\"ok\":true}" : "{\"err\":" + org.json.JSONObject.quote(err) + "}";
    }

    /**
     * Round 74 (Tj: "linkmeter thinks a different app is open on screen than the app which is actually open"): the app in front on the display
     * shown on the tablet, read from Android now. An app can open another one (a link, a share), or close itself and leave the one behind it:
     * the tablet asks before it goes by what it takes as shown. {"top":package,"n":its name}; an empty package when none is shown or it is
     * no app of the list. Waits for a switch under way, so the answer is what came of it.
     */
    private static String topApp(Context c) {
        synchronized (LAUNCH_LOCK) {
            int d = APP_DISPLAY.get();
            String top = "";
            if (d != 0) {
                try {
                    String out = Priv.run(DisplayTop.READ_OWNER, 8).out;
                    String owner = DisplayTop.owner(out, d);
                    java.util.Set<String> on = DisplayTop.resumed(out).get(d);
                    String front = on != null && on.size() == 1 ? on.iterator().next() : "";
                    if (APP_DISPLAY.get() == d && !owner.isEmpty() && mayClose(c, owner)) {
                        top = owner;
                        // what the next switch starts from, as after a switch (launchHereLocked)
                        APP_SHOWN.set(front.equals(owner) || launchable(c, front) ? front : "");
                        SHOWN_VIA.set(front.equals(owner) ? "" : owner);
                        APP_ASKED.set(owner);
                        DISPLAY_APPS.add(owner);
                    }
                } catch (IOException e) {
                    top = ""; // cannot tell: the tablet goes on with what it has
                }
            }
            return "{\"top\":" + org.json.JSONObject.quote(top) + ",\"n\":" + org.json.JSONObject.quote(top.isEmpty() ? "" : appLabel(c, top)) + "}";
        }
    }

    /** The app's name as the phone's launcher shows it ("" when not known). */
    private static String appLabel(Context c, String pkg) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Round 40 (M3 of docs/REVIEW_v0.2.279.md, Mica A1): am start can print success while Android brought the app up on the phone's own
     * screen (an app already open there) or the app closed at once. Reads where it really is (DisplayTop, one shell call), up to about
     * 2 s while it is still coming up. Null when it is on the display (or the phone's output says nothing clear, as before round 40), else
     * the reason in words, and the tablet then keeps showing the app it had.
     */
    private static String confirmOnDisplay(String pkg, int d, String before, int mine, boolean[] onIt) {
        // Round 41 (Mica B1, Gemini B1/S1): the first look comes at once (most switches are there by then), not after a fixed 250 ms; an app
        // that opened a screen of another package counts as there (DisplayTop.HANDED_OFF); the app from before still shown gets up to 6 s
        // (a cold start in Battery Saver), "on the phone's own screen" is believed after 3 s; and every outcome goes to the Probe and the
        // journal, so one switch on the phone shows which way it went and the shape of this phone's dump.
        long t0 = SystemClock.elapsedRealtime();
        String out = "";
        int where = DisplayTop.UNKNOWN;
        int verdict = DisplayTop.AGAIN;
        int looks = 0;
        boolean superseded = false;
        while (verdict == DisplayTop.AGAIN) {
            try {
                Thread.sleep(DisplayTop.delayBefore(looks));
                out = Priv.run(DisplayTop.READ_OWNER, 8).out;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                verdict = DisplayTop.ASSUMED;
                break;
            } catch (IOException e) {
                verdict = DisplayTop.ASSUMED; // cannot tell: taken as done, as before
                break;
            }
            looks++;
            if (APP_DISPLAY.get() != d) {
                verdict = DisplayTop.ASSUMED; // the display is gone: its own request says so
                break;
            }
            if (mine != LAUNCH_SEQ.get()) {
                // a newer switch waits: this one was started, its answer no longer decides what is shown (the newer one's does)
                superseded = true;
                verdict = DisplayTop.ASSUMED;
                break;
            }
            where = DisplayTop.where(out, pkg, d, before);
            verdict = DisplayTop.decide(where, !DisplayTop.resumed(out).isEmpty(), SystemClock.elapsedRealtime() - t0);
        }
        long ms = SystemClock.elapsedRealtime() - t0;
        java.util.Set<String> onD = DisplayTop.resumed(out).get(d);
        ONLY_ON_DISPLAY.set(onD != null && onD.size() == 1 ? onD.iterator().next() : "");
        String seen = DisplayTop.brief(out);
        String outcome = verdict == DisplayTop.CONFIRMED ? (where == DisplayTop.HANDED_OFF ? "there (it opened another app's screen)" : "there")
                : verdict == DisplayTop.FAIL_ELSEWHERE ? "on another display" : verdict == DisplayTop.FAIL_NOT_THERE ? "not there"
                : superseded ? "not checked (a newer switch came)" : seen.equals("none") ? "taken as done: this phone's dump shape is not known"
                : "taken as done: nothing shown yet";
        lastSwitch = pkg + " on display " + d + ": " + outcome + " after " + ms + " ms, " + looks + " looks; seen " + seen
                + (seen.equals("none") ? "; dump: " + out.trim().replaceAll("\\s+", " ").replaceAll("[^\\x20-\\x7e]", " ") : "");
        if (lastSwitch.length() > 700) {
            lastSwitch = lastSwitch.substring(0, 700);
        }
        HotspotJournal.note("switch: " + lastSwitch);
        onIt[0] = verdict == DisplayTop.CONFIRMED;
        if (onIt.length > 1) {
            onIt[1] = superseded;
        }
        if (verdict == DisplayTop.FAIL_ELSEWHERE) {
            return "That app opened on the phone's own screen (it was already open there). Close it on the phone, then try again.";
        }
        if (verdict == DisplayTop.FAIL_NOT_THERE) {
            return "That app did not come up on the tablet (it may have closed at once, or it does not run on a second screen).";
        }
        return null;
    }

    /** Opens the app on that display. Returns null when it did, else the reason in words. */
    private static String launchOnDisplay(Context c, String pkg, int displayId) {
        android.content.Intent li = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null || li.getComponent() == null) {
            return "That app has no screen to open (" + pkg + ").";
        }
        try {
            String err = Menus.openOnDisplay(li.getComponent().flattenToString(), displayId);
            if (err != null) {
                return "The phone could not open " + pkg + " on the other display: " + err;
            }
        } catch (IOException e) {
            return "The phone could not open " + pkg + ": " + e.getMessage();
        }
        OpenedApps.app(c, pkg); // written down: "put the phone to rest" closes it again (PhoneTidy)
        return null;
    }

    /** A negative length tells the tablet that the next bytes are a message, not video. */
    private static void sendError(DataOutputStream dout, String text) throws IOException {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        int n = Math.min(b.length, 1000);
        dout.writeInt(-n);
        dout.write(b, 0, n);
        dout.flush();
    }

    /** What screenrecord itself said when it would not run. */
    private static String screenrecordError() {
        try {
            String t = Priv.run("head -c 300 " + SR_ERR, 5).out.trim();
            return t.isEmpty() ? "screenrecord produced no video" : "screenrecord said: " + t;
        } catch (IOException e) {
            return "screenrecord produced no video";
        }
    }

    // ------------------------------------------------------------ pictures

    private static Bitmap full;
    private static byte[] raw;
    /** Guards the two buffers above. Separate from the class lock so touch events never wait for a picture. */
    private static final Object FRAME_LOCK = new Object();
    /**
     * The two buffers are as big as the screen (about 10 MB each on a 1080 x 2340 phone) and used to stay in the phone app's memory for
     * ever after the very last picture. They are let go this long after the last one: a run of pictures (or the sharp still of the
     * video) keeps them, an idle phone does not carry 20 MB for nothing. The next picture makes them again within one capture.
     */
    private static final long FRAME_KEEP_MS = 20_000L;
    private static final Handler FRAME_H = new Handler(Looper.getMainLooper());
    private static final Runnable FRAME_FREE = () -> {
        Thread t = new Thread(Screen::freeFrameBuffers, "linkmeter-frame-free");
        t.setDaemon(true);
        t.start(); // off the main thread: a picture that is being made holds FRAME_LOCK
    };
    private static long frameAt;

    /** A picture was made (or tried): the buffers are let go {@link #FRAME_KEEP_MS} after the last one. */
    private static void frameDone() {
        frameAt = SystemClock.elapsedRealtime();
        FRAME_H.removeCallbacks(FRAME_FREE);
        FRAME_H.postDelayed(FRAME_FREE, FRAME_KEEP_MS);
    }

    private static void freeFrameBuffers() {
        synchronized (FRAME_LOCK) {
            if (SystemClock.elapsedRealtime() - frameAt < FRAME_KEEP_MS) {
                return; // another picture was made while this waited for the lock: its own timer is set
            }
            raw = null;
            if (full != null) {
                full.recycle();
                full = null;
            }
        }
    }

    /** Round 58 (audit C2): the time a raw screenshot may take before its process is ended (the PNG way already had the same limit). */
    private static final long RAW_CAPTURE_MS = 8000;
    private static final java.util.concurrent.ScheduledThreadPoolExecutor CAPTURE_DOG = captureDog();

    private static java.util.concurrent.ScheduledThreadPoolExecutor captureDog() {
        java.util.concurrent.ScheduledThreadPoolExecutor e = new java.util.concurrent.ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "linkmeter-capture-dog");
            t.setDaemon(true);
            return t;
        });
        e.setKeepAliveTime(20, java.util.concurrent.TimeUnit.SECONDS);
        e.allowCoreThreadTimeOut(true);
        e.setRemoveOnCancelPolicy(true);
        return e;
    }

    /**
     * Ends this process if it is still running after {@link #RAW_CAPTURE_MS}, so whoever reads it is never held for good. Cancel the answer
     * when the read is over; null when there is no watchdog thread to be had.
     */
    static java.util.concurrent.ScheduledFuture<?> endLate(final Process p) {
        try {
            return CAPTURE_DOG.schedule(() -> {
                try {
                    p.destroy();
                } catch (RuntimeException ignored) {
                    // Shizuku went away: the read fails anyway
                }
            }, RAW_CAPTURE_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The screen as raw pixels straight from screencap: no PNG, no file, no decode. */
    private static Bitmap rawCapture() throws IOException {
        final Process p = Priv.spawn("exec screencap 2>/dev/null");
        // round 58 (C2): a screencap that stalls is ended, so its read fails instead of holding FRAME_LOCK (and every picture request behind it)
        java.util.concurrent.ScheduledFuture<?> dog = endLate(p);
        try {
            DataInputStream din = new DataInputStream(p.getInputStream());
            byte[] h = new byte[16];
            din.readFully(h);
            ByteBuffer hb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            int w = hb.getInt();
            int hh = hb.getInt();
            int fmt = hb.getInt();
            long size = (long) w * hh * 4;
            if (fmt != 1 || w <= 0 || hh <= 0 || size > 40L * 1024 * 1024) {
                throw new IOException("unsupported capture format " + fmt);
            }
            if (raw == null || raw.length < size) {
                raw = new byte[(int) size];
            }
            din.readFully(raw, 0, (int) size);
            if (full == null || full.getWidth() != w || full.getHeight() != hh) {
                if (full != null) {
                    full.recycle();
                }
                full = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            }
            full.copyPixelsFromBuffer(ByteBuffer.wrap(raw, 0, (int) size));
            return full;
        } finally {
            if (dog != null) {
                dog.cancel(false);
            }
            Priv.destroy(p); // never throws (a dead Shizuku binder); also closes its output pipe and lets Shizuku's list forget it (S5)
        }
    }

    /** One screenshot as a small JPEG. The real size goes in the X-Size header for the tablet's taps. */
    private static void frame(Context c, Http.Req r, OutputStream out, PowerManager pm)
            throws IOException {
        synchronized (FRAME_LOCK) {
            try {
                frameLocked(c, r, out, pm);
            } finally {
                frameDone();
            }
        }
    }

    private static void frameLocked(Context c, Http.Req r, OutputStream out, PowerManager pm)
            throws IOException {
        if (!phoneAwake(c, pm)) {
            Http.json(out, 200, "{\"off\":true}");
            return;
        }
        int tw = (int) Math.max(200, Math.min(1080, r.qLong("w", 540)));
        int q = (int) Math.max(20, Math.min(90, r.qLong("q", 55)));
        Bitmap big = null;
        int w = 0;
        int h = 0;
        try {
            big = rawCapture();
            w = big.getWidth();
            h = big.getHeight();
        } catch (IOException | RuntimeException e) {
            big = null; // fall back to the slower PNG route below
        }
        if (big == null) {
            File dir = c.getExternalFilesDir(null);
            if (dir == null) {
                Http.err(out, 500, "The phone's storage is not available.");
                return;
            }
            File png = new File(dir, "screen.png");
            Priv.Result res = Priv.run("screencap -p '" + png.getAbsolutePath() + "'", 8);
            if (!res.ok() || !png.isFile()) {
                Http.err(out, 409, "The screen could not be captured: " + res.out);
                return;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(png.getAbsolutePath(), o);
            w = o.outWidth;
            h = o.outHeight;
            if (w <= 0 || h <= 0) {
                Http.err(out, 409, "The screenshot could not be read (the screen may be protected).");
                return;
            }
            int sample = 1;
            while (w / (sample * 2) >= tw) {
                sample *= 2;
            }
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            big = BitmapFactory.decodeFile(png.getAbsolutePath(), o);
            if (big == null) {
                Http.err(out, 409, "The screenshot could not be decoded.");
                return;
            }
        }
        Bitmap small = big.getWidth() == tw ? big
                : Bitmap.createScaledBitmap(big, tw, (int) ((long) big.getHeight() * tw / big.getWidth()), true);
        ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
        small.compress(Bitmap.CompressFormat.JPEG, q, bo);
        if (small != big) {
            small.recycle();
        }
        if (big != full) {
            big.recycle();
        }
        byte[] jpg = bo.toByteArray();
        Http.headWith(out, 200, "image/jpeg", jpg.length, "X-Size: " + w + "x" + h);
        out.write(jpg);
        out.flush();
    }
}
