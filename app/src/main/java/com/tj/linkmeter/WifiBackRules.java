package com.tj.linkmeter;

/**
 * Pure (no Android; tested in tools/test/WifiBackRulesTest.java). Round 55 (docs/POWER_REVIEW_R55_TABLET.md, T4): what the tablet does when it
 * joins a Wi-Fi network while a screen waits for the phone ({@link WifiBack}).
 *
 * <p>The waits after a phone that cannot be reached are long on purpose (each try wakes the tablet, and over Bluetooth the phone too): Home asks
 * every minute after ten misses and STOPS after five minutes of asking over Bluetooth ({@link PollPace}); the calls' listener waits up to two
 * minutes, the texts' watches up to one. So when the phone's hotspot came back, the tablet joined it at once and the screens still showed "Not
 * connected" for up to two minutes, and Home, stopped, for good (until Ask again). Now the tablet joining a Wi-Fi network ends those waits:
 * Home takes one look over the hotspot ONLY (never Bluetooth: the stop exists so that a phone on Standby is not woken) and goes on as usual if
 * the phone answers there; the listeners end their wait and ask again. Nothing more is asked when the network is not the phone's (a home
 * Wi-Fi): Home's look fails without a word, a stopped Home stays stopped.
 */
final class WifiBackRules {
    private WifiBackRules() {}

    /**
     * How long after the network appeared the waiters are told: Android says "available" as the link comes up, and the address of the phone
     * (the network's gateway) is read a moment later. Several networks or changes within this time make one telling.
     */
    static final long SETTLE_MS = 800;

    /**
     * Is a network that Android reports news? A network that was already there when the listening began (Android reports every one of those
     * straight after the listening is registered) is not: only one that joined afterwards. Android gives every new connection a new handle, so a
     * hotspot that went and came back is always news.
     */
    static boolean news(long handle, long[] atStart) {
        if (atStart != null) {
            for (long h : atStart) {
                if (h == handle) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Home: is the tablet joining a Wi-Fi network a reason for one look at the phone over the hotspot? Only while Home polls, and only when the
     * last look was not already an answer over the hotspot (a phone it already reaches there needs nothing: the next poll comes in seconds).
     *
     * @param polling           Home is on screen and asking
     * @param misses            looks in a row that got no status
     * @param stopped           Home stopped asking by itself ({@link PollPace#STOP})
     * @param lastOverHotspot   the last look was answered over the hotspot
     */
    static boolean homeLooks(boolean polling, int misses, boolean stopped, boolean lastOverHotspot) {
        return polling && (misses > 0 || stopped || !lastOverHotspot);
    }

    /**
     * The calls' listener and the texts' watches: does the tablet joining a Wi-Fi network end the wait they are in? Only a wait after a failure
     * (the back-off). A request that is open at the phone and waits for news is left alone.
     */
    static boolean endsBackoff(int failuresInARow) {
        return failuresInARow > 0;
    }
    /**
     * Pre-release review R4 (round 55): the Wi-Fi news is a single nudge, and a nudge can come while a request is on its way, or the first look
     * after it can fail (the link is still settling): then the full back-off (up to two minutes) came back. A loop keeps one of these: every
     * nudge (a counter the listener raises) gives the next {@link #QUICK_TRIES} failures a short wait, and a nudge that came while the loop was
     * busy is not lost. Used by one loop thread only.
     */
    static final class Kick {
        /** Failures after a nudge that wait only {@link #QUICK_MS}. */
        static final int QUICK_TRIES = 2;
        static final long QUICK_MS = 2000;
        private int seen;
        private int quick;

        /** The wait after a failure: the loop's own back-off, or a short one while the last nudge's quick tries last. */
        long waitAfterFailure(int kicksNow, long fullWait) {
            if (kicksNow != seen) {
                seen = kicksNow;
                quick = QUICK_TRIES;
            }
            if (quick > 0) {
                quick--;
                return Math.min(fullWait, QUICK_MS);
            }
            return fullWait;
        }

        /** Should the loop wait at all? Not when a nudge came after {@link #waitAfterFailure} looked (checked under the wait's monitor). */
        boolean mayWait(int kicksNow) {
            return kicksNow == seen;
        }

        /** The phone answered: the quick tries end, and the nudges until now are spent. */
        void heard(int kicksNow) {
            seen = kicksNow;
            quick = 0;
        }
    }
}
