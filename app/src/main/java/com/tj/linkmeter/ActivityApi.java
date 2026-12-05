package com.tj.linkmeter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Either device's side of /activity/* (docs/plan/progress/network-activity-log.md "Next" point 1): this device's own
 * rows, for whichever device asks over the already-paired link (the caller has checked that: see Api.handle). Unlike
 * Calls/Texts this is symmetric — both devices run their own capture and either may ask the other — so there is one
 * route, and "viewing the other device" just means this same request made to the peer instead of answered locally.
 *
 * <p>No Android in here (tested in tools/test/ActivityApiTest.java): what this device can do about its own log is
 * handed in as {@link Backend}, so this runs against a fake backend over a real socket like CallApi/SmsApi.
 *
 * <p>This device can only hand back rows while it itself holds its own decrypt key right now (its own capture is
 * actually running, most of the time, or someone unlocked it locally a moment ago) — the password and the key never
 * cross this link (docs/plan/progress/network-activity-log.md "Sync between devices": "what crosses the link is log
 * rows, not the password or the key"), so a device with nothing resident has nothing it even could decrypt to answer
 * with. {@code locked:true} tells the asking device's UI that plainly, instead of silently showing an empty history
 * that looks the same as "nothing happened yet."
 */
final class ActivityApi {
    /** The longest a /activity/log request may wait for a new row, in seconds. */
    static final int MAX_WAIT_S = 25;
    /** The most rows one answer carries, oldest of what is new first, so a poller that falls behind still catches up
     * in order rather than jumping straight to the newest and silently skipping a gap. */
    static final int MAX_ROWS = 500;

    /** The Android-only parts. Every method may be called from several threads. */
    interface Backend {
        /** This device's own switch ({@code Cfg.activityLogOn}), so "off" and "locked" can be told apart by the
         * device asking. */
        boolean wanted();

        /** This device's own log, decrypted, right now — or null when this device holds no key to open it with
         * (the switch is off, or on but waiting for the password again after a restart: {@code ActivityVpn.
         * needsKeyAgain}). Never the password or the raw key themselves; read only long enough to answer. */
        ActivityLog log();

        /** Calls {@code r} once whenever a new row is appended, so a request already waiting wakes at once. */
        void setChangeListener(Runnable r);
    }

    private final Backend backend;
    private final ChangeGate gate = new ChangeGate();

    ActivityApi(Backend backend) {
        this.backend = backend;
        backend.setChangeListener(gate::bump);
    }

    private static long num(Map<String, String> q, String key, long def) {
        try {
            return Long.parseLong(q.get(key));
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static int clamp(long v, int lo, int hi) {
        return (int) Math.max(lo, Math.min(hi, v));
    }

    /** How many seconds a /activity/log request may hold on: what was asked, between none and {@link #MAX_WAIT_S}. */
    static int waitSeconds(Map<String, String> q) {
        return clamp(num(q, "wait", 0), 0, MAX_WAIT_S);
    }

    /** Answers one request. Never throws: a failure is a 409 with the reason. */
    FsApi.Reply handle(String route, Map<String, String> q) {
        try {
            if (!"/activity/log".equals(route)) {
                return FsApi.Reply.err(404, "unknown request");
            }
            return rows(q);
        } catch (RuntimeException e) {
            return FsApi.Reply.err(409, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private FsApi.Reply rows(Map<String, String> q) {
        long since = num(q, "since", 0);
        int wait = waitSeconds(q);
        List<ActivityEntry> got = since(since);
        if (got != null && got.isEmpty() && wait > 0) {
            long v = gate.version();
            try {
                gate.await(v, wait * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            got = since(since);
        }
        return FsApi.Reply.json(ActivityJson.answer(backend.wanted(), got));
    }

    /** This device's rows newer than {@code since}, oldest first, capped at {@link #MAX_ROWS} — or null when this
     * device currently holds no key. A read failure (a damaged file) reads the same as "nothing new" rather than a
     * 409: a peer asking should never see this device's own disk trouble as an error on its screen. */
    private List<ActivityEntry> since(long since) {
        ActivityLog log = backend.log();
        if (log == null) {
            return null;
        }
        try {
            List<ActivityEntry> out = new ArrayList<>();
            for (ActivityEntry e : log.readAll()) {
                if (e.whenMs > since) {
                    out.add(e);
                    if (out.size() >= MAX_ROWS) {
                        break;
                    }
                }
            }
            return out;
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }
}
