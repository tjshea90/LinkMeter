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

    private AppDark() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("appdark", Context.MODE_PRIVATE);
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
                        restore(app);
                    } catch (RuntimeException e) {
                        status = "restore failed: " + e;
                    }
                }, "linkmeter-appdark-restore").start();
            }
        }
    };

    private static void apply(Context c, boolean blackout, boolean panel) {
        synchronized (WORK) {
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
                s.append(panelOffLocked(c));
            }
            status = s.toString();
        }
    }

    /** Puts everything back: closes the black screen and switches the panel on if it was switched off here. */
    static void restore(Context c) {
        synchronized (WORK) {
            BlackoutActivity.closeNow();
            panelOnLocked(c);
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
        if (holder != null && holder.isAlive()) {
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
            p.destroy();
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
            } catch (IOException ignored) {
                // it is gone already, which switched the panel on
            }
            long end = android.os.SystemClock.elapsedRealtime() + 6000;
            while (p.isAlive() && android.os.SystemClock.elapsedRealtime() < end) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            p.destroy();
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
