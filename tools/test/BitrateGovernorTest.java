package com.tj.linkmeter;

/** Tests BitrateGovernor, the phone's rule for the video bitrate on a link of changing speed. Not part of the app. */
public final class BitrateGovernorTest {
    private static int checks;
    private static int fails;

    private BitrateGovernorTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        // a good link never changes anything
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        boolean changed = false;
        for (int i = 0; i < 2000; i++) {
            t += 33;
            changed |= g.onPicture(t, 12000, 4) >= 0;
        }
        yes(!changed && g.target() == 3_000_000, "a good link keeps the chosen bitrate");

        // a slow link lowers it, to the floor but not below
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        long last = g.target();
        for (int i = 0; i < 600; i++) {
            t += 33;
            long n = g.onPicture(t, 12000, 200);
            if (n >= 0) {
                yes(n < last, "each cut lowers it");
                last = n;
            }
        }
        yes(g.target() == 500_000, "the floor is a sixth of the cap (got " + g.target() + ")");

        // cuts are not made faster than once per second
        g = new BitrateGovernor(3_000_000);
        int cuts = 0;
        t = 10_000;
        for (int i = 0; i < 90; i++) { // 3 seconds of slow pictures
            t += 33;
            if (g.onPicture(t, 12000, 200) >= 0) {
                cuts++;
            }
        }
        yes(cuts >= 2 && cuts <= 4, "about one cut a second (got " + cuts + ")");

        // after a calm spell it climbs back, never above the cap
        for (int i = 0; i < 6000; i++) {
            t += 33;
            g.onPicture(t, 12000, 3);
        }
        yes(g.target() == 3_000_000, "back to the cap after a long calm spell (got " + g.target() + ")");

        // throughput check: a big picture written at a rate under 1.5x the bitrate counts as slow even if it took under 60 ms
        g = new BitrateGovernor(8_000_000);
        long n = g.onPicture(5000, 50000, 50); // 8 Mbit/s over 50 ms = 8 Mbit/s: below 12 Mbit/s
        yes(n == 5_600_000, "a big picture carried too slowly lowers the bitrate (got " + n + ")");

        // tiny cap is raised to a usable minimum
        g = new BitrateGovernor(100);
        yes(g.target() >= 300_000, "never below 300 kbit/s");

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
