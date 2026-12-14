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

    /** Round 36: the screen stops after a cut; the encoder's first repeat (0.1 s after the last write) brings the choice back and one keyframe. */
    private static void stills() {
        // a cut (three slow writes), then the scroll stops: pictures every 33 ms, then a repeat after a 100 ms wait
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        yes(g.target() == 2_550_000, "three slow writes cut once (" + g.target() + ")");
        t += 33;
        yes(g.onPicture(t, 12000, 3, 20) == -1, "an ordinary moving picture changes nothing");
        t += 100;
        yes(g.onPicture(t, 600, 2, 98) == 3_000_000, "the first repeat of a still screen brings the choice back");
        yes(g.takeKeyframe(t), "and asks for one keyframe (the next repeat is clean at the full rate)");
        t += 100;
        yes(g.onPicture(t, 600, 2, 99) == -1 && !g.takeKeyframe(t), "the next repeats ask for nothing more");
        yes(g.summary().contains("1 times back to the choice"), "the Probe counts it: " + g.summary());

        // at the choice already: a stop asks for nothing
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int i = 0; i < 30; i++) {
            t += 33;
            g.onPicture(t, 12000, 3, 20);
        }
        t += 100;
        yes(g.onPicture(t, 600, 2, 100) == -1 && !g.takeKeyframe(t), "a stop at the choice changes nothing");

        // a frame cap under 15 fps: pictures 0.1 s apart are movement, not a still screen
        g = new BitrateGovernor(3_000_000, false);
        t = 10_000;
        for (int i = 0; i < 3; i++) {
            t += 100;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 100;
        yes(g.onPicture(t, 12000, 3, 97) == -1 && g.target() == 2_550_000, "10 fps: a 0.1 s gap is not a stop");

        // a long wait (the screen was still for seconds, now it moves) is not a repeat: no jump to the choice at the start of movement
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 3000;
        g.onPicture(t, 12000, 3, 3000);
        yes(!g.takeKeyframe(t) && g.summary().contains("0 times back to the choice"),
                "movement after a long still is not a stop (only the ordinary calm raise): " + g.summary());

        // the stop is honoured once per still period, again after movement
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int round = 0; round < 2; round++) {
            t += 1600; // past the cut cooldown, short of the 2 s calm raise
            for (int i = 0; i < 3; i++) {
                t += 33;
                g.onPicture(t, 12000, 150, 0);
            }
            t += 33;
            g.onPicture(t, 12000, 3, 20);
            t += 100;
            g.onPicture(t, 600, 2, 100);
        }
        yes(g.summary().contains("2 times back to the choice"), "two stops, two returns: " + g.summary());
    }

    /**
     * Round 37: a keyframe asked for by SettleKeyframe (the screen settled after change) at the full rate is the clean picture an owed
     * one wanted: the governor does not ask for a second one later. At a cut rate it changes nothing.
     */
    private static void settleKeyframes() {
        // a first stop after a cut: the governor asks for its keyframe itself
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 100;
        g.onPicture(t, 600, 2, 100);
        yes(g.takeKeyframe(t), "first stop after a cut: the governor's own keyframe");
        // three seconds later another cut and stop: owed, but held back by the 8 s gap
        t += 3000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 100;
        g.onPicture(t, 600, 2, 100);
        yes(g.target() == 3_000_000 && !g.takeKeyframe(t), "second stop: back at the choice, the owed keyframe waits for the gap");
        BitrateGovernor same = copyOfScenario();
        // the settle rule asks for one at the full rate a moment later: nothing is owed any more
        g.keyframeAskedElsewhere(t + 100);
        yes(!g.takeKeyframe(t + 9000) && !g.takeKeyframe(t + 20000), "a keyframe asked elsewhere at the choice: no second one later");
        yes(same.takeKeyframe(t + 9000), "without it the owed keyframe would have come after the gap (control)");

        // at a cut rate a keyframe asked elsewhere does not settle the debt: the owed one still comes after the gap
        g = copyOfScenario(); // owes a keyframe, held back by the gap
        t = 10_000 + 3 * 33 + 100 + 3000 + 3 * 33 + 100;
        t += 1600; // past the cut cooldown
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        yes(g.target() < 2_700_000, "cut again while the keyframe is owed (" + g.target() + ")");
        g.keyframeAskedElsewhere(t);
        yes(g.takeKeyframe(t + 9000), "asked elsewhere at a cut rate: the owed keyframe still comes after the gap");
    }

    /** The second-stop scenario of settleKeyframes, without the keyframe asked elsewhere (the control). */
    private static BitrateGovernor copyOfScenario() {
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 100;
        g.onPicture(t, 600, 2, 100);
        g.takeKeyframe(t);
        t += 3000;
        for (int i = 0; i < 3; i++) {
            t += 33;
            g.onPicture(t, 12000, 150, 0);
        }
        t += 100;
        g.onPicture(t, 600, 2, 100);
        g.takeKeyframe(t);
        return g;
    }

    /** A trouble spell takes the rate low; when it climbs back, ONE keyframe is asked for (blur that stays after the link recovers). */
    private static void keyframes() {
        // a good link never asks
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        boolean asked = false;
        for (int i = 0; i < 3000; i++) {
            t += 33;
            g.onPicture(t, 12000, 4);
            asked |= g.takeKeyframe(t);
        }
        yes(!asked, "a good link never asks for a keyframe");

        // a spell of trouble (every picture slow for 6 s), then calm
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        int asks = 0;
        long askedAt = -1;
        for (int i = 0; i < 180; i++) { // 6 s of slow writes
            t += 33;
            g.onPicture(t, 12000, 150);
            if (g.takeKeyframe(t)) {
                asks++;
            }
        }
        yes(g.target() < 2_100_000, "the spell took the rate under 70% of the choice (" + g.target() + ")");
        yes(asks == 0, "no keyframe while it is still down");
        for (int i = 0; i < 1200 && g.target() < 3_000_000; i++) { // calm
            t += 33;
            g.onPicture(t, 12000, 4);
            if (g.takeKeyframe(t)) {
                asks++;
                askedAt = t;
            }
        }
        yes(g.target() == 3_000_000, "calm brings it back to the choice");
        for (int i = 0; i < 300; i++) { // and a long calm after that
            t += 33;
            g.onPicture(t, 12000, 4);
            if (g.takeKeyframe(t)) {
                asks++;
            }
        }
        yes(asks == 1 && askedAt > 0, "exactly one keyframe is asked for after the recovery (" + asks + ")");
        yes(g.summary().contains("3000 kbit/s chosen") && g.summary().contains("1 keyframes asked for") && g.summary().contains("cuts")
                && g.summary().contains("raises"), "the summary says what happened: " + g.summary());

        // a small dip (never under 70%) does not ask: parts of the picture were hardly worse
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        g.onPicture(t, 12000, 600); // one stall: 2550 kbit/s (85%)
        asks = 0;
        for (int i = 0; i < 600; i++) {
            t += 33;
            g.onPicture(t, 12000, 4);
            if (g.takeKeyframe(t)) {
                asks++;
            }
        }
        yes(g.target() == 3_000_000 && asks == 0, "a dip to 85% and back asks for nothing");

        // two spells close together: at most one keyframe per KEYFRAME_GAP_MS; an owed one waits for the gap, then comes
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        asks = 0;
        long first = -1;
        long second = -1;
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 180; i++) {
                t += 33;
                g.onPicture(t, 12000, 150);
            }
            for (int i = 0; i < 1500; i++) {
                t += 33;
                g.onPicture(t, 12000, 4);
                if (g.takeKeyframe(t)) {
                    asks++;
                    if (first < 0) {
                        first = t;
                    } else {
                        second = t;
                    }
                }
            }
        }
        yes(asks == 2 && second - first >= 8000, "two separate recoveries: two keyframes, never closer than the gap (" + asks + ")");
        // a second trouble spell right after the first recovery: its keyframe is owed sooner than the gap, so it waits for it
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int i = 0; i < 3; i++) { // stalls 1.6 s apart: 2550, 2167, 1842 kbit/s
            g.onPicture(t, 12000, 600);
            t += 1600;
        }
        long k1 = -1;
        long k2 = -1;
        int n = 0;
        boolean again = false;
        for (int i = 0; i < 2000 && k2 < 0; i++) {
            t += 33;
            g.onPicture(t, 12000, 4);
            if (g.takeKeyframe(t)) {
                n++;
                if (k1 < 0) {
                    k1 = t;
                } else {
                    k2 = t;
                }
            }
            if (k1 >= 0 && !again && g.target() >= 2_700_000) { // the first recovery is done: trouble again at once (two stalls: under 70%)
                again = true;
                g.onPicture(t, 12000, 600);
                t += 1600;
                g.onPicture(t, 12000, 600);
                t += 1600;
                g.onPicture(t, 12000, 600);
            }
        }
        yes(k1 > 0 && k2 > 0 && n == 2, "two quick recoveries each ask for a keyframe (" + n + ")");
        yes(k2 - k1 >= 8000, "but never closer than 8 s: " + (k2 - k1) + " ms apart");
        // a recovery that comes right after an earlier keyframe waits for the gap
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int i = 0; i < 180; i++) {
            t += 33;
            g.onPicture(t, 12000, 150);
        }
        for (int i = 0; i < 1200 && g.target() < 3_000_000; i++) {
            t += 33;
            g.onPicture(t, 12000, 4);
        }
        yes(g.takeKeyframe(t), "the owed keyframe is given once the rate is back");
        yes(!g.takeKeyframe(t) && !g.takeKeyframe(t + 100), "and not again");
    }

    /** Round 47: a link a little slower than the video keeps the send queue full; each write is short, but together they fill the time. */
    private static void fullQueue() {
        // 60 fps, 6 KB pictures (3 Mbit/s), each write waits 15 ms for its own picture to leave: 90% of the time waiting, no write "slow"
        BitrateGovernor g = new BitrateGovernor(3_000_000);
        long t = 10_000;
        long firstCut = -1;
        for (int i = 0; i < 200; i++) {
            t += 16;
            long nb = g.onPicture(t, 6000, 15, 1);
            if (nb > 0 && firstCut < 0) {
                firstCut = t - 10_000;
            }
        }
        yes(firstCut > 0 && firstCut <= 1100, "a full queue cuts within about a second (" + firstCut + " ms)");
        yes(g.target() < 3_000_000 && g.busyPct() >= 80, "and keeps cutting while it stays full (" + g.target() + ", busy " + g.busyPct() + "%)");
        yes(g.summary().contains("times the link was full"), "the Probe says so: " + g.summary());

        // the same pictures on a link with room: each write is taken at once (1 ms): nothing changes, ever
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        boolean changed = false;
        for (int i = 0; i < 3000; i++) {
            t += 16;
            changed |= g.onPicture(t, 6000, 1, 1) >= 0;
        }
        yes(!changed && g.target() == 3_000_000 && g.busyPct() < 20, "a link with room keeps the choice (busy " + g.busyPct() + "%)");

        // a third of the time waiting (a link that copes, with ordinary jitter): no cut
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        changed = false;
        for (int i = 0; i < 3000; i++) {
            t += 16;
            changed |= g.onPicture(t, 6000, i % 3 == 0 ? 15 : 0, 1) >= 0;
        }
        yes(!changed, "a third of the time waiting is not a full link");

        // a skip cuts a quarter at once, without waiting for the cooldown, never under the floor
        g = new BitrateGovernor(3_000_000);
        yes(g.onSkip(10_000) == 2_250_000, "a skip cuts a quarter (" + g.target() + ")");
        yes(g.onSkip(10_001) == 1_687_500, "a second skip right after cuts again");
        g.onSkip(10_002);
        g.onSkip(10_003);
        yes(g.target() == 1_000_000 && g.onSkip(10_004) == -1, "never under the floor (" + g.target() + ")");
        yes(g.summary().contains("5 skips"), "skips are counted: " + g.summary());
    }

    public static void main(String[] a) {
        fullQueue();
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
        yes(g.target() == 1_000_000, "the floor is a third of the cap (got " + g.target() + ")");

        // cuts are not made faster than one per 1.5 seconds
        g = new BitrateGovernor(3_000_000);
        int cuts = 0;
        t = 10_000;
        for (int i = 0; i < 90; i++) { // 3 seconds of slow pictures
            t += 33;
            if (g.onPicture(t, 12000, 200) >= 0) {
                cuts++;
            }
        }
        yes(cuts >= 2 && cuts <= 4, "about one cut per 1.5 s (got " + cuts + ")");

        // after a calm spell it climbs back, never above the cap
        for (int i = 0; i < 6000; i++) {
            t += 33;
            g.onPicture(t, 12000, 3);
        }
        yes(g.target() == 3_000_000, "back to the cap after a long calm spell (got " + g.target() + ")");

        // throughput check: a big picture written at a rate under 1.5x the bitrate counts as slow even if it took under 60 ms
        g = new BitrateGovernor(8_000_000);
        g.onPicture(5000, 50000, 50);
        g.onPicture(5100, 50000, 50);
        long n = g.onPicture(5200, 50000, 50); // 8 Mbit/s over 50 ms = 8 Mbit/s: below 12 Mbit/s, three times in a row
        yes(n == 6_800_000, "a big picture carried too slowly lowers the bitrate (got " + n + ")");

        // ordinary jitter (one slow write a second) must not ratchet the picture down: the average stays near the cap
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        long sum = 0;
        int n2 = 0;
        for (int i = 0; i < 9000; i++) { // 5 minutes
            t += 33;
            g.onPicture(t, 12000, i % 30 == 0 ? 150 : 3);
            sum += g.target();
            n2++;
        }
        yes(sum / n2 >= 2_400_000, "jitter does not hold the bitrate down (average " + sum / n2 + ")");

        // one long stall is enough on its own
        g = new BitrateGovernor(3_000_000);
        yes(g.onPicture(10_000, 12000, 600) == 2_550_000, "a stall of over 400 ms cuts at once");

        // heavy trouble (a slow write every third picture) does bring it down
        g = new BitrateGovernor(3_000_000);
        t = 10_000;
        for (int i = 0; i < 300; i++) {
            t += 33;
            g.onPicture(t, 12000, i % 3 == 0 ? 150 : 3);
        }
        yes(g.target() < 3_000_000, "a cluster of slow writes still lowers it");

        // tiny cap is raised to a usable minimum
        g = new BitrateGovernor(100);
        yes(g.target() >= 300_000, "never below 300 kbit/s");

        keyframes();
        stills();
        settleKeyframes();

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
