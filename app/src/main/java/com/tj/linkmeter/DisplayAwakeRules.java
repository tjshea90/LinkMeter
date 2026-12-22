package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/DisplayAwakeRulesTest.java). When the helper that shows an app on a display of its own
 * (ScreenEncoder, mode "new") looks after that display's sleep; {@link DisplayAwake} carries the decisions out.
 *
 * The story behind it (Tj, 2026-12-22: "sometimes if I leave an app idle for a few moments such as claude duet, the screen turns black and I
 * have to reopen the app"): the app's display has a sleep of its own, apart from the phone's screen (its own display group). LinkMeter's
 * screen lock (StreamGuard.holdScreen) used to hold every display of the phone; since Android 16, and always on Android 17, a lock made
 * the ordinary way holds only the phone's own screen. So the app's display fell asleep one screen timeout after the last touch: black, and
 * Android drops every touch on a sleeping display. Video apps ask for their own display to stay on, a chat that waits does not.
 *
 * Now the helper holds a lock for exactly that display. This class is what happens around it: on a still picture the helper looks every
 * {@link #LOOK_MS} whether the display is awake; one that fell asleep although the phone itself is awake is woken, and from then on
 * it is also told "somebody is using this" at every look, as scrcpy's --keep-active does (the lock evidently did not hold it). The
 * same telling is the whole method on a phone that refuses the lock.
 */
final class DisplayAwakeRules {
    /** Between two looks, and between two "somebody is using this" (scrcpy's interval; the shortest screen timeout Android allows is 10 s). */
    static final long LOOK_MS = 4000;
    /** One video never wakes its display more often than this: something that keeps putting it to sleep wins in the end. */
    static final int WAKES_MAX = 20;

    static final int NOTHING = 0;
    /** Tell Android that somebody is using the display (its screen timeout starts again). */
    static final int SIGNAL = 1;
    /** The display sleeps although it should not: wake it. */
    static final int WAKE = 2;

    /** The lock is trusted to hold the display (false: refused, or the display fell asleep under it). */
    private boolean held;
    private long nextAt;
    private int wakes;

    DisplayAwakeRules(boolean held, long now) {
        this.held = held;
        this.nextAt = now + LOOK_MS;
    }

    /**
     * Whether to look now. A display whose pictures are arriving is awake, so with the lock trusted nothing is asked then ({@code still}
     * false): a playing video costs nothing. Without the lock the telling goes on whatever the picture does.
     */
    boolean due(long now, boolean still) {
        if (now < nextAt || (held && !still)) {
            return false;
        }
        nextAt = now + LOOK_MS;
        return true;
    }

    /**
     * What to do after a look. {@code displayAwake}: the app's display (null: this Android cannot say). {@code phoneAwake}: the phone's own
     * screen, only read when the app's display sleeps: a phone that was put to sleep on purpose (its power button, the tablet's Sleep) is
     * left alone, and its app display with it, until the phone is awake again.
     */
    int step(Boolean displayAwake, Boolean phoneAwake) {
        if (displayAwake == null || displayAwake) {
            return held ? NOTHING : SIGNAL;
        }
        if (phoneAwake == null || !phoneAwake || wakes >= WAKES_MAX) {
            return NOTHING;
        }
        wakes++;
        held = false;
        return WAKE;
    }
}
