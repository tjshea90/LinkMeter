package com.tj.linkmeter;

import java.io.*;
import java.nio.file.Paths;

/** The phone's own copy job (DiskStore.copyTree) of a folder into itself under another spelling; a link stands for the storage that ignores capitals. */
public final class TwinCopy {
    static long[] count(File d) { long n = 0, b = 0, deep = 0; File[] k = d.listFiles(); if (k != null) for (File f : k) { if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue; if (f.isDirectory()) { long[] x = count(f); n += x[0]; b += x[1]; deep = Math.max(deep, x[2] + 1); } else { n++; b += f.length(); } } return new long[] {n, b, deep}; }
    public static void main(String[] a) throws Exception {
        File t = java.nio.file.Files.createTempDirectory("lmtwin").toFile();
        ReviewFiles.put(new File(t, "documents/a.pdf"), "the only copy of A");
        ReviewFiles.put(new File(t, "documents/Work/b.txt"), "the only copy of B");
        java.nio.file.Files.createSymbolicLink(new File(t, "Documents").toPath(), Paths.get("documents"));
        DiskStore s = new DiskStore(t, "phone"); long[] before = count(t); String said = "no error";
        final long[] bytes = {0};
        try { s.copyTree("/documents", "/Documents/Work/documents", n -> { bytes[0] += n; if (bytes[0] > 50_000_000L) throw new IOException("(stopped by the test)"); }); } catch (IOException e) { said = e.getMessage(); } catch (StackOverflowError e) { said = "StackOverflowError"; }
        long[] after = count(t);
        System.out.println("copy /documents into /Documents/Work: " + before[0] + " files before, " + after[0] + " after, " + after[2] + " folders deep, " + bytes[0] + " bytes written; said: " + (said.length() > 160 ? said.substring(0, 160) + "..." : said));
        System.exit(0);
    }
}
