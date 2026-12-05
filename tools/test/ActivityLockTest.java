package com.tj.linkmeter;

/**
 * Tests ActivityLock (docs/plan/progress/network-activity-log.md): asks for the password the first time, not again within the
 * grace window after leaving the screen, asks again once the grace window has passed, and relock() always asks at once. Not
 * part of the app.
 */
public final class ActivityLockTest {
    private static int checks;
    private static int fails;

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

        lock.unlocked(t);
        yes(!lock.needsUnlock(t), "right after unlocking, it does not ask again");
        yes(!lock.needsUnlock(t + 1), "nor a moment later, still on the same screen");

        // a SEPARATE lock, so this leaving episode is not disturbed by the checks already made above
        ActivityLock afterGrace = new ActivityLock();
        afterGrace.unlocked(t);
        afterGrace.left(t); // left once, at t; nothing touches this lock again until the checks below
        yes(afterGrace.needsUnlock(t + ActivityLock.GRACE_MS + 1), "past the grace window after leaving once, it asks again");
        // once it asked (and so relocked itself), the very next call also asks: nothing was granted by asking
        yes(afterGrace.needsUnlock(t + ActivityLock.GRACE_MS + 2), "still locked on the very next call, since nothing unlocked it");

        lock.unlocked(t + 2_000_000L);
        lock.relock();
        yes(lock.needsUnlock(t + 2_000_000L), "relock() always asks again at once, even with no time passed");

        // leaving and coming back without ever being away past the grace window, repeatedly, never asks again
        lock.unlocked(t + 3_000_000L);
        long now = t + 3_000_000L;
        for (int i = 0; i < 20; i++) {
            lock.left(now);
            now += ActivityLock.GRACE_MS - 1; // just under the window, every time
            yes(!lock.needsUnlock(now), "repeated short glances away never ask again (round " + i + ")");
        }

        // a password change / erase should relock immediately via relock(), tested above; also check that leaving before
        // ever unlocking (should not happen in practice, but must not crash or silently "unlock") still asks
        ActivityLock neverUnlocked = new ActivityLock();
        neverUnlocked.left(t);
        yes(neverUnlocked.needsUnlock(t + 1), "leaving a screen that was never unlocked still asks");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
