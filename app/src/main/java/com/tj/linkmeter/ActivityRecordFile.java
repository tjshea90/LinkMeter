package com.tj.linkmeter;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * No Android in here (tested in tools/test/ActivityRecordFileTest.java). One growing file of opaque byte records, each stored as
 * a 4-byte big-endian length then that many bytes, appended one at a time so that adding an entry never has to rewrite what came
 * before it (unlike {@link BlobStore}, which rewrites the whole blob on every write: fine for Texts' choices, wrong for a log
 * that may grow one row at a time all day). {@link ActivityLog} is what actually seals and makes sense of each record; this class
 * only ever sees opaque bytes.
 *
 * <p>A record half-written when the process died (the length was written but not all of the bytes, or not even the length) is
 * never mistaken for a real one: {@link #readAll} stops at the first record it cannot read whole, the same way a truncated tail
 * of ANY append-only log is handled, and the first {@link #append} after that quietly drops the unreadable tail before adding
 * the new record, so one bad shutdown costs at most the records after the last complete one, never the whole file. That check
 * runs only ONCE per {@code ActivityRecordFile} object (cached in {@link #knownGoodLength}), not on every append: a capture
 * engine that appends one row per site visited, all day, needs this to cost O(1), not a full rescan of a file that may hold tens
 * of thousands of earlier rows by then.
 */
final class ActivityRecordFile {
    private final File file;
    /** -1 until the first append (or an explicit {@link #lengthOfCompleteRecords} call) has settled it; from then on, kept in
     * step by every method that changes the file, so append() never has to rescan the whole file to find its own end. */
    private long knownGoodLength = -1;

    ActivityRecordFile(File file) {
        this.file = file;
    }

    /** Every complete record in the file, oldest first. Stops (without throwing) at the first incomplete or malformed length it
     * finds, which can only be an unfinished write at the very end. */
    synchronized List<byte[]> readAll() throws IOException {
        return readFrom(0).records;
    }

    /** What one {@link #readFrom} found: the complete records from the offset on, the file offset just after each one, the
     * offset after the last complete one, and that last record's length and first 12 bytes (a sealed row starts with its
     * random IV, so these tell whether the same record is still at the same place later: see {@link #endsWith}). */
    static final class Chunk {
        final List<byte[]> records = new ArrayList<>();
        long[] ends = new long[16];
        long end;
        int lastLen = -1;
        byte[] lastHead;

        long endOf(int i) {
            return ends[i];
        }
    }

    /** The complete records from {@code offset} on (round 60, F8/F9: only what was appended since an earlier read is read and
     * decrypted, not the whole file again). {@code offset} must be 0 or an end offset an earlier read of this same file gave
     * ({@link Chunk#end}); the callers make sure of that (ActivityLog's epoch, the viewer's {@link #endsWith}). */
    synchronized Chunk readFrom(long offset) throws IOException {
        Chunk c = new Chunk();
        c.end = Math.max(0, offset);
        if (!file.isFile() || file.length() <= c.end) {
            return c;
        }
        try (FileInputStream fin = new FileInputStream(file)) {
            fin.getChannel().position(c.end);
            InputStream in = new BufferedInputStream(fin, 8192); // records are small: one read per 8 KB, not two per record
            byte[] lenBuf = new byte[4];
            long pos = c.end;
            while (true) {
                int got = readFully(in, lenBuf, 4);
                if (got < 4) {
                    break; // a trailing partial length: nothing more to read
                }
                int len = ((lenBuf[0] & 0xFF) << 24) | ((lenBuf[1] & 0xFF) << 16) | ((lenBuf[2] & 0xFF) << 8) | (lenBuf[3] & 0xFF);
                if (len < 0 || len > 16 * 1024 * 1024) { // a sealed Activity Log entry is tiny; this only guards against reading garbage as a huge length
                    break;
                }
                byte[] data = new byte[len];
                if (readFully(in, data, len) < len) {
                    break; // the length was written but the body never finished
                }
                pos += 4L + len;
                if (c.records.size() == c.ends.length) {
                    c.ends = java.util.Arrays.copyOf(c.ends, c.ends.length * 2);
                }
                c.ends[c.records.size()] = pos;
                c.records.add(data);
            }
            c.end = pos;
            if (!c.records.isEmpty()) {
                byte[] last = c.records.get(c.records.size() - 1);
                c.lastLen = last.length;
                c.lastHead = java.util.Arrays.copyOf(last, Math.min(HEAD, last.length));
            }
        }
        return c;
    }

    static final int HEAD = 12;

    /** True if the record that ended at {@code end} in an earlier read ({@code lastLen} bytes, starting with {@code head}) is
     * still there: the file was only appended to since, not trimmed, wiped or rewritten (a rewrite would have to put the same
     * length AND the same 12 random IV bytes at the same place). */
    synchronized boolean endsWith(long end, int lastLen, byte[] head) {
        if (lastLen < 0 || head == null || end < 4L + lastLen || !file.isFile() || file.length() < end) {
            return false;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(end - lastLen - 4);
            if (raf.readInt() != lastLen) {
                return false;
            }
            byte[] got = new byte[head.length];
            raf.readFully(got);
            return java.util.Arrays.equals(got, head);
        } catch (IOException e) {
            return false;
        }
    }

    /** Appends one record. The FIRST call (per object) drops a half-written tail first, if there is one (see {@link #readAll});
     * every call after that is a plain, cheap append, trusting what this object has already written itself. */
    synchronized void append(byte[] record) throws IOException {
        if (knownGoodLength < 0) {
            long good = lengthOfCompleteRecords(); // one scan, only ever the first time this object appends anything
            if (file.isFile() && file.length() != good) {
                try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                    raf.setLength(good); // drop a half-written tail, once, before this object ever appends to the file
                }
            }
            knownGoodLength = good;
        }
        byte[] framed = new byte[4 + record.length]; // length and record in one write: one system call instead of two
        framed[0] = (byte) (record.length >>> 24);
        framed[1] = (byte) (record.length >>> 16);
        framed[2] = (byte) (record.length >>> 8);
        framed[3] = (byte) record.length;
        System.arraycopy(record, 0, framed, 4, record.length);
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.seek(knownGoodLength);
            raf.write(framed);
        }
        knownGoodLength += 4L + record.length;
    }

    /** How many bytes at the start of the file are complete, readable records (used by {@link #append} to drop a half-written
     * tail, and by callers deciding whether the file has grown past a size cap). */
    synchronized long lengthOfCompleteRecords() throws IOException {
        if (!file.isFile()) {
            return 0;
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file), 8192)) { // records are small: one read per 8 KB, not two per record
            long pos = 0;
            byte[] lenBuf = new byte[4];
            byte[] scratch = new byte[4096]; // one for the whole scan (round 76, F39: one per row before)
            while (true) {
                int got = readFully(in, lenBuf, 4);
                if (got < 4) {
                    return pos;
                }
                int len = ((lenBuf[0] & 0xFF) << 24) | ((lenBuf[1] & 0xFF) << 16) | ((lenBuf[2] & 0xFF) << 8) | (lenBuf[3] & 0xFF);
                if (len < 0 || len > 16 * 1024 * 1024) {
                    return pos;
                }
                long skipped = skipFully(in, len, scratch);
                if (skipped < len) {
                    return pos;
                }
                pos += 4 + len;
            }
        }
    }

    /** Replaces the file's contents with just these records (oldest first), used to trim old entries once the file has grown
     * past the Activity Log's size cap. All or nothing: a crash mid-write leaves the OLD file in place, never a half-new one. */
    synchronized void replaceAll(List<byte[]> records) throws IOException {
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot make " + dir);
        }
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        long total = 0;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
            for (byte[] r : records) {
                out.write(new byte[]{(byte) (r.length >>> 24), (byte) (r.length >>> 16), (byte) (r.length >>> 8), (byte) r.length});
                out.write(r);
                total += 4L + r.length;
            }
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        knownGoodLength = total; // this object just wrote every byte itself: nothing left to rescan for
    }

    synchronized void wipe() {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        knownGoodLength = 0;
    }

    synchronized long sizeBytes() {
        return file.isFile() ? file.length() : 0;
    }

    private static int readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) {
                break;
            }
            off += n;
        }
        return off;
    }

    private static long skipFully(InputStream in, long len, byte[] scratch) throws IOException {
        long skipped = 0;
        while (skipped < len) {
            int n = in.read(scratch, 0, (int) Math.min(scratch.length, len - skipped));
            if (n < 0) {
                break;
            }
            skipped += n;
        }
        return skipped;
    }
}
