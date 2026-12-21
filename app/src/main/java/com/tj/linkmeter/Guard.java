package com.tj.linkmeter;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The phone's safety net for everything LinkMeter changes on its radio: network types, a band lock or a 5G leg request that a version
 * up to v0.2.102 left,
 * a radio that was switched off for a moment, airplane mode started from the tablet. The rules are in {@link GuardPolicy} (tested
 * on a computer): in short, if mobile data is down for two minutes (the first ten minutes after a change) or four minutes (later)
 * while any of that is still in place, the phone puts it back by itself, with no tablet and no internet, and says so in a
 * notification. It judges the CELLULAR network, not whatever network happens to be active (a working Wi-Fi must not hide a dead
 * mobile connection), and it never fights the user: airplane mode or mobile data switched off by hand count as "cannot tell".
 * It watches only while something is still changed, a quick look every 20 s at first and once a minute later, so it costs nothing
 * the rest of the time. {@link #resume} re-arms it when the service starts, so a restart of the app or the phone does not lose it.
 */
final class Guard {
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final GuardPolicy POLICY = new GuardPolicy();
    private static final AtomicBoolean RECOVERING = new AtomicBoolean();
    private static final AtomicBoolean CLEANING = new AtomicBoolean();
    /**
     * Battery audit 2026-12-21 (B-03): the CPU lease the alarm's wake takes lasts as long as the work its look starts, not the full
     * 120 s. {@link #WAKE_HELD} is true while that lease is out; {@link #LOOK_THREADS} counts the threads such a look started.
     */
    private static final AtomicBoolean WAKE_HELD = new AtomicBoolean();
    private static final AtomicInteger LOOK_THREADS = new AtomicInteger();
    private static Context appCtx;
    private static boolean running;
    private static long lastNoticeAt;
    private static final long NOTICE_EVERY_MS = 30L * 60 * 1000;

    private Guard() {}

    /** Call after any change that could affect mobile data. Safe to call again: it starts the close watch over. */
    static synchronized void arm(Context c) {
        appCtx = c.getApplicationContext();
        POLICY.arm(SystemClock.elapsedRealtime());
        start();
    }

    /**
     * Round 58 (audit P3): airplane mode started from the tablet ends by itself after 15 minutes, but the ticks that end it count only the
     * time the phone is awake, and a phone in airplane mode with its screen off barely wakes. An alarm that may go off in Doze too
     * (setAndAllowWhileIdle) wakes the phone at that time and runs one look of the safety net.
     */
    private static final String WAKE_ACTION = "com.tj.linkmeter.GUARD_WAKE";
    private static boolean wakeReceiver;

    static synchronized void wakeAt(Context c, long wallMs) {
        appCtx = c.getApplicationContext();
        try {
            if (!wakeReceiver) {
                android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
                    @Override
                    public void onReceive(Context ctx, android.content.Intent i) {
                        // round 58 review R2: the phone stays awake for the recovery the look starts (a Shizuku call and the radio's waits)
                        WAKE_HELD.set(true);
                        Awake.work(ctx, WAKE_ACTION, 120_000L); // a cap: let go() ends it as soon as the work of the look is done
                        H.removeCallbacks(TICK);
                        H.post(TICK); // one look now (it ends the airplane mode that is due, and goes on watching as usual)
                    }
                };
                android.content.IntentFilter f = new android.content.IntentFilter(WAKE_ACTION);
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    appCtx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    appCtx.registerReceiver(r, f);
                }
                wakeReceiver = true;
            }
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(appCtx, 55,
                    new android.content.Intent(WAKE_ACTION).setPackage(appCtx.getPackageName()),
                    android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            long in = Math.max(1000, wallMs - System.currentTimeMillis()) + 2000;
            appCtx.getSystemService(android.app.AlarmManager.class).setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + in, pi);
        } catch (RuntimeException ignored) {
            // the ticks still end it, later
        }
    }

    /** The service has started: if anything LinkMeter changed is still in place, watch closely again. */
    static synchronized void resume(Context c) {
        appCtx = c.getApplicationContext();
        if (Saved.pendingRadio(appCtx)) {
            POLICY.arm(SystemClock.elapsedRealtime());
            start();
            long airUntil = Saved.airplaneUntil(appCtx);
            if (airUntil > 0) {
                wakeAt(appCtx, airUntil); // round 58 (P3): after a restart the airplane mode still ends on time
            }
            final Context app = appCtx;
            if (CLEANING.compareAndSet(false, true)) {
                // what an older version left (a band lock, a "5G leg off" request, a stale types memory) is undone once, if Shizuku is ready
                new Thread(() -> {
                    try {
                        Actions.cleanOldFlags(app);
                    } catch (RuntimeException ignored) {
                        // the flags stay: the safety net and Restore everything still deal with them
                    } finally {
                        CLEANING.set(false);
                    }
                }, "linkmeter-clean").start();
            }
        }
    }

    /** Is the safety net watching right now? (For the Safety check.) */
    static synchronized boolean watching() {
        return running;
    }

    /** "working", "not working" or "" (cannot tell, or the user chose it). (For the Safety check.) */
    static String cellularText(Context c) {
        GuardPolicy.Data d = dataState(c);
        return d == GuardPolicy.Data.GOOD ? "working" : d == GuardPolicy.Data.BAD ? "not working" : "";
    }

    /** Ends the wake's CPU lease once no thread of the look it started is still running (the 120 s stay only as the cap). */
    private static void letGoOfWake() {
        if (LOOK_THREADS.get() == 0 && WAKE_HELD.compareAndSet(true, false)) {
            Awake.workDone(WAKE_ACTION);
            // round 59 review R8: a look thread that began between the count and the release must not run without the lease: take it again
            Context c = appCtx;
            if (c != null && LOOK_THREADS.get() != 0 && WAKE_HELD.compareAndSet(false, true)) {
                Awake.work(c, WAKE_ACTION, 120_000L);
            }
        }
    }

    private static void start() {
        if (running) {
            return;
        }
        running = true;
        H.postDelayed(TICK, GuardPolicy.FAST_STEP_MS);
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            step();
        }
    };

    private static synchronized void step() {
        final Context app = appCtx;
        if (app == null) {
            running = false;
            letGoOfWake();
            return;
        }
        // a radio that was switched off for a moment and never came back, airplane mode that was meant to end: finish that first
        if (Actions.timersDue(app) && RECOVERING.compareAndSet(false, true)) {
            LOOK_THREADS.incrementAndGet();
            try {
                new Thread(() -> {
                    try {
                        Actions.recoverTimers(app);
                    } finally {
                        RECOVERING.set(false);
                        LOOK_THREADS.decrementAndGet();
                        letGoOfWake();
                    }
                }, "linkmeter-recover").start();
            } catch (Throwable t) { // round 59 review R8: no thread to be had: nothing will count this one down, so do it here
                RECOVERING.set(false);
                LOOK_THREADS.decrementAndGet();
            }
        }
        GuardPolicy.Decision d = POLICY.step(SystemClock.elapsedRealtime(), Saved.pendingRadio(app), dataState(app));
        if (d.act == GuardPolicy.Act.STOP) {
            running = false;
            letGoOfWake();
            return;
        }
        if (d.act == GuardPolicy.Act.RESTORE) {
            LOOK_THREADS.incrementAndGet();
            try {
                new Thread(() -> {
                    try {
                        String report = Actions.restoreRadio(app);
                        // without Shizuku (for example after a restart of the phone) nothing can be undone from here: hand over the manual steps
                        boolean helpless = !Priv.ready();
                        long now = SystemClock.elapsedRealtime();
                        if (lastNoticeAt == 0 || now - lastNoticeAt > NOTICE_EVERY_MS) { // not one notification every five minutes
                            lastNoticeAt = now;
                            Notice.post(app, helpless ? "Mobile data is down and LinkMeter cannot fix it" : "LinkMeter undid a network change",
                                    (helpless ? "LinkMeter needs Shizuku to undo its changes, and Shizuku is not running.\n"
                                            : "Mobile data stopped working while something LinkMeter had changed was still in place, so it was put back.\n")
                                            + report + (helpless ? "\n\n" + Actions.MANUAL : ""));
                        }
                    } finally {
                        LOOK_THREADS.decrementAndGet();
                        letGoOfWake();
                    }
                }, "linkmeter-guard").start();
            } catch (Throwable t) { // round 59 review R8: as above
                LOOK_THREADS.decrementAndGet();
            }
        }
        letGoOfWake(); // the look started no thread (or they are all done): the wake's CPU lease ends now, not after its 120 s cap
        H.postDelayed(TICK, d.nextMs);
    }

    /**
     * GOOD: a cellular network with working internet. BAD: none. UNKNOWN: cannot tell, or the user chose it (airplane mode, mobile
     * data switched off, no answer from Android): never counted against LinkMeter's changes.
     */
    private static GuardPolicy.Data dataState(Context c) {
        try {
            if (Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1) {
                return GuardPolicy.Data.UNKNOWN;
            }
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            if (tm != null && !tm.isDataEnabled()) {
                return GuardPolicy.Data.UNKNOWN;
            }
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                        && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    return GuardPolicy.Data.GOOD;
                }
            }
            return GuardPolicy.Data.BAD;
        } catch (RuntimeException e) {
            return GuardPolicy.Data.UNKNOWN; // can't tell: don't undo anything
        }
    }
}
