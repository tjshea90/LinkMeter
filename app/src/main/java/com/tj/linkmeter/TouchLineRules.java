package com.tj.linkmeter;

/**
 * Round 74 (Tj: "a lot of time I get errors when screen or app sharing first starts, such as an error that the touch doesn't work ... but the
 * apps open and work fine anyway"). No Android in here (tested in tools/test/TouchLineRulesTest.java). When the tablet's touch line to the
 * phone (CtlChannel) is tried again, and when its being down is worth a word.
 *
 * Before: the very first try that failed was shown as "Touch is not available", and the line was tried again only at the next touch. But
 * while the screen or an app is starting, the phone wakes up, unlocks, starts the picture, the sound and the touch helper all at once, and
 * the tablet's Wi-Fi is only just waking too: one failed try there means nothing, and the next one worked. Now a failed try is followed by
 * quiet ones by itself, and it is said, once, only when touch really stays away while the picture is there to be touched.
 */
final class TouchLineRules {
    /** The waits between tries by itself. After the last of them only a touch tries again: a phone that cannot do it is left alone. */
    static final long[] WAIT_MS = {500, 1000, 2000, 3000, 5000, 10000, 20000, 30000};
    /** Said after this many failed tries that took this long together, or after {@link #SLOW_MS} however few they were (a phone that never answers). */
    static final int SAY_TRIES = 4;
    static final long SAY_MS = 6000;
    static final long SLOW_MS = 15000;
    /** A touch does not try again sooner than this after a failed try: at first, and once it has been told. */
    static final long TOUCH_MS = 1000;
    static final long TOUCH_LATE_MS = 5000;
    /** A line that ended sooner than this after it came up counts as one more failed try, so a phone that ends each line is not asked without a pause. */
    static final long SHORT_MS = 5000;

    private int fails;
    private boolean down;
    private long downSince;
    private long failedAt;
    private long upAt;
    private boolean said;

    /** The line is up. */
    void up(long now) {
        upAt = now;
        if (!down) {
            fails = 0;
        }
        down = false;
        said = false;
    }

    /** The line ended by itself. The wait before the next try. */
    long ended(long now) {
        if (upAt == 0 || now - upAt >= SHORT_MS) {
            fails = 0;
            down = false;
        }
        return failed(now);
    }

    /** A try failed. The wait before the next one by itself, -1: none, a touch tries again. */
    long failed(long now) {
        if (!down) {
            down = true;
            downSince = now;
        }
        failedAt = now;
        long w = fails < WAIT_MS.length ? WAIT_MS[fails] : -1;
        fails++;
        return w;
    }

    /** A touch wants the line now: how long until the next try is due (0: now). */
    long touchWait(long now) {
        if (!down) {
            return 0;
        }
        long gap = said || fails > SAY_TRIES ? TOUCH_LATE_MS : TOUCH_MS;
        return Math.max(0, failedAt + gap - now);
    }

    /** Whether to tell the user now that touch is not available: true once per time it is down. shown: the picture is there to be touched. */
    boolean tell(long now, boolean shown) {
        if (said || !down || !shown) {
            return false;
        }
        long t = now - downSince;
        if ((fails >= SAY_TRIES && t >= SAY_MS) || t >= SLOW_MS) {
            said = true;
            return true;
        }
        return false;
    }

    /** Whether it was told and the line is still down. */
    boolean told() {
        return said && down;
    }

    /** A new start (another app, a pause that ended): nothing from before counts. */
    void reset() {
        fails = 0;
        down = false;
        said = false;
        upAt = 0;
    }
}
