package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/ReadAgainTest.java). Round 55 (Tj: "review the entire apps for speed and battery efficiency"):
 * when the phone reads again something that hardly ever changes but is asked for at every status (every 5 s while the tablet's Home tab
 * is open).
 *
 * The install log: written only while the tablet updates the phone's app (Updater.install), and that install restarts the app when it
 * works. It was read from shared storage at every status, for as long as the phone kept the file (from the first update made from the
 * tablet on: always). Now it is read at most once a minute, and at once after an install that did not restart the app (Updater forgets
 * its copy then), so a failed update is still shown at the next status.
 */
final class ReadAgain {
    private ReadAgain() {}

    /** "Never read": the next look reads. */
    static final long NEVER = Long.MIN_VALUE;
    /** The install log is read again at most this often. */
    static final long INSTALL_LOG_MS = 60_000L;

    /**
     * Read again now? True when it was never read, or the copy is everyMs old or older. A copy from the future (a clock that cannot go
     * back did) is read again too: when in doubt, read.
     *
     * @param now and readAt on the same clock that never goes back (SystemClock.elapsedRealtime on the phone)
     */
    static boolean due(long now, long readAt, long everyMs) {
        if (readAt == NEVER) {
            return true;
        }
        long age = now - readAt;
        return age < 0 || age >= everyMs;
    }
}
