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
        List<ActivityEntry> out = new ArrayList<>();
        for (byte[] sealed : file.readAll()) {
            try {
                out.add(ActivityEntry.decode(sealer.open(sealed, AAD)));
            } catch (IOException skip) {
                // one damaged or foreign-keyed row: skip it, keep reading the rest
            }
        }
        return out;
    }

    synchronized void wipe() {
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
