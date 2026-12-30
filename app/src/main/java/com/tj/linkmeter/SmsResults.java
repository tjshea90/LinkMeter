package com.tj.linkmeter;

import java.util.LinkedHashMap;
import java.util.Map;

/** No Android in here (tested in tools/test/SmsPureTest.java): what the phone's reports about a sent text mean ({@link SmsResultReceiver}). */
final class SmsResults {
    static final int DELIVERED = 0;
    static final int TRYING = 1;
    static final int FAILED = 2;

    /** So many messages are counted at once; past that the one that was sent first is forgotten. */
    static final int MAX = 200;

    /** message id -> {parts sent, parts delivered}, oldest first (lost if the app is restarted in between: then the first result counts) */
    private static final Map<String, int[]> SEEN = new LinkedHashMap<>();

    private SmsResults() {}

    /** One more part of this message was sent (which 0) or delivered (which 1): how many now. */
    static synchronized int bump(String id, int which) {
        int[] c = SEEN.get(id);
        if (c == null) {
            c = new int[2];
            SEEN.put(id, c);
            if (SEEN.size() > MAX) {
                SEEN.remove(SEEN.keySet().iterator().next());
            }
        }
        return ++c[which];
    }

    /** The status of a delivery report: 0x00 to 0x1f delivered, 0x20 to 0x3f the network still tries, 0x40 and up it gave up. */
    static int report(int status) {
        return status >= 0x40 ? FAILED : status >= 0x20 ? TRYING : DELIVERED;
    }
}
