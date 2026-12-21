package com.tj.linkmeter;

/** The Activity Log viewer's rest between asks of the other device (round 60, F1). Run by tools/test.sh. */
public final class ActivityPollTest {
    static int checks;
    static int failed;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("  FAIL: " + msg);
        }
    }

    public static void main(String[] a) {
        check(ActivityPoll.sleepAfter(false, false, true, 20) == 20_000, "a locked/off answer rests the held-ask time");
        check(ActivityPoll.sleepAfter(false, false, true, 0) > 0, "a locked answer never asks again at once, even with no wait");
        check(ActivityPoll.sleepAfter(false, false, false, 20) == 0, "an ordinary answer asks again at once (the peer held it)");
        check(ActivityPoll.sleepAfter(true, false, false, 20) == 5000, "no peer: 5 s");
        check(ActivityPoll.sleepAfter(false, true, false, 20) == 5000, "a failed ask: 5 s");
        check(ActivityPoll.sleepAfter(true, true, true, 20) == 5000, "no peer wins");
        System.out.println("ActivityPollTest: " + (checks - failed) + "/" + checks + " passed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
