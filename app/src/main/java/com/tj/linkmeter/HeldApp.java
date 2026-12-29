package com.tj.linkmeter;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.function.BooleanSupplier;

/**
 * Phone only, round 74 (Tj: "if I open an app which needs email verification code, then switch tabs on my tablet to check the outlook email app
 * ... then go back to linkmeter, the app has closed and I can't enter my verification code"). The app the tablet showed in Run app, kept
 * exactly as it is while nobody looks at it, and closed by itself when nobody comes back.
 *
 * Before: the app lives on a display of its own that the video's shell helper (ScreenEncoder) made, and the helper ended with the video. So
 * whenever the tablet left Run app for a moment, or the Wi-Fi dropped, the display went, and Android destroyed the app's screens with it.
 *
 * Now the video ends but the helper and its display stay, for the time the tablet asked for ({@link HoldRules#KEEP_S}, "&keep=" with the
 * video). Nothing else does: no encoder, no picture, no wake lock, no sound, no touch line. Android switches a display without a picture off
 * and stops the app on it, as an app is stopped when a phone's screen goes off, so a waiting app costs next to nothing, and the phone may
 * sleep. The next video asked for the same app takes the display over ({@link #take}): the app is where it was, a half-typed code included.
 *
 * What ends the wait, whichever comes first: the time (an alarm here, and the helper's own clock should this app be gone), Close app, an app
 * that must have the phone's own screen (RealScreenRules: no display of ours may exist then), the phone put to rest or its service stopped
 * (StreamGuard.releaseAll), another app started fresh. If this app or Shizuku dies, the helper's input ends, and it with it. At most one
 * app waits at a time.
 */
final class HeldApp {
    /** An app taken back from waiting: its helper, the app the tablet asked for last, and the app last seen on its display. */
    static final class Kept {
        final BuiltInVideo video;
        final String asked;
        final String shown;
        /** Every app opened on that display by the tablet: one of these is brought to the front, not started on a display of its own. */
        final java.util.Set<String> apps;

        Kept(BuiltInVideo video, String asked, String shown, java.util.Set<String> apps) {
            this.video = video;
            this.asked = asked;
            this.shown = shown;
            this.apps = apps;
        }
    }

    private static final Object LOCK = new Object();
    /** Null: no app waits. Guarded by LOCK, as the two below. */
    private static Kept kept;
    private static long until;
    private static AlarmManager alarms;
    private static Context app;
    /** Stands for the time running out in {@link Awake}. */
    private static final Object OVER = new Object();
    /** The helper's own clock ends it this much after the phone app should have: more than {@link #COMING_BACK_S}. */
    private static final int HELPER_SPARE_S = 60;
    /** A tablet that asks for the app again while its time runs out gets this much more, once: waking the phone and its PIN take seconds. */
    private static final int COMING_BACK_S = 30;
    private static boolean prolonged;
    /** The helper lets its encoder go within a moment; one that does not answer in this time is not worth keeping. */
    private static final long HOLD_WAIT_MS = 5000;

    private HeldApp() {
    }

    /**
     * The video of an app ended and the app is to wait: true when it does now. mayStay is asked last, with the same lock that {@link #end}
     * takes, so a Close app that comes at the same moment always wins. False: the caller closes the helper as ever.
     */
    static boolean keep(Context c, Kept k, int seconds, BooleanSupplier mayStay) {
        if (seconds <= 0 || !mayStay.getAsBoolean()) {
            return false;
        }
        long t0 = SystemClock.elapsedRealtime();
        boolean lives = k.video.alive();
        if (!lives || !k.video.hold(seconds + HELPER_SPARE_S, HOLD_WAIT_MS)) {
            HotspotJournal.note(k.asked + " could not be kept waiting: " + (lives ? "its helper did not answer in "
                    + (SystemClock.elapsedRealtime() - t0) + " ms" : "its helper had ended"));
            return false;
        }
        Kept old;
        synchronized (LOCK) {
            if (!mayStay.getAsBoolean()) {
                return false;
            }
            old = clear();
            kept = k;
            until = SystemClock.elapsedRealtime() + seconds * 1000L;
            prolonged = false;
            setAlarm(c);
        }
        if (old != null) {
            old.video.close();
        }
        return true;
    }

    /** LOCK held. Set again for the same listener it replaces the one before. */
    private static void setAlarm(Context c) {
        try {
            app = c.getApplicationContext();
            alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            // exact: an alarm for a listener needs no permission; it wakes a sleeping phone once, to let the app go
            alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, until, "linkmeter:waiting-app", TIME_OVER, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException e) {
            alarms = null; // the helper's own clock then
        }
    }

    /** A video of that app is asked for: the app must not be closed in the seconds until {@link #take} (review 3). */
    static void comingBack(Context c, String app) {
        synchronized (LOCK) {
            long soon = SystemClock.elapsedRealtime() + COMING_BACK_S * 1000L;
            if (kept != null && !prolonged && until < soon && kept.apps.contains(app)) {
                prolonged = true;
                until = soon;
                setAlarm(c);
            }
        }
    }

    /** The tablet opened an app on that display while its video was ending: it is one of the waiting ones (review 5). */
    static void opened(int displayId, String pkg) {
        synchronized (LOCK) {
            if (kept != null && kept.video.displayId == displayId) {
                kept.apps.add(pkg);
            }
        }
    }

    /** Whether an app waits now. */
    static boolean waiting() {
        synchronized (LOCK) {
            return kept != null;
        }
    }

    private static final AlarmManager.OnAlarmListener TIME_OVER = () -> {
        // on the main thread; closing the helper is a call to Shizuku, so it is made on a thread of its own. Android's own hold on the
        // processor ends with this method, so the thread brings one of its own along
        Context c = app;
        if (c != null) {
            Awake.work(c, OVER, 30_000);
        }
        Thread t = new Thread(() -> {
            try {
                Kept k;
                synchronized (LOCK) { // looked at and taken in one go: an app that begins to wait right now is not this one
                    if (kept == null || SystemClock.elapsedRealtime() < until) {
                        return; // taken back a moment ago, and perhaps waiting again since
                    }
                    k = clear();
                }
                closed(k, "nobody came back in time");
            } finally {
                Awake.workDone(OVER);
            }
        }, "linkmeter-waiting-over");
        t.setDaemon(true);
        t.start();
    };

    /**
     * The waiting app, for a video of app at w x h and dpi: it is the caller's from now on. Null when none waits, or the one that waits is
     * another app, or was laid out for another picture size (it is closed then: the new video makes a display of its own).
     */
    static Kept take(String app, int w, int h, int dpi) {
        Kept k;
        synchronized (LOCK) {
            k = clear();
        }
        if (k == null) {
            return null;
        }
        boolean fits = k.apps.contains(app) && HoldRules.fits(w, h, dpi, k.video.askedWidth, k.video.askedHeight, k.video.dpi);
        if (fits && k.video.alive()) {
            return k;
        }
        k.video.close();
        HotspotJournal.note("the waiting app " + k.asked + " was closed: " + (!k.apps.contains(app) ? app + " was opened"
                : fits ? "its helper had ended" : "another picture size was asked for"));
        return null;
    }

    /** Nobody waits for it any more: the display goes, and the app's screens with it. Nothing happens when no app waits. */
    static void end(String why) {
        Kept k;
        synchronized (LOCK) {
            k = clear();
        }
        if (k != null) {
            closed(k, why);
        }
    }

    private static void closed(Kept k, String why) {
        k.video.close();
        HotspotJournal.note("the waiting app " + k.asked + " was closed: " + why);
    }

    /** Whether that app waits (it is the one shown when the wait began, or was asked for last). */
    static boolean is(String pkg) {
        synchronized (LOCK) {
            return kept != null && (pkg.equals(kept.asked) || pkg.equals(kept.shown));
        }
    }

    /** Whether that app is open on the display that waits, in front or behind. */
    static boolean has(String pkg) {
        synchronized (LOCK) {
            return kept != null && kept.apps.contains(pkg);
        }
    }

    /** Runs with the lock that decides whether an app may wait ({@link #keep}). */
    static void locked(Runnable r) {
        synchronized (LOCK) {
            r.run();
        }
    }

    /** For the line "what LinkMeter holds on the phone"; "" when no app waits. */
    static String holding() {
        synchronized (LOCK) {
            if (kept == null) {
                return "";
            }
            long left = Math.max(0, until - SystemClock.elapsedRealtime());
            return "an app waits for the tablet (" + kept.asked + ", closes by itself in " + Math.max(1, (left + 59_000) / 60_000) + " min)";
        }
    }

    /** LOCK held. */
    private static Kept clear() {
        Kept k = kept;
        kept = null;
        if (alarms != null) {
            try {
                alarms.cancel(TIME_OVER);
            } catch (RuntimeException ignored) {
                // it had gone off
            }
            alarms = null;
        }
        return k;
    }
}
