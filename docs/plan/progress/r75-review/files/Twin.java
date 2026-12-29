package com.tj.linkmeter;

import java.io.*;
import java.util.*;

/** S1: one folder reached under two spellings (storage that ignores capitals); cut here, pasted "there" (throwaway). */
public final class Twin {
    static File fresh() throws IOException {
        File t = java.nio.file.Files.createTempDirectory("lmtwin").toFile();
        ReviewFiles.put(new File(t, "documents/a.pdf"), "the only copy of A");
        ReviewFiles.put(new File(t, "documents/Work/b.txt"), "the only copy of B");
        ReviewFiles.put(new File(t, "documents/Work/deep/c.txt"), "the only copy of C");
        return t;
    }
    static void go(String what, List<String> paths, String dst, boolean move, TransferEngine.Policy pol) throws Exception {
        File t = fresh();
        ReviewFiles.CiStore s = new ReviewFiles.CiStore(t, "phone");
        TransferEngine.Plan p = TransferEngine.plan(s, paths);
        TransferEngine.Result r = TransferEngine.run(p, s, s, dst, move, pol, null, null, null);
        TreeMap<String, String> left = ReviewFiles.all(t);
        String all = left.values().toString();
        int lost = 0; for (String x : new String[] {"of A", "of B", "of C"}) if (!all.contains(x)) lost++;
        System.out.println(what + (move ? " cut" : " copied") + " " + paths + ", pasted into " + dst + ", " + pol + ": " + r.summary(move) + " errors=" + r.errors + " | FILES LOST: " + lost + " | left: " + left.keySet());
    }
    public static void main(String[] a) throws Exception {
        for (TransferEngine.Policy p : new TransferEngine.Policy[] {TransferEngine.Policy.REPLACE, TransferEngine.Policy.BOTH, TransferEngine.Policy.SKIP}) {
            go("1 file,  ", Arrays.asList("/documents/a.pdf"), "/Documents", true, p);
            go("folder,  ", Arrays.asList("/documents/Work"), "/Documents", true, p);
        }
        go("all,     ", Arrays.asList("/documents/a.pdf", "/documents/Work"), "/Documents", true, TransferEngine.Policy.REPLACE);
        go("copy,    ", Arrays.asList("/documents/a.pdf", "/documents/Work"), "/Documents", false, TransferEngine.Policy.REPLACE);
        go("copy,    ", Arrays.asList("/documents/a.pdf", "/documents/Work"), "/Documents", false, TransferEngine.Policy.BOTH);
        go("into itself,", Arrays.asList("/documents"), "/Documents/Work", true, TransferEngine.Policy.BOTH);
        go("into itself,", Arrays.asList("/documents"), "/Documents/Work", false, TransferEngine.Policy.BOTH);
    }
}
