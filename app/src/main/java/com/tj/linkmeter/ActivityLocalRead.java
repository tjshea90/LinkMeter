package com.tj.linkmeter;

/** The Activity Log viewer's "This device" read (round 60, F9): read only what was appended since the last read, or the
 * whole file again. No Android in here; tested by ActivityCursorTest. */
final class ActivityLocalRead {
    private ActivityLocalRead() {}

    static final int APPEND = 1;
    static final int FULL = 2;

    /** APPEND when the file is at least as long as the end of the last read and the last record read is still at that place
     * ({@code prefixOk}, ActivityRecordFile.endsWith): it was only appended to. FULL otherwise (nothing read yet, trimmed,
     * wiped, rewritten). */
    static int plan(long len, long seenEnd, boolean prefixOk) {
        return seenEnd >= 0 && len >= seenEnd && prefixOk ? APPEND : FULL;
    }
}
