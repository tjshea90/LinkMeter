package com.tj.linkmeter;

/** Tests ScreenPace, the rule for when the Screen tab rests. Not part of the app. */
public final class ScreenPaceTest {
    private static int checks;
    private static int fails;

    private ScreenPaceTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    private static final long MIN = 60 * 1000L;
    private static final long NOW = 100 * 60 * MIN; // an arbitrary clock

    /** The same rule, written the other way round, to compare with. */
    private static boolean oracle(boolean phoneOn, long sinceOff, long sinceActivity) {
        long quiet = Math.min(sinceOff, sinceActivity); // time since the later of the two
        boolean untouched = sinceActivity >= 30 * MIN;
        boolean offLong = !phoneOn && quiet >= 2 * MIN;
        return untouched || offLong;
    }

    /** The pictures mode's wait, worked out the other way round (round 55, T3). */
    private static long pictureOracle(boolean got, boolean off, boolean resting, long gap, long took) {
        if (!got) {
            if (off) {
                return resting ? 15000 : 3000;
            }
            return resting ? 15000 : 2000;
        }
        long left = gap - took;
        return left < 40 ? 40 : left;
    }

    private static void pictures() {
        long[] gaps = {0, 100, 200, 333, 500, 1000};
        long[] took = {0, 20, 40, 99, 100, 101, 400, 2000};
        boolean[] tf = {false, true};
        for (boolean got : tf) {
            for (boolean off : tf) {
                for (boolean rest : tf) {
                    for (long g : gaps) {
                        for (long t : took) {
                            eq(pictureOracle(got, off, rest, g, t), ScreenPace.pictureWaitMs(got, off, rest, g, t),
                                    "pictureWaitMs got=" + got + " off=" + off + " resting=" + rest + " gap=" + g + " took=" + t);
                        }
                    }
                }
            }
        }
        // the cases the review names
        eq(3000L, ScreenPace.pictureWaitMs(false, true, false, 200, 30), "the phone's screen is off, somebody is at the tab: every 3 s (was 1.2 s)");
        eq(15000L, ScreenPace.pictureWaitMs(false, true, true, 200, 30), "the phone's screen is off and the tab rests: every 15 s (was 1.2 s for as long as it was open)");
        eq(2000L, ScreenPace.pictureWaitMs(false, false, false, 200, 30), "no picture for another reason, somebody is here: 2 s as before");
        eq(15000L, ScreenPace.pictureWaitMs(false, false, true, 200, 30), "no picture for another reason, at rest: the resting pace");
        eq(170L, ScreenPace.pictureWaitMs(true, false, false, 200, 30), "a picture came: the chosen rate less what it took");
        eq(40L, ScreenPace.pictureWaitMs(true, false, true, 0, 30), "as fast as they come: at least 40 ms between two, resting or not (the phone's screen is on)");
        yes(ScreenPace.pictureWaitMs(false, true, false, 0, 0) >= ScreenPace.pollMs(false), "a phone that is off is never asked for pictures faster than the tab asks about its screen");
        yes(ScreenPace.pictureWaitMs(false, true, true, 0, 0) >= ScreenPace.pollMs(true), "...also at rest");
        runApp();
    }

    /** Run app and the tablet's screen (round 55, T6), worked out the other way round. */
    private static void runApp() {
        eq(30000L, ScreenPace.RUN_AWAY_MS, "Run app pauses half a minute after the tablet's screen went elsewhere, as before");
        boolean[] tf = {false, true};
        for (boolean on : tf) {
            for (boolean focused : tf) {
                for (boolean paused : tf) {
                    int want = paused ? ScreenPace.RUN_NOTHING : !on ? ScreenPace.RUN_PAUSE_LATER : focused ? ScreenPace.RUN_STAY : ScreenPace.RUN_NOTHING;
                    eq(want, ScreenPace.runScreenStep(on, focused, paused), "runScreenStep screenOn=" + on + " focused=" + focused + " paused=" + paused);
                }
            }
        }
        eq(ScreenPace.RUN_PAUSE_LATER, ScreenPace.runScreenStep(false, true, false),
                "the screen goes off while Run app still has the focus (no lock screen): the pause comes anyway, half a minute later");
        eq(ScreenPace.RUN_STAY, ScreenPace.runScreenStep(true, true, false), "the screen back within the half minute with the focus: it goes on");
        eq(ScreenPace.RUN_NOTHING, ScreenPace.runScreenStep(true, false, false), "the screen back on the lock screen: the focus coming back calls it off");
        eq(ScreenPace.RUN_NOTHING, ScreenPace.runScreenStep(false, false, true), "already paused: nothing");
        yes(ScreenPace.RUN_NOTHING != ScreenPace.RUN_PAUSE_LATER && ScreenPace.RUN_PAUSE_LATER != ScreenPace.RUN_STAY
                && ScreenPace.RUN_NOTHING != ScreenPace.RUN_STAY, "three different steps");
    }

    public static void main(String[] args) {
        eq(120000L, ScreenPace.PHONE_OFF_MS, "two minutes");
        eq(1800000L, ScreenPace.UNTOUCHED_MS, "half an hour");
        eq(3000L, ScreenPace.pollMs(false), "awake: every 3 s");
        eq(15000L, ScreenPace.pollMs(true), "resting: every 15 s");

        long[] since = {0, 1, MIN, 2 * MIN - 1, 2 * MIN, 2 * MIN + 1, 5 * MIN, 29 * MIN, 30 * MIN - 1, 30 * MIN, 31 * MIN, 600 * MIN};
        for (boolean on : new boolean[] {true, false}) {
            for (long off : since) {
                for (long act : since) {
                    boolean got = ScreenPace.resting(on, NOW, NOW - off, NOW - act);
                    eq(oracle(on, off, act), got, "resting phoneOn=" + on + " offFor=" + off / 1000 + "s activity=" + act / 1000 + "s ago");
                }
            }
        }

        // the cases the brief names
        yes(!ScreenPace.resting(true, NOW, 0, NOW - 29 * MIN), "the phone's screen is on and the tab was touched 29 minutes ago: not resting");
        yes(ScreenPace.resting(true, NOW, 0, NOW - 30 * MIN), "nobody touched the tab for 30 minutes: resting, although the phone's screen is on");
        yes(!ScreenPace.resting(false, NOW, NOW - 119 * 1000L, NOW - 119 * 1000L), "the phone's screen went off 119 s ago: not yet");
        yes(ScreenPace.resting(false, NOW, NOW - 2 * MIN, NOW - 2 * MIN), "the phone's screen went off 2 minutes ago, nobody touched: resting");

        // a touch takes the rest back at once, and the two minutes start again
        long off = NOW - 10 * MIN;
        yes(ScreenPace.resting(false, NOW, off, NOW - 10 * MIN), "setup: phone off for ten minutes, no touch: resting");
        yes(!ScreenPace.resting(false, NOW, off, NOW), "a touch ends the rest at once");
        yes(!ScreenPace.resting(false, NOW + 119 * 1000L, off, NOW), "...and for 119 more seconds");
        yes(ScreenPace.resting(false, NOW + 2 * MIN, off, NOW), "...then the phone's screen has been off long enough again");

        // the phone's screen coming on takes the rest back (the glue counts it as activity)
        yes(ScreenPace.resting(true, NOW, 0, NOW - 40 * MIN), "setup: untouched for 40 minutes: resting");
        yes(!ScreenPace.resting(true, NOW, 0, NOW), "the phone's screen came on: not resting");

        // a tab touched every 29 minutes is never at rest while the phone's screen is on
        boolean ever = false;
        for (long t = 0; t < 600 * MIN; t += MIN) {
            ever |= ScreenPace.resting(true, NOW + t, 0, NOW + t - (t % (29 * MIN)));
        }
        yes(!ever, "touched every 29 minutes with the phone on: never resting");

        // v0.2.352: a phone that is not heard from (out of range, hotspot off)
        long s = 1000L;
        yes(!ScreenPace.resting(true, NOW, 0, NOW - 5 * MIN, NOW - 119 * s), "silent for 119 s: not yet");
        yes(ScreenPace.resting(true, NOW, 0, NOW - 5 * MIN, NOW - 2 * MIN), "silent for two minutes, nobody touched the tab: resting");
        yes(!ScreenPace.resting(true, NOW, 0, NOW - 10 * s, NOW - 10 * MIN), "silent for ten minutes, touched 10 s ago: not resting");
        yes(ScreenPace.resting(true, NOW + 110 * s, 0, NOW - 10 * s, NOW - 10 * MIN), "...and two minutes after that touch: resting");
        for (boolean on : new boolean[] {true, false}) {
            for (long o : since) {
                for (long a : since) {
                    eq(oracle(on, o, a), ScreenPace.resting(on, NOW, NOW - o, NOW - a, 0), "a phone that answers: as before, on=" + on + " " + o + " " + a);
                }
            }
        }

        // what rests: the hold-awake
        for (int m = 0; m < 8; m++) {
            boolean shown = (m & 1) != 0;
            boolean option = (m & 2) != 0;
            boolean resting = (m & 4) != 0;
            eq(shown && option && !resting, ScreenPace.holdAwake(shown, option, resting), "holdAwake shown=" + shown + " option=" + option + " resting=" + resting);
        }
        yes(!ScreenPace.holdAwake(true, true, true), "a resting tab lets the tablet sleep");
        yes(ScreenPace.holdAwake(true, true, false), "a tab in use keeps it awake");
        yes(!ScreenPace.holdAwake(false, true, false), "a tab that is not shown never holds the tablet awake");
        yes(!ScreenPace.holdAwake(true, false, false), "the option off: never");

        pictures();

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
