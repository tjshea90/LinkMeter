package com.tj.linkmeter;

/** How long the Activity Log viewer's "other device" loop rests before its next ask (round 60, F1). No Android in here.
 * A peer whose log is off or locked answers at once (it has no rows to hold for), so without a rest the loop would ask
 * again straight away, hundreds of times a second, for as long as the viewer is open. It rests as long as one held ask
 * would have taken instead. Tested by ActivityPollTest. */
final class ActivityPoll {
    private ActivityPoll() {}

    static final long RETRY_MS = 5000;

    /** Milliseconds to rest: 5 s with no peer or after a failed ask, {@code waitS} after a locked/off answer, 0 after an
     * ordinary answer (the peer itself held that one for up to {@code waitS}). */
    static long sleepAfter(boolean noPeer, boolean failed, boolean locked, int waitS) {
        if (noPeer || failed) {
            return RETRY_MS;
        }
        if (locked) {
            return Math.max(1, waitS) * 1000L;
        }
        return 0;
    }
}
