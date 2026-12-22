package com.tj.linkmeter;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.Network;
import android.os.CancellationSignal;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Phone only. Fast Wi-Fi's relay (docs/FAST_WIFI.md) inside the always-on service: {@link FastRelayCore} with the phone's own pieces.
 * Only the paired tablets' keys open it ({@link FastProto#key}); DNS questions are answered by Android's resolver on the phone's
 * default network (its DNS servers, its cache, Private DNS); a partial wake lock is held only while relayed traffic flows (the core
 * says when it starts and when it has been quiet, 8 s after keep-alive chatter and 30 s after real use: {@link WakeTail}), so the phone still sleeps when the tablet is idle.
 *
 * Battery: nothing runs while nobody uses it: the relay's thread sleeps in the kernel until a packet comes.
 */
final class FastRelay {
    private FastRelay() {}

    private static FastRelayCore core;
    private static PowerManager.WakeLock wake;
    private static volatile String problem = "";
    /** For "LinkMeter's power use": when the running stretch with the wake lock began (0: not held), and the finished stretches added up. */
    private static long awakeSince;
    private static long awakeTotal;
    /** The paired tablets' keys and the {@link Cfg#trustedGen} they were worked out for. */
    private static volatile int keysGen = -1;
    private static volatile List<byte[]> keys = Collections.emptyList();

    /**
     * Started with the phone's service (if the user allows Fast Wi-Fi). A port that cannot be had is said in the status. This and
     * {@link #busy} are both class-synchronized, so {@code core} is set before the relay thread's first busy() call can run.
     */
    static synchronized void start(Context c) {
        final Context app = c.getApplicationContext();
        if (!Cfg.fastAllowed(app)) {
            problem = "";
            return;
        }
        if (core != null && core.running()) {
            return;
        }
        final FastRelayCore[] me = new FastRelayCore[1];
        FastRelayCore k = new FastRelayCore(FastProto.PORT, () -> keys(app), (q, answer) -> dns(app, q, answer), new FastRelayCore.Dialer() {
            @Override
            public InetSocketAddress target(int addr, int port) {
                byte[] b = new byte[4];
                Ip4.w32(b, 0, addr);
                try {
                    return new InetSocketAddress(InetAddress.getByAddress(b), port);
                } catch (UnknownHostException e) {
                    throw new IllegalStateException(e); // four bytes are always an address
                }
            }
        }, on -> busy(app, me[0], on));
        me[0] = k;
        try {
            k.start();
            core = k;
            problem = "";
        } catch (IOException e) {
            core = null;
            problem = "Fast Wi-Fi could not open port " + FastProto.PORT + ": " + e.getMessage();
        }
    }

    static synchronized void stop() {
        if (core != null) {
            core.stop();
            core = null;
            // The stopped relay's own last "quiet" call (from its dying thread) is ignored from now on (busy checks which relay speaks), so a
            // quick stop and start cannot let go of the NEW relay's wake lock: the lock is let go of here, by the one who stops it.
            releaseWake();
        }
        problem = "";
    }

    /** The user's switch on the phone's own screen. */
    static void setAllowed(Context c, boolean on) {
        Cfg.setFastAllowed(c, on);
        if (on) {
            start(c);
        } else {
            stop();
        }
    }

    /** How long the relay has kept the processor awake since LinkMeter started. */
    static synchronized long awakeMs() {
        return awakeTotal + (awakeSince == 0 ? 0 : SystemClock.elapsedRealtime() - awakeSince);
    }

    /** Bytes the running relay has carried, both ways. */
    static synchronized long carried() {
        return core == null ? 0 : core.bytesUp + core.bytesDown;
    }

    /** The running relay's turns, for the same report: {all, those with nothing to do, sockets set aside} (see {@link SelectorRest}). */
    static synchronized long[] turns() {
        SelectorRest r = core == null ? null : core.rest;
        return r == null ? new long[3] : new long[] {r.turns, r.idleTurns, r.takenOut};
    }

    private static void slept() {
        if (awakeSince != 0) {
            awakeTotal += SystemClock.elapsedRealtime() - awakeSince;
            awakeSince = 0;
        }
    }

    static synchronized boolean running() {
        return core != null && core.running();
    }

    /** The phone screen's line about the relay. */
    static synchronized String line(Context c) {
        FastRelayCore k = core;
        boolean on = k != null && k.running();
        return FastRules.phoneLine(Cfg.fastAllowed(c), on, problem, on ? k.pairs : 0, on ? k.bytesDown + k.bytesUp : 0,
                on && k.lastTabletAt > 0 ? System.currentTimeMillis() - k.lastTabletAt : -1);
    }

    private static long exemptAt;
    private static boolean exempt = true;

    /**
     * Whether Android lets LinkMeter ignore its battery optimisation (the Doze allow-list: what Control > Prepare phone sets). Looked at every
     * 30 seconds at most (the status is asked for every few seconds). A phone that cannot say counts as exempt: no false alarm.
     */
    private static boolean exempt(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (exemptAt == 0 || now - exemptAt > 30_000L) {
            exemptAt = now;
            try {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                exempt = pm == null || pm.isIgnoringBatteryOptimizations(c.getPackageName());
            } catch (RuntimeException e) {
                exempt = true;
            }
        }
        return exempt;
    }

    /** The status's "fast" part: what a tablet needs to know (and what the phone's screen shows). */
    static synchronized JSONObject status(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("v", FastProto.VERSION);
        o.put("port", FastProto.PORT);
        o.put("allowed", Cfg.fastAllowed(c));
        FastRelayCore k = core;
        boolean on = k != null && k.running();
        o.put("on", on);
        o.put("exempt", exempt(c)); // false: Android may hold the relay back with the screen off; the tablet says so (FastRules) and where to fix it
        if (!problem.isEmpty()) {
            o.put("err", problem);
        }
        // Fast Wi-Fi without the hotspot (stage 2): the mode, whether its network is up, and how the tablet joins it (this answer
        // only goes to a paired tablet; the password opens the phone's local network, the relay still wants the tablet's key)
        o.put("direct", Cfg.fastDirect(c));
        o.put("dup", FastDirect.up);
        o.put("ssid", FastDirect.NAME);
        o.put("pass", FastDirect.password(c));
        if (!FastDirect.last.isEmpty()) {
            o.put("derr", FastDirect.last);
        }
        if (k != null) {
            o.put("conns", k.pairs);
            o.put("flows", k.flowCount);
            o.put("up", k.bytesUp);
            o.put("down", k.bytesDown);
            if (k.failed > 0) {
                o.put("failed", k.failed); // connections the relay gave up on after an unexpected error (see FastRelayCore's error budget)
            }
            if (k.big > 0) {
                o.put("big", k.big); // UDP answers too big for the tablet's interface, dropped on the phone
            }
            if (k.lastTabletAt > 0) {
                o.put("seen", Math.max(0, System.currentTimeMillis() - k.lastTabletAt));
            }
        }
        return o;
    }

    /**
     * The paired tablets' keys, asked for every new connection and every datagram (a forgotten tablet is out at once), so this must cost
     * nothing: one volatile read while the set of paired tablets is the same ({@link Cfg#trustedGen} counts its changes).
     */
    private static List<byte[]> keys(Context c) {
        if (keysGen == Cfg.trustedGen()) {
            return keys;
        }
        return rebuildKeys(c);
    }

    private static synchronized List<byte[]> rebuildKeys(Context c) {
        int gen = Cfg.trustedGen(); // before the set is read: a change after this makes the next look do it again
        if (gen == keysGen) {
            return keys;
        }
        List<byte[]> k = new ArrayList<>();
        for (String s : Cfg.trusted(c)) {
            k.add(FastProto.key(s));
        }
        keys = Collections.unmodifiableList(k);
        keysGen = gen;
        return keys;
    }

    /** A DNS question from the tablet, asked through the phone's own resolver; a failure answers SERVFAIL so nobody waits. */
    private static void dns(Context c, byte[] q, FastRelayCore.Answer answer) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            DnsResolver.getInstance().rawQuery(n, q, DnsResolver.FLAG_EMPTY, Runnable::run, new CancellationSignal(),
                    new DnsResolver.Callback<byte[]>() {
                        @Override
                        public void onAnswer(byte[] reply, int rcode) {
                            answer.done(reply != null && reply.length >= 12 ? reply : FastProto.servfail(q));
                        }

                        @Override
                        public void onError(DnsResolver.DnsException e) {
                            answer.done(FastProto.servfail(q));
                        }
                    });
        } catch (RuntimeException e) {
            answer.done(FastProto.servfail(q));
        }
    }

    /** Relayed traffic began, still goes on, or has been quiet: the CPU stays awake only for the first two. */
    private static synchronized void busy(Context c, FastRelayCore who, boolean on) {
        if (who != core) {
            return; // a relay that has been stopped (or replaced) says nothing about the phone's wake lock any more
        }
        try {
            // This runs on the relay's own thread. While traffic flows that thread is lifted above the phone's ordinary background work (the
            // phone's own apps, with the screen off and Android's Battery saver on) so a packet is not left waiting behind it; when the traffic
            // is over it goes back to the ordinary priority (it only sleeps in the selector then anyway).
            android.os.Process.setThreadPriority(on ? android.os.Process.THREAD_PRIORITY_DISPLAY : android.os.Process.THREAD_PRIORITY_DEFAULT);
        } catch (RuntimeException ignored) {
            // the phone refused: the relay runs at the ordinary priority
        }
        try {
            if (wake == null) {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LinkMeter:fastwifi");
                wake.setReferenceCounted(false);
            }
            if (on) {
                wake.acquire(15 * 60 * 1000L); // the core says "still busy" every minute; this only ends a lock nobody renews
                if (awakeSince == 0) {
                    awakeSince = SystemClock.elapsedRealtime();
                }
            } else {
                if (wake.isHeld()) {
                    wake.release();
                }
                slept();
            }
        } catch (RuntimeException ignored) {
            // no wake lock: the relay still works, more slowly while the screen is off
        }
    }

    private static void releaseWake() {
        try {
            if (wake != null && wake.isHeld()) {
                wake.release();
            }
        } catch (RuntimeException ignored) {
            // nothing held
        }
        slept();
    }
}
