package com.tj.linkmeter;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/BitrateGovernorTest.java.
 *
 * Phone side. Chooses the video bitrate while the remote screen runs, from how long each picture took to hand to the network.
 * A fixed bitrate is wrong on a weak link (2.4 GHz Wi-Fi, a crowded channel, the other device far away): when the link can carry
 * less than the encoder makes, pictures queue up and the screen shows what happened seconds ago. So: slow writes lower the
 * bitrate quickly; a few quiet seconds raise it again slowly, never above what the user chose, never below a floor.
 */
final class BitrateGovernor {
    private final long capBps;
    private final long floorBps;
    private long targetBps;
    private long lastChangeMs;
    private long calmSinceMs;

    /** A picture that takes longer than this to hand to the network is a sign the link cannot keep up. */
    static final long SLOW_MS = 60;
    /** After a cut, no new cut for this long (the change needs time to show in the writes). */
    static final long COOLDOWN_MS = 1000;
    /** This long without a slow write before the bitrate goes up a step. */
    static final long CALM_MS = 4000;

    BitrateGovernor(long capBps) {
        this.capBps = Math.max(300000, capBps);
        this.floorBps = Math.max(250000, this.capBps / 6);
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
        // what the link carried while this picture was written, only trusted for pictures big enough to measure
        boolean slow = writeMs > SLOW_MS
                || (bytes > 8000 && writeMs > 0 && (long) bytes * 8000L / writeMs < targetBps * 3 / 2);
        if (calmSinceMs == Long.MIN_VALUE) {
            calmSinceMs = nowMs;
        }
        if (slow) {
            calmSinceMs = nowMs;
            if (nowMs - lastChangeMs >= COOLDOWN_MS && targetBps > floorBps) {
                lastChangeMs = nowMs;
                targetBps = Math.max(floorBps, targetBps * 7 / 10);
                return targetBps;
            }
            return -1;
        }
        if (nowMs - calmSinceMs >= CALM_MS && nowMs - lastChangeMs >= CALM_MS && targetBps < capBps) {
            lastChangeMs = nowMs;
            calmSinceMs = nowMs;
            targetBps = Math.min(capBps, targetBps * 12 / 10);
            return targetBps;
        }
        return -1;
    }
}
