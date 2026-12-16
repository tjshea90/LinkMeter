package com.tj.linkmeter;

import java.util.Random;

/**
 * Tests {@link FetchDue} (round 51: a new text that never showed on the tablet, because the one list fetch after the phone's news failed
 * and nothing asked again). Not part of the app.
 */
public final class FetchDueTest {
    static int checks;
    static int fails;

    static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 40) {
                System.out.println("FAIL " + what);
            }
        }
    }

    public static void main(String[] a) {
        // nothing announced: nothing due
        FetchDue d = new FetchDue();
        yes(!d.due() && !d.behind(), "a fresh copy is not behind");

        // the reported case: news, the fetch fails, nothing else happens -> it stays due (before round 51 it was forgotten)
        d.stale();
        yes(d.due(), "news makes a fetch due");
        long c = d.begin();
        yes(!d.due() && d.behind(), "a fetch on its way: behind, but not due twice");
        yes(d.end(c, false), "a failed fetch leaves the copy behind");
        yes(d.due(), "a failed fetch is due again");
        c = d.begin();
        yes(!d.end(c, true), "a shown fetch catches up");
        yes(!d.due() && !d.behind(), "caught up");

        // a fetch started BEFORE the news that answers AFTER it does not count
        d = new FetchDue();
        d.stale();
        long early = d.begin();
        d.stale(); // the text arrives while the first fetch is on its way
        yes(d.end(early, true), "an answer asked for before the news leaves the copy behind");
        yes(d.due(), "and another fetch is due");
        long late = d.begin();
        yes(!d.end(late, true), "the fetch after the news catches up");

        // a fetch thrown away (the tab was left) does not count
        d = new FetchDue();
        d.stale();
        c = d.begin();
        yes(d.end(c, false), "an answer thrown away leaves the copy behind");

        // two fetches on their way, the newer fails, the older succeeds: still behind
        d = new FetchDue();
        d.stale();
        long one = d.begin();
        d.stale();
        long two = d.begin();
        d.end(two, false);
        yes(!d.due(), "one still on its way: not due");
        yes(d.end(one, true) && d.due(), "the older success does not cover the newer news");

        // an older answer that ends after a newer shown one does not take "have" back
        d = new FetchDue();
        d.stale();
        one = d.begin();
        d.stale();
        two = d.begin();
        d.end(two, true);
        yes(!d.end(one, true) && !d.behind(), "a late older answer does not undo a newer one");

        // the wait before the next try
        yes(FetchDue.retryMs(0) == 3000 && FetchDue.retryMs(1) == 3000, "first try again after 3 s");
        yes(FetchDue.retryMs(2) == 6000 && FetchDue.retryMs(3) == 12000 && FetchDue.retryMs(4) == 24000, "doubling");
        yes(FetchDue.retryMs(5) == 30000 && FetchDue.retryMs(99) == 30000, "at most 30 s");
        d = new FetchDue();
        d.stale();
        for (int i = 0; i < 4; i++) {
            d.end(d.begin(), false);
        }
        yes(d.retryMs() == 24000, "four failures in a row wait 24 s");
        d.end(d.begin(), true);
        yes(d.retryMs() == 3000, "a shown answer resets the wait");
        yes(!d.end(0, false) && !d.due() && !d.behind(), "a stray end without a begin changes nothing that matters");
        d.stale();
        yes(d.due(), "and the next news is due at once (the busy count did not go below zero)");

        // random runs against a simple model: once news has come, the copy is caught up exactly when a shown fetch began after it
        Random r = new Random(51);
        for (int run = 0; run < 2000; run++) {
            FetchDue f = new FetchDue();
            long want = 0;
            long have = 0;
            java.util.List<Long> flying = new java.util.ArrayList<>();
            for (int step = 0; step < 40; step++) {
                int k = r.nextInt(4);
                if (k == 0) {
                    f.stale();
                    want++;
                } else if (k == 1) {
                    flying.add(f.begin());
                } else if (!flying.isEmpty()) {
                    long cov = flying.remove(r.nextInt(flying.size()));
                    boolean ok = r.nextBoolean();
                    if (ok && cov > have) {
                        have = cov;
                    }
                    boolean behind = f.end(cov, ok);
                    if (behind != (have < want)) {
                        yes(false, "model: behind after end, run " + run);
                    }
                }
                if (f.behind() != (have < want)) {
                    yes(false, "model: behind, run " + run + " step " + step);
                }
                if (f.due() != (have < want && flying.isEmpty())) {
                    yes(false, "model: due, run " + run + " step " + step);
                }
            }
            checks++;
        }

        System.out.println("FetchDueTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
