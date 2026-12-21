package com.tj.linkmeter;

/**
 * Pure (no Android; tested in tools/test/HeadsetMicRulesTest.java). Round 55 (docs/POWER_REVIEW_R55_TABLET.md, T2): when the tablet's
 * "Keep the headset mic on" ({@link HeadsetMicService}) lets go of the Bluetooth headset's call mode (SCO) and when it takes it back.
 *
 * <p>The call mode keeps a voice link open between the tablet and the headset all the time (both radios busy, the headset's battery too), and the
 * switch kept it up for as long as it was on, so also all night with the tablet's screen off, when no app can be dictated to. Now:
 * <ul>
 * <li>the screen goes off: nothing changes for {@link #REST_AFTER_MS} (a short screen-off loses nothing);</li>
 * <li>then, if no app is recording, the call mode is let go ("resting"); while an app records (a voice message, a call app) it stays, and it is
 * looked at again every {@link #RECHECK_MS}; when Android cannot say whether something records, it counts as recording (the switch keeps doing
 * what it always did);</li>
 * <li>while resting, nothing asks for the call mode: not a retry, not a headset that just connected, not the headset letting go of the call mode
 * (that is the rest itself);</li>
 * <li>the screen comes on: the rest ends and the call mode is asked for at once (it takes Android a second or two).</li>
 * </ul>
 */
final class HeadsetMicRules {
    private HeadsetMicRules() {}

    /** How long the tablet's screen must have been off before the call mode is let go. */
    static final long REST_AFTER_MS = 2 * 60_000L;
    /** With the screen off and an app recording: how often to look again whether it still records. */
    static final long RECHECK_MS = 60_000L;

    /**
     * A look while the screen is off (the first after {@link #REST_AFTER_MS}, then every {@link #RECHECK_MS} while something records).
     *
     * @param screenOn  the tablet's screen is on now (then the look does nothing: the screen-on event has its own step)
     * @param recording an app records now; null when Android could not say
     * @return true to let go of the call mode now
     */
    static boolean restNow(boolean screenOn, Boolean recording) {
        return !screenOn && Boolean.FALSE.equals(recording);
    }

    /** After a look that did not rest: look again (and when), or -1 for no more looks (the screen is on). */
    static long nextLookMs(boolean screenOn, boolean rested) {
        if (screenOn || rested) {
            return -1;
        }
        return RECHECK_MS;
    }

    /**
     * Battery audit 2026-12-21 (B-11a): the same look, but the wait grows while the same recording goes on with the screen off. Every look is a
     * CPU-waking alarm; a recording that lasts all night does not need one every minute. {@code looksSoFar} counts the looks of this dark period
     * that did not rest (0 at the first): 1 minute for the first five, then 3 minutes for five, then 5 minutes. The call mode is let go of at the
     * first look after the recording ended, so it stays up at most that much longer than before; the screen coming on ends it all at once.
     */
    static long nextLookMs(boolean screenOn, boolean rested, int looksSoFar) {
        if (screenOn || rested) {
            return -1;
        }
        return looksSoFar < 5 ? RECHECK_MS : looksSoFar < 10 ? 3 * RECHECK_MS : 5 * RECHECK_MS;
    }

    /** May the call mode be asked for now (the first ask, a retry, a headset that just connected)? Only with the switch on, never while resting. */
    static boolean mayAsk(boolean switchOn, boolean resting) {
        return switchOn && !resting;
    }

    /** Does an event from the headset's side (its call mode dropped, it connected) count? Not while resting: the drop is the rest itself. */
    static boolean headsetEventCounts(boolean resting) {
        return !resting;
    }

    /** The screen came on: does the call mode have to be asked for again (the rest ends)? */
    static boolean askOnScreenOn(boolean switchOn, boolean resting) {
        return switchOn && resting;
    }

    /**
     * Pre-release review R1 (round 55): before Android 11 the system counts {@code startBluetoothSco()} per app and takes the call mode down only
     * when every start has had its stop (AOSP changed this in 2020, bug 150312620). The service used to start again on many events (any
     * Bluetooth device connecting, the headset's own profile, retries, each screen-on) and stop once, so a "rest" could leave the voice link up
     * all night. Now at most one start is ever outstanding.
     *
     * @param outstanding starts not yet stopped
     * @param connected   the last call-mode state Android announced was "connected"
     * @return {@link #SKIP_START} when the call mode is already up from our own start; otherwise how many stops to send before the one start
     */
    static int stopsBeforeStart(int outstanding, boolean connected) {
        if (outstanding > 0 && connected) {
            return SKIP_START;
        }
        return Math.max(0, outstanding);
    }

    /** {@link #stopsBeforeStart}: the call mode is up already, nothing to send. */
    static final int SKIP_START = -1;

    /** How many stops to send when the call mode is let go: every outstanding start, and at least one (a stop on nothing only logs a warning). */
    static int stopsOnRelease(int outstanding) {
        return Math.max(1, outstanding);
    }

    /** The line under the switch while resting. */
    static final String RESTING_WORDS = "resting while the tablet's screen is off; it comes back when the screen comes on";
}
