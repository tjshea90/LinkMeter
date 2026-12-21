package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;

/**
 * Phone only: what the phone's own screen does while an app that runs on a display of its own is shown on the tablet. Two separate
 * options, each chosen on the tablet and sent with the video request:
 * - black screen ({@link BlackoutActivity}): the phone stays awake, shows pure black at the lowest brightness;
 * - panel off ({@link PanelPower}): the phone stays awake but the display panel itself is switched off, like scrcpy's "turn screen off".
 *   Works for an app on a display of its own AND for the phone's own screen shared on the tablet (the picture is made from what the
 *   phone composes, whatever the panel does). A helper process holds it: if this app dies, the helper's input ends and it switches the panel on.
 * Both are undone by {@link #stop} a few seconds after the last video of an app ends (a restart of the video does not make the screen
 * blink), by {@link #recover} when the app starts, and by any Wake request ({@link #panelOnIfWeSwitchedItOff}). The panel is written down
 * as switched off BEFORE it is, so a cut-off can still be undone.
 *
 * Battery (field report 2026-12-09, the phone died overnight): this class holds NO wake lock of its own. The dimmed screen lock that keeps the
 * phone awake while a video runs belongs to the video (StreamGuard: a short lease, renewed only while the stream is open and the tablet is
 * heard), and a video that outlives its tablet is closed by StreamGuard, which runs {@link #stop}. After the video the phone may sleep as it
 * likes; the panel is put back only when Android has the display on ({@link PanelPower#on}), so a sleeping phone is never lit by it.
 */
final class AppDark {
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Object WORK = new Object();
    private static final long RESTORE_DELAY_MS = 3000;
    private static int users;
    private static volatile Context appCtx;
    private static volatile String status = "";
    /** The "panel-hold" helper while the panel is off; its input ending (this app dying) switches the panel back on. Guarded by WORK. */
    private static Process holder;
    /** The panel stays off this long after the last video ended AND the tablet's last request, so going to another tab does not light the phone. */
    static final long PANEL_GRACE_MS = 10 * 60 * 1000L;

    private AppDark() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("appdark", Context.MODE_PRIVATE);
    }

    /** "" when the phone's own screen is as the user left it, else what is still switched (for the line "what LinkMeter holds on the phone"). */
    static String holding(Context c) {
        boolean off = prefs(c).getBoolean("panelOff", false);
        boolean black = BlackoutActivity.showing();
        return off && black ? "the panel is held off, black screen showing" : off ? "the panel is held off" : black ? "black screen showing" : "";
    }

    /** What happened with the options, for the tablet to show (empty when nothing was asked). */
    static String status() {
        return status;
    }

    /** An app video started: apply the options the tablet chose, in the background. */
    static void start(Context c, final boolean blackout, final boolean panel) {
        if (!blackout && !panel) {
            return;
        }
        appCtx = c.getApplicationContext();
        synchronized (LOCK) {
            users++;
            H.removeCallbacks(RESTORE);
            H.removeCallbacks(PANEL_CHECK);
        }
        final Context app = appCtx;
        new Thread(() -> {
            try {
                apply(app, blackout, panel);
            } catch (RuntimeException e) { // never let an error here end the whole app
                status = "failed: " + e;
            }
        }, "linkmeter-appdark").start();
    }

    /** The video of that app ended; the screen comes back a few seconds later unless another video starts. */
    static void stop(Context c, boolean wasStarted) {
        if (!wasStarted) {
            return;
        }
        synchronized (LOCK) {
            if (users > 0) {
                users--;
            }
            if (users == 0) {
                Presence.touch();
                H.postDelayed(RESTORE, RESTORE_DELAY_MS);
            }
        }
    }

    private static final Runnable RESTORE = new Runnable() {
        @Override
        public void run() {
            synchronized (LOCK) {
                if (users > 0) {
                    return;
                }
            }
            final Context app = appCtx;
            if (app != null) {
                new Thread(() -> {
                    try {
                        synchronized (WORK) {
                            BlackoutActivity.closeNow(); // the black screen is not the panel: it goes at once
                        }
                        // The panel stays OFF while the tablet is still using the phone (another tab, a short pause): lighting the
                        // screen again just because the video ended wasted battery and woke the room. It comes back when the tablet
                        // has been silent for PANEL_GRACE_MS, on any Wake, and when this app starts.
                        H.post(PANEL_CHECK);
                    } catch (RuntimeException e) {
                        status = "restore failed: " + e;
                    }
                }, "linkmeter-appdark-restore").start();
            }
        }
    };

    /** Runs on the main thread: puts the panel back only when no video runs and the tablet has been silent for the whole grace time. */
    private static final Runnable PANEL_CHECK = new Runnable() {
        @Override
        public void run() {
            synchronized (LOCK) {
                if (users > 0) {
                    return;
                }
            }
            final Context app = appCtx;
            if (app == null) {
                return;
            }
            long quiet = Presence.idleMs();
            if (quiet < PANEL_GRACE_MS && prefs(app).getBoolean("panelOff", false)) {
                // once, when the grace time would be over if the tablet stays silent (a tablet that speaks again moves it: this looks again then);
                // it used to look every 30 s, which kept waking the phone's main thread for nothing while the tablet was in use
                H.postDelayed(this, PANEL_GRACE_MS - quiet + 1000);
                return;
            }
            new Thread(() -> {
                try {
                    synchronized (WORK) {
                        panelOnLocked(app);
                    }
                } catch (RuntimeException e) {
                    status = "restore failed: " + e;
                }
            }, "linkmeter-appdark-panel").start();
        }
    };

    /** A video that asked for the black screen or the panel off is still running (round 41). */
    private static boolean active() {
        synchronized (LOCK) {
            return users > 0;
        }
    }

    private static void apply(Context c, boolean blackout, boolean panel) {
        synchronized (WORK) {
            // Round 41 (Gemini B2, Mica B4.2): this thread may get WORK only after its video already ended (a quick Close, or a switch to an app
            // that stays on the phone's own screen: restore() then ran first). Nothing is switched for a video that is over: the black screen
            // or a dark panel would land on top of Novig, and the panel would stay off for the whole grace time.
            if (!active()) {
                status = "not applied: the app was left before it took effect";
                return;
            }
            StringBuilder s = new StringBuilder();
            if (blackout) {
                try {
                    BlackoutActivity.allow();
                    String err = Menus.openBlackout(c);
                    s.append(err == null ? "black screen on" : "black screen failed: " + err);
                } catch (IOException e) {
                    s.append("black screen failed: ").append(e.getMessage());
                }
            }
            if (panel) {
                if (s.length() > 0) {
                    s.append("; ");
                }
                if (active()) {
                    s.append(panelOffLocked(c));
                } else {
                    s.append("panel left on: the app was left meanwhile");
                }
            }
            if (!active()) {
                // the video ended while the black screen or the panel was being switched (round 41): undone at once, not after the grace time
                BlackoutActivity.closeNow();
                panelOnLocked(c);
                s.append("; undone: the app was left meanwhile");
            }
            status = s.toString();
        }
    }

    /**
     * Puts everything back: closes the black screen and switches the panel on if it was switched off here. Round 41 (Gemini B2, Mica B4.2):
     * the delayed steps of an ended video are cancelled too (they would only repeat this, later, on top of the app that follows).
     */
    static void restore(Context c) {
        synchronized (LOCK) {
            if (users == 0) {
                H.removeCallbacks(RESTORE);
                H.removeCallbacks(PANEL_CHECK);
            }
        }
        synchronized (WORK) {
            BlackoutActivity.closeNow();
            panelOnLocked(c);
        }
        if (prefs(c).getBoolean("panelOff", false)) {
            appCtx = c.getApplicationContext();
            H.post(PANEL_CHECK); // round 41 (pre-release R3b): the panel did not come on (Shizuku busy): its check stays, as before round 41
        }
    }

    /** From a Wake request (the Control tab, a tablet button): a panel this app switched off must not stay off. */
    static void panelOnIfWeSwitchedItOff(Context c) {
        if (prefs(c).getBoolean("panelOff", false)) {
            synchronized (WORK) {
                panelOnLocked(c);
            }
        }
    }

    /** Switches the panel off with a helper that stays (and puts the panel back by itself when it loses its input). What happened, for the status. */
    private static String panelOffLocked(Context c) {
        if (Priv.alive(holder)) {
            return "panel off (already)";
        }
        try {
            prefs(c).edit().putBoolean("panelOff", true).commit(); // written down first: a cut-off must still be undoable
            final Process p = Priv.spawn(Cells.mainCommandExec(c, "panel-hold") + " 2>&1");
            final String[] first = new String[1];
            Thread rd = new Thread(() -> {
                try {
                    first[0] = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream())).readLine();
                } catch (IOException | RuntimeException e) {
                    first[0] = "ERR " + e.getMessage();
                }
            }, "linkmeter-panel-first");
            rd.setDaemon(true);
            rd.start();
            try {
                rd.join(25000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            String out = first[0] == null ? "" : first[0].trim();
            if (out.startsWith("OK")) {
                holder = p;
                return "panel off (" + out.substring(2).trim() + ")";
            }
            Priv.destroy(p);
            prefs(c).edit().putBoolean("panelOff", false).commit();
            return "panel off failed: " + (out.isEmpty() ? "no answer in 25 seconds" : out.replaceFirst("^ERR\\s*", ""));
        } catch (IOException e) {
            prefs(c).edit().putBoolean("panelOff", false).commit();
            return "panel off failed: " + e.getMessage();
        }
    }

    private static void panelOnLocked(Context c) {
        Process p = holder;
        holder = null;
        if (p != null) {
            try {
                p.getOutputStream().write("on\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                p.getOutputStream().flush();
            } catch (IOException | RuntimeException ignored) {
                // it is gone already, which switched the panel on. RuntimeException too (round 57 review R2): once Shizuku's server died,
                // getOutputStream() throws, and that skipped the stop below and the "switch on once more" fallback
            }
            try {
                p.getOutputStream().close(); // round 57 (S5): the write end of its input pipe is a file descriptor of this app
            } catch (IOException | RuntimeException ignored) {
                // gone already
            }
            long end = android.os.SystemClock.elapsedRealtime() + 6000;
            while (Priv.alive(p) && android.os.SystemClock.elapsedRealtime() < end) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            Priv.destroy(p);
        }
        if (!prefs(c).getBoolean("panelOff", false)) {
            return;
        }
        try {
            // the helper is gone (or never ran): switch on once more by itself, whatever state the panel is in
            Priv.Result r = Priv.run(Cells.mainCommandExec(c, "panel on"), 25);
            if (r.out.trim().startsWith("OK")) {
                prefs(c).edit().putBoolean("panelOff", false).commit();
                status = status.isEmpty() ? "" : status + " - restored";
            } // else the flag stays: the next recover or wake tries again
        } catch (IOException ignored) {
            // Shizuku is off right now; the flag stays
        }
    }

    /** At the start of the app: a panel left off by a cut-off or a crash is switched on again. */
    static void recover(final Context c) {
        appCtx = c.getApplicationContext();
        if (prefs(c).getBoolean("panelOff", false) || BlackoutActivity.showing()) {
            new Thread(() -> {
                // Shizuku may not be connected yet at the start of the app: try for about five minutes
                for (int i = 0; i < 20; i++) {
                    synchronized (LOCK) {
                        if (users > 0) {
                            return; // an app is being shown again; its own end puts the screen back
                        }
                    }
                    try {
                        if (Priv.ready()) {
                            restore(c);
                            if (!prefs(c).getBoolean("panelOff", false)) {
                                return;
                            }
                        }
                    } catch (RuntimeException e) {
                        status = "recover failed: " + e;
                    }
                    try {
                        Thread.sleep(15000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }, "linkmeter-appdark-recover").start();
        }
    }
}
