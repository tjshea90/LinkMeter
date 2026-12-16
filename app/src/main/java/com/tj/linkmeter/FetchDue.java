package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/FetchDueTest.java). Round 51 (Tj: "i had a new text message from a contact, but on linkmeter
 * on the tablet, it didn't show any new text messages, and it never showed up at all").
 *
 * Whether the tablet's copy of something (the Texts list, an open conversation) has caught up with the news the phone announced. The
 * phone's stamp says "something changed" ONCE: before this, the tablet moved on to the new stamp at once and then fetched the list, so
 * when that one fetch failed (a read that timed out on the slow link, a Wi-Fi drop) nothing ever asked again, and the next answers of
 * the stamp ("nothing new") even cleared the error line: the list stayed old, quietly, until the next text arrived.
 *
 * Here every piece of news is a number ({@link #stale}), every fetch notes the newest number it was started after ({@link #begin}), and
 * only a fetch that was SHOWN counts ({@link #end}). As long as no shown fetch was started after the newest news, it is {@link #due}:
 * asked again (after {@link #retryMs}) until one gets through. A fetch that was started before the news and answers after it does not
 * count either (its answer may be from before the text came).
 */
final class FetchDue {
    /** The newest news (goes up by one each time). */
    private long want;
    /** The newest news that a shown answer was started after. */
    private long have;
    /** Fetches on their way. */
    private int busy;
    /** Fetches that failed in a row since the last one that was shown (for the wait before the next try). */
    private int failures;

    /** The phone said something changed (or the copy is not trusted any more): a fetch is due. */
    synchronized void stale() {
        want++;
    }

    /** A fetch starts: what it covers (pass it back to {@link #end}). */
    synchronized long begin() {
        busy++;
        return want;
    }

    /**
     * A fetch ended. {@code shown}: its answer is on the screen now (or a newer one already was); false when it failed or was thrown
     * away (the tab was left, the app went away). Returns whether the copy is still behind (another fetch is wanted).
     */
    synchronized boolean end(long covers, boolean shown) {
        busy = Math.max(0, busy - 1);
        if (shown) {
            failures = 0;
            if (covers > have) {
                have = covers;
            }
        } else {
            failures = Math.min(failures + 1, 30);
        }
        return have < want;
    }

    /** Behind and nothing on its way: time to fetch (again). */
    synchronized boolean due() {
        return have < want && busy == 0;
    }

    /** Behind, whether or not a fetch is on its way. */
    synchronized boolean behind() {
        return have < want;
    }

    /** How long to wait before the next try after failures: 3 s, doubling, at most 30 s (the slow tablet is not hammered). */
    synchronized long retryMs() {
        return retryMs(failures);
    }

    static long retryMs(int failures) {
        if (failures <= 1) {
            return 3_000;
        }
        long ms = 3_000L << Math.min(failures - 1, 4);
        return Math.min(ms, 30_000);
    }
}
