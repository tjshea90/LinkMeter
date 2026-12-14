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
 * while the hotspot is on (the same listener), the service starting, and the tablet's status requests (at most every
 * {@link #POLL_MS}, so a Shizuku that starts late is noticed). One check runs at a time, on a thread of its own, never on the main thread.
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
    private static boolean gaveUp;
    private static boolean running;
    private static long lastNudge = -POLL_MS;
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
                gaveUp = false;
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
            if (running || (!now && t - lastNudge < POLL_MS)) {
                return;
            }
            running = true;
            lastNudge = t;
        }
        try {
            Thread th = new Thread(() -> {
                try {
                    check(app);
                } catch (RuntimeException e) {
                    HotspotJournal.note("Battery saver check failed: " + e);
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
        boolean stopped;
        synchronized (LOCK) {
            recent = SystemSaver.recentOffs(offs, nOffs, now());
            stopped = gaveUp;
        }
        SystemSaver.OffStep step = SystemSaver.offStep(hotspot, osOn, Priv.ready(), recent, stopped);
        switch (step) {
            case NOTHING:
                if (Boolean.TRUE.equals(hotspot) && Boolean.FALSE.equals(osOn) && !stopped) {
                    word = SystemSaver.HS_KEEP;
                }
                return;
            case NEEDS_SHIZUKU:
                word = SystemSaver.HS_WAIT;
                return;
            case GAVE_UP:
                boolean first;
                synchronized (LOCK) {
                    first = !gaveUp;
                    gaveUp = true;
                }
                boolean failing = SystemSaver.HS_FAIL.equals(word);
                word = failing ? SystemSaver.HS_FAIL : SystemSaver.HS_STOP; // a switch-off that never took stays named as that
                if (first) {
                    HotspotJournal.note("Battery saver still on after " + SystemSaver.OFF_MAX + " switch-offs; LinkMeter stopped trying until the hotspot is off and on");
                }
                return;
            case SWITCH_OFF:
            default:
                break;
        }
        word = SystemSaver.HS_KEEP;
        // every try counts, the ones that did not take too: a phone that will not let go is not asked every 30 seconds for ever
        synchronized (LOCK) {
            if (nOffs < offs.length) {
                offs[nOffs++] = now();
            } else {
                System.arraycopy(offs, 1, offs, 0, offs.length - 1);
                offs[offs.length - 1] = now();
            }
        }
        try {
            SystemSaver.Outcome o = Eco.switchOffForHotspot(app);
            if (o.ok) {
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
