package com.tj.linkmeter;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;

/**
 * Phone only: the hotspot rule (round 48; the user, 2026-12-14: "Make linkmeter turn the phone Android Samsung battery saver off when the
 * hotspot is in use"). While the phone's hotspot is on, Android's own Battery saver is switched off, whoever switched it on: on Samsung it
 * slows the whole phone (and with it the hotspot), and no exemption of LinkMeter's lifts that.
 *
 * The decisions are SystemSaver's ({@link SystemSaver#offStep}, tested on a computer); this class only gives them the moments to run:
 * the hotspot coming on ({@link Radios}' listener, a few seconds later so the hotspot has settled), Android's Battery saver coming on
 * while the hotspot is on (the same listener), the service starting, and the tablet's status requests and the phone's own screen (at most
 * every {@link #POLL_MS}, so a Shizuku that starts late is noticed). One check runs at a time, on a thread of its own, never on the main
 * thread; an event that comes during a check gets one more check after it. After OFF_MAX tries in OFF_WINDOW_MS it pauses until the
 * oldest try is older than the window (it is not a latch).
 * What it did goes into the hotspot journal, and the status carries its word ({@link #word}) for the tablet's and the phone's screens.
 */
final class HotspotSaverOff {
    private HotspotSaverOff() {}

    /** After the hotspot says "on", how long to wait before looking (Samsung finishes bringing it up a moment later). */
    static final long SETTLE_MS = 3000;
    /** The status requests nudge a check at most this often. */
    static final long POLL_MS = 30_000;

    private static final Object LOCK = new Object();
    /** Elapsed-clock times of the switch-off tries while this hotspot is on (the newest OFF_MAX are enough). */
    private static final long[] offs = new long[SystemSaver.OFF_MAX];
    private static int nOffs;
    private static boolean running;
    /** Something happened while a check ran: one more check follows it (review r48 finding 1: an event is never dropped). */
    private static boolean pending;
    private static long lastNudge = -POLL_MS;
    /** When the "stopped" line last went into the journal (once per stop, not at every look). */
    private static long lastStopNote = -SystemSaver.OFF_WINDOW_MS;
    /** The word for the status: one of SystemSaver.HS_*, for while the hotspot is on. */
    private static volatile String word = SystemSaver.HS_NONE;

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    /** Radios' listener heard the hotspot change (Android's number: 11 off, 13 on). */
    static void hotspotChanged(Context c, int state) {
        final Context app = c.getApplicationContext();
        if (state == 11) {
            synchronized (LOCK) {
                nOffs = 0; // a new time the hotspot is on starts with a clean slate
                lastStopNote = -SystemSaver.OFF_WINDOW_MS;
            }
            word = SystemSaver.HS_NONE;
        } else if (state == 13) {
            try {
                new Handler(Looper.getMainLooper()).postDelayed(() -> start(app, true), SETTLE_MS);
            } catch (RuntimeException e) {
                start(app, true);
            }
        }
    }

    /** Radios' listener heard Android's own Battery saver change (it may have come on while the hotspot is on). */
    static void powerSaveChanged(Context c) {
        start(c.getApplicationContext(), true);
    }

    /** The service started (the hotspot may be on already). */
    static void onServiceStart(Context c) {
        start(c.getApplicationContext(), true);
    }

    /** A status request: a check, at most every POLL_MS, and only while the hotspot is on and the saver too (both read the cheap way). */
    static void poll(Context c, Boolean hotspot, Boolean osOn) {
        if (!Boolean.TRUE.equals(hotspot)) {
            return;
        }
        if (!Boolean.TRUE.equals(osOn)) {
            if (!SystemSaver.HS_STOP.equals(word)) {
                word = SystemSaver.HS_KEEP;
            }
            return;
        }
        start(c.getApplicationContext(), false);
    }

    /** What the status says ("psmHs"): empty unless the hotspot is on. */
    static String word(Boolean hotspot) {
        if (!Boolean.TRUE.equals(hotspot)) {
            return SystemSaver.HS_NONE;
        }
        String w = word;
        return w.isEmpty() ? SystemSaver.HS_KEEP : w;
    }

    private static void start(final Context app, boolean now) {
        synchronized (LOCK) {
            long t = now();
            if (running) {
                pending |= now; // an event during a check: one more check follows it (a status poll needs none)
                return;
            }
            if (!now && t - lastNudge < POLL_MS) {
                return;
            }
            running = true;
            pending = false;
            lastNudge = t;
        }
        try {
            Thread th = new Thread(() -> {
                try {
                    while (true) {
                        try {
                            check(app);
                        } catch (RuntimeException e) {
                            HotspotJournal.note("Battery saver check failed: " + e);
                        }
                        synchronized (LOCK) {
                            if (!pending) {
                                running = false;
                                return;
                            }
                            pending = false;
                        }
                    }
                } finally {
                    synchronized (LOCK) {
                        running = false;
                    }
                }
            }, "lm-hotspot-saver");
            th.setDaemon(true);
            th.start();
        } catch (RuntimeException | OutOfMemoryError e) {
            synchronized (LOCK) {
                running = false;
            }
        }
    }

    private static void check(Context app) {
        Boolean hotspot = Radios.hotspot(app);
        Boolean osOn = Radios.powerSave(app);
        int recent;
        synchronized (LOCK) {
            recent = SystemSaver.recentOffs(offs, nOffs, now());
        }
        // the stop is not a latch (review r48 finding 2): it ends by itself once the tries are older than OFF_WINDOW_MS
        SystemSaver.OffStep step = SystemSaver.offStep(hotspot, osOn, Priv.ready(), recent, false);
        switch (step) {
            case NOTHING:
                if (Boolean.TRUE.equals(hotspot) && Boolean.FALSE.equals(osOn)) {
                    word = SystemSaver.HS_KEEP;
                }
                return;
            case NEEDS_SHIZUKU:
                word = SystemSaver.HS_WAIT;
                return;
            case GAVE_UP:
                word = SystemSaver.HS_FAIL.equals(word) ? SystemSaver.HS_FAIL : SystemSaver.HS_STOP; // a switch-off that never took stays named as that
                boolean note;
                synchronized (LOCK) {
                    long t = now();
                    note = t - lastStopNote >= SystemSaver.OFF_WINDOW_MS;
                    if (note) {
                        lastStopNote = t;
                    }
                }
                if (note) {
                    HotspotJournal.note("Battery saver still on after " + SystemSaver.OFF_MAX + " switch-offs; LinkMeter tries again in 10 minutes");
                }
                return;
            case SWITCH_OFF:
            default:
                break;
        }
        try {
            SystemSaver.Outcome o = Eco.switchOffForHotspot(app);
            if (o == null) {
                return; // the hotspot went off, or the saver is off already, while this waited
            }
            // the tries that took and the ones the phone did not take count (a phone that will not let go is asked at most OFF_MAX times
            // in OFF_WINDOW_MS); a line that could not run at all (Shizuku went away) does not
            synchronized (LOCK) {
                if (nOffs < offs.length) {
                    offs[nOffs++] = now();
                } else {
                    System.arraycopy(offs, 1, offs, 0, offs.length - 1);
                    offs[offs.length - 1] = now();
                }
            }
            if (o.ok) {
                word = SystemSaver.HS_KEEP;
                HotspotJournal.note("Battery saver switched off (hotspot on)");
            } else {
                word = SystemSaver.HS_FAIL;
                HotspotJournal.note("Battery saver switch-off did not take: " + o.text);
            }
        } catch (IOException e) {
            word = SystemSaver.HS_WAIT; // the line could not run: Shizuku went away
        }
    }
}
