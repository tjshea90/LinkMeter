package com.tj.linkmeter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * No Android in here (tested in tools/test/ActivityLogTest.java). The Activity Log itself: {@link ActivityEntry} rows, each
 * sealed on its own ({@link Sealer}, the log key from {@link ActivityCrypto}) and appended to an {@link ActivityRecordFile}.
 * Sealing each row on its own, rather than the whole file as one blob the way {@link SealedBlobStore} does for Texts, means
 * adding one row never has to re-encrypt everything written before it.
 *
 * <p>"it doesn't need to save large files" (the user's own words): once the file passes {@link #MAX_BYTES} the oldest rows are
 * dropped back down to {@link #TRIM_TO_BYTES} — at well under 150 bytes per sealed row that is comfortably weeks of a domain-only
 * history, not a reason to ever let the file grow without bound.
 */
final class ActivityLog {
    static final long MAX_BYTES = 2L * 1024 * 1024;
    static final long TRIM_TO_BYTES = MAX_BYTES * 3 / 4;
    private static final byte[] AAD = "linkmeter.activitylog.row.v1".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    private final ActivityRecordFile file;
    private final Sealer sealer;
    private boolean closed;

    ActivityLog(ActivityRecordFile file, Sealer sealer) {
        this.file = file;
        this.sealer = sealer;
    }

    /** Appends one entry, sealed, trimming the oldest rows first if the file has grown past {@link #MAX_BYTES}. */
    synchronized void append(ActivityEntry e) throws IOException {
        if (closed) {
            return;
        }
        byte[] sealed = sealer.seal(e.encode(), AAD);
        file.append(sealed);
        if (file.sizeBytes() > MAX_BYTES) {
            trim();
        }
    }

    /** Every row this device's own password can open, oldest first. A row that fails to open or decode (damaged, or sealed
     * under a different key than the one given here) is skipped rather than failing the whole read: one bad row is never a
     * reason to lose the rest of the log. */
    synchronized List<ActivityEntry> readAll() throws IOException {
        return open(file.readAll());
    }

    /** Where an earlier {@link #readFrom} stopped: the file offset after the last record it looked at, and that record's length
     * and first bytes. It is checked against the file itself before it is used (ActivityRecordFile.endsWith), so a trim, a wipe
     * or a rewrite by any object sends the next read back to the first row. */
    static final class Mark {
        final long end;
        final int lastLen;
        final byte[] lastHead;

        Mark(long end, int lastLen, byte[] lastHead) {
            this.end = end;
            this.lastLen = lastLen;
            this.lastHead = lastHead;
        }
    }

    /** What {@link #readFrom} found: the rows newer than the asked time (oldest first), and where it stopped. */
    static final class Page {
        final List<ActivityEntry> rows = new ArrayList<>();
        Mark mark;
    }

    /** The rows newer than {@code since}, at most {@code max}, read from where {@code after} stopped if the file was only
     * appended to since, from the first row otherwise (and when {@code after} is null). Decrypting stops at the {@code max}-th
     * row (the mark is then just after it), so a page costs about one decrypt per row it looked at. Rows that fail to open are
     * skipped as in {@link #readAll}. Round 60, F8: the peer's /activity/log reads only what is new. */
    synchronized Page readFrom(Mark after, long since, int max) throws IOException {
        boolean on = after != null && file.endsWith(after.end, after.lastLen, after.lastHead);
        ActivityRecordFile.Chunk c = file.readFrom(on ? after.end : 0);
        Page p = new Page();
        p.mark = on && c.records.isEmpty() ? after : new Mark(c.end, c.lastLen, c.lastHead);
        for (int i = 0; i < c.records.size(); i++) {
            byte[] sealed = c.records.get(i);
            try {
                ActivityEntry e = ActivityEntry.decode(sealer.open(sealed, AAD));
                if (on || e.whenMs > since) { // read on from the very place: all of it is new, also a row of the same millisecond (round 76, F9)
                    p.rows.add(e);
                    if (p.rows.size() >= max) {
                        p.mark = new Mark(c.endOf(i), sealed.length, java.util.Arrays.copyOf(sealed, Math.min(ActivityRecordFile.HEAD, sealed.length)));
                        break;
                    }
                }
            } catch (IOException skip) {
                // one damaged or foreign-keyed row: skip it, keep reading the rest
            }
        }
        return p;
    }

    /** Opens already-read records (the viewer's own incremental read, round 60 F9); bad rows are skipped as in {@link #readAll}. */
    List<ActivityEntry> open(List<byte[]> sealedRows) {
        List<ActivityEntry> out = new ArrayList<>();
        for (byte[] sealed : sealedRows) {
            try {
                out.add(ActivityEntry.decode(sealer.open(sealed, AAD)));
            } catch (IOException skip) {
                // one damaged or foreign-keyed row: skip it
            }
        }
        return out;
    }

    synchronized void wipe() {
        file.wipe();
    }

    /**
     * The engine this object belongs to is gone: a row still on its way is dropped (round 76, F9). The next engine writes to the same file
     * through its own object, which keeps the file's end in mind: a row written past it would be overwritten, or overwrite one.
     */
    synchronized void close() {
        closed = true;
    }

    /** "Turn off and erase": the file goes, and a row that was already on its way is dropped instead of making it again. For good: the
     * next engine makes its own object. */
    synchronized void closeAndWipe() {
        close();
        file.wipe();
    }

    /** Drops the oldest rows (by their sealed, on-disk size, so no decoding is needed just to trim) until the file is back at
     * or under {@link #TRIM_TO_BYTES}. */
    private void trim() throws IOException {
        List<byte[]> raw = file.readAll(); // oldest first
        long total = 0;
        for (byte[] r : raw) {
            total += 4L + r.length; // the 4-byte length prefix counts too, to match ActivityRecordFile.sizeBytes()
        }
        int dropUpTo = 0;
        while (dropUpTo < raw.size() && total > TRIM_TO_BYTES) {
            total -= 4L + raw.get(dropUpTo).length;
            dropUpTo++;
        }
        if (dropUpTo > 0) {
            file.replaceAll(raw.subList(dropUpTo, raw.size()));
        }
    }
}
