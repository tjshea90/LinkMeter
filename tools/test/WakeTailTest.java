package com.tj.linkmeter;

/**
 * WakeTail (pure): how long the phone stays awake after Fast Wi-Fi's last relayed byte. Plain Java, no framework:
 * javac -proc:none -d out app/src/main/java/com/tj/linkmeter/WakeTail.java tools/test/WakeTailTest.java && java -cp out com.tj.linkmeter.WakeTailTest
 */
public final class WakeTailTest {
    private static int checks;
    private static int failed;

    private static void eq(String what, long want, long got) {
        checks++;
        if (want != got) {
            failed++;
            System.out.println("FAIL " + what + ": wanted " + want + ", got " + got);
        }
    }

    private static void yes(String what, boolean ok) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** One burst after another, as a tablet makes them: {time of the first byte in ms, bytes of the burst, length of the burst in ms}. */
    private static long heldMs(long[][] bursts, long horizonMs) {
        long held = 0;
        long holdUntil = Long.MIN_VALUE;
        long heldFrom = 0;
        boolean on = false;
        for (long[] b : bursts) {
            long start = b[0];
            long end = b[0] + b[2];
            if (on && start >= holdUntil) { // the lock was let go before this burst began
                held += holdUntil - heldFrom;
                on = false;
            }
            if (!on) {
                heldFrom = start;
                on = true;
            }
            holdUntil = end + WakeTail.quietMs(b[1]);
        }
        if (on) {
            held += Math.min(holdUntil, horizonMs) - heldFrom;
        }
        return held;
    }

    public static void main(String[] args) {
        // the rule at its edges
        eq("nothing relayed: short", WakeTail.SHORT_MS, WakeTail.quietMs(0));
        eq("a keep-alive: short", WakeTail.SHORT_MS, WakeTail.quietMs(300));
        eq("one byte under the threshold: short", WakeTail.SHORT_MS, WakeTail.quietMs(WakeTail.REAL_USE_BYTES - 1));
        eq("exactly the threshold: the full tail", WakeTail.LONG_MS, WakeTail.quietMs(WakeTail.REAL_USE_BYTES));
        eq("a download: the full tail", WakeTail.LONG_MS, WakeTail.quietMs(500L * 1024 * 1024));
        eq("a count that went backwards (a reset) is not real use", WakeTail.SHORT_MS, WakeTail.quietMs(-5));
        yes("the short tail is shorter than the long one", WakeTail.SHORT_MS < WakeTail.LONG_MS);
        yes("the short tail still covers a slow answer (a few seconds)", WakeTail.SHORT_MS >= 5_000L);
        yes("the long tail is what it always was (30 s)", WakeTail.LONG_MS == 30_000L);

        // an hour of an idle tablet: 300 bytes every 25 s. With the old flat 30 s the phone never slept; now most of the hour it does.
        long hour = 3_600_000L;
        int n = (int) (hour / 25_000L);
        long[][] chatter = new long[n][];
        for (int i = 0; i < n; i++) {
            chatter[i] = new long[] {i * 25_000L, 300, 200};
        }
        long idleHeld = heldMs(chatter, hour);
        yes("idle chatter every 25 s: awake under half the hour (was all of it)", idleHeld < hour / 2);
        eq("idle chatter every 25 s: awake 8.2 s of each 25 s", (hour / 25_000L) * 8_200L - 0, idleHeld - 0);

        // chatter every 5 s is still chatter, but the phone cannot sleep between the bursts either way
        long[][] fast = new long[60][];
        for (int i = 0; i < 60; i++) {
            fast[i] = new long[] {i * 5_000L, 300, 200};
        }
        long fastHeld = heldMs(fast, 300_000L + 8_000L);
        yes("chatter every 5 s keeps one unbroken hold", fastHeld >= 300_000L);

        // a page load (200 KB in 3 s) then silence: the full 30 s, as before
        long[][] page = {{0, 200L * 1024, 3_000}};
        eq("a page: awake 3 s + 30 s", 33_000L, heldMs(page, 1_000_000L));

        // a page, 20 s of reading, a click (still inside the tail): one unbroken hold, no gap in which the phone could sleep
        long[][] reading = {{0, 200L * 1024, 3_000}, {23_000, 120L * 1024, 2_000}};
        eq("reading then clicking: one hold of 3 + 20 + 2 + 30 s", 55_000L, heldMs(reading, 1_000_000L));

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed != 0) {
            System.exit(1);
        }
    }
}
