package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Round 42 (the GUI round): what the Run app's app drawer shows, worked out once per list so a key in the search box costs only a scan of
 * prepared strings. Two parts:
 * - "Opened from the tablet": the apps shown in the Run app lately that are still on the phone's list (RecentApps, newest first), not the
 *   one on show now. These may still run on the phone, so the drawer lets each be closed (Mica B5, L7 of REVIEW_v0.2.279).
 * - every app of the phone's list once, in the phone's order (by name), for the grid.
 * The search ranks like a launcher: names that start with the words typed first, then names with a word that starts with them, then any
 * name or package that contains them. Pure Java so tools/test.sh checks it.
 */
public final class DrawerModel {
    /** One app of the phone's list. */
    public static final class App {
        public final String label;
        public final String pkg;
        /** When the phone last installed or updated it (0 from an older phone): part of the icon's cache key, so an update gets the new icon. */
        public final long updated;
        /** It opens on the phone's own screen (RealScreenRules, Novig by default), not on a display of its own. */
        public final boolean real;
        final String lowLabel;
        final String lowPkg;

        App(String label, String pkg, long updated, boolean real) {
            this.label = label == null || label.isEmpty() ? pkg : label;
            this.pkg = pkg;
            this.updated = updated;
            this.real = real;
            this.lowLabel = this.label.toLowerCase(Locale.ROOT);
            this.lowPkg = pkg.toLowerCase(Locale.ROOT);
        }
    }

    private final List<App> all = new ArrayList<>();
    private final List<App> opened = new ArrayList<>();
    private final String current;

    /**
     * labels, pkgs, updated and real are the phone's list (same length; updated may be null); recent is RecentApps.others(current) as
     * {package, label}; current is the app on show now (null in the first pick).
     */
    public DrawerModel(String[] labels, String[] pkgs, long[] updated, boolean[] real, List<String[]> recent, String current) {
        this.current = current;
        HashMap<String, App> byPkg = new HashMap<>();
        int n = pkgs == null ? 0 : pkgs.length;
        for (int i = 0; i < n; i++) {
            String p = pkgs[i];
            if (p == null || p.isEmpty() || byPkg.containsKey(p)) {
                continue; // an app is listed once
            }
            App a = new App(labels != null && i < labels.length ? labels[i] : p, p, updated != null && i < updated.length ? updated[i] : 0L,
                    real != null && i < real.length && real[i]);
            byPkg.put(p, a);
            all.add(a);
        }
        if (recent != null) {
            for (String[] r : recent) {
                App a = r == null || r.length == 0 ? null : byPkg.get(r[0]);
                if (a != null && !a.pkg.equals(current) && !opened.contains(a)) {
                    opened.add(a); // an app no longer on the phone's list is left out: there is nothing left to close or open
                }
            }
        }
    }

    public List<App> all() {
        return all;
    }

    /** The apps opened from the tablet that may still run on the phone, newest first (not the one on show). */
    public List<App> opened() {
        return opened;
    }

    public String current() {
        return current;
    }

    /** The app with this package, or null. */
    public App find(String pkg) {
        for (App a : all) {
            if (a.pkg.equals(pkg)) {
                return a;
            }
        }
        return null;
    }

    /** The apps that match what was typed, best first; everything (in the phone's order) for an empty search. */
    public List<App> search(String typed) {
        String q = typed == null ? "" : typed.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return all;
        }
        List<App> starts = new ArrayList<>();
        List<App> wordStarts = new ArrayList<>();
        List<App> contains = new ArrayList<>();
        for (App a : all) {
            if (a.lowLabel.startsWith(q)) {
                starts.add(a);
            } else if (wordStart(a.lowLabel, q)) {
                wordStarts.add(a);
            } else if (a.lowLabel.contains(q) || a.lowPkg.contains(q)) {
                contains.add(a);
            }
        }
        starts.addAll(wordStarts);
        starts.addAll(contains);
        return starts;
    }

    /** A word of the name (after a space, dot, dash or similar) starts with q. */
    static boolean wordStart(String low, String q) {
        int from = 0;
        while (true) {
            int i = low.indexOf(q, from);
            if (i < 0) {
                return false;
            }
            if (i > 0 && !Character.isLetterOrDigit(low.charAt(i - 1))) {
                return true;
            }
            from = i + 1;
        }
    }

    /** The cache key of an app's icon at a size (the update time makes an updated app fetch its new icon). */
    public static String iconKey(String pkg, long updated, int px) {
        return "appicon|" + pkg + "|" + updated + "|" + px;
    }

    /** The first letter or digit of a name, upper case, for the drawn stand-in icon ("?" when it has none). */
    public static String initial(String label) {
        if (label != null) {
            for (int i = 0; i < label.length(); i++) {
                int cp = label.codePointAt(i);
                if (Character.isLetterOrDigit(cp)) {
                    return new String(Character.toChars(cp)).toUpperCase(Locale.ROOT);
                }
                if (Character.isSupplementaryCodePoint(cp)) {
                    i++;
                }
            }
        }
        return "?";
    }
}
