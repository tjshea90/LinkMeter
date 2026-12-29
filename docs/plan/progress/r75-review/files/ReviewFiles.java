package com.tj.linkmeter;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Throwaway proofs for the review of round 75 (not part of the app). */
public final class ReviewFiles {
    /** Shared storage as Android gives it: names differ only by capitals = the same file. */
    static final class CiStore implements Store {
        final DiskStore d;
        CiStore(File root, String id) throws IOException { d = new DiskStore(root, id); }
        String real(String path) throws IOException {
            String cur = "/";
            for (String part : FsPath.clean(path).split("/")) {
                if (part.isEmpty()) continue;
                String hit = part;
                File dir = d.resolve(cur);
                String[] names = dir.list();
                if (names != null && !Arrays.asList(names).contains(part)) {
                    for (String n : names) if (n.equalsIgnoreCase(part)) { hit = n; break; }
                }
                cur = FsPath.join(cur, hit);
            }
            return cur;
        }
        public String id() { return d.id(); }
        public FsEntry stat(String p) throws IOException { return d.stat(real(p)); }
        public List<FsEntry> list(String p, boolean c) throws IOException { return d.list(real(p), c); }
        public InputStream read(String p, long o) throws IOException { return d.read(real(p), o); }
        public void write(String p, InputStream s, long l, long t, Progress g) throws IOException { d.write(real(p), s, l, t, g); }
        public void mkdirs(String p) throws IOException { d.mkdirs(real(p)); }
        public void delete(String p) throws IOException { d.delete(real(p)); }
        public boolean rename(String a, String b) throws IOException { return d.rename(real(a), real(b)); }
        public boolean copyWithin(String a, String b, Progress g) { return false; }
    }

    static void put(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    static TreeMap<String, String> all(File root) throws IOException {
        TreeMap<String, String> m = new TreeMap<>();
        walk(root, "", m);
        return m;
    }
    static void walk(File d, String rel, Map<String, String> m) throws IOException {
        for (File f : Objects.requireNonNull(d.listFiles())) {
            if (f.isDirectory()) { m.put(rel + "/" + f.getName() + "/", "(dir)"); walk(f, rel + "/" + f.getName(), m); }
            else m.put(rel + "/" + f.getName(), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
    }

    public static void main(String[] a) throws Exception {
        keepBoth();
        keepBothFolder();
        deadLink();
    }

    static void keepBoth() throws Exception {
        File t = Files.createTempDirectory("lmrev").toFile();
        File s = new File(t, "s"), d = new File(t, "d");
        put(new File(s, "IMG_1.JPG"), "incoming");
        put(new File(d, "x/img_1.jpg"), "EXISTING");
        CiStore src = new CiStore(s, "tab"), dst = new CiStore(d, "phone");
        TransferEngine.Plan p = TransferEngine.plan(src, Arrays.asList("/IMG_1.JPG"));
        TransferEngine.Result r = TransferEngine.run(p, src, dst, "/x", false, TransferEngine.Policy.BOTH, null, null, null);
        System.out.println("D2 keep both, file:   " + r.summary(false) + " errors=" + r.errors + "  destination now: " + all(d));
    }

    static void keepBothFolder() throws Exception {
        File t = Files.createTempDirectory("lmrev").toFile();
        File s = new File(t, "s"), d = new File(t, "d");
        put(new File(s, "Album/IMG_1.JPG"), "incoming");
        put(new File(d, "x/album/img_1.jpg"), "EXISTING");
        CiStore src = new CiStore(s, "tab"), dst = new CiStore(d, "phone");
        TransferEngine.Plan p = TransferEngine.plan(src, Arrays.asList("/Album"));
        TransferEngine.Result r = TransferEngine.run(p, src, dst, "/x", true, TransferEngine.Policy.BOTH, null, null, null);
        System.out.println("D2 keep both, in a merged folder, move: " + r.summary(true) + " errors=" + r.errors + "  destination now: " + all(d) + " source now: " + all(s));
    }

    /** D1: the destination folder has 12,000 items, the link dies at the moment the free name is looked for. */
    static void deadLink() throws Exception {
        final int[] stats = {0};
        final boolean[] cancelled = {false};
        Store dst = new Store() {
            boolean dead;
            public String id() { return "phone"; }
            public FsEntry stat(String p) throws IOException {
                if (dead) { stats[0]++; if (stats[0] == 5) cancelled[0] = true; throw new IOException("no route"); }
                FsEntry e = new FsEntry(); e.name = FsPath.name(p); e.dir = !p.endsWith(".jpg"); return e;
            }
            public List<FsEntry> list(String d, boolean c) {
                List<FsEntry> l = new ArrayList<>();
                for (int i = 0; i < DiskStore.MAX_LIST; i++) { FsEntry e = new FsEntry(); e.name = "f" + i; l.add(e); }
                dead = true;
                return l;
            }
            public InputStream read(String p, long o) throws IOException { throw new IOException("no route"); }
            public void write(String p, InputStream s, long l, long t, Progress g) throws IOException { throw new IOException("no route"); }
            public void mkdirs(String p) { }
            public void delete(String p) throws IOException { throw new IOException("no route"); }
            public boolean rename(String a, String b) { return false; }
            public boolean copyWithin(String a, String b, Progress g) { return false; }
        };
        File t = Files.createTempDirectory("lmrev").toFile();
        put(new File(t, "a.jpg"), "x");
        DiskStore src = new DiskStore(t, "tab");
        TransferEngine.Plan p = TransferEngine.plan(src, Arrays.asList("/a.jpg"));
        long t0 = System.nanoTime();
        TransferEngine.Result r = TransferEngine.run(p, src, dst, "/x", false, TransferEngine.Policy.BOTH, null, null, () -> cancelled[0]);
        System.out.println("D1 dead link while a free name is looked for: " + stats[0] + " requests after the link died (Stop was pressed after the 5th), cancelled=" + r.cancelled + " errors=" + r.errors);
    }
}
