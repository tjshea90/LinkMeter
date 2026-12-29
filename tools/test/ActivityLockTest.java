package com.tj.linkmeter;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Tests ActivityLock (docs/plan/progress/network-activity-log.md): asks for the password the first time, not again within the
 * grace window after leaving the screen, asks again once the grace window has passed, relock() always asks at once, and the log
 * key it caches for that same grace window (so a quick toggle-off/toggle-on does not pay PBKDF2 twice or ask again) disappears
 * exactly when the window does, never later. Not part of the app.
 */
public final class ActivityLockTest {
    private static int checks;
    private static int fails;
    private static final SecretKey KEY_A = new SecretKeySpec(new byte[16], "AES");
    private static final SecretKey KEY_B = new SecretKeySpec(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16}, "AES");

    private ActivityLockTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        long t = 1_000_000L;
        ActivityLock lock = new ActivityLock();
        yes(lock.needsUnlock(t), "the very first time, it asks");
        yes(lock.residentKey() == null, "and holds no key before anything unlocked it");

        lock.unlocked(t, KEY_A);
        yes(!lock.needsUnlock(t), "right after unlocking, it does not ask again");
        yes(!lock.needsUnlock(t + 1), "nor a moment later, still on the same screen");
        yes(lock.residentKey() == KEY_A, "the key just unwrapped is cached while still unlocked");

        // a SEPARATE lock, so this leaving episode is not disturbed by the checks already made above
        ActivityLock afterGrace = new ActivityLock();
        afterGrace.unlocked(t, KEY_A);
        afterGrace.left(t); // left once, at t; nothing touches this lock again until the checks below
        yes(afterGrace.residentKey() == KEY_A, "the key is still cached right up to the grace window's edge");
        yes(afterGrace.needsUnlock(t + ActivityLock.GRACE_MS + 1), "past the grace window after leaving once, it asks again");
        yes(afterGrace.residentKey() == null, "and the cached key is gone the moment it has to ask again, not kept around");
        // once it asked (and so relocked itself), the very next call also asks: nothing was granted by asking
        yes(afterGrace.needsUnlock(t + ActivityLock.GRACE_MS + 2), "still locked on the very next call, since nothing unlocked it");

        lock.unlocked(t + 2_000_000L, KEY_B);
        lock.relock();
        yes(lock.needsUnlock(t + 2_000_000L), "relock() always asks again at once, even with no time passed");
        yes(lock.residentKey() == null, "relock() drops the cached key too (a password change/erase must not leave it behind)");

        // leaving and coming back without ever being away past the grace window, repeatedly, never asks again
        lock.unlocked(t + 3_000_000L, KEY_A);
        long now = t + 3_000_000L;
        for (int i = 0; i < 20; i++) {
            lock.left(now);
            now += ActivityLock.GRACE_MS - 1; // just under the window, every time
            yes(!lock.needsUnlock(now), "repeated short glances away never ask again (round " + i + ")");
            yes(lock.residentKey() == KEY_A, "and the same key stays cached the whole time (round " + i + ")");
        }

        // round 75 (F7): the screen goes dark on the open log: left is told twice (the tab, then the app), three minutes pass, it asks again
        ActivityLock dark = new ActivityLock();
        dark.unlocked(t, KEY_A);
        dark.left(t + 10_000L);
        dark.left(t + 100_000L);
        yes(dark.needsUnlock(t + 10_000L + 3 * 60_000L), "left for three minutes: asks, counted from the first time it was told");

        // a password change / erase should relock immediately via relock(), tested above; also check that leaving before
        // ever unlocking (should not happen in practice, but must not crash or silently "unlock") still asks
        ActivityLock neverUnlocked = new ActivityLock();
        neverUnlocked.left(t);
        yes(neverUnlocked.needsUnlock(t + 1), "leaving a screen that was never unlocked still asks");
        yes(neverUnlocked.residentKey() == null, "and never had a key to cache in the first place");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
