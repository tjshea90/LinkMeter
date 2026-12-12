package com.tj.linkmeter;

import java.util.List;

public final class RecentAppsTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        RecentApps r = new RecentApps();
        check(r.others("x").isEmpty() && r.previous("x") == null, "empty");
        r.shown("a", "Chrome");
        check(r.others("a").isEmpty() && r.previous("a") == null, "only the current one: nothing else");
        r.shown("b", "Gmail");
        r.shown("c", "Maps");
        List<String[]> o = r.others("c");
        check(o.size() == 2 && o.get(0)[0].equals("b") && o.get(1)[0].equals("a"), "newest first, current left out");
        check(r.previous("c")[0].equals("b") && r.previous("c")[1].equals("Gmail"), "flip goes to the one before");
        r.shown("a", "Chrome");
        o = r.others("a");
        check(o.size() == 2 && o.get(0)[0].equals("c") && o.get(1)[0].equals("b"), "shown again: to the front, no copy");
        r.shown("d", "");
        check(r.others("a").get(0)[1].equals("d"), "no label: the package stands in");
        for (int i = 0; i < 20; i++) {
            r.shown("p" + i, "P" + i);
        }
        check(r.others("none").size() == RecentApps.MAX, "kept short");
        check(r.others("none").get(0)[0].equals("p19"), "the newest kept");
        r.closed("p19");
        check(r.others("none").get(0)[0].equals("p18"), "closed: gone");
        r.shown(null, "x");
        r.shown("", "x");
        check(r.others("none").size() == RecentApps.MAX - 1, "no package: not kept");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
