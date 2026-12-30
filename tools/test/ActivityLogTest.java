package com.tj.linkmeter;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import javax.crypto.SecretKey;

/**
 * Tests ActivityLog (docs/plan/progress/network-activity-log.md): rows round-trip through sealing, a row sealed under a
 * different key is skipped on read rather than failing the whole log, and the file is trimmed back under its size cap (newest
 * rows kept, oldest dropped) once it grows past MAX_BYTES ("it doesn't need to save large files" — the user's own words).
 * Not part of the app.
 */
public final class ActivityLogTest {
    private static int checks;
    private static int fails;

    private ActivityLogTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("activity-log").toFile();
        SecretKey key = ActivityCrypto.randomLogKey();
        ActivityLog log = new ActivityLog(new ActivityRecordFile(new File(dir, "log.bin")), new AesGcmSealer(key));

        yes(log.readAll().isEmpty(), "an empty log reads as no rows, not an error");

        log.append(new ActivityEntry(1000, 443, "com.android.chrome", "one.example"));
        log.append(new ActivityEntry(2000, 80, "org.mozilla.firefox", "two.example"));
        log.append(new ActivityEntry(3000, 443, "unknown", "three.example"));
        List<ActivityEntry> rows = log.readAll();
        yes(rows.size() == 3, "three appended rows come back as three");
        yes(rows.get(0).host.equals("one.example") && rows.get(2).host.equals("three.example"), "in the order they were appended, correctly decoded");

        // round 76 (F9): two rows of one millisecond, the page ends between them: the second comes with the next page, and nothing twice
        {
            ActivityLog twins = new ActivityLog(new ActivityRecordFile(new File(dir, "twins.bin")), new AesGcmSealer(key));
            twins.append(new ActivityEntry(5000, 443, "app", "first.example"));
            twins.append(new ActivityEntry(5000, 443, "app", "second.example"));
            ActivityLog.Page p1 = twins.readFrom(null, 0, 1);
            ActivityLog.Page p2 = twins.readFrom(p1.mark, 5000, 1);
            ActivityLog.Page p3 = twins.readFrom(p2.mark, 5000, 1);
            yes(p1.rows.size() == 1 && p1.rows.get(0).host.equals("first.example"), "the first page");
            yes(p2.rows.size() == 1 && p2.rows.get(0).host.equals("second.example"), "the row of the same millisecond is on the next page");
            yes(p3.rows.isEmpty(), "and then there is nothing more");
            yes(twins.readFrom(null, 5000, 10).rows.isEmpty(), "without a place to go on from, only what is newer");
            // the engine's end: a thread that is late writes nothing any more, and the next engine's own object writes on
            twins.close();
            twins.append(new ActivityEntry(6000, 443, "app", "late.example"));
            ActivityLog next = new ActivityLog(new ActivityRecordFile(new File(dir, "twins.bin")), new AesGcmSealer(key));
            next.append(new ActivityEntry(7000, 443, "app", "next.example"));
            List<ActivityEntry> all = next.readAll();
            yes(all.size() == 3 && all.get(2).host.equals("next.example"), "a closed log takes no row: " + all.size());
        }

        // a row sealed under a DIFFERENT key (appended straight to the underlying file, bypassing ActivityLog's own sealer)
        // must be skipped on read, not treated as damage that loses the real rows around it
        ActivityRecordFile raw = new ActivityRecordFile(new File(dir, "log.bin"));
        SecretKey otherKey = ActivityCrypto.randomLogKey();
        byte[] foreignSealed = new AesGcmSealer(otherKey).seal(new ActivityEntry(1500, 443, "x", "foreign.example").encode(),
                "linkmeter.activitylog.row.v1".getBytes());
        raw.append(foreignSealed);
        log.append(new ActivityEntry(4000, 443, "unknown", "four.example"));
        List<ActivityEntry> afterForeign = log.readAll();
        yes(afterForeign.size() == 4, "a row sealed under another key is skipped, not counted, and does not break reading the rest");
        boolean sawForeign = false;
        for (ActivityEntry e : afterForeign) {
            if (e.host.equals("foreign.example")) {
                sawForeign = true;
            }
        }
        yes(!sawForeign, "the foreign row itself never comes back, under any key this log has");
        yes(afterForeign.get(3).host.equals("four.example"), "the row appended after the foreign one is still read correctly");

        // trimming: grow the log well past MAX_BYTES and check the oldest rows are dropped, the newest kept, size back under the cap
        File bigFile = new File(dir, "big.bin");
        ActivityLog big = new ActivityLog(new ActivityRecordFile(bigFile), new AesGcmSealer(key));
        int n = 60_000; // sealed rows here run ~60-65 bytes each (not ~100: measured, not guessed), so this is comfortably past MAX_BYTES (2 MiB)
        for (int i = 0; i < n; i++) {
            big.append(new ActivityEntry(i, 443, "app", "host-" + i + ".example"));
        }
        yes(bigFile.length() <= ActivityLog.MAX_BYTES, "after enough rows to cross the cap, the file is back at or under MAX_BYTES ("
                + bigFile.length() + " <= " + ActivityLog.MAX_BYTES + ")");
        yes(bigFile.length() > ActivityLog.TRIM_TO_BYTES * 9 / 10, "trimming does not throw away far more than it needs to ("
                + bigFile.length() + " vs TRIM_TO_BYTES " + ActivityLog.TRIM_TO_BYTES + ")");
        List<ActivityEntry> afterTrim = big.readAll();
        yes(!afterTrim.isEmpty(), "something survives the trim");
        yes(afterTrim.get(afterTrim.size() - 1).host.equals("host-" + (n - 1) + ".example"), "the very newest row is always kept");
        yes(!afterTrim.get(0).host.equals("host-0.example"), "the very oldest row is the first to go");
        long prev = -1;
        boolean increasing = true;
        for (ActivityEntry e : afterTrim) {
            if (e.whenMs <= prev) {
                increasing = false;
            }
            prev = e.whenMs;
        }
        yes(increasing, "what survives the trim is still a contiguous run, oldest to newest, with nothing out of order");

        // the right key always opens what this log itself wrote, independent of the trimming above
        big.wipe();
        yes(big.readAll().isEmpty(), "wipe leaves nothing to read");
        big.append(new ActivityEntry(1, 443, "app", "after-wipe.example"));
        yes(big.readAll().size() == 1, "and the log goes on after a wipe");

        // "Turn off and erase the log": a row that was on its way must not make the file again
        big.closeAndWipe();
        big.append(new ActivityEntry(2, 443, "app", "late.example"));
        yes(!bigFile.exists(), "a row that comes after the log was closed and erased does not bring the file back");
        ActivityLog next = new ActivityLog(new ActivityRecordFile(bigFile), new AesGcmSealer(ActivityCrypto.randomLogKey()));
        next.append(new ActivityEntry(3, 443, "app", "next.example"));
        yes(next.readAll().size() == 1 && next.readAll().get(0).host.equals("next.example"), "a new log in the same place starts clean");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
