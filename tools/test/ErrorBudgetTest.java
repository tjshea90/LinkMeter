package com.tj.linkmeter;

/** Checks of ErrorBudget (the Fast Wi-Fi relay's rule for how many failed events it shrugs off before it stops). */
public final class ErrorBudgetTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        // a few failures far apart are never "too many"
        ErrorBudget b = new ErrorBudget(3, 10_000L);
        for (int i = 0; i < 100; i++) {
            yes(b.allow(i * 60_000L), "a failure a minute is shrugged off for ever (" + i + ")");
        }

        // exactly max failures inside the window are allowed, the next one is not
        b = new ErrorBudget(3, 10_000L);
        yes(b.allow(1000), "first");
        yes(b.allow(1001), "second");
        yes(b.allow(1002), "third (= max)");
        yes(!b.allow(1003), "fourth inside the window: too many");
        yes(!b.allow(1004), "and the fifth");

        // after the window the count starts again
        yes(b.allow(1000 + 10_000L), "a failure after the window has ended opens a new one");
        yes(b.allow(11_001), "second of the new window");
        yes(b.allow(11_002), "third of the new window");
        yes(!b.allow(11_003), "fourth of the new window: too many");

        // the window is measured from its first failure, not from the last (a steady trickle cannot keep one window open for ever)
        b = new ErrorBudget(2, 1000L);
        yes(b.allow(0), "t=0");
        yes(b.allow(600), "t=600");
        yes(b.allow(1000), "t=1000: the window of t=0 is over, this opens a new one");
        yes(b.allow(1500), "t=1500: second of the new window");
        yes(!b.allow(1600), "t=1600: third of the new window: too many");

        // a clock that went back is not a reason to count for ever
        b = new ErrorBudget(2, 1000L);
        yes(b.allow(5000), "before the step");
        yes(b.allow(5001), "before the step 2");
        yes(b.allow(10), "the clock went back: a new window");
        yes(b.allow(11), "and its second");
        yes(!b.allow(12), "and its third is too many");

        // max 0: never allowed
        b = new ErrorBudget(0, 1000L);
        yes(!b.allow(0), "max 0: not even one");

        // the relay's numbers: 20 failures in 10 s stop it, 20 in a minute do not
        b = new ErrorBudget(20, 10_000L);
        boolean all = true;
        for (int i = 0; i < 20; i++) {
            all &= b.allow(i * 100L);
        }
        yes(all, "20 failures in 2 s are still allowed");
        yes(!b.allow(2100), "the 21st within 10 s stops the relay");
        b = new ErrorBudget(20, 10_000L);
        all = true;
        for (int i = 0; i < 200; i++) {
            all &= b.allow(i * 3000L);
        }
        yes(all, "a failure every 3 s for ten minutes never stops it");

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
