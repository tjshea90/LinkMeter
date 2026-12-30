package com.tj.linkmeter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.SecretKey;

/**
 * Round 60 (F7, F8, F9): the Activity Log is read from where the last read left off, not from the first row every time.
 * What matters: every answer holds everything the old read-everything code gave, in the same order, and beyond that only rows
 * this asker never had (round 76, F9: a row of the same millisecond as the last one, or from before a clock change, was lost
 * for good), and no row twice (a differential check against a brute-force reading of the whole log, over random appends, out-of-order times, trims, wipes, a second asker and the 500-row page cap),
 * a quiet catch-up opens each row about once instead of once per page, a held ask that ends with nothing new does not read
 * the log a second time, and the viewer's own incremental read (ActivityRecordFile.readFrom / endsWith) sees a trim or a
 * wipe. Run by tools/test.sh.
 */
public final class ActivityCursorTest {
    static int checks;
    static int failed;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("  FAIL: " + msg);
        }
    }

    /** Counts every open (decrypt) so the cost of a read can be checked. */
    static final class Counting implements Sealer {
        final Sealer real;
        final AtomicInteger opens = new AtomicInteger();

        Counting(Sealer real) {
            this.real = real;
        }

        @Override
        public byte[] seal(byte[] plain, byte[] aad) throws IOException {
            return real.seal(plain, aad);
        }

        @Override
        public byte[] open(byte[] sealed, byte[] aad) throws IOException {
            opens.incrementAndGet();
            return real.open(sealed, aad);
        }
    }

    static final class Fake implements ActivityApi.Backend {
        volatile ActivityLog log;
        volatile Runnable listener;

        @Override
        public boolean wanted() {
            return true;
        }

        @Override
        public ActivityLog log() {
            return log;
        }

        @Override
        public void setChangeListener(Runnable r) {
            listener = r;
        }

        void bump() {
            Runnable r = listener;
            if (r != null) {
                r.run();
            }
        }
    }

    static List<long[]> ask(ActivityApi api, long since, int wait) throws IOException {
        Map<String, String> q = new HashMap<>();
        q.put("since", Long.toString(since));
        if (wait > 0) {
            q.put("wait", Integer.toString(wait));
        }
        FsApi.Reply r = api.handle("/activity/log", q);
        Map<String, Object> m = Json.parseObject(new String(r.body, StandardCharsets.UTF_8));
        List<long[]> out = new ArrayList<>();
        for (Map<String, Object> o : Json.objects(m, "rows")) {
            out.add(new long[]{Json.num(o, "t", 0), Json.num(o, "port", 0)});
        }
        return out;
    }

    /** The old code: every row from the first, the newer ones, at most 500. */
    static List<long[]> brute(ActivityLog log, long since) throws IOException {
        List<long[]> out = new ArrayList<>();
        for (ActivityEntry e : log.readAll()) {
            if (e.whenMs > since) {
                out.add(new long[]{e.whenMs, e.port});
                if (out.size() >= ActivityApi.MAX_ROWS) {
                    break;
                }
            }
        }
        return out;
    }

    static boolean same(List<long[]> a, List<long[]> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i)[0] != b.get(i)[0] || a.get(i)[1] != b.get(i)[1]) {
                return false;
            }
        }
        return true;
    }

    /** Round 76 (F9): all of the old answer in its order, more only as rows not newer than since, nothing this asker had before. */
    static boolean covers(List<long[]> old, List<long[]> got, long since, java.util.Set<Long> had) {
        int k = 0;
        for (long[] g : got) {
            if (k < old.size() && old.get(k)[0] == g[0] && old.get(k)[1] == g[1]) {
                k++;
            } else if (g[0] > since) {
                return false;
            }
            if (!had.add(g[1])) {
                return false;
            }
        }
        return k == old.size() || got.size() >= ActivityApi.MAX_ROWS;
    }

    static long next(long since, List<long[]> rows) {
        for (long[] r : rows) {
            since = Math.max(since, r[0]);
        }
        return since;
    }

    public static void main(String[] args) throws Exception {
        SecretKey key = ActivityCrypto.randomLogKey();
        File dir = Files.createTempDirectory("activity-cursor").toFile();

        // ---- a catch-up of 1,300 rows: every row once, in order, and about one decrypt per row (not one per row per page)
        {
            Counting sealer = new Counting(new AesGcmSealer(key));
            ActivityLog log = new ActivityLog(new ActivityRecordFile(new File(dir, "a.bin")), sealer);
            for (int i = 1; i <= 1300; i++) {
                log.append(new ActivityEntry(i * 10L, i, "app", "h" + i));
            }
            Fake f = new Fake();
            f.log = log;
            ActivityApi api = new ActivityApi(f);
            sealer.opens.set(0);
            long since = 0;
            List<long[]> all = new ArrayList<>();
            for (int page = 0; page < 10; page++) {
                List<long[]> got = ask(api, since, 0);
                if (got.isEmpty()) {
                    break;
                }
                all.addAll(got);
                since = next(since, got);
            }
            boolean inOrder = all.size() == 1300;
            for (int i = 0; inOrder && i < all.size(); i++) {
                inOrder = all.get(i)[0] == (i + 1) * 10L;
            }
            check(inOrder, "catch-up: all 1,300 rows once, in order (got " + all.size() + ")");
            check(sealer.opens.get() <= 1300 + 10, "catch-up opens each row about once (opens " + sealer.opens.get() + ")");

            // a quiet ask now opens nothing at all
            sealer.opens.set(0);
            check(ask(api, since, 0).isEmpty() && sealer.opens.get() == 0, "a quiet ask opens nothing (opens " + sealer.opens.get() + ")");

            // F7: a held ask that runs out with nothing appended reads once, not twice
            sealer.opens.set(0);
            long t0 = System.nanoTime();
            check(ask(api, since, 1).isEmpty(), "a held ask with nothing new answers empty");
            check((System.nanoTime() - t0) / 1_000_000L >= 900, "it held for the wait");
            check(sealer.opens.get() == 0, "and opened nothing (opens " + sealer.opens.get() + ")");

            // F7: a row appended while the ask is held is answered at once (the version was taken before the first look)
            final long s2 = since;
            final List<List<long[]>> box = new ArrayList<>();
            Thread th = new Thread(() -> {
                try {
                    box.add(ask(api, s2, 20));
                } catch (IOException e) {
                    box.add(null);
                }
            });
            t0 = System.nanoTime();
            th.start();
            Thread.sleep(200);
            log.append(new ActivityEntry(99_999, 7, "app", "late"));
            f.bump();
            th.join(5000);
            check(!box.isEmpty() && box.get(0) != null && box.get(0).size() == 1 && box.get(0).get(0)[0] == 99_999,
                    "a row appended during the hold comes back");
            check((System.nanoTime() - t0) / 1_000_000L < 5000, "without waiting for the 20 s timeout");
        }

        // ---- differential: random appends (times out of order too), trims, wipes, two askers, the 500 cap
        {
            Random rnd = new Random(60);
            ActivityLog log = new ActivityLog(new ActivityRecordFile(new File(dir, "d.bin")), new AesGcmSealer(key));
            Fake f = new Fake();
            f.log = log;
            ActivityApi api = new ActivityApi(f);
            long sinceA = 0;
            long sinceB = 0;
            long t = 1000;
            int asks = 0;
            int mismatches = 0;
            int port = 0; // each row's own number
            java.util.Set<Long> hadA = new java.util.HashSet<>();
            java.util.Set<Long> hadB = new java.util.HashSet<>();
            String pad = new String(new char[60]).replace('\0', 'x');
            for (int step = 0; step < 1500; step++) {
                int n = rnd.nextInt(10);
                for (int i = 0; i < n; i++) {
                    t += rnd.nextInt(5) - 1; // sometimes the same time, sometimes back in time
                    log.append(new ActivityEntry(t, ++port, "app", pad + step));
                }
                if (step == 1000) {
                    log.wipe();
                }
                if (rnd.nextInt(3) == 0) {
                    List<long[]> want = brute(log, sinceA);
                    List<long[]> got = ask(api, sinceA, 0);
                    asks++;
                    if (!covers(want, got, sinceA, hadA)) {
                        mismatches++;
                    }
                    sinceA = next(sinceA, got);
                }
                if (rnd.nextInt(7) == 0) {
                    List<long[]> want = brute(log, sinceB);
                    List<long[]> got = ask(api, sinceB, 0);
                    asks++;
                    if (!covers(want, got, sinceB, hadB)) {
                        mismatches++;
                    }
                    sinceB = next(sinceB, got);
                }
                if (rnd.nextInt(200) == 0) {
                    sinceA = 0; // a restarted viewer asks from the start again
                    hadA.clear();
                }
                if (step == 1000 || rnd.nextInt(300) == 0) {
                    sinceB = Math.max(0, sinceB - 50); // an asker that lost an answer asks from an earlier point
                    hadB.clear();
                }
            }
            check(asks > 300, "the differential asked often (" + asks + ")");
            check(mismatches == 0, "every answer holds the old read-everything answer, and more only as rows never given before (" + mismatches + " differ)");
        }

        // ---- a trim really happens and the next ask still matches (the epoch moved)
        {
            ActivityLog log = new ActivityLog(new ActivityRecordFile(new File(dir, "t.bin")), new AesGcmSealer(key));
            Fake f = new Fake();
            f.log = log;
            ActivityApi api = new ActivityApi(f);
            String pad = new String(new char[200]).replace('\0', 'y');
            long since = 0;
            long t = 0;
            int mismatches = 0;
            int trims = 0;
            long lastSize = 0;
            for (int i = 0; i < 12_000; i++) {
                log.append(new ActivityEntry(++t, 443, "app", pad));
                long size = new File(dir, "t.bin").length();
                if (size < lastSize) {
                    trims++;
                }
                lastSize = size;
                if (i % 97 == 0) {
                    List<long[]> want = brute(log, since);
                    List<long[]> got = ask(api, since, 0);
                    if (!same(want, got)) {
                        mismatches++;
                    }
                    since = next(since, got);
                }
            }
            check(trims > 0, "the size cap trimmed the log (" + trims + " trims)");
            check(mismatches == 0, "answers across trims equal the old ones (" + mismatches + " differ)");
        }

        // ---- another ActivityLog object rewrites the same file (a late writer of the run before): the next ask is still right
        {
            File fo = new File(dir, "o.bin");
            ActivityLog served = new ActivityLog(new ActivityRecordFile(fo), new AesGcmSealer(key));
            Fake f = new Fake();
            f.log = served;
            ActivityApi api = new ActivityApi(f);
            String pad = new String(new char[80]).replace('\0', 'z');
            for (int i = 1; i <= 20; i++) {
                served.append(new ActivityEntry(i, 1, "app", "h"));
            }
            long since = next(0, ask(api, 0, 0));
            ActivityLog other = new ActivityLog(new ActivityRecordFile(fo), new AesGcmSealer(key));
            other.wipe();
            for (int i = 21; i <= 60; i++) {
                other.append(new ActivityEntry(i, 2, "app", pad)); // longer rows: the old offset now falls inside one
            }
            List<long[]> got = ask(api, since, 0);
            check(got.size() == 40 && same(brute(served, since), got), "a rewrite by another object is seen: all 40 new rows (got " + got.size() + ")");
        }

        // ---- the log is locked (or switched off) while an ask is held: the answer says so, with no new row to wake it
        {
            ActivityLog log = new ActivityLog(new ActivityRecordFile(new File(dir, "l.bin")), new AesGcmSealer(key));
            Fake f = new Fake();
            f.log = log;
            ActivityApi api = new ActivityApi(f);
            Thread locker = new Thread(() -> {
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ignored) {
                    // the check below fails then
                }
                f.log = null;
            });
            locker.start();
            Map<String, String> q = new HashMap<>();
            q.put("wait", "1");
            FsApi.Reply r = api.handle("/activity/log", q);
            locker.join();
            Map<String, Object> m = Json.parseObject(new String(r.body, StandardCharsets.UTF_8));
            check(Boolean.TRUE.equals(m.get("locked")), "locked during the hold: the answer says locked (" + m + ")");
        }

        // ---- the viewer's own incremental read: readFrom + endsWith
        {
            File fl = new File(dir, "v.bin");
            ActivityRecordFile rf = new ActivityRecordFile(fl);
            ActivityLog log = new ActivityLog(rf, new AesGcmSealer(key));
            for (int i = 1; i <= 50; i++) {
                log.append(new ActivityEntry(i, 1, "app", "h"));
            }
            ActivityRecordFile reader = new ActivityRecordFile(fl);
            ActivityRecordFile.Chunk c = reader.readFrom(0);
            check(c.records.size() == 50 && c.end == fl.length(), "a read from 0 has every record and ends at the file's end");
            check(reader.endsWith(c.end, c.lastLen, c.lastHead), "unchanged: the last record is still where it was");
            log.append(new ActivityEntry(51, 1, "app", "h"));
            log.append(new ActivityEntry(52, 1, "app", "h"));
            check(reader.endsWith(c.end, c.lastLen, c.lastHead), "appended: the last record is still where it was");
            ActivityRecordFile.Chunk c2 = reader.readFrom(c.end);
            List<ActivityEntry> more = log.open(c2.records);
            check(more.size() == 2 && more.get(0).whenMs == 51 && more.get(1).whenMs == 52, "the read from the old end has only the 2 new rows");
            check(!reader.endsWith(c.end, c.lastLen + 1, c.lastHead), "a different length is not the same record");
            byte[] head = c.lastHead.clone();
            head[0] ^= 1;
            check(!reader.endsWith(c.end, c.lastLen, head), "a different head is not the same record");
            // rewritten (as a trim does): a fresh set of records, longer than the old end
            List<byte[]> raw = rf.readAll();
            List<byte[]> fresh = new ArrayList<>();
            for (int i = 0; i < raw.size(); i++) {
                fresh.add(new AesGcmSealer(key).seal(new ActivityEntry(1000 + i, 1, "app", "hh").encode(),
                        "linkmeter.activitylog.row.v1".getBytes(StandardCharsets.UTF_8)));
            }
            rf.replaceAll(fresh);
            check(fl.length() >= c2.end && !reader.endsWith(c2.end, c2.lastLen, c2.lastHead), "after a rewrite the old end is not trusted");
            log.wipe();
            check(!reader.endsWith(c2.end, c2.lastLen, c2.lastHead), "after a wipe the old end is not trusted");
            check(reader.readFrom(0).records.isEmpty(), "a wiped log reads empty");
            // a half-written tail is not counted
            log.append(new ActivityEntry(1, 1, "app", "h"));
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(fl, true)) {
                o.write(new byte[]{0, 0, 0, 50, 1, 2, 3});
            }
            ActivityRecordFile.Chunk c3 = reader.readFrom(0);
            check(c3.records.size() == 1 && c3.end == fl.length() - 7, "a half-written tail is not inside the end");
            check(ActivityLocalRead.plan(100, 100, true) == ActivityLocalRead.APPEND, "plan: same length, prefix ok: append (reads nothing new)");
            check(ActivityLocalRead.plan(200, 100, true) == ActivityLocalRead.APPEND, "plan: longer, prefix ok: append");
            check(ActivityLocalRead.plan(50, 100, true) == ActivityLocalRead.FULL, "plan: shorter: full");
            check(ActivityLocalRead.plan(200, 100, false) == ActivityLocalRead.FULL, "plan: prefix changed: full");
            check(ActivityLocalRead.plan(200, -1, true) == ActivityLocalRead.FULL, "plan: nothing read yet: full");
        }

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
