package com.tj.linkmeter;

/** Tests RunStatsText, the Run app's numbers (round 47). Not part of the app. */
public final class RunStatsTextTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean b, String what) {
        checks++;
        if (!b) {
            failed++;
            System.out.println("FAILED: " + what);
        }
    }

    private static void eq(Object want, Object got, String what) {
        yes(want == null ? got == null : want.equals(got), what + " (want <" + want + ">, got <" + got + ">)");
    }

    public static void main(String[] a) {
        eq("2.4 GHz", RunStatsText.band(2437), "channel 6 is 2.4 GHz");
        eq("5 GHz", RunStatsText.band(5180), "channel 36 is 5 GHz");
        eq("", RunStatsText.band(-1), "no band when not known");
        eq("strong", RunStatsText.signal(-50), "-50 strong");
        eq("weak", RunStatsText.signal(-72), "-72 weak");
        eq("very weak", RunStatsText.signal(-80), "-80 very weak");
        eq("", RunStatsText.signal(0), "0 = not known");
        eq("850 kbit/s", RunStatsText.rate(850), "below 1000 in kbit/s");
        eq("3.2 Mbit/s", RunStatsText.rate(3200), "above in Mbit/s");

        RunStatsText.Tablet t = new RunStatsText.Tablet();
        t.fps = 58;
        t.kbps = 2900;
        t.behind = 0;
        t.waiting = 0;
        t.freq = 5180;
        t.rssi = -52;
        t.link = 433;
        RunStatsText.Phone p = new RunStatsText.Phone();
        p.run = true;
        p.kbps = 3000;
        p.cap = 3000;
        p.busy = 12;
        String s = RunStatsText.text(t, p);
        yes(s.contains("Tablet: 58 fps, 2.9 Mbit/s"), "tablet line: " + s);
        yes(s.contains("5 GHz, strong signal (-52 dBm), link 433 Mbit/s"), "Wi-Fi line: " + s);
        yes(s.contains("Phone: sends 3.0 Mbit/s of 3.0 Mbit/s, link busy 12%"), "phone line: " + s);
        eq("", RunStatsText.why(t, p), "all good: no reason line");
        yes(!s.contains("\n\n") && s.split("\n").length == 3, "three lines when all is good");

        p.busy = 90;
        yes(RunStatsText.why(t, p).contains("link is full"), "a full link is named");
        p.smart = false;
        yes(RunStatsText.why(t, p).contains("Smart bitrate is off"), "R7: with Smart bitrate off the reason says the rate stays");
        p.smart = true;
        t.rssi = -80;
        yes(RunStatsText.why(t, p).contains("very weak"), "a very weak signal comes before a full link");
        p.saver = true;
        yes(RunStatsText.why(t, p).contains("very weak"), "very weak signal before the Battery saver");
        t.rssi = -60;
        yes(RunStatsText.why(t, p).contains("Battery saver"), "the Battery saver is named");
        p.heat = 3;
        yes(RunStatsText.why(t, p).contains("hot"), "heat comes first of the phone's reasons");
        t.ownNet = true;
        yes(RunStatsText.why(t, p).contains("tablet's own Wi-Fi network"), "the tablet's own network comes first");
        yes(RunStatsText.text(t, p).contains("its own Wi-Fi network is on too"), "and is shown on the Wi-Fi line");

        RunStatsText.Tablet u = new RunStatsText.Tablet();
        yes(RunStatsText.text(u, null).contains("Tablet Wi-Fi: not known"), "nothing known about the Wi-Fi");
        yes(RunStatsText.text(u, null).contains("the phone did not answer"), "no phone numbers");
        RunStatsText.Phone idle = new RunStatsText.Phone();
        yes(RunStatsText.text(u, idle).contains("no Run app video right now"), "the phone runs no video");
        u.behind = 3;
        u.waiting = 100 * 1024;
        u.skipped = 4;
        String w = RunStatsText.text(u, null);
        yes(w.contains("3 pictures behind, 100 KB waiting, 4 late pictures skipped"), "tablet backlog shown: " + w);
        u.behind = 0;
        yes(!RunStatsText.text(u, null).contains(", ,"), "no empty item when only bytes wait: " + RunStatsText.text(u, null));
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
