package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/WakeTailTest.java). How long the phone's CPU is kept awake after the last byte Fast Wi-Fi
 * relayed ({@link FastRelayCore} tells the Android side when to let go).
 *
 * The tail used to be a flat 30 seconds. A tablet that is only idling (screen off, apps keeping their connections alive with a few
 * hundred bytes every half minute) therefore kept the phone's processor awake for ever: every little burst bought another 30 seconds.
 * That is the largest avoidable drain of Fast Wi-Fi. Now the tail depends on what the burst was:
 *
 * - a burst that moved {@link #REAL_USE_BYTES} or more (a page, a video, a download, a call: somebody is using the tablet) keeps the
 *   full {@link #LONG_MS}, exactly as before, so nothing a person does is slower;
 * - a burst of less (keep-alives, a push check, a name lookup) is over {@link #SHORT_MS} after its last byte. The next little packet
 *   wakes the phone the way any message wakes a sleeping phone, which is what Android's own push connections rely on.
 *
 * A burst is the stretch of traffic from the first byte after a quiet period to the last byte before the next one. A thin stream that
 * goes on for a while (a voice call, typing over a remote shell) adds up to the threshold after a few seconds and gets the full tail.
 */
final class WakeTail {
    private WakeTail() {}

    /** The tail after a burst that was real use. */
    static final long LONG_MS = 30_000L;
    /** The tail after a burst of keep-alive size: long enough for the answer to come back, short enough that chatter cannot hold the phone awake. */
    static final long SHORT_MS = 8_000L;
    /** Bytes (both directions) in one burst from which it counts as real use. */
    static final long REAL_USE_BYTES = 48L * 1024;

    /** The quiet time after which the wake lock is let go, given what the burst moved so far. */
    static long quietMs(long burstBytes) {
        return burstBytes >= REAL_USE_BYTES ? LONG_MS : SHORT_MS;
    }
}
