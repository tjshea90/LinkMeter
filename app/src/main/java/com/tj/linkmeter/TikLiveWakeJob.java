package com.tj.linkmeter;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Tablet only (round 54, docs/TIKLIVE_WAKE.md). The user's TikLive app opened on this tablet and could not reach its helper on the
 * phone: bring it back. One job at a time on its own thread, started from {@link TikLiveBridge}, which answers TikLive at once:
 * <ol>
 *   <li>the phone's status ({@code /s}), over the hotspot or, when the tablet is not on it, over Bluetooth;</li>
 *   <li>{@code tiklive_wake} FIRST (round 54 review R2, R9): LinkMeter on the phone starts TikLive's helper ({@link TikLiveWake}) while the
 *       link is steady, and an older phone app ("unknown action") or a helper that cannot start ends the job with nothing switched;</li>
 *   <li>when the phone was reached over Bluetooth and its hotspot is off ({@link TikLiveWakeRules#hotspotStep}): {@code hotspot_on}, the
 *       Home tab's own action, and when the phone answered "later" (it first ends LinkMeter's own airplane mode) its status is watched
 *       until the hotspot shows on; airplane mode the user chose himself is left alone and said;</li>
 *   <li>(review R1) the tablet's own Wi-Fi switched on without a screen if it is off (a Standby switches it off with the hotspot), and a
 *       bounded wait for the tablet to join the hotspot. When the Wi-Fi cannot be switched quietly, the answer says
 *       {@code tabletWifi=off} and TikLive (in front) opens Android's Wi-Fi panel.</li>
 * </ol>
 * The Launcher's pocket return always wins (review R3): no job starts while it runs, and a running job stops at its next step when it begins.
 * TikLive meanwhile keeps asking its helper by itself. Requests go as "not pressed" (as the pocket return's): a tablet whose Bluetooth
 * the user switched off keeps it off. Nothing here runs unless TikLive asks; a short wake lock covers the job only.
 */
final class TikLiveWakeJob {
    private TikLiveWakeJob() {}

    /**
     * Longer than the slowest path (review R8): status over Bluetooth (about 30 s), the wake (up to a minute over Bluetooth), the hotspot
     * (up to a minute, then up to 90 s of status looks) and the join wait (45 s).
     */
    private static final long LOCK_MS = 300_000L;
    /** How long the hotspot is watched after a "later" answer, and how often. */
    static final long HOTSPOT_WAIT_MS = 90_000L, HOTSPOT_LOOK_MS = 3000L;
    /** How long the tablet is given to join the hotspot. */
    static final long JOIN_WAIT_MS = 45_000L;

    static final String IDLE = "IDLE", RUNNING = "RUNNING", DONE = "DONE", FAILED = "FAILED";

    private static final Object LOCK = new Object();
    private static String state = IDLE;
    private static String text = "";
    private static long startedAt;
    /** "off" when the tablet's Wi-Fi was off at the end and could not be switched on quietly; "" otherwise. */
    private static String tabletWifi = "";

    /** What the bridge answers: {state, text, already ("" here), tabletWifi}. */
    static String[] snapshot() {
        synchronized (LOCK) {
            return new String[]{state, text, "", tabletWifi};
        }
    }

    /** The Launcher's pocket return is putting the phone to rest: it wins over a wake-up. */
    private static boolean pocketBusy(Context app) {
        PocketRules.State p = PocketJob.snapshot(app).state;
        return p == PocketRules.State.RUNNING || p == PocketRules.State.SENT;
    }

    /** Why it cannot run at all on this device, or "" when it can. */
    static String cannotStart(Context c) {
        if (!Cfg.TABLET.equals(Cfg.mode(c))) {
            return "This LinkMeter is not set up as the tablet.";
        }
        if (Net.phoneHost(c).isEmpty() && !BtLink.ready(c)) {
            return "LinkMeter cannot reach the phone: the tablet is not on its hotspot and LinkMeter's Bluetooth link is not set up.";
        }
        return "";
    }

    /** Starts the job unless one is running (then that one is reported, {@code already} true). Never blocks. */
    static String[] start(Context c) {
        final Context app = c.getApplicationContext();
        synchronized (LOCK) {
            if (RUNNING.equals(state)) {
                return new String[]{state, text, "1", tabletWifi};
            }
            String why = cannotStart(app);
            if (why.isEmpty() && pocketBusy(app)) {
                why = "The phone is being put to rest (the Launcher's pocket return): open TikLive again when it has finished.";
            }
            if (!why.isEmpty()) {
                state = FAILED;
                text = why;
                tabletWifi = "";
                return new String[]{state, text, "", ""};
            }
            state = RUNNING;
            text = "Reaching the phone…";
            tabletWifi = "";
            startedAt = System.currentTimeMillis();
        }
        try {
            new Thread(() -> {
                JobKeeper.hold(app); // round 58 (audit T1): the process is held up while the job runs
                try {
                    run(app);
                } finally {
                    JobKeeper.release();
                }
            }, "linkmeter-tiklive").start();
        } catch (RuntimeException | Error e) {          // review R7: a job that never started must not read RUNNING for ever
            set(FAILED, "LinkMeter could not start the job: " + e);
            return new String[]{FAILED, "LinkMeter could not start the job: " + e, "", ""};
        }
        return new String[]{RUNNING, "Reaching the phone…", "", ""};
    }

    private static void set(String s, String t) {
        synchronized (LOCK) {
            state = s;
            text = t;
        }
    }

    private static void run(Context app) {
        PowerManager.WakeLock wl = null;
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "linkmeter:tiklive");
                wl.setReferenceCounted(false);
                wl.acquire(LOCK_MS);
            }
        } catch (RuntimeException ignored) {
            // no wake lock: the job still runs while the tablet is awake (TikLive is on its screen)
        }
        try {
            steps(app);
        } catch (RuntimeException e) {
            set(FAILED, "LinkMeter stopped on an error: " + e);
        } finally {
            synchronized (LOCK) {          // review R7: whatever ended the thread (an Error too), it never stays RUNNING
                if (RUNNING.equals(state)) {
                    state = FAILED;
                    text = "LinkMeter's job stopped unexpectedly.";
                }
            }
            if (!FloatingPhone.appInFront()) {
                try {
                    BtLink.closeWhenFree(); // round 58 (audit T7, review R4: after a request in flight, not under it): the link this job opened ends with it; its 30 s idle close counts only awake time
                } catch (RuntimeException ignored) {
                    // already closed
                }
            }
            try {
                if (wl != null && wl.isHeld()) {
                    wl.release();
                }
            } catch (RuntimeException ignored) {
                // already released
            }
        }
    }

    private static final class Look {
        Reach.Result res;
        Boolean hs;
        boolean air;
        Boolean airByUs;
    }

    /** The phone's status and the three flags the job uses; {@code res.resp} null when the phone did not answer. */
    private static Look look(Reach reach) {
        Look l = new Look();
        l.res = reach.call("GET", "/s", PocketRules.STATUS_MS, false);
        if (l.res.resp == null || l.res.resp.code != 200) {
            return l;
        }
        try {
            JSONObject j = new JSONObject(l.res.resp.body);
            l.hs = Call.flag(j, "hs");
            l.air = Boolean.TRUE.equals(Call.flag(j, "air"));
            l.airByUs = Call.flag(j, "airlm"); // null from a phone app older than round 54
        } catch (JSONException e) {
            // no status flags: nothing is switched
        }
        return l;
    }

    private static void steps(Context app) {
        Reach reach = Call.reach(app);
        Look st = look(reach);
        if (st.res.resp == null || st.res.resp.code != 200) {
            set(FAILED, st.res.error.isEmpty() ? "The phone did not answer LinkMeter." : st.res.error);
            return;
        }
        // 1. The helper first, while the link is steady (before any airplane mode or hotspot change).
        if (pocketBusy(app)) {
            set(FAILED, "Stopped: the phone is being put to rest (the Launcher's pocket return).");
            return;
        }
        set(RUNNING, "Starting TikLive's helper on the phone…");
        Reach.Result w = reach.call("POST", "/act?name=tiklive_wake", 15_000, false);
        String wakeWords = words(w);
        if (w.resp == null) {
            set(FAILED, "The phone did not answer the wake-up: " + w.error);
            return;
        }
        if (w.resp.code == 401) {
            set(FAILED, "LinkMeter is not paired with the phone. On the phone tap Pair tablet.");
            return;
        }
        if (w.resp.code != 200) {
            set(FAILED, wakeWords); // "update LinkMeter on the phone", TikLive switched off, not allowed in the background, ...: nothing switched
            return;
        }
        // 2. The hotspot, only when the tablet is off it and it is off (and never out of the user's own airplane mode).
        String hotspotWords = "";
        int step = TikLiveWakeRules.hotspotStep(st.res.via, st.hs, st.air, st.airByUs);
        if (step == TikLiveWakeRules.HOTSPOT_USER_AIRPLANE) {
            set(DONE, wakeWords + " The phone is in airplane mode, so its hotspot is off: TikLive can reach the phone when you end "
                    + "airplane mode on the phone (or press Hotspot on in LinkMeter).");
            return;
        }
        if (step == TikLiveWakeRules.HOTSPOT_ON) {
            if (pocketBusy(app)) {
                set(FAILED, wakeWords + " Stopped before the hotspot: the phone is being put to rest (the Launcher's pocket return).");
                return;
            }
            set(RUNNING, wakeWords + " Switching the phone's hotspot on over Bluetooth…");
            Reach.Result h = reach.call("POST", "/act?name=hotspot_on", Reach.ACT_MS_BLUETOOTH, false);
            boolean later = false;
            if (h.resp != null && h.resp.code == 200) {
                try {
                    later = new JSONObject(h.resp.body).optBoolean("later", false);
                } catch (JSONException ignored) {
                    // a plain answer: done now
                }
            }
            if (h.resp == null || h.resp.code != 200) {
                hotspotWords = "The hotspot did not come on (" + words(h) + ").";
            } else if (later) {
                // review R2: "Sent" is not "on": the phone ends airplane mode first; believe only its status
                boolean up = false;
                long end = SystemClock.elapsedRealtime() + HOTSPOT_WAIT_MS;
                while (!up && SystemClock.elapsedRealtime() < end && !pocketBusy(app)) {
                    pause(HOTSPOT_LOOK_MS);
                    Look l = look(reach);
                    up = Boolean.TRUE.equals(l.hs);
                }
                hotspotWords = up ? "The phone's hotspot is on." : "The phone was asked to switch its hotspot on, but its status has not shown it on yet.";
            } else {
                hotspotWords = "The phone's hotspot is on.";
            }
        }
        // 3. The tablet onto the hotspot (review R1): its Wi-Fi on without a screen, then a bounded wait for the join.
        String joinWords = "";
        String wifiFlag = "";
        if (!st.res.via.equals(Reach.WIFI)) {
            Boolean wifiOn = TabletWifi.on(app);
            if (Boolean.FALSE.equals(wifiOn) && !TabletWifi.onQuietly(app)) {
                wifiFlag = "off";
                joinWords = "The tablet's Wi-Fi is off: switch it on to join the phone's hotspot.";
            } else {
                long end = SystemClock.elapsedRealtime() + JOIN_WAIT_MS;
                while (Net.phoneHost(app).isEmpty() && SystemClock.elapsedRealtime() < end) {
                    pause(1500);
                }
                joinWords = Net.phoneHost(app).isEmpty() ? "The tablet has not joined the phone's hotspot yet." : "The tablet is on the phone's hotspot.";
            }
        }
        synchronized (LOCK) {
            tabletWifi = wifiFlag;
        }
        set(DONE, (wakeWords + " " + hotspotWords + " " + joinWords).trim().replaceAll("  +", " "));
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The phone's own sentence ("out" or "err") from an answer, or the route's error. An older phone says "unknown action". */
    private static String words(Reach.Result r) {
        if (r.resp == null) {
            return r.error;
        }
        String said = r.resp.body;
        try {
            JSONObject j = new JSONObject(r.resp.body);
            said = j.has("err") ? j.optString("err") : j.optString("out", said);
        } catch (JSONException notJson) {
            // a plain text answer: as it is
        }
        if (TikLiveWakeRules.unknownAction(said)) {
            return "LinkMeter on the phone is too old for this: update LinkMeter on the phone.";
        }
        return said;
    }
}
