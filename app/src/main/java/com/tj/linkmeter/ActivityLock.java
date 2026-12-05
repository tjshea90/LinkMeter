package com.tj.linkmeter;

import javax.crypto.SecretKey;

/**
 * No Android in here (tested in tools/test/ActivityLockTest.java). When the Activity Log's screen must ask for its own password
 * again: the first time, and again after it was left for longer than a short while, so that a glance at another tab does not ask
 * every time. Unlike {@link TextsLock} this never looks at the device's own screen lock: the Activity Log has its own separate
 * password, made for this feature alone (docs/plan/progress/network-activity-log.md).
 *
 * <p>Also holds the log key for exactly that same short while (never longer): deriving it is deliberately slow (PBKDF2), so a
 * toggle flipped off then back on within the grace window should not have to pay that cost or ask again. This is UNRELATED to how
 * long {@link ActivityVpn} itself keeps the key resident once actually running (for as long as the engine runs, independent of
 * this grace window) — see {@link ActivityVpn}'s own class comment for why those two lifetimes must not be tied together.
 */
final class ActivityLock {
    /** How long the screen may be away before it asks again. */
    static final long GRACE_MS = 2 * 60_000L;

    private long unlockedAt;
    private long leftAt;
    private SecretKey residentKey;

    /** Must the user type the password before the log (or the master switch) can be used? Call when the screen is about to show. */
    synchronized boolean needsUnlock(long now) {
        if (unlockedAt > 0 && (leftAt == 0 || now - leftAt <= GRACE_MS)) {
            leftAt = 0; // back within the short while: still unlocked
            return false;
        }
        unlockedAt = 0;
        leftAt = 0;
        residentKey = null;
        return true;
    }

    /** The user typed the right password; {@code key} is the log key it unwrapped (kept only for the grace window above, not
     * stored anywhere, never the password itself). */
    synchronized void unlocked(long now, SecretKey key) {
        unlockedAt = now;
        leftAt = 0;
        residentKey = key;
    }

    /** The log key from the most recent {@link #unlocked}, while still within the grace window ({@link #needsUnlock} false); null
     * once it has expired or nothing has been unlocked yet. */
    synchronized SecretKey residentKey() {
        return residentKey;
    }

    /** The screen left (another tab or screen, or the app went to the background). */
    synchronized void left(long now) {
        if (unlockedAt > 0 && leftAt == 0) {
            leftAt = now;
        }
    }

    /** Locks again at once (e.g. the feature was just switched off, or the password was just changed or erased). */
    synchronized void relock() {
        unlockedAt = 0;
        leftAt = 0;
        residentKey = null;
    }
}
