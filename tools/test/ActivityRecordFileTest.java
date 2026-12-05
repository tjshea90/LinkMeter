package com.tj.linkmeter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Tests ActivityRecordFile (docs/plan/progress/network-activity-log.md): records come back in order, a half-written tail (a
 * crash mid-write) is excluded from reading and dropped by the next append rather than corrupting the file, replaceAll keeps
 * exactly what it is given, and wipe really removes the file. Not part of the app.
 */
public final class ActivityRecordFileTest {
    private static int checks;
    private static int fails;

    private ActivityRecordFileTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("activity-record").toFile();
        File f = new File(dir, "log.bin");
        ActivityRecordFile log = new ActivityRecordFile(f);

        yes(log.readAll().isEmpty(), "a file that does not exist yet reads as empty, not an error");
        yes(log.sizeBytes() == 0, "and its size is 0");

        log.append(bytes("one"));
        log.append(bytes("two"));
        log.append(bytes("three"));
        List<byte[]> all = log.readAll();
        yes(all.size() == 3, "three appended records come back as three");
        yes(str(all.get(0)).equals("one") && str(all.get(1)).equals("two") && str(all.get(2)).equals("three"), "in the order they were appended");

        log.append(new byte[0]);
        yes(log.readAll().size() == 4 && log.readAll().get(3).length == 0, "an empty record is still a record, not a reason to stop reading");

        // a half-written tail: a length was written but not all of its bytes (as a crash mid-write would leave it)
        long goodLen = log.lengthOfCompleteRecords();
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.seek(raf.length());
            raf.write(new byte[]{0, 0, 0, 50}); // claims 50 bytes are coming
            raf.write(new byte[]{1, 2, 3}); // only 3 actually arrive
        }
        List<byte[]> withTail = log.readAll();
        yes(withTail.size() == 4, "the half-written record after a good tail is never returned by readAll");
        yes(log.lengthOfCompleteRecords() == goodLen, "and it is not counted as part of the complete length either");

        log.append(bytes("after the crash"));
        List<byte[]> afterRecover = log.readAll();
        yes(afterRecover.size() == 5 && str(afterRecover.get(4)).equals("after the crash"),
                "appending after a half-written tail drops the garbage and adds the new record cleanly");
        yes(log.sizeBytes() == goodLen + 4 + "after the crash".length(), "the file's size reflects exactly the good records, nothing of the dropped tail");

        // a length claiming an absurd size is treated as the end of the good data, not read as a huge allocation
        File f2 = new File(dir, "log2.bin");
        try (FileOutputStream out = new FileOutputStream(f2)) {
            out.write(bytesWithLen("real"));
            out.write(new byte[]{0x7F, 0x00, 0x00, 0x00}); // a huge, clearly-bogus length
            out.write(new byte[]{9, 9, 9});
        }
        ActivityRecordFile log2 = new ActivityRecordFile(f2);
        List<byte[]> onlyReal = log2.readAll();
        yes(onlyReal.size() == 1 && str(onlyReal.get(0)).equals("real"), "a bogus huge length stops reading cleanly instead of trying to allocate it");

        // the realistic crash case: a BRAND NEW ActivityRecordFile object (as a fresh process after a restart would make),
        // whose FIRST EVER call is append() on a file a previous process already left with a half-written tail
        File f3 = new File(dir, "log3.bin");
        try (RandomAccessFile raf = new RandomAccessFile(f3, "rw")) {
            raf.write(bytesWithLen("earlier"));
            raf.write(new byte[]{0, 0, 0, 40}); // a length claiming 40 bytes
            raf.write(new byte[]{5, 6, 7}); // only 3 actually arrived before the crash
        }
        ActivityRecordFile freshAfterCrash = new ActivityRecordFile(f3);
        freshAfterCrash.append(bytes("first call after restart"));
        List<byte[]> afterCrashRestart = freshAfterCrash.readAll();
        yes(afterCrashRestart.size() == 2, "a fresh object's very first append still finds and drops a tail left by an earlier process");
        yes(str(afterCrashRestart.get(0)).equals("earlier") && str(afterCrashRestart.get(1)).equals("first call after restart"),
                "the good earlier record survives, the crash tail is gone, and the new record is clean");

        // replaceAll: exactly what is given, nothing more, nothing less
        List<byte[]> replacement = new ArrayList<>();
        replacement.add(bytes("x"));
        replacement.add(bytes("y"));
        log.replaceAll(replacement);
        List<byte[]> afterReplace = log.readAll();
        yes(afterReplace.size() == 2 && str(afterReplace.get(0)).equals("x") && str(afterReplace.get(1)).equals("y"), "replaceAll holds exactly what it was given");

        log.wipe();
        yes(!f.exists(), "wipe really deletes the file");
        yes(log.readAll().isEmpty(), "and reading it afterward is empty, not an error");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static byte[] bytes(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] bytesWithLen(String s) {
        byte[] b = bytes(s);
        byte[] out = new byte[4 + b.length];
        out[0] = (byte) (b.length >>> 24);
        out[1] = (byte) (b.length >>> 16);
        out[2] = (byte) (b.length >>> 8);
        out[3] = (byte) b.length;
        System.arraycopy(b, 0, out, 4, b.length);
        return out;
    }

    private static String str(byte[] b) {
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }
}
