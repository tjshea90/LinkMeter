package com.tj.linkmeter;

import android.content.Context;
import android.os.PowerManager;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Tablet only (round 54, docs/TIKLIVE_WAKE.md). The user's TikLive app opened on this tablet and could not reach its helper on the
 * phone: bring it back. One job at a time on its own thread, started from {@link TikLiveBridge}, which answers TikLive at once:
 * <ol>
 *   <li>the phone's status ({@code /s}), over the hotspot or, when the tablet is not on it, over Bluetooth;</li>
 *   <li>when the phone was reached over Bluetooth and says its hotspot is off (it came back from airplane mode, or rests in Standby):
 *       {@code hotspot_on}, the same action as the Home tab's button, so the tablet can join it again;</li>
 *   <li>{@code tiklive_wake}: LinkMeter on the phone starts TikLive's helper ({@link TikLiveWake}).</li>
 * </ol>
 * TikLive meanwhile keeps asking its helper by itself. Requests go as "not pressed" (as the pocket return's): a tablet whose Bluetooth
 * the user switched off keeps it off. Nothing here runs unless TikLive asks; a short wake lock covers the job only.
 */
final class TikLiveWakeJob {
    private TikLiveWakeJob() {}

    /** Longer than the slowest path: status over Bluetooth, the hotspot over Bluetooth (up to a minute), the wake. */
    private static final long LOCK_MS = 150_000L;

    static final String IDLE = "IDLE", RUNNING = "RUNNING", DONE = "DONE", FAILED = "FAILED";

    private static final Object LOCK = new Object();
    private static String state = IDLE;
    private static String text = "";
    private static long startedAt;

    /** What the bridge answers: {state, text}. */
    static String[] snapshot() {
        synchronized (LOCK) {
            return new String[]{state, text};
        }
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
                return new String[]{state, text, "1"};
            }
            String why = cannotStart(app);
            if (!why.isEmpty()) {
                state = FAILED;
                text = why;
                return new String[]{state, text, ""};
            }
            state = RUNNING;
            text = "Reaching the phone…";
            startedAt = System.currentTimeMillis();
        }
        new Thread(() -> run(app), "linkmeter-tiklive").start();
        return new String[]{RUNNING, "Reaching the phone…", ""};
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
            Reach reach = Call.reach(app);
            Reach.Result st = reach.call("GET", "/s", PocketRules.STATUS_MS, false);
            if (st.resp == null || st.resp.code != 200) {
                set(FAILED, st.error.isEmpty() ? "The phone did not answer LinkMeter." : st.error);
                return;
            }
            Boolean hs = null;
            try {
                hs = Call.flag(new JSONObject(st.resp.body), "hs");
            } catch (JSONException e) {
                // no status flags: nothing is switched
            }
            String hotspotWords = "";
            if (TikLiveWakeRules.needHotspotOn(st.via, hs)) {
                set(RUNNING, "The phone's hotspot is off: switching it on over Bluetooth…");
                Reach.Result h = reach.call("POST", "/act?name=hotspot_on", Reach.ACT_MS_BLUETOOTH, false);
                hotspotWords = h.resp != null && h.resp.code == 200 ? "Hotspot switched on. " : "The hotspot did not come on (" + words(h) + "). ";
            }
            Reach.Result w = reach.call("POST", "/act?name=tiklive_wake", 15_000, false);
            if (w.resp == null) {
                set(FAILED, hotspotWords + "The phone did not answer the wake-up: " + w.error);
            } else if (w.resp.code == 200) {
                set(DONE, hotspotWords + words(w));
            } else if (w.resp.code == 401) {
                set(FAILED, hotspotWords + "LinkMeter is not paired with the phone. On the phone tap Pair tablet.");
            } else {
                set(FAILED, hotspotWords + words(w));
            }
        } catch (RuntimeException e) {
            set(FAILED, "LinkMeter stopped on an error: " + e);
        } finally {
            try {
                if (wl != null && wl.isHeld()) {
                    wl.release();
                }
            } catch (RuntimeException ignored) {
                // already released
            }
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
        if (said.contains("unknown action")) {
            return "LinkMeter on the phone is too old for this: update LinkMeter on the phone.";
        }
        return said;
    }
}
