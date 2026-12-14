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
    /** The target went below 70% of the choice since the last clean picture was asked for: parts of the picture were made at the low rate. */
    private boolean degraded;
    private boolean keyframeOwed;
    private long lastKeyMs = Long.MIN_VALUE;
    private long lowestBps;
    private int cuts;
    private int raises;
    private int keyframes;
    private int stills;
    /** Whether a gap of {@link #STILL_MIN_MS}..{@link #STILL_MAX_MS} can only mean "the encoder repeats a still screen" (false with a frame cap under 15 fps). */
    private final boolean stillAware;
    /** This still period was handled already (one sharpening per stop). */
    private boolean stillServed;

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
    /** At most one asked-for keyframe in this long (a keyframe is several times the size of an ordinary picture). */
    static final long KEYFRAME_GAP_MS = 8000;

    /**
     * The screen stopped moving (round 36, audits R3-V3 / Mica R2): the encoder repeats the last picture every 0.1 s, ten times, and each
     * repeat is made at the CURRENT rate. After a cut, a scroll that stopped stayed as soft as the low rate made it (the 2 s calm raise
     * never came: nothing more is sent once the repeats end), and a keyframe asked for later has no picture to go on until the screen
     * moves again. So the first repeat, recognized by the wait before it (the pump finished the previous write and then waited this
     * long), brings the rate straight back to the choice and, if it had been cut, owes one keyframe: the next repeat is
     * a clean picture at the full rate and the rest refine it. A still screen sends little (ten small repeats), so this costs the link
     * almost nothing; if the link is really weak the next movement's slow writes cut the rate again as before.
     */
    static final long STILL_MIN_MS = 80;
    static final long STILL_MAX_MS = 160;

    /**
     * Round 47 (Tj: Run app "sometimes fast and smooth, right now laggy"): a link only a little slower than the video kept every queue
     * full (the phone's send queue, the helper's pipe) and the tablet saw the app half a second or more late, while this governor saw
     * nothing: each write then waits only for its own picture to leave (about 20 ms, under {@link #SLOW_MS}) and a moving app's pictures
     * are smaller than the 8000 bytes the rate check needs. A link with room to spare takes a write at once (the bytes go into the send
     * queue), so the share of time the pump spends WAITING on the network is the honest sign: half of a second or more of every
     * {@link #BUSY_WINDOW_MS} spent in writes means the queue is full and growing late, which counts as congestion like a cluster of
     * slow writes.
     */
    static final long BUSY_WINDOW_MS = 1000;
    private long busyFrom = Long.MIN_VALUE;
    private long busySum;
    private int busyPct;
    private int saturations;
    private int skips;

    BitrateGovernor(long capBps) {
        this(capBps, true);
    }

    /** {@code stillAware}: false when the frame cap is under 15 fps (moving pictures then also come 0.1 s apart). */
    BitrateGovernor(long capBps, boolean stillAware) {
        this.stillAware = stillAware;
        this.capBps = Math.max(300000, capBps);
        this.floorBps = Math.max(400000, this.capBps / 3);
        this.targetBps = this.capBps;
        this.lowestBps = this.capBps;
        this.calmSinceMs = Long.MIN_VALUE;
    }

    /**
     * True once after the bitrate has come back to (nearly) what the user chose from a time it was well below it: the encoder should now make
     * one keyframe. Parts of the screen that were drawn at the low rate stay as blocky as it made them until the next keyframe, which the
     * encoder only makes every 20 seconds, however much the rate is raised meanwhile (a screen that hardly changes does not get re-drawn).
     * At most one every {@link #KEYFRAME_GAP_MS}; an owed one that is too soon waits for that time.
     */
    boolean takeKeyframe(long nowMs) {
        if (!keyframeOwed || (lastKeyMs != Long.MIN_VALUE && nowMs - lastKeyMs < KEYFRAME_GAP_MS)) {
            return false;
        }
        keyframeOwed = false;
        lastKeyMs = nowMs;
        keyframes++;
        return true;
    }

    /**
     * A keyframe was asked for for another reason at this moment (SettleKeyframe: the screen settled after change; round 37). If the rate
     * is back at (nearly) the choice, that keyframe is the clean picture an owed one wanted: nothing more is owed, and the next one waits
     * {@link #KEYFRAME_GAP_MS} like after one of its own. At a cut rate it changes nothing (the owed one still comes when the rate does).
     */
    void keyframeAskedElsewhere(long nowMs) {
        if (targetBps * 10 < capBps * 9) {
            return;
        }
        keyframeOwed = false;
        degraded = false;
        lastKeyMs = nowMs;
    }

    /** What happened to the bitrate in this run, for the Probe: the choice, now, the lowest it went, how often it changed, keyframes asked for. */
    String summary() {
        return (capBps / 1000) + " kbit/s chosen, " + (targetBps / 1000) + " now, lowest " + (lowestBps / 1000) + ", "
                + cuts + " cuts, " + raises + " raises, " + keyframes + " keyframes asked for, " + stills
                + " times back to the choice when the screen stopped, " + saturations + " times the link was full, " + skips
                + " skips to a fresh picture";
    }

    /** Round 47: the share of the last measured second the pump spent waiting on the network, in percent (0 when not measured yet). */
    int busyPct() {
        return busyPct;
    }

    /**
     * Round 47: the pump skipped ahead to a fresh picture because the waiting ones had grown too old (VideoQueue): the link is clearly
     * slower than the video. A cut of a quarter at once (no cooldown: the skip itself is the proof), so the next pictures fit.
     * @return the new bitrate when it changed, else -1
     */
    long onSkip(long nowMs) {
        skips++;
        calmSinceMs = nowMs;
        if (targetBps <= floorBps) {
            return -1;
        }
        lastChangeMs = nowMs;
        targetBps = Math.max(floorBps, targetBps * 75 / 100);
        cuts++;
        lowestBps = Math.min(lowestBps, targetBps);
        if (targetBps * 10 < capBps * 7) {
            degraded = true;
        }
        return targetBps;
    }

    long target() {
        return targetBps;
    }

    /** The bitrate the user chose (the most this governor ever sets). */
    long cap() {
        return capBps;
    }

    /**
     * One picture has been handed to the network.
     * @return the new bitrate when it changed, else -1
     */
    long onPicture(long nowMs, int bytes, long writeMs) {
        return onPicture(nowMs, bytes, writeMs, 0);
    }

    /**
     * One picture has been handed to the network; {@code waitMs}: how long the pump waited for it after the previous write ended.
     * @return the new bitrate when it changed, else -1
     */
    /**
     * Round 47: the share of time spent waiting on the network (see BUSY_WINDOW_MS), measured over whole windows of wall time. True when
     * a window just ended with the link busy over half of it. Called by onPicture, and alone with Smart bitrate off (pre-release R7: the
     * Run app's numbers show it either way).
     */
    boolean measureBusy(long nowMs, long writeMs) {
        boolean full = false;
        if (busyFrom == Long.MIN_VALUE) {
            busyFrom = nowMs - Math.max(0, writeMs);
        }
        busySum += Math.max(0, writeMs);
        long span = nowMs - busyFrom;
        if (span >= BUSY_WINDOW_MS) {
            busyPct = (int) Math.min(100, busySum * 100 / span);
            if (busySum * 2 >= span) {
                full = true;
                saturations++;
            }
            busyFrom = nowMs;
            busySum = 0;
        }
        return full;
    }

    long onPicture(long nowMs, int bytes, long writeMs, long waitMs) {
        boolean stillNow = false;
        if (stillAware && waitMs >= STILL_MIN_MS && waitMs <= STILL_MAX_MS) {
            stillNow = !stillServed;
            stillServed = true;
        } else {
            stillServed = false;
        }
        // a write that blocked: the send queue was full. One alone is noise (Wi-Fi power save, a busy phone core); a cluster is a link
        // that cannot carry what the encoder makes. The rate is only trusted for pictures big enough to measure and a write long
        // enough to time.
        boolean slow = writeMs > SLOW_MS
                || (bytes > 8000 && writeMs > 30 && (long) bytes * 8000L / writeMs < targetBps * 3 / 2);
        boolean congested = measureBusy(nowMs, writeMs);
        if (slow) {
            recent[recentAt] = nowMs;
            recentAt = (recentAt + 1) % recent.length;
            long oldest = recent[recentAt]; // the slot about to be overwritten next holds the oldest of the last three
            congested = congested || writeMs > STALL_MS || (oldest != Long.MIN_VALUE && nowMs - oldest <= CLUSTER_MS);
        }
        if (calmSinceMs == Long.MIN_VALUE) {
            calmSinceMs = nowMs;
        }
        if (congested) {
            calmSinceMs = nowMs;
            if (nowMs - lastChangeMs >= COOLDOWN_MS && targetBps > floorBps) {
                lastChangeMs = nowMs;
                targetBps = Math.max(floorBps, targetBps * 85 / 100);
                cuts++;
                lowestBps = Math.min(lowestBps, targetBps);
                if (targetBps * 10 < capBps * 7) {
                    degraded = true;
                }
                return targetBps;
            }
            return -1;
        }
        if (stillNow && targetBps < capBps) {
            boolean wasCut = targetBps * 10 < capBps * 9; // at least one 15% step under the choice
            lastChangeMs = nowMs;
            calmSinceMs = nowMs;
            targetBps = capBps;
            raises++;
            stills++;
            if (wasCut || degraded) {
                degraded = false;
                keyframeOwed = true;
            }
            return targetBps;
        }
        if (nowMs - calmSinceMs >= CALM_MS && nowMs - lastChangeMs >= CALM_MS && targetBps < capBps) {
            lastChangeMs = nowMs;
            calmSinceMs = nowMs;
            targetBps = Math.min(capBps, targetBps * 125 / 100);
            raises++;
            if (degraded && targetBps * 10 >= capBps * 9) {
                degraded = false;
                keyframeOwed = true;
            }
            return targetBps;
        }
        return -1;
    }
}
