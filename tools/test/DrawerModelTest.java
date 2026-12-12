package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class DrawerModelTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static String pkgs(List<DrawerModel.App> l) {
        StringBuilder sb = new StringBuilder();
        for (DrawerModel.App a : l) {
            sb.append(sb.length() > 0 ? "," : "").append(a.pkg);
        }
        return sb.toString();
    }

    public static void main(String[] a) {
        String[] labels = {"Calculator", "Chrome", "Google Maps", "Kalshi", "Maps Go", "Novig", "Photos", "", "Chrome"};
        String[] pkgs = {"calc", "chrome", "gmaps", "kalshi", "mapsgo", "novig", "photos", "com.example.noname", "chrome"};
        long[] upd = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        boolean[] real = {false, false, false, false, false, true, false, false, false};
        List<String[]> recent = new ArrayList<>();
        recent.add(new String[] {"photos", "Photos"});
        recent.add(new String[] {"gone.app", "Gone"}); // no longer on the phone
        recent.add(new String[] {"chrome", "Chrome"});
        recent.add(new String[] {"photos", "Photos"}); // twice
        DrawerModel m = new DrawerModel(labels, pkgs, upd, real, recent, "kalshi");
        check(m.all().size() == 8, "every app once (a package listed twice is kept once): " + m.all().size());
        check(pkgs(m.opened()).equals("photos,chrome"), "opened from the tablet: on the phone's list, once, newest first, not current: " + pkgs(m.opened()));
        check(m.find("com.example.noname").label.equals("com.example.noname"), "no name: the package stands in");
        check(m.find("novig").real && !m.find("chrome").real, "phone-screen mark kept");
        check(m.find("chrome").updated == 2, "update time kept (first listing)");
        check(m.current().equals("kalshi"), "current kept");
        check(m.search("").size() == 8 && m.search("   ").size() == 8 && m.search(null).size() == 8, "empty search: everything");
        check(pkgs(m.search("ma")).equals("mapsgo,gmaps"), "name starts first, then a word of the name: " + pkgs(m.search("ma")));
        check(pkgs(m.search("MAPS")).equals("mapsgo,gmaps"), "case does not matter");
        check(pkgs(m.search("c")).startsWith("calc,chrome"), "prefix first: " + pkgs(m.search("c")));
        check(pkgs(m.search("example")).equals("com.example.noname"), "package matches too");
        check(m.search("zzz").isEmpty(), "no match: empty");
        check(pkgs(m.search("ot")).equals("photos"), "contains, anywhere");
        check(pkgs(m.search(" go ")).startsWith("gmaps") || pkgs(m.search(" go ")).startsWith("mapsgo"), "trimmed");
        DrawerModel first = new DrawerModel(labels, pkgs, null, null, recent, null);
        check(pkgs(first.opened()).equals("photos,chrome"), "first pick (no current): all recent ones on the phone");
        check(first.find("chrome").updated == 0 && !first.find("novig").real, "older phone: no update times, no marks given");
        DrawerModel empty = new DrawerModel(null, null, null, null, null, null);
        check(empty.all().isEmpty() && empty.opened().isEmpty() && empty.search("a").isEmpty(), "nothing at all");
        check(DrawerModel.wordStart("google maps", "maps") && !DrawerModel.wordStart("googlemaps", "maps"), "word start");
        check(DrawerModel.wordStart("my-app", "app") && DrawerModel.wordStart("a.b", "b"), "word start after punctuation");
        check(DrawerModel.iconKey("chrome", 2, 51).equals("appicon|chrome|2|51"), "icon key");
        check(!DrawerModel.iconKey("chrome", 2, 51).equals(DrawerModel.iconKey("chrome", 3, 51)), "an update changes the icon's key");
        check(DrawerModel.initial("chrome").equals("C") && DrawerModel.initial("  9gag").equals("9") && DrawerModel.initial("").equals("?")
                && DrawerModel.initial(null).equals("?") && DrawerModel.initial("école").equals("É"), "initials");
        check(DrawerModel.initial("😀 Fun").equals("F"), "an emoji first is skipped whole");
        // the search is a launcher's: every match of a query, each once
        for (String q : Arrays.asList("a", "o", "c", "go", "s", ".", "n")) {
            List<DrawerModel.App> r = m.search(q);
            check(new java.util.HashSet<>(r).size() == r.size(), "no app twice for " + q);
            int expect = 0;
            for (DrawerModel.App x : m.all()) {
                if (x.label.toLowerCase().contains(q) || x.pkg.toLowerCase().contains(q)) {
                    expect++;
                }
            }
            check(r.size() == expect, "every match for " + q + ": " + r.size() + " vs " + expect);
        }
        System.out.println("DrawerModelTest: " + checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
