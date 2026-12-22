package com.tj.linkmeter;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.util.List;

/** Offline test of {@link PowerReport} ("LinkMeter's power use"). */
public final class PowerReportTest {
    private static int failed;
    private static int checks;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + msg);
        }
    }

    private static String stat(String name, long utime, long stime) {
        // pid (name) state ppid pgrp session tty tpgid flags minflt cminflt majflt cmajflt utime stime ...
        return "123 (" + name + ") S 1 1 1 0 -1 4194624 10 0 0 0 " + utime + " " + stime + " 0 0 20 0 5 0 100";
    }

    private static void thread(File dir, String id, String line) throws IOException {
        File t = new File(dir, id);
        t.mkdirs();
        try (Writer w = new FileWriter(new File(t, "stat"))) {
            w.write(line + "\n");
        }
    }

    public static void main(String[] args) throws Exception {
        PowerReport.Use u = PowerReport.parseStat(stat("a (weird) name)", 150, 50), 100);
        check(u != null && u.name.equals("a (weird) name)") && u.ms == 2000, "a name with spaces and ')' in it, 200 ticks = 2000 ms");
        check(PowerReport.parseStat("123 lm-serve S 1", 100) == null, "no brackets: not a line");
        check(PowerReport.parseStat("123 (x) S 1 2", 100) == null, "too short");
        check(PowerReport.parseStat(stat("x", 1, 1).replace(" 1 1 0 0 20", " q 1 0 0 20"), 100) == null, "not a number");
        check(PowerReport.parseStat(null, 100) == null, "no line");

        File dir = Files.createTempDirectory("tasks").toFile();
        thread(dir, "1", stat("lm-serve", 100, 0));
        thread(dir, "2", stat("lm-serve", 100, 100));
        thread(dir, "3", stat("main", 50, 0));
        new File(dir, "4").mkdirs(); // no stat file: skipped
        List<PowerReport.Use> t = PowerReport.threads(dir, 100);
        check(t.size() == 2, "two names, the unreadable one skipped: " + t.size());
        check(t.size() == 2 && t.get(0).name.equals("lm-serve") && t.get(0).ms == 3000 && t.get(1).ms == 500, "equal names added up, busiest first");
        check(PowerReport.threads(new File(dir, "nowhere"), 100).isEmpty(), "an unreadable folder: an empty list");

        check(PowerReport.span(45000).equals("45 s"), PowerReport.span(45000));
        check(PowerReport.span(185000).equals("3 min 05 s"), PowerReport.span(185000));
        check(PowerReport.span(7620000).equals("2 h 07 min"), PowerReport.span(7620000));
        check(PowerReport.size(12 * 1024).equals("12 KB") && PowerReport.size(34L << 20).equals("34 MB")
                && PowerReport.size(1288490189L).equals("1.2 GB"), "sizes");

        check(PowerReport.relayTurns(new long[] {1204332, 14, 3}).equals("The relay woke 1,204,332 times, 14 of them for nothing, and set aside 3 unused"
                + " connection ends."), PowerReport.relayTurns(new long[] {1204332, 14, 3}));

        PowerReport.In in = new PowerReport.In();
        in.upMs = 100000;
        in.cpuMs = 1500;
        in.fast = "Fast Wi-Fi: switched off on this phone.";
        in.log = "Activity Log on this phone: off.";
        String s = PowerReport.text(in);
        check(s.contains("(this phone does not let the app read its own parts)"), "no threads: said so");
        check(s.contains("  none yet"), "no requests: said so");
        check(!s.contains("Since the last report"), "no earlier report: no such line");
        check(s.contains("1.5 % of one processor core"), "the average");
        check(s.contains("Held for the tablet now: nothing."), "nothing held");

        in.lastUpMs = 40000;
        in.lastCpuMs = 900;
        in.held = "the screen";
        in.threads = t;
        s = PowerReport.text(in);
        check(s.contains("Since the last report, 1 min 00 s ago: 0 s, 1.0 %."), "the line since the last report: " + s);
        check(s.contains("Held for the tablet now: the screen."), "held");
        check(s.contains("  lm-serve  3 s"), "a thread line");

        for (int i = 0; i < PowerReport.MAX_KEYS; i++) {
            PowerReport.request("/r" + i, 1);
        }
        PowerReport.request("/one-too-many", 7);
        PowerReport.request("/r0", 2);
        PowerReport.request("/another", 3);
        List<PowerReport.Route> r = PowerReport.routes();
        check(r.size() == PowerReport.MAX_KEYS + 1, "60 paths and (other): " + r.size());
        PowerReport.Route other = r.get(r.size() - 1);
        check(other.path.equals(PowerReport.OTHER) && other.count == 2 && other.cpuMs == 10, "the 61st and later paths go to (other)");
        check(r.get(0).count == 2 && r.get(0).cpuMs == 3, "a known path still counts when full");
        r.get(0).count = 99;
        check(PowerReport.routes().get(0).count == 2, "routes() is a copy");
        in.routes = PowerReport.routes();
        s = PowerReport.text(in);
        check(s.contains("  (other)  2  0 s") && s.indexOf("  (other)") < s.indexOf("  /r0 "), "busiest request first");

        System.out.println((checks - failed) + " of " + checks + " checks passed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
