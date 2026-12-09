package com.tj.linkmeter;

/**
 * Tests GuardRules: the phone lets go of a stream, its wake lock and its screen setting when the tablet is gone. Not part of the app.
 * The simulation walks a clock forward tick by tick with a tablet that is there and then vanishes, exactly as StreamGuard's watcher does.
 */
public final class GuardRulesTest {
    private static int checks;
    private static int fails;

    private GuardRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what);
            }
        }
    }

    public static void main(String[] a) {
        // the numbers themselves: a lease must outlive a late tick, and a silent minute is not "gone"
        yes(GuardRules.LOCK_MS >= 3 * GuardRules.TICK_MS, "a wake lock lease survives two late looks of the watcher");
        yes(GuardRules.LEASE_MS >= 3 * 60_000L, "the tablet's once-a-minute sign of life must be missed three times before it counts as gone");
        yes(GuardRules.LEASE_MS <= 10 * 60_000L, "gone within ten minutes at the latest");

        // one look
        yes(GuardRules.tick(0, 0) == GuardRules.Do.END, "no stream: the watcher ends");
        yes(GuardRules.tick(0, 99_999_999L) == GuardRules.Do.END, "no stream, silent tablet: the watcher still just ends");
        yes(GuardRules.tick(-1, 0) == GuardRules.Do.END, "a count below zero is no stream");
        yes(GuardRules.tick(1, 0) == GuardRules.Do.RENEW, "a stream and a tablet just heard: renew");
        yes(GuardRules.tick(3, GuardRules.LEASE_MS) == GuardRules.Do.RENEW, "exactly the lease is still there");
        yes(GuardRules.tick(3, GuardRules.LEASE_MS + 1) == GuardRules.Do.CLOSE_ALL, "one millisecond past the lease: close everything");
        yes(GuardRules.tick(1, Long.MAX_VALUE) == GuardRules.Do.CLOSE_ALL, "a huge silence closes");

        // the display states: only a display Android has on may have its panel switched on
        yes(GuardRules.panelMayBeSwitchedOn(2), "display on: switch the panel on");
        yes(GuardRules.panelMayBeSwitchedOn(6), "display on (suspended): switch the panel on");
        yes(GuardRules.panelMayBeSwitchedOn(5), "VR: switch the panel on");
        yes(GuardRules.panelMayBeSwitchedOn(0), "unknown: the old behaviour, switch the panel on");
        yes(!GuardRules.panelMayBeSwitchedOn(1), "display off: a sleeping phone is not lit");
        yes(!GuardRules.panelMayBeSwitchedOn(3), "doze: not lit");
        yes(!GuardRules.panelMayBeSwitchedOn(4), "doze suspended: not lit");

        // the simulation: a wake lock lease renewed by the watcher while the tablet is heard
        for (long vanishAt = 0; vanishAt <= 30 * 60_000L; vanishAt += 7_000L) {
            long now = 0;
            long lastHeard = 0;
            long lockUntil = GuardRules.LOCK_MS; // taken at 0 for one lease
            boolean closed = false;
            long closedAt = -1;
            boolean lapsedWhilePresent = false;
            while (now < vanishAt + 60 * 60_000L && !closed) {
                now += GuardRules.TICK_MS;
                if (now <= vanishAt) {
                    lastHeard = now; // the tablet is asking things at least as often as the watcher looks
                }
                GuardRules.Do d = GuardRules.tick(1, now - lastHeard);
                if (d == GuardRules.Do.RENEW) {
                    lockUntil = now + GuardRules.LOCK_MS;
                } else if (d == GuardRules.Do.CLOSE_ALL) {
                    closed = true;
                    closedAt = now;
                }
                if (now <= vanishAt && lockUntil < now) {
                    lapsedWhilePresent = true;
                }
            }
            yes(closed, "a tablet that vanished at " + vanishAt + " ms ends the streams");
            yes(!lapsedWhilePresent, "the lease never lapses while the tablet is there (vanish at " + vanishAt + ")");
            yes(closedAt <= vanishAt + GuardRules.LEASE_MS + 2 * GuardRules.TICK_MS, "closed in time (vanish at " + vanishAt + ", closed at " + closedAt + ")");
            // and the lock: the last RENEW is the last look before the close, so the lease ends one lease after that even if the release
            // that comes with the close never happened (a watcher that died): never more than LEASE + a look + one lease after the vanishing
            yes(lockUntil <= vanishAt + GuardRules.LEASE_MS + GuardRules.TICK_MS + GuardRules.LOCK_MS, "the lease lapses by itself (vanish at " + vanishAt + ")");
        }

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
