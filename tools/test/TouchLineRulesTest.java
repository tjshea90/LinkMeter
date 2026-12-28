package com.tj.linkmeter;

/** Tests TouchLineRules: when the touch line is tried again by itself, and when its being down is said (round 74). */
public final class TouchLineRulesTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        // the start of an app: one or two failed tries, then the line comes: nothing was ever said
        TouchLineRules r = new TouchLineRules();
        check(r.touchWait(1000) == 0, "never failed: a touch tries at once");
        check(r.failed(1000) == 500, "first failure: again after half a second");
        check(!r.tell(1000, true), "one failed try is no reason for a word");
        check(r.failed(1700) == 1000, "second: 1 s");
        check(!r.tell(1700, true), "nor are two");
        r.up(2900);
        check(r.touchWait(2900) == 0, "up");
        check(!r.tell(60000, true), "up: nothing to say, however late");

        // touch that really stays away is said once
        r = new TouchLineRules();
        long t = 0;
        long w = r.failed(t);
        int told = 0;
        long toldAt = -1;
        int tries = 1;
        while (w >= 0) {
            t += w + 100;
            w = r.failed(t);
            tries++;
            if (r.tell(t, true)) {
                told++;
                toldAt = t;
            }
        }
        check(told == 1, "said exactly once: " + told);
        check(toldAt >= TouchLineRules.SAY_MS && toldAt <= 8000, "after 6 to 8 s: " + toldAt);
        check(tries == TouchLineRules.WAIT_MS.length + 1, "then no more tries by itself: " + tries);
        check(r.told(), "told");
        check(r.touchWait(t) == TouchLineRules.TOUCH_LATE_MS && r.touchWait(t + 5000) == 0, "a touch still tries, every 5 s at most");
        r.up(t + 9000);
        check(!r.told(), "back: no longer told");
        r.ended(t + 60000);
        check(!r.tell(t + 60000, true), "a new outage starts from nothing");

        // no word while there is no picture (its own message says what is wrong), but as soon as there is one
        r = new TouchLineRules();
        for (int i = 0; i < 5; i++) {
            r.failed(i * 2000L);
        }
        check(!r.tell(8000, false), "no picture: nothing about touch");
        check(r.tell(8000, true), "the picture came and touch is still away: said");

        // a phone that never answers: each try takes 20 s, so it is said after the second one, not after 80 s
        r = new TouchLineRules();
        r.failed(20000);
        check(!r.tell(20000, true), "the first slow try: quiet");
        r.failed(40500);
        check(r.tell(40500, true), "and a second one: said");

        // a line that ends
        r = new TouchLineRules();
        r.up(1000);
        check(r.ended(100000) == 500, "a long line that ended comes back at once");
        r.up(100600);
        check(r.ended(100700) == 1000, "one that ends at once counts on");
        r.up(101800);
        check(r.ended(101900) == 2000, "and on");
        r.up(104000);
        check(r.ended(200000) == 500, "until one lasted");
        // while it is down a touch may try after a second
        check(r.touchWait(200000) == 1000 && r.touchWait(200400) == 600 && r.touchWait(201000) == 0, "a touch waits a second at most");
        r.reset();
        check(r.touchWait(200001) == 0 && !r.told(), "a new start");
        System.out.println("TouchLineRulesTest: " + checks + " checks, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
