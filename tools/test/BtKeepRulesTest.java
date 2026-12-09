package com.tj.linkmeter;

/**
 * Tests BtKeepRules: when the phone puts its Bluetooth back on. Not part of the app.
 * Single decisions first, then a simulated phone walked through whole days: a person who keeps switching Bluetooth off, a Shizuku that
 * is not running, a Bluetooth that comes back by itself. The numbers that matter for the battery are pinned at the end: however the
 * phone is treated, LinkMeter never switches Bluetooth on more than a handful of times an hour.
 */
public final class BtKeepRulesTest {
    private static int checks;
    private static int fails;

    private BtKeepRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what);
            }
        }
    }

    private static final long MIN = 60_000L;

    public static void main(String[] a) {
        // ---- the numbers
        yes(BtKeepRules.SETTLE_MS >= 2_000L && BtKeepRules.SETTLE_MS <= 10_000L, "a few seconds for Android to finish switching off");
        yes(BtKeepRules.RETRY1_MS < BtKeepRules.RETRY2_MS, "the second retry waits longer than the first");
        yes(BtKeepRules.PAUSE_MS >= 10 * MIN, "a pause is long enough to be left alone");
        yes(BtKeepRules.STAYED_MS >= 30_000L, "a switch-on that lasts half a minute was not undone on purpose");

        // ---- single decisions
        {
            BtKeepRules k = new BtKeepRules();
            yes(k.offSeen(0, false, true) == -1, "the user's link switch is off: nothing is switched on");
            yes(k.offSeen(0, true, false) == -1, "no Shizuku: nothing can be switched on");
            yes(k.offSeen(0, false, false) == -1, "neither: nothing");
            yes(k.offSeen(0, true, true) == BtKeepRules.SETTLE_MS, "link on and helper ready: after the settling time");
            yes(k.offSeen(5_000L, true, true) == BtKeepRules.SETTLE_MS, "asked again before anything happened: the same answer, nothing counted");
            yes(!k.paused(0), "not paused at the start");
        }

        // ---- failures: 30 s, 2 min, then stop for a quarter of an hour
        {
            BtKeepRules k = new BtKeepRules();
            long t = 0;
            yes(k.offSeen(t, true, true) == BtKeepRules.SETTLE_MS, "first off");
            t += BtKeepRules.SETTLE_MS;
            yes(k.failed(t) == BtKeepRules.RETRY1_MS, "first failure: retry after half a minute");
            t += BtKeepRules.RETRY1_MS;
            yes(k.failed(t) == BtKeepRules.RETRY2_MS, "second failure: retry after two minutes");
            t += BtKeepRules.RETRY2_MS;
            yes(k.failed(t) == -1, "third failure: it gives up");
            yes(k.paused(t), "and is paused");
            yes(k.offSeen(t + 1, true, true) == -1, "an off seen during the pause is left alone");
            yes(k.words(t + 1, true, true, false).contains("Shizuku"), "the words blame the helper, not the user");
            yes(k.paused(t + BtKeepRules.PAUSE_MS - 1), "paused to the last millisecond");
            yes(!k.paused(t + BtKeepRules.PAUSE_MS), "the pause ends on time");
            yes(k.offSeen(t + BtKeepRules.PAUSE_MS, true, true) == BtKeepRules.SETTLE_MS, "after the pause it tries afresh");
            yes(k.failed(t + BtKeepRules.PAUSE_MS + BtKeepRules.SETTLE_MS) == BtKeepRules.RETRY1_MS, "and the ladder starts from the first rung again");
        }

        // ---- a success clears the failures
        {
            BtKeepRules k = new BtKeepRules();
            k.offSeen(0, true, true);
            yes(k.failed(4_000L) == BtKeepRules.RETRY1_MS, "one failure");
            k.restored(40_000L);
            yes(k.failed(10 * MIN) == BtKeepRules.RETRY1_MS, "after a success the next failure is a first one again");
        }

        // ---- a person who switches it off again: twice within a minute and it leaves it alone
        {
            BtKeepRules k = new BtKeepRules();
            long t = 0;
            yes(k.offSeen(t, true, true) == BtKeepRules.SETTLE_MS, "off");
            t += BtKeepRules.SETTLE_MS;
            k.restored(t);
            t += 10_000L;
            yes(k.offSeen(t, true, true) == BtKeepRules.SETTLE_MS, "switched off again 10 s later: once is a chance, it tries again");
            t += BtKeepRules.SETTLE_MS;
            k.restored(t);
            t += 10_000L;
            yes(k.offSeen(t, true, true) == -1, "and a second time right after: the person means it");
            yes(k.paused(t), "paused");
            yes(k.words(t, true, true, false).contains("switched off again"), "the words say why");
            yes(k.offSeen(t + 5 * MIN, true, true) == -1, "still left alone five minutes later");
            yes(k.offSeen(t + BtKeepRules.PAUSE_MS, true, true) == BtKeepRules.SETTLE_MS, "a quarter of an hour later it is willing again");
        }

        // ---- Bluetooth that stayed on for a minute and then went off is a new event, not an undo
        {
            BtKeepRules k = new BtKeepRules();
            long t = 0;
            k.offSeen(t, true, true);
            t += BtKeepRules.SETTLE_MS;
            k.restored(t);
            t += BtKeepRules.STAYED_MS;
            yes(k.offSeen(t, true, true) == BtKeepRules.SETTLE_MS, "off a full minute after the switch-on: tried again, nothing counted");
            t += BtKeepRules.SETTLE_MS;
            k.restored(t);
            t += 10_000L;
            yes(k.offSeen(t, true, true) == BtKeepRules.SETTLE_MS, "the count started again: this is the first quick undo");
        }

        // ---- the hourly limit: something that switches Bluetooth off every two minutes gets six switch-ons an hour, not thirty
        {
            BtKeepRules k = new BtKeepRules();
            long t = 0;
            int n = 0;
            for (int i = 0; i < 40; i++) {
                long d = k.offSeen(t, true, true);
                if (d < 0) {
                    break;
                }
                t += d;
                k.restored(t);
                n++;
                t += 2 * MIN; // off again two minutes later: not a quick undo
            }
            yes(n == BtKeepRules.MAX_PER_HOUR, "switched off every two minutes: " + n + " switch-ons, then it waits");
            yes(k.paused(t), "paused for the rest of the hour");
            yes(k.words(t, true, true, false).contains("times this hour"), "the words give the reason");
            yes(k.offSeen(t + BtKeepRules.HOUR_MS, true, true) == BtKeepRules.SETTLE_MS, "an hour after the first switch-on it acts again");
        }

        // ---- reset (the service started, or the user moved the switch) ends a pause
        {
            BtKeepRules k = new BtKeepRules();
            k.offSeen(0, true, true);
            k.failed(1);
            k.failed(2);
            k.failed(3);
            yes(k.paused(4), "gave up");
            k.reset();
            yes(!k.paused(4), "reset ends the pause");
            yes(k.offSeen(4, true, true) == BtKeepRules.SETTLE_MS, "and it acts again");
        }

        // ---- the words
        {
            BtKeepRules k = new BtKeepRules();
            yes(k.words(0, false, true, false).isEmpty(), "link switch off: nothing to say");
            yes(k.words(0, true, false, false).contains("Shizuku"), "no helper: says so");
            yes(k.words(0, true, true, true).contains("is switching it on"), "a try is waiting");
            yes(k.words(0, true, true, false).contains("switches it on again by itself"), "armed, nothing waiting");
        }

        // ---- the phone for whole days
        // 1. a person who switches Bluetooth off 20 s after every switch-on, all day
        {
            int restores = simulate(24 * 60 * MIN, 20_000L, true, new long[2]);
            yes(restores <= 24 * BtKeepRules.MAX_PER_HOUR, "a person who always switches it off: " + restores + " switch-ons in 24 hours, six an hour at most");
            yes(restores >= 2, "it still tried at first");
        }
        // 2. a Shizuku that is not running at all: every try fails
        {
            long[] tries = new long[2];
            simulate(24 * 60 * MIN, 0, false, tries);
            yes(tries[0] <= 24 * 4 * 3 + 3, "no Shizuku: " + tries[0] + " tries in 24 hours, three every quarter hour at most");
            yes(tries[0] >= 3, "it tried the ladder at least once");
        }
        // 3. whatever the person does, the worst hour has few switch-ons
        {
            int worst = 0;
            for (long undoAfter = 1_000L; undoAfter <= 150_000L; undoAfter += 7_000L) {
                {
                    long[] byHour = new long[2];
                    int r = simulate(6 * 60 * MIN, undoAfter, true, byHour);
                    worst = Math.max(worst, (int) byHour[1]);
                    yes(r <= 6 * BtKeepRules.MAX_PER_HOUR, "undo after " + undoAfter + " ms: " + r + " switch-ons in 6 hours stays small");
                }
            }
            yes(worst <= BtKeepRules.MAX_PER_HOUR, "the worst hour of all has at most " + BtKeepRules.MAX_PER_HOUR + " switch-ons (was " + worst + ")");
        }

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    /**
     * A phone for the given time. Bluetooth goes off at the start; whenever LinkMeter switches it on (it works only when helperWorks)
     * the person switches it off again undoAfter ms later (0 = the person never does, so it stays on). Returns how many times
     * LinkMeter switched it on; out[0] gets the number of tries (successful or not) and out[1] the most tries in any one hour.
     */
    private static int simulate(long span, long undoAfter, boolean helperWorks, long[] out) {
        BtKeepRules k = new BtKeepRules();
        int restores = 0;
        int[] perHour = new int[(int) (span / (60 * MIN)) + 2];
        long now = 0;
        boolean on = false;
        long nextTry = k.offSeen(now, true, true);
        nextTry = nextTry < 0 ? Long.MAX_VALUE : now + nextTry;
        long offAt = Long.MAX_VALUE; // when the person switches it off next
        long pokeAt = 30_000L; // the tablet's status read arrives now and then: it is "off seen" again, as in BtServer.poke
        while (now < span) {
            long next = Math.min(nextTry, Math.min(offAt, pokeAt));
            if (next >= span) {
                break;
            }
            now = next;
            if (now == offAt) {
                on = false;
                offAt = Long.MAX_VALUE;
                long d = k.offSeen(now, true, true);
                nextTry = d < 0 ? Long.MAX_VALUE : now + d;
            } else if (now == nextTry) {
                perHour[(int) (now / (60 * MIN))]++;
                if (helperWorks) {
                    on = true;
                    restores++;
                    k.restored(now);
                    nextTry = Long.MAX_VALUE;
                    offAt = undoAfter > 0 ? now + undoAfter : Long.MAX_VALUE;
                } else {
                    long d = k.failed(now);
                    nextTry = d < 0 ? Long.MAX_VALUE : now + d;
                }
            } else {
                pokeAt += 30_000L;
                if (!on && nextTry == Long.MAX_VALUE) {
                    long d = k.offSeen(now, true, true);
                    nextTry = d < 0 ? Long.MAX_VALUE : now + d;
                }
            }
        }
        long worst = 0;
        long total = 0;
        for (int n : perHour) {
            worst = Math.max(worst, n);
            total += n;
        }
        out[0] = total;
        out[1] = worst;
        return restores;
    }
}
