package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/BtKeepRulesTest.java). Phone only: when to put the phone's Bluetooth back on.
 *
 * Why: the Bluetooth door ({@link BtServer}) is the one way the tablet can still reach a phone whose hotspot is off. If Bluetooth is
 * switched off (by hand, by Android, by an airplane mode nobody here asked for) the door closes, and nothing but a person at the phone
 * could open it again. So while the user's own switch "Let the tablet reach this phone over Bluetooth" is on and Shizuku is ready,
 * LinkMeter switches Bluetooth back on: once, a few seconds after it went off (Android is still busy switching things off at that
 * moment), and never in a loop.
 *
 * Why it can never become a nuisance or a drain, in four rules:
 *  - it only reacts to Bluetooth going OFF (the system tells us; nothing is polled, no timer runs while Bluetooth is on);
 *  - a switch-on that fails is tried again after half a minute and then after two minutes, and after the third failure it stops for
 *    a quarter of an hour (Shizuku is probably not running: there is nothing more to try);
 *  - a person who switches Bluetooth off again right after LinkMeter switched it on (within a minute, twice) means it: LinkMeter then
 *    leaves it off for a quarter of an hour (and the user's own switch in LinkMeter ends the question for good);
 *  - however it is treated, it switches Bluetooth on at most six times an hour (something that switches Bluetooth off every few
 *    minutes would otherwise be answered with a shell command every few minutes, for ever);
 *  - nothing here runs while the link switch is off or the helper is not ready.
 *
 * The class only decides; {@link BtServer} asks it and does the switching.
 */
final class BtKeepRules {
    /** Android needs a moment to finish what switched Bluetooth off (an airplane mode, a restart of its Bluetooth): wait it out. */
    static final long SETTLE_MS = 4_000L;
    /** After a switch-on that failed: wait this long (first failure), then this long (second). The third failure stops it. */
    static final long RETRY1_MS = 30_000L;
    static final long RETRY2_MS = 120_000L;
    static final int MAX_FAILURES = 3;
    /** A switch-on that was switched off again sooner than this was undone on purpose, not by chance. */
    static final long STAYED_MS = 60_000L;
    static final int MAX_UNDONE = 2;
    /** How long it leaves Bluetooth alone after giving up. */
    static final long PAUSE_MS = 15 * 60_000L;
    /** The most switch-ons in any hour; the next one waits until the hour is over. */
    static final int MAX_PER_HOUR = 6;
    static final long HOUR_MS = 60 * 60_000L;

    private static final int NONE = 0;
    private static final int FAILING = 1;
    private static final int UNDONE = 2;
    private static final int OFTEN = 3;

    private int failures;
    private int undone;
    private long restoredAt = -1;
    private long pausedUntil = -1;
    /** Why it is paused: FAILING, UNDONE (switched off again right after) or OFTEN (the hourly limit). */
    private int pauseWhy = NONE;
    /** The times of the last switch-ons, as a ring (the oldest is overwritten). */
    private final long[] recent = new long[MAX_PER_HOUR];
    private int recentCount;
    private int recentNext;

    /** Forgets everything: the service started, or the user moved the switch. A new start is a fresh look. */
    synchronized void reset() {
        failures = 0;
        undone = 0;
        restoredAt = -1;
        pausedUntil = -1;
        pauseWhy = NONE;
        recentCount = 0;
        recentNext = 0;
    }

    /** Is it leaving Bluetooth alone for now (it gave up, or the user kept switching it off)? */
    synchronized boolean paused(long now) {
        return pausedUntil >= 0 && now < pausedUntil;
    }

    /**
     * Bluetooth has been seen off. Returns how long to wait before switching it on, or -1 for "leave it". linkWanted: the user's own
     * switch is on. helperReady: Shizuku can run the command (an app cannot switch Bluetooth on by itself any more).
     */
    synchronized long offSeen(long now, boolean linkWanted, boolean helperReady) {
        if (!linkWanted || !helperReady) {
            return -1;
        }
        if (paused(now)) {
            return -1;
        }
        if (pausedUntil >= 0) { // the pause is over: a fresh start (the hourly count stays: it is about the last hour, not about pauses)
            pausedUntil = -1;
            pauseWhy = NONE;
            failures = 0;
            undone = 0;
            restoredAt = -1;
        }
        if (restoredAt >= 0 && now - restoredAt < STAYED_MS) {
            undone++;
            if (undone >= MAX_UNDONE) {
                pausedUntil = now + PAUSE_MS;
                pauseWhy = UNDONE;
                undone = 0;
                restoredAt = -1;
                return -1;
            }
        } else {
            undone = 0;
        }
        if (recentCount >= MAX_PER_HOUR) {
            long oldest = recent[recentNext]; // the ring is full: the next slot to overwrite holds the oldest
            if (now - oldest < HOUR_MS) {
                pausedUntil = oldest + HOUR_MS;
                pauseWhy = OFTEN;
                return -1;
            }
        }
        return SETTLE_MS;
    }

    /** The switch-on worked. */
    synchronized void restored(long now) {
        failures = 0;
        restoredAt = now;
        recent[recentNext] = now;
        recentNext = (recentNext + 1) % MAX_PER_HOUR;
        if (recentCount < MAX_PER_HOUR) {
            recentCount++;
        }
    }

    /** The switch-on did not work. Returns how long to wait before the next try, or -1 when it gives up for now. */
    synchronized long failed(long now) {
        failures++;
        if (failures >= MAX_FAILURES) {
            failures = 0;
            pausedUntil = now + PAUSE_MS;
            pauseWhy = FAILING;
            return -1;
        }
        return failures == 1 ? RETRY1_MS : RETRY2_MS;
    }

    /**
     * For the phone's own screen, after "Bluetooth is switched off on this phone": what LinkMeter does about it, in a sentence ("" when
     * it has nothing to say). pending: a switch-on is already waiting to run.
     */
    synchronized String words(long now, boolean linkWanted, boolean helperReady, boolean pending) {
        if (!linkWanted) {
            return "";
        }
        if (!helperReady) {
            return "LinkMeter needs Shizuku to switch it on again by itself.";
        }
        if (paused(now)) {
            if (pauseWhy == UNDONE) {
                return "LinkMeter is leaving it off for a while, because it was switched off again right after LinkMeter switched it on.";
            }
            if (pauseWhy == OFTEN) {
                return "LinkMeter is leaving it off for a while, because it has already switched it on " + MAX_PER_HOUR
                        + " times this hour.";
            }
            return "LinkMeter could not switch it on (is Shizuku running?) and will try again later.";
        }
        return pending ? "LinkMeter is switching it on again." : "LinkMeter switches it on again by itself.";
    }
}
