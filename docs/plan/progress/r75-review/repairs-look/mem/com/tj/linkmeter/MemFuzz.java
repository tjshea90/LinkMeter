package com.tj.linkmeter;

import java.io.*;
import java.text.Normalizer;
import java.util.*;

/** Own store in memory: keeps the spelling, ignores capitals (and, if asked, the two ways of writing an accented letter). Not the project's test code. */
public final class MemFuzz {
    static final class Node { String name; boolean dir; byte[] data; long time; TreeMap<String, Node> kids = new TreeMap<>(); Node(String n, boolean d) { name = n; dir = d; } }

    static class Mem implements Store {
        final String id; final Node root = new Node("", true); final boolean forms; boolean noRename; boolean ownCopy;
        int stats, lists, writes, others; int dieAfter = -1; boolean dead;
        Mem(String id, boolean forms) { this.id = id; this.forms = forms; }
        String fold(String s) { String l = s.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT); return forms ? Normalizer.normalize(l, Normalizer.Form.NFD) : l; }
        void ask() throws IOException { if (dead) throw new IOException("no route"); if (dieAfter >= 0 && dieAfter-- == 0) { dead = true; throw new IOException("no route"); } }
        Node find(String p) { Node n = root; for (String s : FsPath.clean(p).split("/")) { if (s.isEmpty()) continue; if (n == null || !n.dir) return null; n = n.kids.get(fold(s)); } return n; }
        public String id() { return id; }
        static FsEntry e(Node n) { return new FsEntry(n.name, n.dir, n.dir ? 0 : n.data.length, n.time); }
        public FsEntry stat(String p) throws IOException { ask(); stats++; Node n = find(p); return n == null ? null : e(n); }
        public List<FsEntry> list(String d, boolean c) throws IOException { ask(); lists++; Node n = find(d); if (n == null || !n.dir) throw new IOException("not a folder"); List<FsEntry> l = new ArrayList<>(); for (Node k : n.kids.values()) { if (l.size() >= DiskStore.MAX_LIST) break; l.add(e(k)); } return l; }
        public InputStream read(String p, long off) throws IOException { ask(); others++; Node n = find(p); if (n == null || n.dir) throw new IOException("not a file"); return new ByteArrayInputStream(n.data, (int) off, n.data.length - (int) off); }
        public void write(String p, InputStream in, long len, long t, Progress pr) throws IOException {
            ask(); writes++; Node d = find(FsPath.parent(p)); if (d == null || !d.dir) throw new IOException("the folder doesn't exist");
            String nm = FsPath.name(p); Node old = d.kids.get(fold(nm)); if (old != null && old.dir) throw new IOException("a folder with this name is in the way");
            byte[] b = new byte[(int) len]; new DataInputStream(in).readFully(b); if (pr != null) pr.bytes(len);
            Node n = new Node(old == null ? nm : old.name, false); n.data = b; n.time = t; d.kids.put(fold(nm), n);
        }
        public void mkdirs(String p) throws IOException { ask(); others++; Node n = root; for (String s : FsPath.clean(p).split("/")) { if (s.isEmpty()) continue; Node k = n.kids.get(fold(s)); if (k == null) { k = new Node(s, true); n.kids.put(fold(s), k); } if (!k.dir) throw new IOException("couldn't create the folder"); n = k; } }
        public void delete(String p) throws IOException { ask(); others++; Node d = find(FsPath.parent(p)); if (d == null || d.kids.remove(fold(FsPath.name(p))) == null) throw new IOException("not found"); }
        public boolean removeEmptyFolder(String p) throws IOException { ask(); others++; Node n = find(p); if (n == null || !n.dir || !n.kids.isEmpty()) return false; find(FsPath.parent(p)).kids.remove(fold(FsPath.name(p))); return true; }
        public boolean rename(String f, String t) throws IOException {
            ask(); others++; if (noRename) return false; Node a = find(f); if (a == null) return false; Node pd = find(FsPath.parent(t)); if (pd == null || !pd.dir || find(t) != null) return false;
            for (Node x = pd; x != null; ) { if (x == a) return false; break; } if (inside(a, pd)) return false; // the kernel says EINVAL
            find(FsPath.parent(f)).kids.remove(fold(FsPath.name(f))); a.name = FsPath.name(t); pd.kids.put(fold(a.name), a); return true;
        }
        static boolean inside(Node a, Node b) { if (a == b) return true; if (!a.dir) return false; for (Node k : a.kids.values()) if (inside(k, b)) return true; return false; }
        public boolean copyWithin(String f, String t, Progress p) throws IOException { ask(); others++; if (!ownCopy) return false; Node a = find(f); if (a == null || find(t) != null) return false; Node pd = find(FsPath.parent(t)); if (pd == null) return false; Node c = dup(a); c.name = FsPath.name(t); pd.kids.put(fold(c.name), c); return true; }
        static Node dup(Node a) { Node n = new Node(a.name, a.dir); n.data = a.data; n.time = a.time; for (Map.Entry<String, Node> k : a.kids.entrySet()) n.kids.put(k.getKey(), dup(k.getValue())); return n; }
        void all(Node n, String at, Map<String, String> out) { for (Node k : n.kids.values()) { String p = at + "/" + k.name; if (k.dir) all(k, p, out); else out.put(p, new String(k.data)); } }
        Map<String, String> files() { Map<String, String> m = new TreeMap<>(); all(root, "", m); return m; }
        int dirs(Node n) { int c = 0; for (Node k : n.kids.values()) if (k.dir) c += 1 + dirs(k); return c; }
    }

    static String spell(String p, Random r, boolean forms) {
        StringBuilder sb = new StringBuilder();
        for (char c : p.toCharArray()) sb.append(r.nextInt(3) == 0 ? Character.toUpperCase(c) : c);
        String s = sb.toString();
        return forms && r.nextBoolean() ? Normalizer.normalize(s, r.nextBoolean() ? Normalizer.Form.NFD : Normalizer.Form.NFC) : s;
    }

    static final String[] NAMES = {"a", "b", "img_1", "trip", "caf\u00e9", "\u00fcber", "v1.2"};

    static void fill(Mem m, Random r, int n, String tag, boolean forms, List<String> dirs, List<String> all) throws IOException {
        dirs.add("/");
        for (int i = 0; i < n; i++) {
            String at = dirs.get(r.nextInt(dirs.size()));
            boolean dir = r.nextInt(5) < 2;
            String nm = NAMES[r.nextInt(NAMES.length)] + (r.nextInt(4) == 0 ? " (" + (1 + r.nextInt(2)) + ")" : "") + (dir ? (r.nextInt(6) == 0 ? ".jpg" : "") : (r.nextInt(6) == 0 ? "" : ".jpg"));
            String p = FsPath.join(at, spell(nm, r, forms));
            if (m.find(p) != null) continue;
            if (dir) { m.mkdirs(p); dirs.add(p); } else { byte[] b = (tag + i).getBytes(); m.write(p, new ByteArrayInputStream(b), b.length, 1000 + i, null); }
            all.add(p);
        }
    }

    public static void main(String[] a) throws Exception {
        int stories = Integer.parseInt(a[0]);
        int lostSkipBoth = 0, lostReplaceUnexplained = 0, twoInOne = 0, crashed = 0, copied = 0, shownBad = 0, moveCountBad = 0; long asked = 0;
        for (int seed = 0; seed < stories; seed++) {
            Random r = new Random(seed);
            boolean forms = r.nextBoolean();
            boolean same = r.nextInt(3) > 0;
            Mem A = new Mem("A", forms), B = same ? A : new Mem("B", forms);
            List<String> da = new ArrayList<>(), all = new ArrayList<>(), db = new ArrayList<>(), allb = new ArrayList<>();
            fill(A, r, 4 + r.nextInt(14), "s", forms, da, all);
            if (!same) fill(B, r, r.nextInt(14), "d", forms, db, allb); else db = da;
            if (all.isEmpty()) continue;
            A.noRename = B.noRename = r.nextBoolean(); A.ownCopy = B.ownCopy = r.nextBoolean();
            // one folder's items, as a selection is
            String one = all.get(r.nextInt(all.size())); List<String> sel = new ArrayList<>();
            for (String p : all) if (FsPath.parent(p).equals(FsPath.parent(one)) && (p.equals(one) || r.nextInt(3) == 0)) sel.add(p);
            boolean respell = same && r.nextBoolean(); // the folder was renamed (other capitals) between the cut and the paste
            List<String> paths = new ArrayList<>(); for (String p : sel) paths.add(respell ? FsPath.join(spell(FsPath.parent(p), r, false), FsPath.name(p)) : p);
            String to = r.nextInt(3) == 0 && same ? FsPath.parent(one) : db.get(r.nextInt(db.size())); if (respell || r.nextInt(3) == 0) to = spell(to, r, false);
            boolean move = r.nextBoolean();
            int mode = r.nextInt(4); // 0 replace 1 skip 2 both 3 ask
            TransferEngine.Policy pol = TransferEngine.Policy.values()[new int[] {1, 2, 3, 0}[mode]];
            Map<String, String> before = new TreeMap<>(A.files()); if (!same) before.putAll(prefix(B.files()));
            Set<String> had = new TreeSet<>(before.values());
            final Set<String> replaced = new TreeSet<>(); final Mem fb = B; final boolean[] anyReplace = {pol == TransferEngine.Policy.REPLACE};
            TransferEngine.Resolver res = (dest, ex, inc) -> {
                asked1++;
                TransferEngine.Policy p = new TransferEngine.Policy[] {TransferEngine.Policy.REPLACE, TransferEngine.Policy.SKIP, TransferEngine.Policy.BOTH, TransferEngine.Policy.BOTH}[r.nextInt(4)];
                if (p == TransferEngine.Policy.REPLACE) { anyReplace[0] = true; }
                return TransferEngine.Decision.of(p, r.nextInt(6) == 0);
            };
            TransferEngine.Result t;
            try {
                TransferEngine.Plan plan = TransferEngine.plan(A, paths);
                t = TransferEngine.run(plan, A, B, to, move, pol, res, null, null);
            } catch (RuntimeException | StackOverflowError e) { crashed++; if (crashed < 4) System.out.println("CRASH seed " + seed + " " + e); continue; }
            copied += t.copied;
            Map<String, String> after = new TreeMap<>(A.files()); if (!same) after.putAll(prefix(B.files()));
            Set<String> have = new TreeSet<>(after.values());
            Set<String> lost = new TreeSet<>(had); lost.removeAll(have);
            if (!lost.isEmpty() && !anyReplace[0]) { lostSkipBoth++; if (lostSkipBoth < 6) System.out.println("LOST seed " + seed + " " + pol + (move ? " move " : " copy ") + paths + " -> " + to + " lost " + lost + "\n   before " + before + "\n   after  " + after + " " + t.summary(move) + t.errors); }
            if (!lost.isEmpty() && anyReplace[0]) {
                // with Replace a lost file must be one that stood at the destination place of another file that is there now
                for (String l : lost) {
                    String at = null; for (Map.Entry<String, String> e : before.entrySet()) if (e.getValue().equals(l)) at = e.getKey();
                    String now = null; for (Map.Entry<String, String> e : after.entrySet()) if (A.fold(e.getKey()).equals(A.fold(at))) now = e.getValue();
                    boolean underDest = same ? FsPath.isSameOrUnder(at, to) : at.startsWith("B:"); 
                    if (now == null && !(fileWasInTheWay(A, fb, at, after)) || !underDest) { lostReplaceUnexplained++; if (lostReplaceUnexplained < 6) System.out.println("LOST(replace) seed " + seed + (move ? " move " : " copy ") + pol + " " + paths + " -> " + to + " " + at + "=" + l + "\n   before " + before + "\n   after  " + after + " " + t.summary(move) + t.errors); }
                }
            }
        }
        System.out.println("stories " + stories + ", files handled " + copied + ", asked " + asked1 + ": lost without any Replace " + lostSkipBoth + ", lost with Replace but not at a clash " + lostReplaceUnexplained + ", crashes " + crashed);
    }
    static int asked1;
    static boolean fileWasInTheWay(Mem A, Mem B, String at, Map<String, String> after) { String f = A.fold(at) + "/"; for (String k : after.keySet()) if (A.fold(k).startsWith(f)) return true; return B.find(at.startsWith("B:") ? at.substring(2) : at) != null; }
    static Map<String, String> prefix(Map<String, String> m) { Map<String, String> o = new TreeMap<>(); for (Map.Entry<String, String> e : m.entrySet()) o.put("B:" + e.getKey(), e.getValue()); return o; }
}
