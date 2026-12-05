package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/ActivityLockTest.java). When the Activity Log's screen must ask for its own password
 * again: the first time, and again after it was left for longer than a short while, so that a glance at another tab does not ask
 * every time. Unlike {@link TextsLock} this never looks at the device's own screen lock: the Activity Log has its own separate
 * password, made for this feature alone (docs/plan/progress/network-activity-log.md).
 */
final class ActivityLock {
    /** How long the screen may be away before it asks again. */
    static final long GRACE_MS = 2 * 60_000L;

    private long unlockedAt;
    private long leftAt;

    /** Must the user type the password before the log (or the master switch) can be used? Call when the screen is about to show. */
    synchronized boolean needsUnlock(long now) {
        if (unlockedAt > 0 && (leftAt == 0 || now - leftAt <= GRACE_MS)) {
            leftAt = 0; // back within the short while: still unlocked
            return false;
        }
        unlockedAt = 0;
        leftAt = 0;
        return true;
    }

    /** The user typed the right password. */
    synchronized void unlocked(long now) {
        unlockedAt = now;
        leftAt = 0;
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
    }
}
