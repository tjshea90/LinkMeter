package com.tj.linkmeter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;

/** Round 75: the app's own file engine on the REAL shared storage of a simulated device, which ignores capitals. Caps FOLDER   (exit 1 = something was lost) */
public final class Caps {
    static int n, bad;

    static void ok(boolean c, String what) {
        n++;
        if (!c) bad++;
        System.out.println((c ? "ok   " : "FAIL ") + what);
    }

    static void put(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    static void walk(File d, String rel, TreeMap<String, String> m) throws IOException {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { m.put(rel + "/" + f.getName() + "/", ""); walk(f, rel + "/" + f.getName(), m); }
            else m.put(rel + "/" + f.getName(), new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
    }

    static TreeMap<String, String> all(File d) throws IOException { TreeMap<String, String> m = new TreeMap<>(); walk(d, "", m); return m; }
    static TreeSet<String> texts(File d) throws IOException { TreeSet<String> s = new TreeSet<>(all(d).values()); s.remove(""); return s; }

    static void wipe(File f) { File[] k = f.listFiles(); if (k != null) for (File x : k) wipe(x); f.delete(); }

    static File top;
    static int dirs;
    static File fresh() { File f = new File(top, "t" + dirs++); f.mkdirs(); return f; }

    static TransferEngine.Result run(Store a, Store b, String to, boolean move, TransferEngine.Policy pol, String... what) throws IOException {
        return TransferEngine.run(TransferEngine.plan(a, Arrays.asList(what)), a, b, to, move, pol, null, null, null);
    }

    static String caps(String p, Random r) { StringBuilder sb = new StringBuilder(); for (char c : p.toCharArray()) sb.append(r.nextInt(3) == 0 ? Character.toUpperCase(c) : c); return sb.toString(); }

    public static void main(String[] a) throws Exception {
        top = new File(a[0]); wipe(top); top.mkdirs();
        TransferEngine.Policy[] pols = {TransferEngine.Policy.REPLACE, TransferEngine.Policy.SKIP, TransferEngine.Policy.BOTH};
        File t = fresh(); put(new File(t, "a.txt"), "x");
        ok(new File(t, "A.TXT").exists(), "this storage ignores capitals: " + t);

        for (TransferEngine.Policy pol : pols) for (boolean move : new boolean[] {true, false}) {
            t = fresh(); put(new File(t, "trip/a.mp4"), "the only A"); put(new File(t, "trip/day/b.mp4"), "the only B"); put(new File(t, "trip/day/deep/c.mp4"), "the only C");
            DiskStore s = new DiskStore(t, "S"); TreeSet<String> was = texts(t);
            TransferEngine.Result r = run(s, s, "/Trip", move, pol, "/trip/a.mp4", "/trip/day");
            ok(texts(t).equals(was), "the same folder under two spellings, " + (move ? "cut" : "copied") + ", " + pol + ": " + r.summary(move) + r.errors + " " + all(t).keySet());
            t = fresh(); put(new File(t, "trip/a.mp4"), "the only A"); put(new File(t, "trip/day/b.mp4"), "the only B"); s = new DiskStore(t, "S"); was = texts(t); int files = all(t).size();
            r = run(s, s, "/Trip/Day", move, pol, "/trip");
            ok(texts(t).equals(was) && all(t).size() == files, "a folder into itself under the other spelling, " + (move ? "cut" : "copied") + ", " + pol + ": " + r.summary(move) + r.errors);
        }
        t = fresh(); put(new File(t, "trip/day/b.mp4"), "B"); String said = "no error"; long[] bytes = {0};
        try { new DiskStore(t, "S").copyTree("/trip", "/Trip/day/trip", x -> { bytes[0] += x; if (bytes[0] > 2000) throw new IOException("(stopped by the test: it copies itself again and again)"); }); } catch (IOException | RuntimeException | StackOverflowError e) { said = String.valueOf(e.getMessage()); }
        ok(said.contains("into itself") && !said.contains("again and again"), "the phone's own copy job, the same: " + said);

        for (boolean move : new boolean[] {true, false}) {
            File ta = fresh(), tb = fresh();
            put(new File(ta, "IMG_1.JPG"), "NEW"); put(new File(ta, "Album/IMG_2.JPG"), "NEW2"); put(new File(ta, "caf\u0065\u0301.txt"), "NEW3"); put(new File(ta, "\u00c4rger.txt"), "NEW4");
            put(new File(tb, "in/img_1.jpg"), "OLD"); put(new File(tb, "in/Img_1 (1).jpg"), "OLDER"); put(new File(tb, "in/album/img_2.jpg"), "OLD2"); put(new File(tb, "in/caf\u00e9.txt"), "OLD3"); put(new File(tb, "in/\u00e4RGER.txt"), "OLD4");
            TransferEngine.Result r = run(new DiskStore(ta, "A"), new DiskStore(tb, "B"), "/in", move, TransferEngine.Policy.BOTH, "/IMG_1.JPG", "/Album", "/caf\u0065\u0301.txt", "/\u00c4rger.txt");
            ok(texts(tb).equals(new TreeSet<>(Arrays.asList("NEW", "NEW2", "NEW3", "NEW4", "OLD", "OLDER", "OLD2", "OLD3", "OLD4"))), "Keep both beside names with other capitals and accents, " + (move ? "moved" : "copied") + ": " + r.summary(move) + r.errors + " " + all(tb));
        }

        t = fresh(); put(new File(t, "photo.txt"), "P"); put(new File(t, "trip/x.txt"), "X"); put(new File(t, "other.txt"), "O"); DiskStore s = new DiskStore(t, "S");
        boolean f1 = s.rename("/photo.txt", "/Photo.TXT"), d1 = s.rename("/trip", "/Trip"), clash = s.rename("/other.txt", "/PHOTO.txt");
        ok(f1 && d1 && !clash && all(t).keySet().toString().equals("[/Photo.TXT, /Trip/, /Trip/x.txt, /other.txt]"), "rename to other capitals, a file and a folder, and never onto another file: " + f1 + d1 + clash + " " + all(t));

        int lost = 0, moved = 0; String first = "";
        for (int seed = 0; seed < Integer.parseInt(a[1]); seed++) {
            Random r = new Random(seed); File ta = fresh(); boolean one = r.nextInt(3) > 0; File tb = one ? ta : fresh();
            List<String> ds = new ArrayList<>(Arrays.asList("/")), every = new ArrayList<>();
            for (int i = 0; i < 9; i++) { String p = FsPath.join(ds.get(r.nextInt(ds.size())), "n" + (char) ('a' + i)); if (r.nextInt(2) == 0) { new File(ta, p.substring(1)).mkdirs(); ds.add(p); } else { p += ".txt"; put(new File(ta, p.substring(1)), "only " + p); } every.add(p); }
            TransferEngine.Policy pol = pols[r.nextInt(3)];
            if (!one) { pol = pols[1 + r.nextInt(2)]; for (String p : every) if (p.endsWith(".txt") && r.nextBoolean()) put(new File(tb, caps(FsPath.name(p), r)), "there " + p); }
            TreeSet<String> was = texts(ta); was.addAll(texts(tb)); boolean move = r.nextInt(3) > 0; String from = every.get(r.nextInt(every.size())); String to = !one ? "/" : r.nextInt(3) == 0 ? FsPath.parent(from) : ds.get(r.nextInt(ds.size()));
            Store sa = new DiskStore(ta, "A"), sb = one ? sa : new DiskStore(tb, "B"); TransferEngine.Result x = run(sa, sb, caps(to, r), move, pol, caps(from, r)); moved += x.copied;
            TreeSet<String> now = texts(ta); now.addAll(texts(tb)); if (!now.equals(was)) { lost++; if (first.isEmpty()) first = "story " + seed + ": " + from + " -> " + to + (move ? " cut " : " copied ") + pol + " " + x.summary(move); }
            wipe(ta); wipe(tb);
        }
        ok(lost == 0 && moved > 50, a[1] + " random stories under random spellings: something was lost in " + lost + " (" + moved + " files copied or moved) " + first);
        wipe(top); System.out.println("caps: " + n + " checks, " + bad + " failed"); System.exit(bad == 0 ? 0 : 1);
    }
}
