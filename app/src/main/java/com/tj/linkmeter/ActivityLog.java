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
    /** Moved by every trim and wipe (round 60, F8): an offset taken before one of those no longer points at a record boundary. */
    private long epoch;

    ActivityLog(ActivityRecordFile file, Sealer sealer) {
        this.file = file;
        this.sealer = sealer;
    }

    /** Appends one entry, sealed, trimming the oldest rows first if the file has grown past {@link #MAX_BYTES}. */
    synchronized void append(ActivityEntry e) throws IOException {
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

    /** What {@link #readFrom} found: the rows newer than the asked time (oldest first), the file offset after the last record
     * it looked at, and the epoch the read was made in. */
    static final class Page {
        final List<ActivityEntry> rows = new ArrayList<>();
        long end;
        long epoch;
    }

    /** The rows newer than {@code since}, at most {@code max}, read from {@code offset} when {@code epochSeen} is still this
     * log's epoch (nothing was trimmed or wiped since that offset was handed out) and the offset is still inside the file, from
     * the first row otherwise. Decrypting stops at the {@code max}-th row ({@link Page#end} is then just after it), so a page
     * costs about one decrypt per row it looked at. Rows that fail to open are skipped as in {@link #readAll}. Round 60, F8:
     * the peer's /activity/log reads only what is new. */
    synchronized Page readFrom(long epochSeen, long offset, long since, int max) throws IOException {
        long from = epochSeen == epoch && offset >= 0 && offset <= file.sizeBytes() ? offset : 0;
        ActivityRecordFile.Chunk c = file.readFrom(from);
        Page p = new Page();
        p.epoch = epoch;
        p.end = c.end;
        for (int i = 0; i < c.records.size(); i++) {
            try {
                ActivityEntry e = ActivityEntry.decode(sealer.open(c.records.get(i), AAD));
                if (e.whenMs > since) {
                    p.rows.add(e);
                    if (p.rows.size() >= max) {
                        p.end = c.endOf(i);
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
        epoch++;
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
            epoch++;
        }
    }
}
