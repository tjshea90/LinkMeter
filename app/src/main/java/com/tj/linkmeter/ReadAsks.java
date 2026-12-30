package com.tj.linkmeter;

import java.util.HashMap;
import java.util.Map;

/**
 * No Android in here (tested in tools/test/TextsLogicTest.java). When the phone is asked to call a conversation read (round 76, F37). Every
 * reload of an open conversation asked again, and every question starts two shell commands on the phone, which usually refuses. Now
 * the same newest message is asked about twice at once (the messaging app's notification, whose button does it, may come a moment after the
 * message itself) and then at most every ten seconds; a newer message always asks at once.
 */
final class ReadAsks {
    static final long GAP_MS = 10_000;
    static final int AT_ONCE = 2;

    /** conversation -> {newest message, when it was asked last, how often} */
    private final Map<String, long[]> asked = new HashMap<>();

    /** 0: ask now (and it is remembered); else how many ms to wait. */
    synchronized long ask(String key, long newest, long now) {
        long[] a = asked.get(key);
        if (a == null || a[0] != newest) {
            if (asked.size() > 200) {
                asked.clear();
            }
            asked.put(key, new long[] {newest, now, 1});
            return 0;
        }
        if (a[2] >= AT_ONCE && now - a[1] < GAP_MS) {
            return GAP_MS - (now - a[1]);
        }
        a[1] = now;
        a[2]++;
        return 0;
    }

    /** The question did not get through. */
    synchronized void failed(String key) {
        asked.remove(key);
    }
}
