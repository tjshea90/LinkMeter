package com.tj.linkmeter;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/BitrateGovernorTest.java.
 *
 * Phone side. Chooses the video bitrate while the remote screen runs, from how long each picture took to hand to the network.
 * A fixed bitrate is wrong on a weak link (2.4 GHz Wi-Fi, a crowded channel, the other device far away): when the link can carry
 * less than the encoder makes, pictures queue up and the screen shows what happened seconds ago. So: slow writes lower the
 * bitrate by a modest step; a couple of quiet seconds raise it again by a bigger one, never above what the user chose, never
 * below a floor. (Before 2026-12-09 it cut 30% per slow write, climbed 20% per 4 perfectly quiet seconds and bottomed at a
 * sixth of the choice: on a hotspot with ordinary jitter it ratcheted down to a blurry picture within minutes and never came
 * back until the app was restarted.)
 */
final class BitrateGovernor {
    private final long capBps;
    private final long floorBps;
    private long targetBps;
    private long lastChangeMs;
    private long calmSinceMs;
    private final long[] recent = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
    private int recentAt;

    /** A picture that takes longer than this to hand to the network is a sign the link cannot keep up. */
    static final long SLOW_MS = 100;
    /** A single write this long is a stall on its own. */
    static final long STALL_MS = 400;
    /** Three slow writes within this long are congestion. */
    static final long CLUSTER_MS = 1000;
    /** After a cut, no new cut for this long (the change needs time to show in the writes). */
    static final long COOLDOWN_MS = 1500;
    /** This long without a slow write before the bitrate goes up a step. */
    static final long CALM_MS = 2000;

    BitrateGovernor(long capBps) {
        this.capBps = Math.max(300000, capBps);
        this.floorBps = Math.max(400000, this.capBps / 3);
        this.targetBps = this.capBps;
        this.calmSinceMs = Long.MIN_VALUE;
    }

    long target() {
        return targetBps;
    }

    /**
     * One picture has been handed to the network.
     * @return the new bitrate when it changed, else -1
     */
    long onPicture(long nowMs, int bytes, long writeMs) {
        // a write that blocked: the send queue was full. One alone is noise (Wi-Fi power save, a busy phone core); a cluster is a link
        // that cannot carry what the encoder makes. The rate is only trusted for pictures big enough to measure and a write long
        // enough to time.
        boolean slow = writeMs > SLOW_MS
                || (bytes > 8000 && writeMs > 30 && (long) bytes * 8000L / writeMs < targetBps * 3 / 2);
        boolean congested = false;
        if (slow) {
            recent[recentAt] = nowMs;
            recentAt = (recentAt + 1) % recent.length;
            long oldest = recent[recentAt]; // the slot about to be overwritten next holds the oldest of the last three
            congested = writeMs > STALL_MS || (oldest != Long.MIN_VALUE && nowMs - oldest <= CLUSTER_MS);
        }
        if (calmSinceMs == Long.MIN_VALUE) {
            calmSinceMs = nowMs;
        }
        if (congested) {
            calmSinceMs = nowMs;
            if (nowMs - lastChangeMs >= COOLDOWN_MS && targetBps > floorBps) {
                lastChangeMs = nowMs;
                targetBps = Math.max(floorBps, targetBps * 85 / 100);
                return targetBps;
            }
            return -1;
        }
        if (nowMs - calmSinceMs >= CALM_MS && nowMs - lastChangeMs >= CALM_MS && targetBps < capBps) {
            lastChangeMs = nowMs;
            calmSinceMs = nowMs;
            targetBps = Math.min(capBps, targetBps * 125 / 100);
            return targetBps;
        }
        return -1;
    }
}
