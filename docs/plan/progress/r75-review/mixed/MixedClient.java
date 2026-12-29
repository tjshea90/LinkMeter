package com.tj.linkmeter;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;

/** The tablet's side: random copies and moves in every direction, with cut links, lost answers, cancels and files that appear meanwhile. */
public final class MixedClient {
    static int next = 1;
    static Random g;

    static void put(File f, String s) throws IOException { f.getParentFile().mkdirs(); Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8)); f.setLastModified(1_700_000_000_000L + g.nextInt(100_000) * 1000L); }
    static String fresh() { StringBuilder sb = new StringBuilder("#" + (next++) + ":"); int n = g.nextInt(5) == 0 ? g.nextInt(200_000) : g.nextInt(300); for (int i = 0; i < n; i++) sb.append((char) ('a' + (i * 7 + next) % 26)); return sb.toString(); }
    static void tree(File d, int depth, int max) throws IOException {
        d.mkdirs(); int n = g.nextInt(max + 1);
        for (int i = 0; i < n; i++) { String name = (g.nextBoolean() ? "f" : "d") + g.nextInt(5); File f = new File(d, name); if (f.exists()) continue; if (depth > 0 && name.startsWith("d")) tree(f, depth - 1, max); else put(f, fresh()); }
    }
    static void wipe(File f) { File[] k = f.listFiles(); if (k != null) for (File x : k) { wipe(x); x.delete(); } }
    static TreeMap<String, String> scan(File r) throws IOException { TreeMap<String, String> m = new TreeMap<>(); scan(r, "", m); return m; }
    static void scan(File d, String rel, Map<String, String> m) throws IOException { File[] k = d.listFiles(); if (k == null) return; for (File f : k) { if (f.isDirectory()) scan(f, rel + "/" + f.getName(), m); else if (!f.getName().endsWith(".lmpart")) { try { m.put(rel + "/" + f.getName(), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)); } catch (java.nio.file.NoSuchFileException e) { /* went */ } } } }

    /** Cuts the link now and then: before the phone hears it, after it did it (the answer is lost), or in the middle of a file. */
    static final class Cut implements RemoteStore.Link {
        final RemoteStore.Link in; final double p;
        Cut(RemoteStore.Link in, double p) { this.in = in; this.p = p; }
        public Client.Resp call(String m, String t, int ms) throws IOException {
            if (g.nextDouble() < p) throw new IOException("cut before"); Client.Resp r = in.call(m, t, ms); if (g.nextDouble() < p) throw new IOException("answer lost"); return r;
        }
        public Client.Stream get(String t, long o) throws IOException {
            if (g.nextDouble() < p) throw new IOException("cut before"); Client.Stream s = in.get(t, o);
            if (g.nextDouble() < p) { final InputStream x = s.in; final int[] left = {g.nextInt(3000)}; s.in = new FilterInputStream(x) { public int read(byte[] b, int off, int len) throws IOException { if (left[0] <= 0) throw new IOException("cut in the middle"); int n = super.read(b, off, Math.min(len, left[0])); if (n > 0) left[0] -= n; return n; } public int read() throws IOException { throw new IOException("cut"); } }; }
            return s;
        }
        public Client.Resp put(String t, InputStream src, long len, Client.Progress pr) throws IOException {
            if (g.nextDouble() < p) throw new IOException("cut before");
            if (g.nextDouble() < p) { final int[] left = {g.nextInt(3000)}; src = new FilterInputStream(src) { public int read(byte[] b, int off, int l) throws IOException { if (left[0] <= 0) throw new IOException("cut in the middle"); int n = super.read(b, off, Math.min(l, left[0])); if (n > 0) left[0] -= n; return n; } }; }
            Client.Resp r = in.put(t, src, len, pr); if (g.nextDouble() < p) throw new IOException("answer lost"); return r;
        }
    }

    public static void main(String[] a) throws Exception {
        Client.portOverride = Integer.parseInt(a[0]); File phoneDir = new File(a[1]), tabDir = new File(a[2]); int from = Integer.parseInt(a[3]), to = Integer.parseInt(a[4]);
        int lost = 0, wrong = 0, runs = 0, cuts = 0, cancels = 0, intr = 0, moved = 0;
        for (int seed = from; seed < to; seed++) {
            g = new Random(seed); next = 1; wipe(phoneDir); wipe(tabDir);
            boolean withCuts = g.nextInt(3) == 0, withIntruder = g.nextInt(4) == 0, withCancel = g.nextInt(5) == 0;
            tree(new File(phoneDir, "src"), 2, 4); tree(new File(tabDir, "src"), 2, 4); tree(new File(phoneDir, "dst"), 2, 4); tree(new File(tabDir, "dst"), 2, 4);
            RemoteStore.Link link = new PeerLink("127.0.0.1", FsProtocolTest.TOKEN); final Cut cut = new Cut(link, 0);
            RemoteStore phone = new RemoteStore(withCuts ? new Cut(link, 0.05) : link, "phone"); DiskStore tab = new DiskStore(tabDir, "tab");
            if (withCuts) { try { phone.info(); } catch (IOException e) { /* asked again later */ } }
            boolean srcPhone = g.nextBoolean(), dstPhone = g.nextInt(3) == 0 ? srcPhone : !srcPhone; Store s = srcPhone ? phone : tab, d = dstPhone ? phone : tab; final File sDir = srcPhone ? phoneDir : tabDir, dDir = dstPhone ? phoneDir : tabDir;
            String[] names = new File(sDir, "src").list(); if (names == null || names.length == 0) continue;
            Arrays.sort(names); List<String> roots = new ArrayList<>(); for (String n : names) if (g.nextInt(3) > 0) roots.add("/src/" + n); if (roots.isEmpty()) roots.add("/src/" + names[0]);
            boolean move = g.nextInt(3) > 0; String dstPath = g.nextInt(4) == 0 ? "/dst/new" + g.nextInt(3) : g.nextInt(6) == 0 ? "/src" : "/dst";
            if (g.nextInt(12) == 0) { File x = new File(sDir, roots.get(0).substring(1)); if (x.isDirectory()) dstPath = g.nextBoolean() ? "/src" : "/"; }
            TransferEngine.Policy pol = new TransferEngine.Policy[] {TransferEngine.Policy.BOTH, TransferEngine.Policy.SKIP, TransferEngine.Policy.REPLACE}[g.nextInt(3)];
            TreeMap<String, String> sBefore = scan(sDir), dBefore = scan(dDir);
            final AtomicBoolean stop = new AtomicBoolean(); final int cancelAt = withCancel ? g.nextInt(12) : Integer.MAX_VALUE; final AtomicInteger steps = new AtomicInteger();
            final Map<String, String> late = new ConcurrentSkipListMapX(); final int intrudeAt = withIntruder ? g.nextInt(10) : -1; final int iseed = g.nextInt(); final List<String> rr = roots;
            Runnable step = () -> { int k = steps.incrementAndGet(); if (k >= cancelAt) stop.set(true); if (k == intrudeAt) { Random q = new Random(iseed); File r = new File(sDir, rr.get(q.nextInt(rr.size())).substring(1)); if (r.isDirectory()) { File w = r; File[] sub = r.listFiles(File::isDirectory); if (sub != null && sub.length > 0 && q.nextBoolean()) w = sub[q.nextInt(sub.length)]; String c = "#late" + iseed; try { Files.write(new File(w, "late" + q.nextInt(3)).toPath(), c.getBytes(StandardCharsets.UTF_8)); late.put(c, ""); } catch (IOException e) { /* the folder is gone already */ } } } };
            TransferEngine.Result res = null; String err = "";
            try { TransferEngine.Plan p = TransferEngine.plan(new Steps(s, step), roots); res = TransferEngine.run(p, new Steps(s, step), new Steps(d, step), dstPath, move, pol, null, null, () -> stop.get()); } catch (IOException e) { err = e.getMessage(); }
            Thread.sleep(withCuts || withCancel ? 60 : 0);
            TreeMap<String, String> sAfter = scan(sDir), dAfter = scan(dDir); Set<String> all = new HashSet<>(sAfter.values()); all.addAll(dAfter.values());
            String what = "seed " + seed + " " + (srcPhone ? "phone" : "tablet") + "->" + (dstPhone ? "phone" : "tablet") + (move ? " move " : " copy ") + roots + " to " + dstPath + " " + pol + (withCuts ? " cuts" : "") + (withCancel ? " cancel" : "") + (withIntruder ? " late file" : "") + " -> " + (res == null ? "plan failed: " + err : res.summary(move) + " " + res.errors);
            runs++; if (withCuts) cuts++; if (withCancel) cancels++; if (!late.isEmpty()) intr++; if (move) moved++;
            for (Map.Entry<String, String> e : sBefore.entrySet()) { boolean chosen = false; for (String r : roots) chosen |= e.getKey().equals(r) || e.getKey().startsWith(r + "/");
                if (!all.contains(e.getValue())) { boolean replaced = pol == TransferEngine.Policy.REPLACE && srcPhone == dstPhone; if (!replaced) { lost++; System.out.println("LOST from the source: " + e.getKey() + " | " + what); } else { wrong++; System.out.println("(replaced on the same device?) " + e.getKey() + " | " + what); } }
                if (!move && !e.getValue().equals(sAfter.get(e.getKey())) && !(pol == TransferEngine.Policy.REPLACE && srcPhone == dstPhone)) { wrong++; System.out.println("COPY changed the source: " + e.getKey() + " | " + what); }
                if (!chosen && !e.getValue().equals(sAfter.get(e.getKey())) && !(pol == TransferEngine.Policy.REPLACE && srcPhone == dstPhone)) { wrong++; System.out.println("NOT CHOSEN but changed: " + e.getKey() + " | " + what); } }
            if (pol != TransferEngine.Policy.REPLACE) for (Map.Entry<String, String> e : dBefore.entrySet()) if (srcPhone != dstPhone && !e.getValue().equals(dAfter.get(e.getKey()))) { lost++; System.out.println("LOST at the destination: " + e.getKey() + " | " + what); }
            for (String c : late.keySet()) if (!all.contains(c)) { lost++; System.out.println("LOST late file | " + what); }
            if (move && res != null && !withCuts && !withCancel && late.isEmpty() && res.errors.isEmpty() && pol != TransferEngine.Policy.SKIP && res.skipped == 0) for (String r : roots) if (new File(sDir, r.substring(1)).exists() && !(srcPhone == dstPhone && FsPath.isSameOrUnder(r, dstPath))) { wrong++; System.out.println("MOVED but still at the source: " + r + " | " + what); }
        }
        System.out.println(runs + " stories (" + moved + " moves, " + cuts + " with cuts, " + cancels + " with a cancel, " + intr + " with a late file): " + lost + " lost, " + wrong + " otherwise wrong");
    }
    static final class ConcurrentSkipListMapX extends java.util.concurrent.ConcurrentSkipListMap<String, String> { }
    /** Tells of every step (for the cancel and the late file). */
    static final class Steps implements Store {
        final Store s; final Runnable r; Steps(Store s, Runnable r) { this.s = s; this.r = r; }
        public String id() { return s.id(); }
        public FsEntry stat(String p) throws IOException { r.run(); return s.stat(p); }
        public List<FsEntry> list(String d, boolean c) throws IOException { r.run(); return s.list(d, c); }
        public InputStream read(String p, long o) throws IOException { r.run(); return s.read(p, o); }
        public void write(String p, InputStream i, long l, long m, Progress g) throws IOException { r.run(); s.write(p, i, l, m, g); r.run(); }
        public void mkdirs(String d) throws IOException { r.run(); s.mkdirs(d); }
        public void delete(String p) throws IOException { r.run(); s.delete(p); r.run(); }
        /*EMPTY*/
        public boolean rename(String a, String b) throws IOException { r.run(); return s.rename(a, b); }
        public boolean copyWithin(String a, String b, Progress p) throws IOException { r.run(); return s.copyWithin(a, b, p); }
        public List<Found> walk(String root) throws IOException { r.run(); return s.walk(root); }
    }
}
