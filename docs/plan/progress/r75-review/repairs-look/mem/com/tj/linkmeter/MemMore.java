package com.tj.linkmeter;

import java.io.*;
import java.util.*;

/** (1) links that die at a random question, (2) how many questions each job costs, (3) the time of one Keep both in big folders. */
public final class MemMore {
    static int after;
    static final class Dying extends MemFuzz.Mem {
        Dying(String id, boolean forms) { super(id, forms); }
        @Override void ask() throws IOException { if (dead) after++; super.ask(); }
    }
    public static void main(String[] a) throws Exception {
        int worst = 0, lost = 0, stories = 0, half = 0; long sum = 0;
        for (int seed = 0; seed < 40000; seed++) {
            Random r = new Random(seed); boolean forms = r.nextBoolean(); boolean same = r.nextInt(3) == 0;
            Dying A = new Dying("A", forms), B = same ? A : new Dying("B", forms);
            List<String> da = new ArrayList<>(), all = new ArrayList<>(), db = new ArrayList<>(), allb = new ArrayList<>();
            MemFuzz.fill(A, r, 4 + r.nextInt(14), "s", forms, da, all); if (!same) MemFuzz.fill(B, r, r.nextInt(14), "d", forms, db, allb); else db = da;
            if (all.isEmpty()) continue;
            A.noRename = r.nextBoolean(); B.noRename = A.noRename;
            String one = all.get(r.nextInt(all.size())); List<String> sel = new ArrayList<>(); for (String p : all) if (FsPath.parent(p).equals(FsPath.parent(one)) && (p.equals(one) || r.nextInt(3) == 0)) sel.add(p);
            String to = db.get(r.nextInt(db.size())); if (r.nextInt(3) == 0) to = MemFuzz.spell(to, r, false);
            Set<String> had = new TreeSet<>(A.files().values()); had.addAll(B.files().values());
            TransferEngine.Plan plan = TransferEngine.plan(A, sel);
            Dying d = r.nextBoolean() ? A : B; after = 0; d.dieAfter = r.nextInt(12);
            TransferEngine.Policy pol = r.nextBoolean() ? TransferEngine.Policy.BOTH : TransferEngine.Policy.SKIP;
            TransferEngine.Result t = TransferEngine.run(plan, A, B, to, r.nextBoolean(), pol, null, null, null);
            stories++; int n = Math.max(1, plan.items.size()); worst = Math.max(worst, after); sum += after; if (after > 4 * n + 6) { half++; }
            Set<String> have = new TreeSet<>(A.files().values()); have.addAll(B.files().values()); had.removeAll(have);
            if (!had.isEmpty()) { lost++; if (lost < 4) System.out.println("LOST seed " + seed + " " + had + " " + t.errors); }
        }
        System.out.println("(1) dying links: " + stories + " stories, lost " + lost + ", questions after the link died: most " + worst + ", mean " + sum * 1.0 / stories + ", more than 4 per item " + half);
        // (2) questions per job
        for (String nm : new String[] {"a.jpg", "caf\u00e9.jpg", "\u0421\u043d\u0438\u043c\u043e\u043a.png"}) for (boolean clash : new boolean[] {false, true}) for (int taken = 0; taken < (clash ? 3 : 1); taken++) {
            MemFuzz.Mem A = new MemFuzz.Mem("A", true), B = new MemFuzz.Mem("B", true); byte[] b = {1};
            A.write("/" + nm, new ByteArrayInputStream(b), 1, 5, null); if (clash) { B.write("/" + nm, new ByteArrayInputStream(b), 1, 5, null); for (int k = 1; k <= taken; k++) B.write("/" + FsPath.base(nm) + " (" + k + ")" + nm.substring(FsPath.base(nm).length()), new ByteArrayInputStream(b), 1, 5, null); }
            TransferEngine.Plan p = TransferEngine.plan(A, Collections.singletonList("/" + nm)); B.stats = B.lists = B.writes = B.others = 0;
            TransferEngine.run(p, A, B, "/", false, TransferEngine.Policy.BOTH, null, null, null);
            System.out.println("(2) " + (nm.charAt(0) < 128 && nm.length() == 5 ? "plain" : nm.startsWith("caf") ? "accent" : "cyrillic") + (clash ? ", keep both with " + taken + " numbers taken" : ", no clash") + ": stat " + B.stats + " list " + B.lists + " write " + B.writes + " other " + B.others + " -> " + B.files().size() + " files");
        }
        // (3) time
        for (int n : new int[] {500, 5000, 11999}) {
            MemFuzz.Mem A = new MemFuzz.Mem("A", false), B = new MemFuzz.Mem("B", false); byte[] b = {1};
            for (int i = 0; i < n; i++) { MemFuzz.Node k = new MemFuzz.Node(String.format("IMG_20261229_%06d.jpg", i), false); k.data = b; B.root.kids.put(B.fold(k.name), k); }
            for (int i = 0; i < 60; i++) { MemFuzz.Node k = new MemFuzz.Node(String.format("IMG_20261229_%06d.jpg", i), false); k.data = b; A.root.kids.put(A.fold(k.name), k); }
            List<String> sel = new ArrayList<>(); for (MemFuzz.Node k : A.root.kids.values()) sel.add("/" + k.name);
            long best = Long.MAX_VALUE; for (int round = 0; round < 12; round++) { B.root.kids.keySet().removeIf(x -> x.contains(" (")); long t0 = System.nanoTime(); TransferEngine.run(TransferEngine.plan(A, sel), A, B, "/", false, TransferEngine.Policy.BOTH, null, null, null); best = Math.min(best, System.nanoTime() - t0); }
            System.out.printf("(3) Keep both of 60 files into a folder of %d: %.2f ms per file (list in memory; best of 12)%n", n, best / 60 / 1e6);
        }
    }
}
