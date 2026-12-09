package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phone only: moves the hotspot to 5 GHz while the tablet's Screen tab is open (a faster, steadier picture) and puts the band back
 * to what it was afterwards. The decisions are in {@link BandRules}.
 *
 * Safety, because this changes the phone's own hotspot and restarts it (the tablet's Wi-Fi drops for 10 to 30 seconds):
 * - the original band is written down BEFORE anything changes, so a cut-off can still be undone, after a restart of the app too;
 * - the band is changed only when the hotspot is on 2.4 GHz now (never "either", never when it is already 5 GHz), and only
 *   believed when the phone gives the new band back (Samsung may keep its own);
 * - the hotspot is restarted only if it is ON (a band change alone never switches a hotspot on);
 * - the phone puts the band back by itself once the tablet has not used the Screen tab or Run app for three minutes (no stream open), so a tablet
 *   that crashed or cannot reach 5 GHz is never left locked out.
 */
final class BandSwap {
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final long CHECK_MS = 30 * 1000L;
    private static final Object LOCK = new Object();
    private static volatile Context appCtx;

    private static final Pattern BAND = Pattern.compile("band=(\\d)");
    private static final Pattern STATE = Pattern.compile("state=(\\d+)");

    private BandSwap() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("bandswap", Context.MODE_PRIVATE);
    }

    /** The band written down before the swap (1 = 2.4 GHz), or 0 when nothing is swapped. */
    static int original(Context c) {
        return prefs(c).getInt("orig", 0);
    }

    private static final Runnable CHECK = new Runnable() {
        @Override
        public void run() {
            final Context app = appCtx;
            if (app == null || original(app) == 0) {
                return;
            }
            long since = System.currentTimeMillis() - prefs(app).getLong("at", 0);
            if (BandRules.restoreDue(true, Screen.openStreams(), Screen.screenIdleMs(), since) && Priv.ready()) {
                new Thread(() -> {
                    try {
                        restore(app);
                    } catch (IOException ignored) {
                        // Shizuku is off right now; the next check tries again
                    }
                }, "linkmeter-band-restore").start();
            }
            H.postDelayed(this, CHECK_MS);
        }
    };

    /** The service just started: a swap that was left half-way (restart, crash) is looked after again. */
    static void recover(Context c) {
        if (original(c) != 0) {
            arm(c.getApplicationContext());
        }
    }

    private static void arm(Context app) {
        appCtx = app;
        H.removeCallbacks(CHECK);
        H.postDelayed(CHECK, CHECK_MS);
    }

    /** The hotspot's band and whether it is on, as the shell helper reports them: {band, state}; -1 when not reported. */
    private static int[] hotspot(Context c) throws IOException {
        String out = Cells.shellMain(c, "hotspot-info").out;
        int[] r = {-1, -1};
        Matcher b = BAND.matcher(out);
        if (b.find()) {
            r[0] = Integer.parseInt(b.group(1));
        }
        Matcher s = STATE.matcher(out);
        if (s.find()) {
            r[1] = Integer.parseInt(s.group(1));
        }
        return r;
    }

    /**
     * Tablet asks for 5 GHz. Answers at once with {"ok":true,"state":...}: "switching" (the band is saved and the hotspot restarts in a
     * moment, the tablet's link drops), "already5", "either" (the hotspot picks by itself: left alone), "swapped" (a swap is
     * already in place), "unknown" (this phone does not say its band), or {"ok":false,"err":...}.
     */
    static String want5(final Context c) throws IOException {
        synchronized (LOCK) {
            if (original(c) != 0) {
                arm(c.getApplicationContext());
                return "{\"ok\":true,\"state\":\"swapped\"}";
            }
            int[] h = hotspot(c);
            if (h[0] == 2) {
                return "{\"ok\":true,\"state\":\"already5\"}";
            }
            if (h[0] == 3) {
                return "{\"ok\":true,\"state\":\"either\"}";
            }
            if (h[0] != 1) {
                return "{\"ok\":true,\"state\":\"unknown\"}";
            }
            prefs(c).edit().putInt("orig", 1).putLong("at", System.currentTimeMillis()).commit(); // BEFORE the change
            String r = SwitchWords.resultLine(Cells.shellMain(c, "hotspot-band 5").out);
            if (!SwitchWords.ok(r)) {
                prefs(c).edit().remove("orig").commit();
                return "{\"ok\":false,\"err\":" + org.json.JSONObject.quote("The phone kept its hotspot band: " + SwitchWords.afterWord(r)) + "}";
            }
            final boolean on = h[1] == 13;
            arm(c.getApplicationContext());
            if (on) {
                new Thread(() -> {
                    try {
                        Thread.sleep(1500); // the answer to the tablet leaves first
                        HotspotJournal.note("band swap to 5 GHz: hotspot restart");
                        Cells.shellMain(c, "hotspot-restart", 55);
                    } catch (IOException | InterruptedException ignored) {
                        // the band is saved; the phone's idle check puts it back
                    }
                }, "linkmeter-band-swap").start();
            }
            return "{\"ok\":true,\"state\":\"switching\"}";
        }
    }

    /** Tablet asks to go back now (5 GHz was too weak there), or the idle check found the tablet gone. */
    static String restoreNow(final Context c) throws IOException {
        synchronized (LOCK) {
            if (original(c) == 0) {
                return "{\"ok\":true,\"state\":\"nothing\"}";
            }
            final boolean restart = restoreBand(c);
            if (restart) {
                new Thread(() -> {
                    try {
                        Thread.sleep(1500);
                        HotspotJournal.note("band swap back to 2.4 GHz: hotspot restart");
                        Cells.shellMain(c, "hotspot-restart", 55);
                    } catch (IOException | InterruptedException ignored) {
                        // the band is saved
                    }
                }, "linkmeter-band-back").start();
            }
            return "{\"ok\":true,\"state\":\"restoring\"}";
        }
    }

    /** The idle check: put the band back and restart (this thread waits for the restart). */
    private static void restore(Context c) throws IOException {
        synchronized (LOCK) {
            if (original(c) == 0) {
                return;
            }
            if (restoreBand(c)) {
                HotspotJournal.note("band swap idle restore: hotspot restart");
                Cells.shellMain(c, "hotspot-restart", 55);
            }
        }
    }

    /**
     * Writes the original band back and forgets the swap. Returns whether the hotspot is on (so it needs a restart for the band to
     * take effect). If the band could not be written the swap stays noted and the next check tries again.
     */
    private static boolean restoreBand(Context c) throws IOException {
        int[] h = hotspot(c);
        String arg = original(c) == 2 ? "5" : original(c) == 3 ? "auto" : "2";
        if (h[0] > 0 && h[0] == original(c)) {
            prefs(c).edit().remove("orig").commit(); // somebody put it back already
            return false;
        }
        String r = SwitchWords.resultLine(Cells.shellMain(c, "hotspot-band " + arg).out);
        if (!SwitchWords.ok(r)) {
            return false; // still noted: the idle check tries again
        }
        prefs(c).edit().remove("orig").commit();
        return h[1] == 13;
    }

    /** For the Information box on the tablet. */
    static String report(Context c) {
        return original(c) == 0 ? "not swapped" : "swapped to 5 GHz " + (System.currentTimeMillis() - prefs(c).getLong("at", 0)) / 1000 + " s ago";
    }

    static long now() {
        return SystemClock.elapsedRealtime();
    }
}
