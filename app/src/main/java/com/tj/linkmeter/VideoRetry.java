package com.tj.linkmeter;

/**
 * Round 43 (Mica D2, Gemini C1/C5, Claude audit L1): when a live video of the phone ends, how long to wait before trying again, and when
 * to stop trying and show pictures for a while. No Android in here (tested in tools/test/VideoRetryTest.java).
 *
 * Before this round the Screen tab went to pictures for good the first time a video ended before its first picture (a reconnect that
 * met a busy phone or a weak hotspot, which the phone probe of 2026-12-12 shows happens), and the Run app window stopped at "Tap here to
 * try again" after three reconnects. Now: a video that has worked is tried again with a growing wait (0.6, 1.2, 2.4, then 5 s each time,
 * plus up to a tenth more so two tablets never knock in step), and the wait starts again from 0.6 s once a video has run 30 s. Only a
 * video that never showed a picture (three starts in a row), or one that worked and then failed six starts in a row, gives up; the
 * Screen tab then shows pictures and tries the video again by itself after 20 s, 40 s, 80 s, then every 2 minutes five times and every 5 minutes after.
 */
final class VideoRetry {
    static final long[] WAIT_MS = {600, 1200, 2400, 5000};
    static final long STABLE_MS = 30000;
    static final long[] RETURN_MS = {20000, 40000, 80000, 120000};
    /** Starts in a row with no picture before giving up: never worked / worked before. */
    static final int GIVE_UP_NEVER = 3;
    static final int GIVE_UP_AFTER_WORKING = 6;
    /** Pre-release R5: back to video by itself at most this many times while video never showed a picture since the last reset. */
    static final int RETURNS_NEVER = 3;

    private int attempt;
    private int noPicture;
    private boolean everWorked;
    private long workingSince = -1;
    private int returns;

    /** A picture came out of the decoder. */
    void picture(long now) {
        if (workingSince < 0) {
            workingSince = now;
        }
        everWorked = true;
        noPicture = 0;
        // round 44 (Mica F5): the returns from pictures start again only after a video that ran 30 s (ended), not at its first picture:
        // a video that shows one picture and breaks every time no longer comes back every 20 s for ever
    }

    /**
     * The video ended (not because the phone's screen went off, and not on purpose). The wait before the next try in ms, or -1: give up
     * for now. {@code jitter} is any number 0..999 (a tenth of a wait at most is added).
     */
    long ended(boolean hadPicture, long now, int jitter) {
        if (hadPicture) {
            if (workingSince >= 0 && now - workingSince >= STABLE_MS) {
                attempt = 0; // it ran a good while: this is a fresh drop, not one of a run of them
                returns = 0;
            }
        } else {
            noPicture++;
            if (noPicture >= (everWorked ? GIVE_UP_AFTER_WORKING : GIVE_UP_NEVER)) {
                return -1;
            }
        }
        workingSince = -1;
        long w = WAIT_MS[Math.min(attempt, WAIT_MS.length - 1)];
        attempt++;
        return w + w * Math.max(0, Math.min(999, jitter)) / 10000;
    }

    /** A picture came since the last reset. */
    boolean worked() {
        return everWorked;
    }

    /** How many tries in a row so far (for "Reconnecting…" notes: 3 and more is worth saying). */
    int tries() {
        return attempt;
    }

    /** After giving up: how long until the video is tried again by itself. */
    /**
     * Pre-release R5: whether pictures should go back to video by themselves again. Always once video worked (a link that drops comes
     * back); while it never worked (the phone keeps refusing, "screenrecord does not run here"), only {@link #RETURNS_NEVER} times, so
     * the pictures are not blanked every 2 minutes for ever. Choosing Video again (reset) starts over.
     */
    boolean mayReturn() {
        return everWorked || returns < RETURNS_NEVER;
    }

    /** Round 44 (Mica F5): after the 20, 40 and 80 s returns, five every 2 minutes, then every 5 minutes (a phone that keeps refusing). */
    static final int RETURNS_AT_TWO_MIN = 5;
    static final long RETURN_LATE_MS = 300000;

    long nextReturn() {
        long w = returns < RETURN_MS.length - 1 ? RETURN_MS[returns]
                : returns < RETURN_MS.length - 1 + RETURNS_AT_TWO_MIN ? RETURN_MS[RETURN_MS.length - 1] : RETURN_LATE_MS;
        returns++;
        return w;
    }

    /** A fresh start (the user chose video, the tab was opened): nothing from before counts. */
    void reset() {
        attempt = 0;
        noPicture = 0;
        everWorked = false;
        workingSince = -1;
        returns = 0;
    }

    /**
     * Given up and tried again by itself: two starts with no picture go back to pictures (round 44, Mica F5: was one, so a single busy
     * answer cost the next 20 s to 2 minutes).
     */
    void returning() {
        attempt = 0;
        noPicture = everWorked ? GIVE_UP_AFTER_WORKING - 2 : GIVE_UP_NEVER - 2;
    }
}
